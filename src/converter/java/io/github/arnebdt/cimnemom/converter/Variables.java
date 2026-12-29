package io.github.arnebdt.cimnemom.converter;

import java.util.LinkedHashSet;
import java.util.function.Consumer;

/** The rules for SV that are equal in both directions. */
// [impl->dsn~conversion-results~1]
abstract class Variables extends Rules {
    static final String SWITCH = "cim:SvSwitch";
    static final String SWITCH_LINK = "cim:SvSwitch.Switch";
    static final String OPEN_RESULT = "cim:SvSwitch.open";
    private final References references;

    Variables(FileIndex own, CgmesVersion target, Dependencies dependencies, Recorder notes, boolean check) {
        super(own, target, dependencies, notes, check);
        references = new References(this);
    }

    final References references() {
        return references;
    }

    /** SV has a meaning only with the other files. But a copy without them is better than no file. */
    final void examine() {
        if (!check && (equipmentFiles.isEmpty() || topologyFiles.isEmpty())) {
            notes.fact(Rule.H15, EntryKind.WARNING, "SV is without its EQ or its TP. The converter cannot examine the references");
        }
    }

    /** Finds the state of a switch in SSH, with the same rules as the conversion of SSH (E3, E4 and E5). */
    final boolean isOpen(String id, FileIndex.Equipment equipment) {
        String text = null;
        boolean open = false;
        for (var state : stateFiles) {
            text = text == null ? state.open.get(id) : text;
            open |= state.outOfService.contains(id) || terminalsOf(id).stream().anyMatch(state.disconnected::contains);
        }
        return open || Boolean.TRUE.equals(ModelObject.truth(text == null ? equipment.normalOpen() : text));
    }

    /** Applies the rules S1 and S3, and then the rules for all classes. */
    final void result(ModelObject object, Consumer<ModelObject> out) {
        boolean island = object.type.equals("cim:TopologicalIsland");
        for (int i = 0; i < object.properties.size(); i++) {
            var property = object.properties.get(i);
            if (property.kind() != Property.Kind.OBJECT || !references.isChanged(property.value())) {
                continue;
            }
            var other = references.target(property.value());
            if (other != null) {
                notes.fact(Rule.S1, EntryKind.CHANGED, "A result refers to the topological node that takes the place of a different one");
                object.properties.set(i, property.withValue(other));
            } else if (island) {
                notes.item(Rule.S1, EntryKind.LOST, "A node of an island is not in the output", object.id, property.name(), property.value(), null);
                object.properties.remove(i--);
            } else {
                for (var lost : object.properties) {
                    notes.item(Rule.S1, EntryKind.LOST, "The object of a result is not in the output", object.id, lost.name(), lost.value(), null);
                }
                return;
            }
        }
        if (island) {
            var unique = new LinkedHashSet<>(object.properties);
            object.properties.clear();
            object.properties.addAll(unique);
        }
        if (object.type.equals("cim:SvInjection") && (!isZero(object.value("cim:SvInjection.pInjection")) || !isZero(object.value("cim:SvInjection.qInjection")))) {
            notes.fact(Rule.S3, EntryKind.ASSUMED, "The numbers of an injection stay the same, but the two versions define it differently");
        }
        finish(object, out);
    }
}
