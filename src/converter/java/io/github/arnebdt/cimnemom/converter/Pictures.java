package io.github.arnebdt.cimnemom.converter;

/** The rules for the files about places that are equal for all of them. */
// [impl->dsn~conversion-diagrams~1]
abstract class Pictures extends Rules {
    private final References references;

    Pictures(FileIndex own, CgmesVersion target, Dependencies dependencies, Recorder notes, boolean check) {
        super(own, target, dependencies, notes, check);
        references = new References(this);
    }

    @Override
    void start() {
        if (!check && equipmentFiles.isEmpty() && boundaryFiles.isEmpty()) {
            notes.fact(Rule.H15, EntryKind.WARNING, own.kind + " is without its EQ. The converter cannot examine the references");
        }
    }

    /** Changes the references to objects that the conversion of EQ, TP or the boundary removes or replaces. */
    final void reference(ModelObject object, String name, Rule rule) {
        for (int i = 0; i < object.properties.size(); i++) {
            var property = object.properties.get(i);
            if (!property.name().equals(name) || !references.isChanged(property.value())) {
                continue;
            }
            var other = references.target(property.value());
            if (other == null) {
                notes.item(rule, EntryKind.LOST, "The object of the grid is not in the output. Its place stays", object.id, name, property.value(), null);
                object.properties.remove(i--);
            } else {
                notes.item(rule, EntryKind.CHANGED, "A different object takes the place of the object of the grid", object.id, name, property.value(), other);
                object.properties.set(i, property.withValue(other));
            }
        }
    }
}
