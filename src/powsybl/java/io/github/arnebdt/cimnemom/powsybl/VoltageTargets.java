package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Network;

/**
 * Examines the voltage control of the generators. OpenLoadFlow can report a success although a generator stays at the wrong reactive limit: it supplies its lowest reactive power
 * and the voltage is too low, or it supplies its highest reactive power and the voltage is too high. Such a generator could correct the voltage.
 */
// [impl->dsn~powsybl-voltage-targets~1]
final class VoltageTargets {

    /** The tolerances in Mvar and in per unit. A smaller difference of the voltage is not a problem for the user. */
    private static final double REACTIVE = 0.01;
    private static final double VOLTAGE = 1e-3;

    private VoltageTargets() {
    }

    /** @return the number of generators that do not reach their voltage although they could. The network must contain the solution of a power flow. */
    static long missed(Network network) {
        return network.getGeneratorStream().filter(VoltageTargets::isMissed).count();
    }

    private static boolean isMissed(Generator generator) {
        if (!generator.isVoltageRegulatorOn() || !generator.getTerminal().isConnected()) {
            return false;
        }
        var place = generator.getRegulatingTerminal();
        Bus bus = place.getBusView().getBus();
        // The signs of a terminal are those of a load.
        double power = -generator.getTerminal().getP();
        double reactive = -generator.getTerminal().getQ();
        if (bus == null || Double.isNaN(bus.getV()) || Double.isNaN(power) || Double.isNaN(reactive)) {
            return false;
        }
        double difference = (bus.getV() - generator.getTargetV()) / place.getVoltageLevel().getNominalV();
        double low = generator.getReactiveLimits().getMinQ(power);
        double high = generator.getReactiveLimits().getMaxQ(power);
        // A generator with a fixed reactive power cannot control the voltage.
        return high - low > 2 * REACTIVE && (difference < -VOLTAGE && reactive <= low + REACTIVE || difference > VOLTAGE && reactive >= high - REACTIVE);
    }
}
