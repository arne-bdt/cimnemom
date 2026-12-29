package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.contingency.violations.LimitViolation;
import com.powsybl.contingency.violations.LimitViolationType;
import com.powsybl.iidm.network.BoundaryLine;
import com.powsybl.iidm.network.Branch;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkFactory;
import com.powsybl.iidm.network.ThreeSides;
import com.powsybl.iidm.network.TopologyKind;
import com.powsybl.iidm.network.TwoSides;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Two substations with one line. The test sets the result of the power flow itself. */
// [utest->dsn~powsybl-limits~1]
class LimitsTest {

    private final Network network = NetworkFactory.findDefault().createNetwork("test", "test");
    private Branch<?> line;

    @BeforeEach
    void makeTheNetwork() {
        for (var name : new String[] {"a", "b"}) {
            var level = network.newSubstation().setId("station-" + name).setName("Station " + name).add()
                    .newVoltageLevel().setId("level-" + name).setName("400").setNominalV(400).setTopologyKind(TopologyKind.BUS_BREAKER)
                    .setLowVoltageLimit(380).setHighVoltageLimit(420).add();
            level.getBusBreakerView().newBus().setId("bus-" + name).add();
        }
        line = network.newLine().setId("_11111111-1111-4111-8111-111111111111").setName("Line 1").setR(1).setX(10).setG1(0).setB1(0).setG2(0).setB2(0)
                .setVoltageLevel1("level-a").setBus1("bus-a").setVoltageLevel2("level-b").setBus2("bus-b").add();
        voltages(400, 400);
        flow(TwoSides.ONE, 0);
        flow(TwoSides.TWO, 0);
    }

    private void voltages(double a, double b) {
        network.getBusBreakerView().getBus("bus-a").setV(a).setAngle(0);
        network.getBusBreakerView().getBus("bus-b").setV(b).setAngle(0);
    }

    /** At 400 kV, 692.82 MW are 1000 A. */
    private void flow(TwoSides side, double ampere) {
        line.getTerminal(side).setP(ampere * 0.4 * Math.sqrt(3)).setQ(0);
    }

    private void limits(String set, double permanent, double tenMinutes, double oneMinute) {
        line.newOperationalLimitsGroup1(set).newCurrentLimits().setPermanentLimit(permanent)
                .beginTemporaryLimit().setName("10").setAcceptableDuration(600).setValue(tenMinutes).endTemporaryLimit()
                .beginTemporaryLimit().setName("1").setAcceptableDuration(60).setValue(oneMinute).endTemporaryLimit().add();
    }

    @Test
    void findsAnOverloadAndItsPermittedTime() {
        limits("x", 1000, 1100, 1300);
        assertThat(Limits.of(network)).isEqualTo(new Limits.Report(List.of(), 0, 0.0));
        flow(TwoSides.ONE, 1050);
        var report = Limits.of(network);
        assertThat(report.highest()).isEqualTo(105.0);
        assertThat(report.violations()).containsExactly(new Limits.Violation("urn:uuid:11111111-1111-4111-8111-111111111111", "Line 1", Limits.Kind.OVERLOAD, 1050, 1000, "A", 105, 600));
        flow(TwoSides.ONE, 1200);
        assertThat(Limits.of(network).violations()).extracting(Limits.Violation::permittedSeconds).containsExactly(60);
        flow(TwoSides.ONE, -1400);
        assertThat(Limits.of(network).violations()).extracting(Limits.Violation::permittedSeconds).containsExactly(0);
    }

    @Test
    void usesTheWorstEndAndTheSelectedSet() {
        limits("summer", 1000, 1100, 1300);
        limits("winter", 2000, 2100, 2300);
        line.newOperationalLimitsGroup2("one").newActivePowerLimits().setPermanentLimit(500).add();
        flow(TwoSides.ONE, 1050);
        flow(TwoSides.TWO, 1050);
        assertThat(Limits.of(network).violations()).extracting(Limits.Violation::unit).containsExactly("MW");
        flow(TwoSides.TWO, 0);
        assertThat(Limits.of(network).count()).isEqualTo(1);
        line.setSelectedOperationalLimitsGroup1("winter");
        assertThat(Limits.of(network)).extracting(Limits.Report::count, Limits.Report::highest).containsExactly(0, 52.5);
    }

    @Test
    void findsVoltagesOutsideOfTheirLimits() {
        voltages(441, 361);
        var report = Limits.of(network);
        assertThat(report.highest()).isNull();
        assertThat(report.violations()).containsExactly(
                new Limits.Violation("urn:uuid:level-a", "Station a, 400", Limits.Kind.HIGH_VOLTAGE, 441, 420, "kV", 105, null),
                new Limits.Violation("urn:uuid:level-b", "Station b, 400", Limits.Kind.LOW_VOLTAGE, 361, 380, "kV", 95, null));
        // A bus without a result has no voltage.
        voltages(Double.NaN, 0);
        assertThat(Limits.of(network).count()).isZero();
    }

    /** The end of the third winding has its own voltage, thus 100 MW are more current there. */
    @Test
    void examinesEachEndOfATransformerWithThreeWindings() {
        var station = network.getSubstation("station-a");
        for (int voltage : new int[] {110, 20}) {
            station.newVoltageLevel().setId("level-" + voltage).setName(voltage + "").setNominalV(voltage).setTopologyKind(TopologyKind.BUS_BREAKER).add()
                    .getBusBreakerView().newBus().setId("bus-" + voltage).add().setV(voltage).setAngle(0);
        }
        var transformer = station.newThreeWindingsTransformer().setId("_22222222-2222-4222-8222-222222222222").setName("T3").setRatedU0(400)
                .newLeg1().setR(1).setX(10).setG(0).setB(0).setRatedU(400).setVoltageLevel("level-a").setBus("bus-a").add()
                .newLeg2().setR(1).setX(10).setG(0).setB(0).setRatedU(110).setVoltageLevel("level-110").setBus("bus-110").add()
                .newLeg3().setR(1).setX(10).setG(0).setB(0).setRatedU(20).setVoltageLevel("level-20").setBus("bus-20").add().add();
        transformer.getLegs().forEach(leg -> leg.newOperationalLimitsGroup("one").newApparentPowerLimits().setPermanentLimit(50).add());
        transformer.getLeg1().getTerminal().setP(30).setQ(30);
        transformer.getLeg2().getTerminal().setP(-30).setQ(-40.5);
        transformer.getLeg3().getTerminal().setP(0).setQ(60);
        assertThat(Limits.of(network).violations()).containsExactly(
                new Limits.Violation("urn:uuid:22222222-2222-4222-8222-222222222222", "T3", Limits.Kind.OVERLOAD, 60, 50, "MVA", 120, null));
        // The analysis of outages gives the side, and the limit comes from this side.
        transformer.getLeg2().getOperationalLimitsGroup("one").orElseThrow().newCurrentLimits().setPermanentLimit(200).add();
        var found = new LimitViolation(transformer.getId(), null, "one", LimitViolationType.CURRENT, "permanent", Integer.MAX_VALUE, 200, 1, 250, ThreeSides.TWO, null);
        assertThat(Limits.of(network, List.of(found))).extracting(Limits.Violation::value, Limits.Violation::limit, Limits.Violation::percent, Limits.Violation::unit)
                .containsExactly(org.assertj.core.api.Assertions.tuple(250.0, 200.0, 125.0, "A"));
    }

    private BoundaryLine half(String level, String name) {
        var half = network.getVoltageLevel("level-" + level).newBoundaryLine().setId(name).setName(name).setBus("bus-" + level).setR(1).setX(10).setG(0).setB(0).setP0(0).setQ0(0).setPairingKey("X").add();
        half.newOperationalLimitsGroup("one").newActivePowerLimits().setPermanentLimit(level.equals("a") ? 100 : 80).add();
        return half;
    }

    /** The user knows the two halves from the data, and not the tie line that PowSyBl makes. */
    @Test
    void aTieLineHasTheLimitsOfItsHalves() {
        var first = half("a", "half-a");
        var second = half("b", "half-b");
        first.getTerminal().setP(110).setQ(0);
        second.getTerminal().setP(-108).setQ(0);
        var expected = List.of(new Limits.Violation("urn:uuid:half-b", "half-b", Limits.Kind.OVERLOAD, 108, 80, "MW", 135, null),
                new Limits.Violation("urn:uuid:half-a", "half-a", Limits.Kind.OVERLOAD, 110, 100, "MW", 110, null));
        assertThat(Limits.of(network).violations()).isEqualTo(expected);
        var tie = network.newTieLine().setId("tie").setBoundaryLine1("half-a").setBoundaryLine2("half-b").add();
        assertThat(Limits.of(network).violations()).isEqualTo(expected);
        Limits.selectAll(network);
        assertThat(first.getAllSelectedOperationalLimitsGroupIds()).containsExactly("one");
        assertThat(Limits.of(network, List.of(violation(tie.getId(), 110, TwoSides.ONE), violation(tie.getId(), -108, TwoSides.TWO)))).isEqualTo(expected);
    }

    private static LimitViolation violation(String id, double value, TwoSides side) {
        return new LimitViolation(id, null, "one", LimitViolationType.ACTIVE_POWER, "permanent", Integer.MAX_VALUE, 0, 1, value, side.toThreeSides(), null);
    }

    @Test
    void anOutageGivesTheSameEntriesAsAPowerFlow() {
        limits("one", 1000, 900, 1300);
        line.newOperationalLimitsGroup2("one").newActivePowerLimits().setPermanentLimit(500).add();
        // The limit for ten minutes is below the permanent limit. This is an error in the data, and no violation.
        var current = new LimitViolation(line.getId(), null, "one", LimitViolationType.CURRENT, "permanent", 600, 1000, 1, 950, ThreeSides.ONE, null);
        assertThat(Limits.of(network, List.of(current))).isEmpty();
        assertThat(Limits.of(network, List.of(violation(line.getId(), -600, TwoSides.TWO)))).singleElement()
                .extracting(Limits.Violation::value, Limits.Violation::percent).containsExactly(600.0, 120.0);
        voltages(441, 361);
        var expected = Limits.of(network).violations();
        assertThat(expected).hasSize(2);
        assertThat(Limits.of(network, List.of(new LimitViolation("level-b", LimitViolationType.LOW_VOLTAGE, 380, 1, 361),
                new LimitViolation("level-a", LimitViolationType.HIGH_VOLTAGE, 420, 1, 441), new LimitViolation("absent", LimitViolationType.HIGH_VOLTAGE, 1, 1, 2)))).isEqualTo(expected);
    }

    @Test
    void theReportIsShortButCountsAllViolations() {
        int most = 50;
        for (int i = 0; i < most + 10; i++) {
            network.newVoltageLevel().setId("level-" + i).setNominalV(400).setTopologyKind(TopologyKind.BUS_BREAKER).setHighVoltageLimit(420).add()
                    .getBusBreakerView().newBus().setId("bus-" + i).add().setV(430 + i).setAngle(0);
        }
        // A voltage level without equipment has no bus in this view, thus each one needs a line.
        for (int i = 0; i < most + 10; i++) {
            network.newLine().setId("line-" + i).setR(1).setX(1).setG1(0).setB1(0).setG2(0).setB2(0).setVoltageLevel1("level-a").setBus1("bus-a").setVoltageLevel2("level-" + i).setBus2("bus-" + i).add();
        }
        var report = Limits.of(network);
        assertThat(report.count()).isEqualTo(most + 10);
        assertThat(report.first(most).count()).isEqualTo(most + 10);
        assertThat(report.first(most).violations()).hasSize(most);
        // The largest one is first.
        assertThat(report.first(most).violations().getFirst().value()).isEqualTo(430 + most + 9);
    }
}
