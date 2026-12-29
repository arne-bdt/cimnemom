package io.github.arnebdt.cimnemom.converter;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * The objects that together tell the state of one piece of equipment (rule H16): the equipment, its terminals, and for a
 * generating unit also its machines. If a user changed one of these values, no original value of the group can return.
 * Otherwise, for example, an open switch with a terminal that the user connected would be closed again.
 */
// [impl->dsn~conversion-way-back~1]
final class StateGroups {
    /** The group of each object, and the recorded values. All identifiers are those of the output. */
    private final Map<String, String> members = new HashMap<>();
    private final Map<String, List<Property>> recorded = new HashMap<>();
    private final Set<String> seen = new HashSet<>();
    private final Set<String> changed = new HashSet<>();

    StateGroups(ConversionRecord record, List<FileIndex> equipment, UnaryOperator<String> identifiers) {
        for (var entry : record.restore()) {
            var computed = state(entry.computed());
            if (!computed.isEmpty() || !state(entry.original()).isEmpty()) {
                recorded.put(entry.object(), computed);
            }
        }
        if (recorded.isEmpty()) {
            return;
        }
        var needed = new HashSet<String>();
        for (var file : equipment) {
            objects(file, (id, group) -> {
                if (recorded.containsKey(identifiers.apply(id))) {
                    needed.add(group);
                }
            });
        }
        for (var file : equipment) {
            objects(file, (id, group) -> {
                if (needed.contains(group)) {
                    members.put(identifiers.apply(id), group);
                }
            });
        }
    }

    private static void objects(FileIndex file, java.util.function.BiConsumer<String, String> consumer) {
        file.equipment.keySet().forEach(id -> consumer.accept(id, group(file, id)));
        file.terminals.keySet().forEach(id -> consumer.accept(id, group(file, id)));
    }

    /** @return the identifier of the equipment or of the generating unit, or null if the file does not contain the object */
    static String group(FileIndex file, String id) {
        var terminal = file.terminals.get(id);
        var equipment = terminal == null ? id : terminal.equipment();
        var found = file.equipment.get(equipment);
        return found != null && found.unit() != null ? found.unit() : found == null && terminal == null ? null : equipment;
    }

    static List<Property> state(List<Property> properties) {
        return properties.stream().filter(property -> Rules.STATE.contains(property.name())).toList();
    }

    boolean isEmpty() {
        return members.isEmpty();
    }

    /** Compares an object of the output, before an original value returns. */
    void compare(ModelObject object) {
        var group = members.get(object.id);
        if (group == null) {
            return;
        }
        seen.add(object.id);
        if (!Restorer.sameStatements(state(object.properties), recorded.getOrDefault(object.id, List.of()))) {
            changed.add(group);
        }
    }

    /** @return the objects of all groups that are different from the record */
    Set<String> changedObjects() {
        recorded.forEach((id, values) -> {
            if (!values.isEmpty() && !seen.contains(id) && members.containsKey(id)) {
                changed.add(members.get(id));
            }
        });
        var result = new HashSet<String>();
        members.forEach((id, group) -> {
            if (changed.contains(group)) {
                result.add(id);
            }
        });
        return result;
    }
}
