package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkFactory;
import com.powsybl.iidm.network.TopologyKind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** One generator with limits of 0 and 100 Mvar and a target of 400 kV. The test sets the result of the power flow itself. */
// [utest->dsn~powsybl-voltage-targets~1]
class VoltageTargetsTest {

    private final Network network = NetworkFactory.findDefault().createNetwork("test", "test");
    private Generator generator;

    @BeforeEach
    void makeTheNetwork() {
        var level = network.newVoltageLevel().setId("level").setNominalV(400).setTopologyKind(TopologyKind.BUS_BREAKER).add();
        for (var name : new String[] {"a", "b"}) {
            level.getBusBreakerView().newBus().setId(name).add();
        }
        level.getBusBreakerView().newSwitch().setId("switch").setBus1("a").setBus2("b").add();
        level.newLoad().setId("load").setBus("b").setP0(50).setQ0(0).add();
        generator = level.newGenerator().setId("generator").setBus("a").setMinP(0).setMaxP(200).setTargetP(50).setTargetV(400).setVoltageRegulatorOn(true).add();
        generator.newMinMaxReactiveLimits().setMinQ(0).setMaxQ(100).add();
    }

    private long missed(double voltage, double reactive) {
        network.getBusBreakerView().getBuses().forEach(bus -> bus.setV(voltage).setAngle(0));
        generator.getTerminal().setP(-50).setQ(-reactive);
        return VoltageTargets.missed(network);
    }

    @Test
    void onlyTheWrongLimitIsAProblem() {
        assertThat(missed(400, 50)).isZero();
        // These generators do what they can.
        assertThat(missed(410, 0)).isZero();
        assertThat(missed(390, 100)).isZero();
        assertThat(missed(390, 0)).isEqualTo(1);
        assertThat(missed(410, 100)).isEqualTo(1);
        // 0.2 kV are 0.0005 per unit.
        assertThat(missed(399.8, 0)).isZero();
    }

    @Test
    void aGeneratorWithoutAVoltageControlIsNoProblem() {
        assertThat(missed(Double.NaN, 0)).isZero();
        generator.newMinMaxReactiveLimits().setMinQ(20).setMaxQ(20).add();
        assertThat(missed(390, 20)).isZero();
        generator.newMinMaxReactiveLimits().setMinQ(0).setMaxQ(100).add();
        generator.setTargetQ(0).setVoltageRegulatorOn(false);
        assertThat(missed(390, 0)).isZero();
    }

    @Test
    void theLimitsDependOnTheActivePower() {
        generator.newReactiveCapabilityCurve().beginPoint().setP(0).setMinQ(-100).setMaxQ(100).endPoint().beginPoint().setP(100).setMinQ(0).setMaxQ(20).endPoint().add();
        assertThat(missed(390, -50)).isEqualTo(1);
        assertThat(missed(390, -40)).isZero();
    }
}
