package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.iidm.network.BoundaryLine;
import com.powsybl.iidm.network.BoundaryLineFilter;
import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.FlowsLimitsHolder;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.LoadingLimits;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.OperationalLimitsGroup;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.TieLine;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.iidm.network.VoltageLevel;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Compares the result of a power flow with the limits in the data. */
// [impl->dsn~powsybl-limits~1]
final class Limits {

    /** The answer must stay small, because a calculation can have hundreds of times. */
    static final int MAXIMUM = 50;

    enum Kind { OVERLOAD, HIGH_VOLTAGE, LOW_VOLTAGE }

    /**
     * @param object           the IRI of the equipment, or of the voltage level
     * @param percent          the value relative to the limit
     * @param permittedSeconds how long the equipment permits this value, or null if the data has no limits for a short time
     */
    record Violation(String object, String name, Kind kind, double value, double limit, String unit, double percent, Integer permittedSeconds) {
    }

    /**
     * @param violations the largest ones first, and overloads before voltages
     * @param count      the number of all violations
     * @param highest    the highest loading in percent, or null if no equipment has a flow and a limit
     */
    record Report(List<Violation> violations, int count, Double highest) {
    }

    private final Map<String, Violation> worst = new HashMap<>();
    private double highest = Double.NaN;

    private Limits() {
    }

    static Report of(Network network) {
        var limits = new Limits();
        // The two halves of a tie line are boundary lines, and each half has its own limits.
        network.getBranchStream().filter(branch -> !(branch instanceof TieLine)).forEach(branch -> {
            limits.examine(branch, branch.getTerminal1(), branch.getOperationalLimitsGroups1(), branch.getAllSelectedOperationalLimitsGroups(TwoSides.ONE));
            limits.examine(branch, branch.getTerminal2(), branch.getOperationalLimitsGroups2(), branch.getAllSelectedOperationalLimitsGroups(TwoSides.TWO));
        });
        network.getThreeWindingsTransformerStream().forEach(transformer -> transformer.getLegStream().forEach(leg -> limits.examine(transformer, leg.getTerminal(), leg)));
        for (BoundaryLine line : network.getBoundaryLines(BoundaryLineFilter.ALL)) {
            limits.examine(line, line.getTerminal(), line);
        }
        network.getVoltageLevelStream().forEach(limits::examine);
        var all = limits.worst.values().stream().sorted(Comparator.comparing(Violation::kind)
                .thenComparing(item -> -Math.abs(item.percent() - 100)).thenComparing(Violation::name)).toList();
        return new Report(all.stream().limit(MAXIMUM).toList(), all.size(), Double.isNaN(limits.highest) ? null : round(limits.highest, 1));
    }

    private void examine(Identifiable<?> equipment, Terminal terminal, FlowsLimitsHolder holder) {
        examine(equipment, terminal, holder.getOperationalLimitsGroups(), holder.getAllSelectedOperationalLimitsGroups());
    }

    /** If the data does not tell which set of limits applies, all of them apply. */
    private void examine(Identifiable<?> equipment, Terminal terminal, Collection<OperationalLimitsGroup> all, Collection<OperationalLimitsGroup> selected) {
        for (var group : selected.isEmpty() ? all : selected) {
            group.getCurrentLimits().ifPresent(limits -> examine(equipment, limits, terminal.getI(), "A"));
            group.getActivePowerLimits().ifPresent(limits -> examine(equipment, limits, Math.abs(terminal.getP()), "MW"));
            group.getApparentPowerLimits().ifPresent(limits -> examine(equipment, limits, Math.hypot(terminal.getP(), terminal.getQ()), "MVA"));
        }
    }

    private void examine(Identifiable<?> equipment, LoadingLimits limits, double value, String unit) {
        double limit = limits.getPermanentLimit();
        if (!Double.isFinite(value) || !(limit > 0)) {
            return;
        }
        double percent = 100 * value / limit;
        highest = Double.isNaN(highest) ? percent : Math.max(highest, percent);
        if (value > limit) {
            // A limit for a short time below the permanent one is an error in the data.
            var temporary = limits.getTemporaryLimits().stream().filter(other -> other.getValue() > limit).toList();
            add(equipment, equipment.getNameOrId(), Kind.OVERLOAD, value, limit, unit, permittedSeconds(temporary, value));
        }
    }

    /** A temporary limit is the highest value that is permitted for its duration. */
    private static Integer permittedSeconds(Collection<LoadingLimits.TemporaryLimit> limits, double value) {
        if (limits.isEmpty()) {
            return null;
        }
        return limits.stream().filter(limit -> value <= limit.getValue()).mapToInt(LoadingLimits.TemporaryLimit::getAcceptableDuration).max().orElse(0);
    }

    private void examine(VoltageLevel level) {
        double low = level.getLowVoltageLimit();
        double high = level.getHighVoltageLimit();
        if (Double.isNaN(low) && Double.isNaN(high)) {
            return;
        }
        var name = nameOf(level);
        level.getBusView().getBusStream().mapToDouble(Bus::getV).filter(value -> value > 0).forEach(value -> {
            if (value > high) {
                add(level, name, Kind.HIGH_VOLTAGE, value, high, "kV", null);
            } else if (value < low) {
                add(level, name, Kind.LOW_VOLTAGE, value, low, "kV", null);
            }
        });
    }

    static String nameOf(VoltageLevel level) {
        return level.getSubstation().map(substation -> substation.getNameOrId() + ", ").orElse("") + level.getNameOrId();
    }

    /** An object has two ends, or more than one bus. The user needs only the worst value. */
    private void add(Identifiable<?> object, String name, Kind kind, double value, double limit, String unit, Integer permittedSeconds) {
        var violation = new Violation(TripleWriter.identifier(object.getId()).getURI(), name, kind, round(value, 2), round(limit, 2), unit, round(100 * value / limit, 1), permittedSeconds);
        worst.merge(violation.object() + kind, violation, (a, b) -> Math.abs(a.percent() - 100) >= Math.abs(b.percent() - 100) ? a : b);
    }

    private static double round(double value, int digits) {
        double factor = Math.pow(10, digits);
        return Math.round(value * factor) / factor;
    }
}
