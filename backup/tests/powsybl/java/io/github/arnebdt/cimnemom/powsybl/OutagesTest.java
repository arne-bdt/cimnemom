package io.github.arnebdt.cimnemom.powsybl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.powsybl.cgmes.conformity.Cgmes3Catalog;
import com.powsybl.iidm.network.BoundaryLineFilter;
import com.powsybl.iidm.network.Branch;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Line;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TopologyKind;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.iidm.network.TwoWindingsTransformer;
import com.powsybl.iidm.network.test.EurostagTutorialExample1Factory;
import com.powsybl.iidm.network.test.ThreeWindingsTransformerNetworkFactory;
import com.powsybl.iidm.serde.NetworkSerDe;
import com.powsybl.loadflow.LoadFlow;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.loadflow.LoadFlowResult;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Compares outages with separate power flows. */
// [utest->dsn~powsybl-outages~5]
class OutagesTest {

    private final LoadFlowParameters parameters = Parameters.of(Map.of());
    private Network network;

    @BeforeEach
    void load() {
        var options = new Properties();
        options.put("iidm.import.cgmes.cgm-with-subnetworks", "false");
        network = Network.read(Cgmes3Catalog.svedala().dataSource(), options);
        assertThat(LoadFlow.run(network, parameters).isFullyConverged()).isTrue();
    }

    private Outages.Report examine(EnumSet<Outages.Kind> kinds, double voltage, int count) {
        return examine(network, new Outages.Options(kinds, voltage, false), count, (done, all) -> { });
    }

    private Outages.Report examine(Network grid, Outages.Options options, int count, Outages.Progress progress) {
        try (var threads = new SharedThreads(count, 50)) {
            return Outages.examine(grid, parameters, options, new Outages.Size(100, 10), threads, progress);
        }
    }

    private static int number(Outages.Report report, String name) {
        return report.values().stream().filter(value -> value.name().equals(name)).mapToInt(value -> Integer.parseInt(value.value())).findFirst().orElseThrow();
    }

    /** The grid without this element. */
    private Network without(Identifiable<?> element) {
        var copy = NetworkSerDe.copy(network);
        switch (copy.getIdentifiable(element.getId())) {
            case Line line -> line.remove();
            case TwoWindingsTransformer transformer -> transformer.remove();
            case Generator generator -> generator.remove();
            default -> throw new IllegalArgumentException(element.getId());
        }
        return copy;
    }

    @Test
    void eachOutageAgreesWithASeparatePowerFlow() {
        var report = examine(EnumSet.allOf(Outages.Kind.class), 0, 4);
        assertThat(number(report, "Examined outages")).isGreaterThan(150);
        var objects = new HashMap<String, Identifiable<?>>();
        network.getIdentifiables().forEach(item -> objects.put(TripleWriter.identifier(item.getId()).getURI(), item));
        int solved = 0;
        int unsolved = 0;
        int compared = 0;
        for (var outage : report.outages()) {
            var element = objects.get(outage.object());
            if (!(element instanceof Line || element instanceof TwoWindingsTransformer || element instanceof Generator)) {
                continue;
            }
            var separate = without(element);
            // A separate power flow does not know the base case. Without the correction in this module, OpenLoadFlow finds too few solutions.
            boolean isSolved = LoadFlow.run(separate, parameters).getComponentResults().getFirst().getStatus() == LoadFlowResult.ComponentResult.Status.CONVERGED;
            assertThat(outage.status() == Outages.Status.SOLVED).as(outage.name()).isEqualTo(isSolved);
            if (!isSolved) {
                unsolved++;
                continue;
            }
            solved++;
            var expected = new HashMap<String, Limits.Violation>();
            Limits.of(separate).violations().forEach(item -> expected.put(item.object() + item.kind(), item));
            for (var item : outage.violations()) {
                compared++;
                assertThat(expected).as("%s: %s", outage.name(), item).containsKey(item.object() + item.kind());
                assertThat(item.value()).as("%s: %s", outage.name(), item).isCloseTo(expected.get(item.object() + item.kind()).value(), within(0.03 * item.value()));
            }
        }
        assertThat(List.of(solved, unsolved, compared)).allMatch(count -> count > 15);
        // A shorter report has the worst outages, but its numbers include all of them.
        try (var threads = new SharedThreads(4, 1)) {
            var small = Outages.examine(network, parameters, new Outages.Options(EnumSet.allOf(Outages.Kind.class), 0, false), new Outages.Size(3, 1), threads, (done, all) -> { });
            assertThat(small.outages()).extracting(Outages.Outage::object).isEqualTo(report.outages().subList(0, 3).stream().map(Outages.Outage::object).toList());
            assertThat(small.outages()).allMatch(outage -> outage.violations().size() <= 1);
            assertThat(number(small, "Outages with a problem")).isEqualTo(number(report, "Outages with a problem")).isGreaterThan(3);
        }
        // The number of threads has no effect on the result.
        assertThat(examine(EnumSet.allOf(Outages.Kind.class), 0, 1)).usingRecursiveComparison().withEqualsForType((a, b) -> Math.abs(a - b) < 0.06, Double.class).isEqualTo(report);
    }

    @Test
    void examinesOnlyTheSelectedElements() {
        var lines = examine(EnumSet.of(Outages.Kind.LINE), 0, 1);
        // The exchange over a line to a different grid is not a load without a supply.
        assertThat(lines.outages()).filteredOn(outage -> outage.name().contains("SD_BO") || outage.name().contains("SD-BO")).allMatch(outage -> outage.lostLoad() == 0);
        assertThat(lines.outages()).isNotEmpty().allMatch(outage -> outage.kind() == Outages.Kind.LINE);
        assertThat(number(examine(EnumSet.of(Outages.Kind.LINE), 380, 1), "Examined outages")).isPositive().isLessThan(number(lines, "Examined outages"));
        assertThat(number(examine(EnumSet.noneOf(Outages.Kind.class), 0, 1), "Examined outages")).isZero();
    }

    /** Many files have a set of limits for summer and one for winter, and do not tell which one applies. */
    @Test
    void usesAllSetsOfLimitsWithoutASelection() {
        var all = EnumSet.allOf(Outages.Kind.class);
        var expected = examine(all, 0, 1);
        for (Branch<?> branch : network.getBranches()) {
            branch.cancelSelectedOperationalLimitsGroup1();
            branch.cancelSelectedOperationalLimitsGroup2();
        }
        network.getThreeWindingsTransformerStream().flatMap(item -> item.getLegStream()).forEach(leg -> leg.cancelSelectedOperationalLimitsGroup());
        network.getBoundaryLines(BoundaryLineFilter.ALL).forEach(line -> line.cancelSelectedOperationalLimitsGroup());
        assertThat(number(expected, "Outages with violated limits")).isPositive();
        assertThat(examine(all, 0, 1)).usingRecursiveComparison().withEqualsForType((a, b) -> Math.abs(a - b) < 0.06, Double.class).isEqualTo(expected);
    }

    @Test
    void aSetCanContainTwoTypesOfLimits() {
        CapacitiesTest.overload(network, false);
        var one = numberWithViolations();
        load();
        CapacitiesTest.overload(network, true);
        assertThat(numberWithViolations()).isBetween(one, one + 5);
    }

    private long numberWithViolations() {
        try (var threads = new SharedThreads(4, 50)) {
            return Outages.examine(network, parameters, new Outages.Options(EnumSet.of(Outages.Kind.LINE), 0, false), new Outages.Size(100, 10), threads, (done, all) -> { }).outages().stream()
                    .filter(item -> item.count() > 0).count();
        }
    }

    /** In the test grid, all limits for a short time are 500 A. The flow before the outage is already above this value. */
    @Test
    void aShortTimeLimitBelowThePermanentLimitHidesNothing() {
        var expected = outagesWithOverloadOf("AL10", false);
        assertThat(expected).hasSizeGreaterThan(5);
        load();
        assertThat(outagesWithOverloadOf("AL10", true)).isEqualTo(expected);
    }

    private Set<String> outagesWithOverloadOf(String name, boolean hasWrongLimit) {
        var line = network.getLineStream().filter(item -> item.getNameOrId().equals(name)).findFirst().orElseThrow();
        assertThat(line.getTerminal1().getI()).isGreaterThan(500);
        line.cancelSelectedOperationalLimitsGroup1();
        line.cancelSelectedOperationalLimitsGroup2();
        for (var side : TwoSides.values()) {
            var limits = (side == TwoSides.ONE ? line.newOperationalLimitsGroup1("test") : line.newOperationalLimitsGroup2("test")).newCurrentLimits()
                    .setPermanentLimit(1.03 * line.getTerminal(side).getI());
            if (hasWrongLimit) {
                limits.beginTemporaryLimit().setName("short").setAcceptableDuration(600).setValue(500).endTemporaryLimit();
            }
            limits.add();
            line.addSelectedOperationalLimitsGroups(side, "test");
        }
        var object = TripleWriter.identifier(line.getId()).getURI();
        return examine(EnumSet.allOf(Outages.Kind.class), 0, 4).outages().stream().filter(outage -> outage.violations().stream().anyMatch(item -> item.object().equals(object)))
                .map(Outages.Outage::name).collect(Collectors.toSet());
    }

    /** The third winding has no connection. The transformer still supplies the load. */
    @Test
    void examinesATransformerWithAnOpenWinding() {
        var grid = ThreeWindingsTransformerNetworkFactory.create();
        grid.getThreeWindingsTransformer("3WT").getLeg3().getTerminal().disconnect();
        assertThat(LoadFlow.run(grid, parameters).isFullyConverged()).isTrue();
        var report = examine(grid, new Outages.Options(EnumSet.of(Outages.Kind.TRANSFORMER), 0, false), 1, (done, all) -> { });
        assertThat(report.outages()).singleElement().satisfies(outage -> assertThat(outage.lostLoad()).isEqualTo(grid.getLoad("LOAD_33").getP0()));
    }

    /** The line to the border supplies a different grid. This power is not a load without a supply. */
    @Test
    void anExchangeIsNotALostLoad() {
        var grid = EurostagTutorialExample1Factory.create();
        var station = grid.newSubstation().setId("border").add();
        var level = station.newVoltageLevel().setId("borderLevel").setNominalV(380).setTopologyKind(TopologyKind.BUS_BREAKER).add();
        level.getBusBreakerView().newBus().setId("borderBus").add();
        level.newBoundaryLine().setId("exchange").setBus("borderBus").setP0(50).setQ0(0).setR(1).setX(10).setG(0).setB(0).add();
        grid.newLine().setId("radial").setVoltageLevel1("VLHV1").setBus1("NHV1").setVoltageLevel2("borderLevel").setBus2("borderBus").setR(1).setX(10).setG1(0).setB1(0).setG2(0).setB2(0).add();
        assertThat(LoadFlow.run(grid, parameters).isFullyConverged()).isTrue();
        var report = examine(grid, new Outages.Options(EnumSet.of(Outages.Kind.LINE), 0, false), 1, (done, all) -> { });
        assertThat(number(report, "Examined outages")).isEqualTo(4);
        assertThat(report.outages()).allMatch(outage -> outage.lostLoad() == 0);
    }

    @Test
    void theQuickCalculationFindsTheSameSolutions() {
        var all = EnumSet.allOf(Outages.Kind.class);
        var quick = examine(network, new Outages.Options(all, 0, true), 4, (done, count) -> { });
        assertThat(number(quick, "Outages without a solution")).isEqualTo(number(examine(all, 0, 4), "Outages without a solution"));
    }

    @Test
    void canStop() {
        var count = new AtomicInteger();
        assertThatThrownBy(() -> examine(network, new Outages.Options(EnumSet.allOf(Outages.Kind.class), 0, false), 4, (done, all) -> {
            if (count.incrementAndGet() > 10) {
                throw new CancellationException();
            }
        })).isInstanceOf(CancellationException.class);
        assertThat(count.get()).isLessThan(30);
    }
}
