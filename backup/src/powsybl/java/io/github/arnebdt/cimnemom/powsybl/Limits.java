package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.contingency.violations.LimitViolation;
import com.powsybl.contingency.violations.LimitViolationType;
import com.powsybl.iidm.network.BoundaryLine;
import com.powsybl.iidm.network.BoundaryLineFilter;
import com.powsybl.iidm.network.Branch;
import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.FlowsLimitsHolder;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.LoadingLimits;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.OperationalLimitsGroup;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.ThreeWindingsTransformer;
import com.powsybl.iidm.network.TieLine;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.iidm.network.VoltageLevel;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Compares the result of a power flow with the limits in the data. */
// [impl->dsn~powsybl-limits~1]
final class Limits {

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

        /** The answer must stay small, because a calculation can have hundreds of times. */
        Report first(int most) {
            return new Report(violations.stream().limit(most).toList(), count, highest);
        }
    }

    private final Map<String, Violation> worst = new HashMap<>();
    private double highest = Double.NaN;

    private Limits() {
    }

    static Report of(Network network) {
        var limits = new Limits();
        // The two halves of a tie line are boundary lines, and each half has its own limits.
        network.getBranchStream().filter(branch -> !(branch instanceof TieLine)).<Branch<?>>map(branch -> branch).forEach(branch -> {
            limits.examine(branch, branch.getTerminal1(), branch.getOperationalLimitsGroups1(), branch.getAllSelectedOperationalLimitsGroups(TwoSides.ONE));
            limits.examine(branch, branch.getTerminal2(), branch.getOperationalLimitsGroups2(), branch.getAllSelectedOperationalLimitsGroups(TwoSides.TWO));
        });
        network.getThreeWindingsTransformerStream().forEach(transformer -> transformer.getLegStream().forEach(leg -> limits.examine(transformer, leg.getTerminal(), leg)));
        for (BoundaryLine line : network.getBoundaryLines(BoundaryLineFilter.ALL)) {
            limits.examine(line, line.getTerminal(), line);
        }
        network.getVoltageLevelStream().forEach(limits::examine);
        var all = limits.sorted();
        return new Report(all, all.size(), Double.isNaN(limits.highest) ? null : round(limits.highest, 1));
    }

    /**
     * The violations that PowSyBl found after an outage. PowSyBl also reports a value that is below the permanent limit, if the data contains a lower
     * limit for a short time. This is an error in the data, thus this method uses the same rules as {@link #of(Network)}.
     */
    static List<Violation> of(Network network, Collection<LimitViolation> found) {
        var limits = new Limits();
        found.forEach(item -> limits.examine(network, item));
        return limits.sorted();
    }

    /**
     * OpenLoadFlow examines only the selected sets of limits. The import from CGMES selects a set only if an end has exactly one.
     * Without a selection, {@link #of(Network)} uses all sets, thus the examination of outages must also use them.
     */
    static void selectAll(Network network) {
        for (Branch<?> branch : network.getBranches()) {
            // The limits of a tie line are the limits of its two halves.
            if (branch instanceof TieLine) {
                continue;
            }
            for (var side : TwoSides.values()) {
                if (branch.getAllSelectedOperationalLimitsGroupIds(side).isEmpty()) {
                    branch.addSelectedOperationalLimitsGroupByPredicate(side, any -> true);
                }
            }
        }
        network.getThreeWindingsTransformerStream().flatMap(ThreeWindingsTransformer::getLegStream).forEach(Limits::selectAll);
        network.getBoundaryLines(BoundaryLineFilter.ALL).forEach(Limits::selectAll);
    }

    private static void selectAll(FlowsLimitsHolder holder) {
        if (holder.getAllSelectedOperationalLimitsGroupIds().isEmpty()) {
            holder.addSelectedOperationalLimitsGroupByPredicate(any -> true);
        }
    }

    private void examine(Network network, LimitViolation found) {
        var object = network.getIdentifiable(found.getSubjectId());
        if (object instanceof VoltageLevel level) {
            if (found.getLimitType() == LimitViolationType.HIGH_VOLTAGE) {
                add(level, nameOf(level), Kind.HIGH_VOLTAGE, found.getValue(), level.getHighVoltageLimit(), "kV", null);
            } else if (found.getLimitType() == LimitViolationType.LOW_VOLTAGE) {
                add(level, nameOf(level), Kind.LOW_VOLTAGE, found.getValue(), level.getLowVoltageLimit(), "kV", null);
            }
            return;
        }
        if (found.getSide() == null) {
            return;
        }
        Optional<OperationalLimitsGroup> group = switch (object) {
            case TieLine line -> {
                object = line.getBoundaryLine(found.getSideAsTwoSides());
                yield ((BoundaryLine) object).getOperationalLimitsGroup(found.getOperationalLimitsGroupId());
            }
            case Branch<?> branch -> found.getSideAsTwoSides() == TwoSides.ONE ? branch.getOperationalLimitsGroup1(found.getOperationalLimitsGroupId())
                    : branch.getOperationalLimitsGroup2(found.getOperationalLimitsGroupId());
            case ThreeWindingsTransformer transformer -> transformer.getLeg(found.getSide()).getOperationalLimitsGroup(found.getOperationalLimitsGroupId());
            case BoundaryLine line -> line.getOperationalLimitsGroup(found.getOperationalLimitsGroupId());
            case null, default -> Optional.empty();
        };
        var equipment = object;
        group.ifPresent(limits -> {
            switch (found.getLimitType()) {
                case CURRENT -> limits.getCurrentLimits().ifPresent(item -> examine(equipment, item, found.getValue(), "A"));
                case ACTIVE_POWER -> limits.getActivePowerLimits().ifPresent(item -> examine(equipment, item, Math.abs(found.getValue()), "MW"));
                case APPARENT_POWER -> limits.getApparentPowerLimits().ifPresent(item -> examine(equipment, item, found.getValue(), "MVA"));
                default -> { }
            }
        });
    }

    private List<Violation> sorted() {
        return worst.values().stream().sorted(Comparator.comparing(Violation::kind).thenComparing(item -> -Math.abs(item.percent() - 100)).thenComparing(Violation::name)).toList();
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
