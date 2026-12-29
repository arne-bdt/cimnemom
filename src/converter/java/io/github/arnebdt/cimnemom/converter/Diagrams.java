package io.github.arnebdt.cimnemom.converter;

import java.util.function.Consumer;

/** DL in both directions. */
// [impl->dsn~conversion-diagrams~1]
final class Diagrams extends Pictures {
    private static final String NUMBER = "cim:DiagramObjectPoint.sequenceNumber";
    private static final String VISIBLE = "cim:VisibilityLayer.VisibleObjects";

    Diagrams(FileIndex own, CgmesVersion target, Dependencies dependencies, Recorder notes, boolean check) {
        super(own, target, dependencies, notes, check);
    }

    @Override
    void object(ModelObject object, Consumer<ModelObject> out) {
        if (target == CgmesVersion.V3_0) {
            var number = number(object.value(NUMBER));
            if (number != null && number.signum() <= 0) {
                notes.fact(Rule.Y5, EntryKind.WARNING, "The number of a point is not positive, and version 3.0 does not permit this");
            }
            if (object.type.equals("cim:VisibilityLayer") && !object.has(VISIBLE)) {
                notes.item(Rule.Y3, EntryKind.MISSING, "A layer without objects is not permitted in version 3.0", object.id, VISIBLE, null, null);
            }
        } else {
            var description = object.value(DESCRIPTION);
            if (description != null) {
                object.remove(DESCRIPTION);
                notes.item(Rule.Y1, EntryKind.LOST, "DL has no descriptions in version 2.4.15", object.id, DESCRIPTION, description, null);
            }
        }
        reference(object, "cim:DiagramObject.IdentifiedObject", Rule.Y4);
        finish(object, out);
    }
}
