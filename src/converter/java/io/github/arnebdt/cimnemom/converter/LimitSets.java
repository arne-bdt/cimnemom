package io.github.arnebdt.cimnemom.converter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The rule L5. In version 2.4.15, a limit set can be for the complete equipment. In version 3.0, each set is for one terminal.
 * Thus each additional terminal gets a copy of the set and of its limits, and the way back removes equal copies.
 */
// [impl->dsn~conversion-equipment~1]
final class LimitSets {
    private LimitSets() {
    }

    static String copy(String id, String terminal) {
        return Identifiers.derived(Rule.L5, id, terminal);
    }

    /** @return all terminals of a limit set without a terminal. The first one gets the set itself */
    static List<String> terminals(FileIndex equipment, String set) {
        var found = set == null ? null : equipment.limitSets.get(set);
        if (found == null || found.terminal() != null || found.equipment() == null) {
            return List.of();
        }
        return equipment.terminalsOf.getOrDefault(found.equipment(), List.of()).stream()
                .sorted(Comparator.comparingInt((String id) -> number(equipment, id)).thenComparing(Comparator.naturalOrder())).toList();
    }

    private static int number(FileIndex equipment, String terminal) {
        var text = equipment.terminals.get(terminal).number();
        var number = Rules.number(text == null ? equipment.endNumbers.get(terminal) : text);
        return number == null ? Integer.MAX_VALUE : number.intValue();
    }

    /**
     * The copies in a file of version 3.0.
     *
     * @param complete  the sets that are again for the complete equipment
     * @param copies    their copies, and the limits in them. They are not necessary in version 2.4.15
     * @param different the sets whose copies have different limits now. All of them stay
     */
    record Found(Set<String> complete, Set<String> copies, List<String> different) {
    }

    static Found find(FileIndex equipment, List<FileIndex> states) {
        var result = new Found(new HashSet<>(), new HashSet<>(), new ArrayList<>());
        var sets = new HashMap<String, Map<String, String>>();
        equipment.limitSets.forEach((id, set) -> {
            var terminals = set.terminal() == null || set.equipment() == null ? List.<String>of()
                    : equipment.terminalsOf.getOrDefault(set.equipment(), List.of());
            for (var terminal : terminals) {
                var copy = terminal.equals(set.terminal()) ? null : copy(id, terminal);
                if (copy != null && equipment.limitSets.containsKey(copy)) {
                    sets.computeIfAbsent(id, key -> new HashMap<>()).put(terminal, copy);
                }
            }
        });
        if (sets.isEmpty()) {
            return result;
        }
        var limits = new HashMap<String, List<String>>();
        equipment.limits.forEach((id, limit) -> {
            if (limit.set() != null) {
                limits.computeIfAbsent(limit.set(), key -> new ArrayList<>()).add(id);
            }
        });
        equipment.limitSets.forEach((id, set) -> {
            var copies = sets.get(id);
            if (copies == null) {
                return;
            }
            boolean equal = copies.size() == equipment.terminalsOf.get(set.equipment()).size() - 1;
            var own = limits.getOrDefault(id, List.of());
            for (var copy : copies.entrySet()) {
                var others = limits.getOrDefault(copy.getValue(), List.of());
                equal = equal && own.size() == others.size() && own.stream().allMatch(limit -> {
                    var other = copy(limit, copy.getKey());
                    return others.contains(other) && java.util.Objects.equals(equipment.limits.get(limit).limitType(), equipment.limits.get(other).limitType())
                            && states.stream().allMatch(state -> Rules.sameNumber(value(equipment, state, limit), value(equipment, state, other)))
                            && Rules.sameNumber(equipment.limits.get(limit).value(), equipment.limits.get(other).value());
                });
            }
            if (!equal) {
                result.different().add(id);
                return;
            }
            result.complete().add(id);
            for (var copy : copies.values()) {
                result.copies().add(copy);
                result.copies().addAll(limits.getOrDefault(copy, List.of()));
            }
        });
        return result;
    }

    private static String value(FileIndex equipment, FileIndex state, String limit) {
        var value = state.limitValues.get(limit);
        return value == null ? equipment.limits.get(limit).value() : value;
    }
}
