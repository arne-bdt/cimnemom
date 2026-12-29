package io.github.arnebdt.cimnemom.converter;

import java.util.function.Consumer;

/** GL in both directions. */
// [impl->dsn~conversion-locations~1]
final class Locations extends Pictures {
    private static final String LOCATION = "cim:Location";
    private static final String CODE = "cim:CoordinateSystem.crsUrn";
    private static final String UNIT = "urn:ogc:def:uom:EPSG:";
    private static final String SYSTEM = "urn:ogc:def:crs:EPSG:";

    Locations(FileIndex own, CgmesVersion target, Dependencies dependencies, Recorder notes, boolean check) {
        super(own, target, dependencies, notes, check);
    }

    @Override
    void object(ModelObject object, Consumer<ModelObject> out) {
        if (Items.isA(object.type, LOCATION)) {
            if (!own.hasPoint(object.id)) {
                notes.item(Rule.C1, EntryKind.MISSING, "A location has no point", object.id, null, null, null);
            }
            if (target == CgmesVersion.V2_4_15 && !object.type.equals(LOCATION)) {
                notes.item(Rule.C3, EntryKind.CHANGED, "Version 2.4.15 does not know the class", object.id, null, object.type, LOCATION);
                object.type = LOCATION;
            }
        }
        var code = object.value(CODE);
        if (target == CgmesVersion.V3_0 && code != null && code.strip().startsWith(UNIT)) {
            var changed = SYSTEM + code.strip().substring(UNIT.length());
            notes.item(Rule.C2, EntryKind.CHANGED, "The code of the coordinate system has the form of a unit", object.id, CODE, code, changed);
            object.set(CODE, changed);
        }
        reference(object, "cim:Location.PowerSystemResources", Rule.C5);
        finish(object, out);
    }
}
