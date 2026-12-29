package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.computation.local.LocalComputationManager;
import com.powsybl.contingency.Contingency;
import com.powsybl.iidm.network.BoundaryLineFilter;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.loadflow.LoadFlowParameters.VoltageInitMode;
import com.powsybl.loadflow.LoadFlowResult;
import com.powsybl.math.matrix.SparseMatrixFactory;
import com.powsybl.na.graph.EvenShiloachGraphDecrementalConnectivityFactory;
import com.powsybl.na.network.LfContingency;
import com.powsybl.na.network.LfNetwork;
import com.powsybl.openloadflow.ac.AcLoadFlowContext;
import com.powsybl.openloadflow.sa.AcSecurityAnalysis;
import com.powsybl.openloadflow.sa.LimitViolationManager;
import com.powsybl.openloadflow.sa.OpenSecurityAnalysisParameters;
import com.powsybl.openloadflow.sa.PreContingencyNetworkResult;
import com.powsybl.security.LimitViolationsResult;
import com.powsybl.security.PostContingencyComputationStatus;
import com.powsybl.security.SecurityAnalysisParameters;
import com.powsybl.security.SecurityAnalysisReport;
import com.powsybl.security.limitscaling.LimitScaling;
import com.powsybl.security.results.PostContingencyResult;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/** Examines what happens if one element of the grid fails (N-1). */
// [impl->dsn~powsybl-outages~5]
final class Outages {

    enum Kind { LINE, TRANSFORMER, GENERATOR }

    enum Status { SOLVED, NO_SOLUTION }

    /**
     * One outage with a problem.
     *
     * @param object         the IRI of the equipment that fails
     * @param lostLoad       the load without a supply in MW
     * @param lostGeneration the generation that has no connection in MW, without the equipment itself
     * @param count          the number of violated limits
     * @param violations     the largest ones. The base case does not have them, or they are much smaller there.
     */
    record Outage(String object, String name, Kind kind, Status status, double lostLoad, double lostGeneration, int count, List<Limits.Violation> violations) {
        private boolean isProblem() {
            return status == Status.NO_SOLUTION || count > 0 || lostLoad > 0;
        }

        private double loading() {
            return violations.stream().filter(item -> item.kind() == Limits.Kind.OVERLOAD).mapToDouble(Limits.Violation::percent).max().orElse(0);
        }
    }

    /** @param outages the outages with a problem, the most serious ones first */
    record Report(List<Outage> outages, List<Calculations.Value> values) {
    }

    /**
     * The answer must stay small. The report always contains the numbers of all outages with a problem.
     *
     * @param outages    the largest number of outages
     * @param violations the largest number of violated limits for each of them
     */
    record Size(int outages, int violations) {
    }

    interface Progress {
        /** An exception stops the calculation. */
        void tell(int done, int all);
    }

    private record Element(Contingency contingency, Identifiable<?> equipment, String name, Kind kind) {
    }

    private Outages() {
    }

    /**
     * What to calculate.
     *
     * @param kinds          the elements that can fail
     * @param minimumVoltage only elements with this nominal voltage in kV or more can fail
     * @param isQuick        true if a generator at its reactive limit keeps this state from the base case, see {@link Analysis}
     */
    record Options(Set<Kind> kinds, double minimumVoltage, boolean isQuick) {
    }

    /**
     * Calculate each outage. The network must contain the solution of the grid without an outage.
     */
    static Report examine(Network network, LoadFlowParameters parameters, Options options, Size most, SharedThreads threads, Progress progress) {
        Limits.selectAll(network);
        var elements = new LinkedHashMap<String, Element>();
        elementsOf(network, options.minimumVoltage()).filter(item -> options.kinds().contains(item.kind())).forEach(item -> elements.put(item.contingency().getId(), item));
        var all = elements.values().stream().map(Element::contingency).toList();
        var results = all.isEmpty() ? List.<PostContingencyResult>of() : run(network, parameters, all, options.isQuick(), threads, progress);
        var outages = results.stream().filter(result -> result.getStatus() != PostContingencyComputationStatus.NO_IMPACT)
                .map(result -> outage(network, elements.get(result.getContingency().getId()), result, most.violations())).toList();
        var problems = outages.stream().filter(Outage::isProblem).sorted(Comparator.comparing((Outage item) -> item.status() == Status.SOLVED)
                .thenComparing(item -> -item.loading()).thenComparing(item -> -item.lostLoad()).thenComparing(item -> -item.count()).thenComparing(Outage::name)).toList();
        return new Report(problems.stream().limit(most.outages()).toList(), List.of(
                value("Examined outages", elements.size()),
                value("Outages with a problem", problems.size()),
                value("Outages without a solution", problems.stream().filter(item -> item.status() == Status.NO_SOLUTION).count()),
                value("Outages with violated limits", problems.stream().filter(item -> item.count() > 0).count()),
                value("Outages with lost load", problems.stream().filter(item -> item.lostLoad() > 0).count())));
    }

    private static Calculations.Value value(String name, long number) {
        return new Calculations.Value(name, String.valueOf(number), null);
    }

    /** The elements in operation. An element without a connection cannot fail. */
    private static Stream<Element> elementsOf(Network network, double minimumVoltage) {
        var all = new ArrayList<Element>();
        network.getLines().forEach(line -> add(all, minimumVoltage, Contingency.line(line.getId()), line, line.getNameOrId(), Kind.LINE, line.getTerminal1(), line.getTerminal2()));
        // The two halves of a tie line are objects of the data, and the tie line is not.
        network.getTieLines().forEach(line -> add(all, minimumVoltage, Contingency.tieLine(line.getId()), line.getBoundaryLine1(), line.getNameOrId(), Kind.LINE, line.getTerminal1(), line.getTerminal2()));
        network.getBoundaryLines(BoundaryLineFilter.UNPAIRED)
                .forEach(line -> add(all, minimumVoltage, Contingency.boundaryLine(line.getId()), line, line.getNameOrId(), Kind.LINE, line.getTerminal()));
        network.getHvdcLines().forEach(line -> add(all, minimumVoltage, Contingency.hvdcLine(line.getId()), line, line.getNameOrId(), Kind.LINE,
                line.getConverterStation1().getTerminal(), line.getConverterStation2().getTerminal()));
        network.getTwoWindingsTransformers().forEach(item -> add(all, minimumVoltage, Contingency.twoWindingsTransformer(item.getId()), item, item.getNameOrId(), Kind.TRANSFORMER,
                item.getTerminal1(), item.getTerminal2()));
        network.getThreeWindingsTransformers().forEach(item -> add(all, minimumVoltage, Contingency.threeWindingsTransformer(item.getId()), item, item.getNameOrId(), Kind.TRANSFORMER,
                item.getLeg1().getTerminal(), item.getLeg2().getTerminal(), item.getLeg3().getTerminal()));
        network.getGenerators().forEach(item -> add(all, minimumVoltage, Contingency.generator(item.getId()), item, item.getNameOrId(), Kind.GENERATOR, item.getTerminal()));
        return all.stream();
    }

    /** A transformer with three windings operates while two of them have a connection. */
    private static void add(Collection<Element> all, double minimumVoltage, Contingency contingency, Identifiable<?> equipment, String name, Kind kind, Terminal... terminals) {
        if (Stream.of(terminals).filter(Terminal::isConnected).count() >= Math.min(2, terminals.length) && Stream.of(terminals).anyMatch(terminal -> terminal.getVoltageLevel().getNominalV() >= minimumVoltage)) {
            all.add(new Element(contingency, equipment, name, kind));
        }
    }

    private static Outage outage(Network network, Element element, PostContingencyResult result, int most) {
        var isSolved = result.getStatus() == PostContingencyComputationStatus.CONVERGED;
        var violations = isSolved ? Limits.of(network, result.getLimitViolationsResult().getLimitViolations()) : List.<Limits.Violation>of();
        var connection = result.getConnectivityResult();
        var object = TripleWriter.identifier(element.equipment().getId()).getURI();
        return new Outage(object, element.name(), element.kind(), isSolved ? Status.SOLVED : Status.NO_SOLUTION,
                // The sum of OpenLoadFlow also contains the exchange with other grids and the converters. They are not a load without a supply.
                power(Math.max(0, connection.getDisconnectedElements().stream().map(network::getLoad).filter(Objects::nonNull).mapToDouble(Load::getP0).sum())),
                element.kind() == Kind.GENERATOR ? 0 : power(connection.getDisconnectedGenerationActivePower()), violations.size(), violations.stream().limit(most).toList());
    }

    private static double power(double value) {
        return Double.isFinite(value) ? Math.round(value * 10) / 10.0 : 0;
    }

    private static List<PostContingencyResult> run(Network network, LoadFlowParameters parameters, List<Contingency> contingencies, boolean isQuick, SharedThreads threads, Progress progress) {
        var base = parameters.copy();
        // The network already contains the solution of the base case.
        base.setVoltageInitMode(VoltageInitMode.PREVIOUS_VALUES);
        var all = new SecurityAnalysisParameters().setLoadFlowParameters(base);
        // Only the element fails. With the propagation, OpenLoadFlow also disconnects all elements up to the next breakers. Without breakers in the data, this is a complete station.
        var report = threads.use(contingencies.size(), count -> {
            all.addExtension(OpenSecurityAnalysisParameters.class, new OpenSecurityAnalysisParameters().setContingencyPropagation(false).setThreadCount(count));
            return join(new Analysis(network, contingencies.size(), isQuick, progress).run(network.getVariantManager().getWorkingVariantId(), all, any -> contingencies,
                    manager(threads.executor()), List.of(), List.of(), List.of()));
        });
        if (report.getResult().getPreContingencyResult().getStatus() != LoadFlowResult.ComponentResult.Status.CONVERGED) {
            throw new PowsyblException("The grid without an outage has no solution.");
        }
        return report.getResult().getPostContingencyResults();
    }

    static LocalComputationManager manager(Executor executor) {
        try {
            return new LocalComputationManager(executor);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Wait for the end. If somebody stopped the calculation, this is not an error of the program. */
    static SecurityAnalysisReport join(CompletableFuture<SecurityAnalysisReport> analysis) {
        try {
            return analysis.join();
        } catch (CompletionException e) {
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                if (cause instanceof CancellationException stop) {
                    throw stop;
                }
            }
            throw e.getCause() instanceof RuntimeException cause ? cause : e;
        }
    }

    /**
     * OpenLoadFlow 3.0.2 starts each outage with the state of the base case. There, a generator at its reactive limit does not control the voltage,
     * and OpenLoadFlow frequently does not enable this control again. Then it finds no solution, or a different one than a separate power flow.
     * Thus this class gives each generator the control back before an outage. This needs approximately three times the time. The quick calculation does it only if
     * there is no solution.
     */
    private static final class Analysis extends AcSecurityAnalysis {

        private final int all;
        private final boolean isQuick;
        private final Progress progress;
        private final AtomicInteger done = new AtomicInteger();
        private final Map<Overloads.End, Double> before;

        private Analysis(Network network, int all, boolean isQuick, Progress progress) {
            super(network, new SparseMatrixFactory(), new EvenShiloachGraphDecrementalConnectivityFactory<>(), List.of(), ReportNode.NO_OP);
            this.all = all;
            this.isQuick = isQuick;
            this.progress = progress;
            this.before = Overloads.values(network);
        }

        @Override
        protected PostContingencyResult runPostContingencySimulation(LfNetwork network, AcLoadFlowContext context, Contingency contingency, LfContingency outage, LimitViolationManager base,
                                                                      SecurityAnalysisParameters parameters, PreContingencyNetworkResult baseResult, boolean hasExtension,
                                                                      List<LimitScaling> scalings, double distributedPower) {
            progress.tell(done.getAndIncrement(), all);
            if (!isQuick) {
                enableControl(network);
            }
            var result = super.runPostContingencySimulation(network, context, contingency, outage, base, parameters, baseResult, hasExtension, scalings, distributedPower);
            if (result.getStatus() == PostContingencyComputationStatus.CONVERGED || result.getStatus() == PostContingencyComputationStatus.NO_IMPACT) {
                return withAllTypes(network, result, parameters);
            }
            // The voltages of the base case can be too far away. Try again with neutral values.
            enableControl(network);
            network.getBuses().forEach(bus -> {
                bus.setV(1);
                bus.setAngle(0);
            });
            return withAllTypes(network, super.runPostContingencySimulation(network, context, contingency, outage, base, parameters, baseResult, hasExtension, scalings, distributedPower), parameters);
        }

        /** The voltages come from OpenLoadFlow, and the flows come from {@link Overloads}. */
        private PostContingencyResult withAllTypes(LfNetwork network, PostContingencyResult result, SecurityAnalysisParameters parameters) {
            if (result.getStatus() != PostContingencyComputationStatus.CONVERGED) {
                return result;
            }
            var flows = Overloads.added(Overloads.of(network, createNetworkStateBranchFlows(parameters)), before, parameters.getIncreasedViolationsParameters().getFlowProportionalThreshold());
            var violations = Stream.concat(result.getLimitViolationsResult().getLimitViolations().stream().filter(Overloads::isVoltage), flows).toList();
            return new PostContingencyResult(result.getContingency(), result.getStatus(), new LimitViolationsResult(violations), result.getNetworkResult(), result.getConnectivityResult(),
                    result.getDistributedActivePower(), List.of());
        }

    }

    static void enableControl(LfNetwork network) {
        for (var bus : network.getBuses()) {
            if (!bus.isDisabled() && bus.getQLimitType().isPresent() && bus.getGeneratorVoltageControl().isPresent()) {
                bus.setGeneratorVoltageControlEnabledAndRecomputeTargetQ(true);
                bus.setQLimitType(null);
            }
        }
    }
}
