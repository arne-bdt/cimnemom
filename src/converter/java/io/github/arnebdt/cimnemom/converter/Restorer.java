package io.github.arnebdt.cimnemom.converter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Puts the original values of an earlier record into the output (rule H16). It uses an original value only if the rules
 * give the same value as at the time of the record. If not, a user changed the data, and the new value stays.
 */
// [impl->dsn~conversion-way-back~1]
final class Restorer {
    static final String TYPE = "rdf:type";
    static final String OTHER_VALUE = "The original TPBD has a different value. The converter uses the original one";
    private final Map<String, ConversionRecord.Restore> restore = new HashMap<>();
    private final List<ConversionRecord.Restore> absent = new ArrayList<>();
    /** The objects of the record that the output contains. All other objects would fill the memory. */
    private final Set<String> written = new HashSet<>();
    private final UnaryOperator<String> identifiers;
    private final boolean always;
    private final Set<String> changedStates;
    private final Recorder notes;

    /**
     * @param identifiers gives the identifier in the output for one in the rules
     * @param always      true for the TPBD: its original always replaces the calculated values
     * @param ignored     objects of the record that must not come back
     * @param changedStates objects whose original state must not come back, because a user changed a part of it
     */
    Restorer(ConversionRecord record, UnaryOperator<String> identifiers, boolean always, Set<String> ignored, Set<String> changedStates, Recorder notes) {
        for (var entry : record.restore()) {
            if (ignored.contains(entry.object())) {
                continue;
            }
            restore.put(entry.object(), entry);
            if (entry.absent()) {
                absent.add(entry);
            }
        }
        this.identifiers = identifiers;
        this.always = always;
        this.changedStates = changedStates;
        this.notes = notes;
    }

    /** @return the original value of a property that the target version of the record does not contain, or null */
    Property original(String id, String name) {
        var entry = restore.get(identifiers.apply(id));
        return entry == null ? null : entry.original().stream().filter(property -> property.name().equals(name)).findFirst().orElse(null);
    }

    /** @return the value that the rules gave at the time of the record for an object of the output, or null */
    Property computed(String id, String name) {
        var entry = restore.get(id);
        return entry == null ? null : entry.computed().stream().filter(property -> property.name().equals(name)).findFirst().orElse(null);
    }

    /** @return the objects that only the source of the record contains */
    List<ConversionRecord.Restore> absent() {
        return absent;
    }

    void object(ModelObject object, Consumer<ModelObject> out) {
        var entry = restore.get(object.id);
        if (entry == null) {
            out.accept(object);
            return;
        }
        written.add(object.id);
        boolean newState = changedStates.contains(object.id);
        if (newState && !sameStatements(StateGroups.state(entry.original()), StateGroups.state(entry.computed()))) {
            notes.item(Rule.H16, EntryKind.CHANGED, "The state of the equipment is not the same as at the time of the record. "
                    + "Thus its original values of inService, open, locked and connected do not return", object.id, null, null, null);
        }
        if (newState && entry.type() == null) {
            out.accept(object);
            return;
        }
        if (entry.type() == null) {
            // Only the rules give this object. If a user changed it, it stays.
            if (sameStatements(object.properties, entry.computed()) || sameBoundaryNode(object, entry)) {
                notes.fact(Rule.H16, EntryKind.CHANGED, "The source of the record does not contain the object");
                return;
            }
            out.accept(object);
            return;
        }
        var names = new LinkedHashSet<String>();
        entry.original().forEach(property -> names.add(property.name()));
        entry.computed().forEach(property -> names.add(property.name()));
        if (always) {
            object.properties.forEach(property -> names.add(property.name()));
        }
        for (var name : names) {
            if (newState && Rules.STATE.contains(name)) {
                continue;
            }
            var original = named(entry.original(), name);
            var computed = named(entry.computed(), name);
            if (name.equals(TYPE)) {
                if (!original.isEmpty() && (always || !computed.isEmpty() && computed.getFirst().value().equals(object.type))) {
                    object.type = original.getFirst().value();
                }
                continue;
            }
            var present = named(object.properties, name);
            if (sameStatements(present, original)) {
                continue;
            }
            if (always && !present.isEmpty()) {
                notes.item(Rule.B5, original.isEmpty() ? EntryKind.CHANGED : EntryKind.WARNING, OTHER_VALUE, object.id, name,
                        present.getFirst().value(), original.isEmpty() ? null : original.getFirst().value());
            }
            if (always || sameStatements(present, computed)) {
                object.remove(name);
                object.properties.addAll(original);
                notes.fact(Rule.H16, EntryKind.CHANGED, "A value comes from the record");
            }
        }
        out.accept(object);
    }

    /** Writes the objects that only the source of the record contains. */
    void end(Consumer<ModelObject> out) {
        for (var entry : absent) {
            if (written.contains(entry.object())) {
                continue;
            }
            var properties = new ArrayList<>(entry.original());
            if (changedStates.contains(entry.object())) {
                properties.removeIf(property -> Rules.STATE.contains(property.name()));
                if (properties.isEmpty()) {
                    continue;
                }
            }
            notes.fact(Rule.H16, EntryKind.CHANGED, "An object comes from the record");
            out.accept(new ModelObject(entry.type(), entry.object(), entry.defined(), properties));
        }
    }

    /**
     * The rule B5: a new node of a boundary point has the base voltage of the first grid with a line there. The record of a
     * different grid can contain a different one. The source had no such node, thus nothing is lost.
     */
    private static boolean sameBoundaryNode(ModelObject object, ConversionRecord.Restore entry) {
        return object.type.equals("cim:TopologicalNode") && sameStatements(withoutVoltage(object.properties), withoutVoltage(entry.computed()));
    }

    private static List<Property> withoutVoltage(List<Property> properties) {
        return properties.stream().filter(property -> !property.name().equals("cim:TopologicalNode.BaseVoltage")).toList();
    }

    private static List<Property> named(List<Property> properties, String name) {
        return properties.stream().filter(property -> property.name().equals(name)).toList();
    }

    static boolean sameStatements(List<Property> one, List<Property> two) {
        if (one.size() != two.size()) {
            return false;
        }
        if (one.equals(two)) {
            return true;
        }
        var rest = new ArrayList<>(two);
        for (var property : one) {
            if (!rest.remove(property)) {
                return false;
            }
        }
        return true;
    }
}
