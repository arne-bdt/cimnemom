package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.iidm.network.Branch;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkFactory;
import com.powsybl.iidm.network.TopologyKind;
import com.powsybl.iidm.network.TwoSides;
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
        assertThat(Limits.of(network)).isEqualTo(new Limits.Report(java.util.List.of(), 0, 0.0));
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
}
