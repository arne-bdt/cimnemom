package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.iidm.network.BoundaryLineFilter;
import com.powsybl.iidm.network.Branch;
import com.powsybl.iidm.network.LimitType;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.ThreeSides;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.na.network.LfBranch;
import com.powsybl.na.network.LfBus;
import com.powsybl.na.network.LfNetwork;
import com.powsybl.na.network.LimitScalingManager;
import com.powsybl.na.network.util.NetworkStateBranchFlows;
import com.powsybl.na.commons.PerUnit;
import com.powsybl.contingency.violations.LimitViolation;
import com.powsybl.contingency.violations.LimitViolationBuilder;
import com.powsybl.contingency.violations.LimitViolationType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Finds the flows above their limits in the state of OpenLoadFlow. The class LimitViolationManager of OpenLoadFlow 3.0.2 keeps only one
 * violation for each set of limits. If a set contains a limit for the current and one for the apparent power, it compares the wrong values
 * with the state before (https://github.com/powsybl/powsybl-network-analysis/issues/1587). Thus this class compares each type of limit
 * separately. It also ignores a limit for a short time below the permanent limit, because such an error in the data hides a new overload.
 */
// [impl->dsn~powsybl-outages~5]
final class Overloads {

    private static final LimitScalingManager NO_SCALING = LimitScalingManager.create(List.of());

    /** One end of a branch, and the type of the value. All sets of limits have the same value there. */
    record End(String object, ThreeSides side, LimitViolationType type) {
        private static End of(LimitViolation violation) {
            return new End(violation.getSubjectId(), violation.getSide(), violation.getLimitType());
        }
    }

    private Overloads() {
    }

    /** For each set of limits and each type, the highest limit that the flow violates. */
    static List<LimitViolation> of(LfNetwork network, NetworkStateBranchFlows flows) {
        var found = new ArrayList<LimitViolation>();
        for (var branch : network.getBranches()) {
            if (!branch.isDisabled()) {
                examine(branch, branch.getBus1(), TwoSides.ONE, flows, found);
                examine(branch, branch.getBus2(), TwoSides.TWO, flows, found);
            }
        }
        return found;
    }

    private static void examine(LfBranch branch, LfBus bus, TwoSides side, NetworkStateBranchFlows flows, Collection<LimitViolation> found) {
        if (bus == null) {
            return;
        }
        LfBranch.LfBranchResults values = null;
        for (var type : List.of(LimitType.CURRENT, LimitType.ACTIVE_POWER, LimitType.APPARENT_POWER)) {
            for (var group : side == TwoSides.ONE ? branch.getLimits1(type, NO_SCALING) : branch.getLimits2(type, NO_SCALING)) {
                // Most branches have only few limits. Thus the flow comes after the limits.
                values = values == null ? flows.getFlows(branch) : values;
                boolean isFirst = side == TwoSides.ONE;
                double p = isFirst ? values.p1() : values.p2();
                double value = switch (type) {
                    case CURRENT -> isFirst ? values.i1() : values.i2();
                    case ACTIVE_POWER -> Math.abs(p);
                    default -> Math.hypot(p, isFirst ? values.q1() : values.q2());
                };
                double scale = type == LimitType.CURRENT ? PerUnit.ib(bus.getNominalV()) : PerUnit.SB;
                // The largest limit is the first one, and the permanent limit is always the last one.
                double permanent = group.getSortedLimits().getLast().getScaledValue();
                group.getSortedLimits().stream().filter(limit -> value > limit.getScaledValue() && !(limit.getScaledValue() < permanent)).findFirst().ifPresent(limit -> found.add(new LimitViolationBuilder()
                        .subject(branch.getMainOriginalId()).operationalLimitsGroupId(group.getOperationalLimitsGroupId()).type(typeOf(type)).limitName(limit.getName())
                        .duration(limit.getAcceptableDuration()).limit(limit.getValue() * scale).value(value * scale).side(branch.getOriginalSide().orElse(side.toThreeSides())).build()));
            }
        }
    }

    private static LimitViolationType typeOf(LimitType type) {
        return switch (type) {
            case CURRENT -> LimitViolationType.CURRENT;
            case ACTIVE_POWER -> LimitViolationType.ACTIVE_POWER;
            default -> LimitViolationType.APPARENT_POWER;
        };
    }

    static Map<End, Double> values(Collection<LimitViolation> violations) {
        var values = new HashMap<End, Double>();
        violations.forEach(item -> values.put(End.of(item), item.getValue()));
        return values;
    }

    /** All flows of a network with a solution. */
    static Map<End, Double> values(Network network) {
        var values = new HashMap<End, Double>();
        for (Branch<?> branch : network.getBranches()) {
            for (var side : TwoSides.values()) {
                add(values, branch.getId(), side.toThreeSides(), branch.getTerminal(side));
            }
        }
        for (var transformer : network.getThreeWindingsTransformers()) {
            transformer.getLegs().forEach(leg -> add(values, transformer.getId(), leg.getSide(), leg.getTerminal()));
        }
        network.getBoundaryLines(BoundaryLineFilter.UNPAIRED).forEach(line -> add(values, line.getId(), ThreeSides.ONE, line.getTerminal()));
        return values;
    }

    private static void add(Map<End, Double> values, String object, ThreeSides side, Terminal terminal) {
        values.put(new End(object, side, LimitViolationType.CURRENT), terminal.getI());
        values.put(new End(object, side, LimitViolationType.ACTIVE_POWER), Math.abs(terminal.getP()));
        values.put(new End(object, side, LimitViolationType.APPARENT_POWER), Math.hypot(terminal.getP(), terminal.getQ()));
    }

    /**
     * The violations that a state adds: the flow did not violate the limit before, or it is now clearly larger.
     *
     * @param before    the values before
     * @param tolerance the part of the value before that is not a clear difference
     */
    static Stream<LimitViolation> added(Collection<LimitViolation> violations, Map<End, Double> before, double tolerance) {
        return violations.stream().filter(item -> {
            var value = before.get(End.of(item));
            return value == null || !(value > item.getLimit()) || item.getValue() > value * (1 + tolerance);
        });
    }

    static boolean isVoltage(LimitViolation violation) {
        return violation.getLimitType() == LimitViolationType.HIGH_VOLTAGE || violation.getLimitType() == LimitViolationType.LOW_VOLTAGE;
    }
}
