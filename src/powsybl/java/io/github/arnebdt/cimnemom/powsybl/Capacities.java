package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.commons.PowsyblException;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.contingency.Contingency;
import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.BusbarSection;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.TopologyKind;
import com.powsybl.iidm.network.VoltageLevel;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.loadflow.LoadFlowParameters.VoltageInitMode;
import com.powsybl.loadflow.LoadFlowResult;
import com.powsybl.math.matrix.SparseMatrixFactory;
import com.powsybl.na.graph.EvenShiloachGraphDecrementalConnectivityFactory;
import com.powsybl.na.network.LfContingency;
import com.powsybl.na.network.LfNetwork;
import com.powsybl.na.network.NetworkState;
import com.powsybl.na.commons.PerUnit;
import com.powsybl.openloadflow.ac.AcLoadFlowContext;
import com.powsybl.openloadflow.sa.AcSecurityAnalysis;
import com.powsybl.openloadflow.sa.LimitViolationManager;
import com.powsybl.openloadflow.sa.OpenSecurityAnalysisParameters;
import com.powsybl.openloadflow.sa.PreContingencyNetworkResult;
import com.powsybl.security.LimitViolationsResult;
import com.powsybl.security.PostContingencyComputationStatus;
import com.powsybl.security.SecurityAnalysisParameters;
import com.powsybl.security.limitscaling.LimitScaling;
import com.powsybl.security.results.ConnectivityResult;
import com.powsybl.security.results.NetworkResult;
import com.powsybl.security.results.PostContingencyResult;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.DoubleFunction;
import java.util.stream.Collectors;

/** Finds how much power a new connection can have at each place of the grid, until a limit is violated. */
// [impl->dsn~powsybl-capacity~1]
final class Capacities {

    /** The answer must stay small. */
    static final int MAXIMUM = 2000;
    /** The search ends if the error is less than this part of the power, or less than this power in MW. */
    private static final double ERROR = 0.02;
    private static final double ERROR_POWER = 0.1;
    /** The usual number of power flows for one place. */
    private static final int STEPS = 5;
    /** A limit that is already violated also ends the search, if the new connection makes the value worse by more than this part. */
    private static final double FLOW_INCREASE = 0.01;
    private static final double VOLTAGE_CHANGE = 0.001;
    private static final String LOAD = "cimnemom new connection ";

    /**
     * What to calculate.
     *
     * @param isGeneration   true if the new connection supplies power
     * @param maximum        the largest power in MW
     * @param powerFactor    the active power divided by the apparent power
     * @param minimumVoltage only places with this nominal voltage in kV or more
     * @param maximumVoltage only places with this nominal voltage in kV or less
     */
    record Options(boolean isGeneration, double maximum, double powerFactor, double minimumVoltage, double maximumVoltage) {
    }

    /**
     * The result for one place.
     *
     * @param object    the IRI of the voltage level
     * @param capacity  the power in MW
     * @param limit     the limit that prevents more power, or null
     * @param isUnknown true if the power flow has no solution for more power
     */
    record Capacity(String object, String name, double nominalVoltage, double capacity, Limits.Violation limit, boolean isUnknown) {
    }

    record Report(List<Capacity> capacities, List<Calculations.Value> values) {
    }

    private record Place(String object, String name, double nominalVoltage) {
    }

    private Capacities() {
    }

    /**
     * Calculate each place. The network must contain a solution. During the calculation, it contains more objects. After an exception, nobody can use it.
     */
    static Report examine(Network network, LoadFlowParameters parameters, Options options, SharedThreads threads, Outages.Progress progress) {
        Limits.selectAll(network);
        // Each place needs an object that OpenLoadFlow can change.
        var places = new LinkedHashMap<String, Place>();
        var connections = new ArrayList<Runnable>();
        for (var level : List.copyOf(network.getVoltageLevelStream().toList())) {
            if (level.getNominalV() >= options.minimumVoltage() && level.getNominalV() <= options.maximumVoltage()) {
                var buses = level.getBusView().getBusStream().filter(Bus::isInMainSynchronousComponent).filter(bus -> bus.getV() > 0).toList();
                // A new load changes the list of the buses. Thus the terminals come first.
                var terminals = buses.stream().map(bus -> bus.getConnectedTerminalStream().findFirst().orElseThrow()).toList();
                var names = buses.stream().map(bus -> nameOf(level, bus, buses.size())).toList();
                for (int i = 0; i < terminals.size(); i++) {
                    var id = LOAD + places.size();
                    connections.add(connect(level, terminals.get(i), id));
                    places.put(id, new Place(TripleWriter.identifier(level.getId()).getURI(), names.get(i), level.getNominalV()));
                }
            }
        }
        var found = places.isEmpty() ? Map.<String, Result>of() : run(network, parameters, options, List.copyOf(places.keySet()), threads, progress);
        connections.forEach(Runnable::run);
        var capacities = places.entrySet().stream().filter(entry -> found.containsKey(entry.getKey())).map(entry -> {
            var place = entry.getValue();
            var result = found.get(entry.getKey());
            return new Capacity(place.object(), place.name(), place.nominalVoltage(), result.capacity(), result.limit(), result.isUnknown());
        }).sorted(Comparator.comparing(Capacity::capacity).thenComparing(Capacity::name)).toList();
        return new Report(capacities.stream().limit(MAXIMUM).toList(), List.of(
                value("Examined places", capacities.size()),
                value("Places without capacity", capacities.stream().filter(item -> item.capacity() == 0).count()),
                value("Places with the largest power", capacities.stream().filter(item -> item.limit() == null && !item.isUnknown()).count())));
    }

    private static Calculations.Value value(String name, long number) {
        return new Calculations.Value(name, String.valueOf(number), null);
    }

    /**
     * Add a load without power.
     *
     * @return removes the load again
     */
    private static Runnable connect(VoltageLevel level, Terminal terminal, String id) {
        var load = level.newLoad().setId(id).setP0(0).setQ0(0);
        if (level.getTopologyKind() == TopologyKind.NODE_BREAKER) {
            var view = level.getNodeBreakerView();
            int place = terminal.getNodeBreakerView().getNode();
            int node = view.getMaximumNodeIndex() + 1;
            view.newInternalConnection().setNode1(place).setNode2(node).add();
            var added = load.setNode(node).add();
            return () -> {
                added.remove();
                view.removeInternalConnections(place, node);
            };
        }
        return load.setBus(terminal.getBusBreakerView().getBus().getId()).add()::remove;
    }

    /** A voltage level with an open coupler has more than one bus. Then the names of the busbars tell which one it is. */
    private static String nameOf(VoltageLevel level, Bus bus, int count) {
        var name = Limits.nameOf(level);
        if (count == 1) {
            return name;
        }
        var bars = bus.getConnectedTerminalStream().map(terminal -> terminal.getConnectable()).filter(BusbarSection.class::isInstance).map(item -> item.getNameOrId()).sorted()
                .collect(Collectors.joining(" + "));
        return name + " (" + (bars.isEmpty() ? bus.getNameOrId() : bars) + ")";
    }

    record Result(double capacity, Limits.Violation limit, boolean isUnknown) {
    }

    private static Map<String, Result> run(Network network, LoadFlowParameters parameters, Options options, List<String> places, SharedThreads threads, Outages.Progress progress) {
        var base = parameters.copy();
        base.setVoltageInitMode(VoltageInitMode.PREVIOUS_VALUES);
        var all = new SecurityAnalysisParameters().setLoadFlowParameters(base);
        // For OpenLoadFlow, each place is the outage of a load without power. The class Analysis then calculates something different.
        var outages = places.stream().map(Contingency::load).toList();
        var analysis = new Analysis(network, options, outages.size(), progress);
        // Each place needs some power flows.
        var report = threads.use(outages.size() * STEPS, count -> {
            all.addExtension(OpenSecurityAnalysisParameters.class, new OpenSecurityAnalysisParameters().setContingencyPropagation(false).setThreadCount(Math.min(count, outages.size())));
            return Outages.join(analysis.run(network.getVariantManager().getWorkingVariantId(), all, any -> outages, Outages.manager(threads.executor()), List.of(), List.of(), List.of()));
        });
        if (report.getResult().getPreContingencyResult().getStatus() != LoadFlowResult.ComponentResult.Status.CONVERGED) {
            throw new PowsyblException("The grid without a new connection has no solution.");
        }
        return analysis.results;
    }

    /** Finds the largest power without a problem. A test gives null if the grid can carry the power. */
    static final class Search {

        private final double maximum;
        private double low;
        private double high;
        /** The last two powers that are too large, and their problems. */
        private double older;
        private Result old;
        private Result last;

        Search(double maximum) {
            this.maximum = maximum;
            this.high = maximum;
        }

        Result run(DoubleFunction<Result> test) {
            last = test.apply(maximum);
            if (last == null) {
                return new Result(maximum, null, false);
            }
            for (int i = 0; high - low > error(high); i++) {
                // A wrong estimate must not make the search slow.
                double power = i % 4 == 3 ? Double.NaN : estimate();
                power = power > low && power < high ? power : (low + high) / 2;
                var problem = test.apply(power);
                if (problem == null) {
                    low = power;
                } else {
                    older = high;
                    old = last;
                    high = power;
                    last = problem;
                }
            }
            return new Result(Math.floor(low * 10) / 10, last.limit(), last.isUnknown());
        }

        private static double error(double power) {
            return Math.max(ERROR_POWER, ERROR * power);
        }

        /** Above the limit, the value of one object is almost a straight line. It tells where the limit is. The next two tests are immediately below and above this point. */
        private double estimate() {
            if (old == null || old.limit() == null || last.limit() == null || !old.limit().object().equals(last.limit().object()) || old.limit().kind() != last.limit().kind()) {
                return Double.NaN;
            }
            double power = high + (last.limit().limit() - last.limit().value()) * (older - high) / (old.limit().value() - last.limit().value());
            double distance = 0.4 * error(power);
            return power - distance > low ? power - distance : power + distance;
        }
    }

    /** Uses the threads and the prepared equations of the security analysis for a search at each place. */
    private static final class Analysis extends AcSecurityAnalysis {

        private final Network grid;
        private final Options options;
        private final int all;
        private final Outages.Progress progress;
        private final AtomicInteger done = new AtomicInteger();
        private final Map<String, Result> results = new ConcurrentHashMap<>();
        /** The limits that are violated without a new connection. Each thread has its own network. */
        private final Map<LfNetwork, LimitViolationManager> references = new ConcurrentHashMap<>();

        private Analysis(Network network, Options options, int all, Outages.Progress progress) {
            super(network, new SparseMatrixFactory(), new EvenShiloachGraphDecrementalConnectivityFactory<>(), List.of(), ReportNode.NO_OP);
            this.grid = network;
            this.options = options;
            this.all = all;
            this.progress = progress;
        }

        @Override
        protected PostContingencyResult runPostContingencySimulation(LfNetwork network, AcLoadFlowContext context, Contingency contingency, LfContingency outage, LimitViolationManager base,
                                                                      SecurityAnalysisParameters parameters, PreContingencyNetworkResult baseResult, boolean hasExtension,
                                                                      List<LimitScaling> scalings, double distributedPower) {
            progress.tell(done.getAndIncrement(), all);
            var start = NetworkState.save(network);
            // The steps of the search enable the voltage control again. The state without a new connection must come from the same calculation.
            var reference = references.computeIfAbsent(network, key -> isSolved(key, context, contingency.getId(), start, 0) ? found(key, null, parameters) : base);
            results.put(contingency.getId(), new Search(options.maximum()).run(power -> examine(network, context, contingency.getId(), start, power, reference, parameters)));
            start.restore();
            return new PostContingencyResult(contingency, PostContingencyComputationStatus.CONVERGED, new LimitViolationsResult(List.of()), new NetworkResult(List.of(), List.of(), List.of()),
                    new ConnectivityResult(0, 0, 0, 0, Set.of()), 0, List.of());
        }

        /** @return null if the grid can carry this power */
        private Result examine(LfNetwork network, AcLoadFlowContext context, String place, NetworkState start, double power, LimitViolationManager reference,
                               SecurityAnalysisParameters parameters) {
            if (!isSolved(network, context, place, start, power)) {
                return new Result(0, null, true);
            }
            var violations = Limits.of(grid, found(network, reference, parameters).getLimitViolations());
            return violations.isEmpty() ? null : new Result(0, violations.getFirst(), false);
        }

        private boolean isSolved(LfNetwork network, AcLoadFlowContext context, String place, NetworkState start, double power) {
            start.restore();
            Outages.enableControl(network);
            // The loads of one bus are one object in OpenLoadFlow.
            var load = network.getLoadById(place);
            double reactive = power * Math.sqrt(1 / (options.powerFactor() * options.powerFactor()) - 1);
            double sign = options.isGeneration() ? -1 : 1;
            load.setTargetP(load.getTargetP() + sign * power / PerUnit.SB);
            load.setTargetQ(load.getTargetQ() + sign * reactive / PerUnit.SB);
            return postContingencyStatusFromLoadFlowResult(createLoadFlowEngine(context).run()) == PostContingencyComputationStatus.CONVERGED;
        }

        private LimitViolationManager found(LfNetwork network, LimitViolationManager reference, SecurityAnalysisParameters parameters) {
            var rules = new SecurityAnalysisParameters.IncreasedViolationsParameters();
            rules.setFlowProportionalThreshold(FLOW_INCREASE);
            rules.setLowVoltageProportionalThreshold(VOLTAGE_CHANGE);
            rules.setLowVoltageAbsoluteThreshold(Double.MAX_VALUE);
            rules.setHighVoltageProportionalThreshold(VOLTAGE_CHANGE);
            rules.setHighVoltageAbsoluteThreshold(Double.MAX_VALUE);
            var found = new LimitViolationManager(reference, List.of(), rules);
            found.detectViolations(network, createNetworkStateBranchFlows(parameters));
            return found;
        }
    }
}
