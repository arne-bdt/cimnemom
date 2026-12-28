package io.github.arnebdt.cimnemom.converter;

import java.util.function.Consumer;

/** EQBD from version 3.0 to 2.4.15. */
// [impl->dsn~conversion-boundary~1]
final class BoundaryTo2 extends Rules {
    BoundaryTo2(FileIndex own, Dependencies dependencies, Options options, Recorder notes, boolean check) {
        super(own, CgmesVersion.V2_4_15, dependencies, options, notes, check);
    }

    @Override
    void object(ModelObject object, Consumer<ModelObject> out) {
        if (object.type.equals("cim:EnergySchedulingType")) {
            object.type = "eu:EnergySchedulingType";
        }
        if (object.type.equals("eu:BoundaryPoint")) {
            point(object);
            return;
        }
        if (own.boundaryContainers.containsKey(object.id)) {
            notes.item(Rule.P5, EntryKind.MOVED, "A substation, voltage level or bay moves from the boundary to the EQ that uses it. "
                    + "If no EQ uses it, it is lost", object.id, null, object.type, null);
            return;
        }
        if (object.type.equals("cim:ConnectivityNode")) {
            ends(object, "eu:ConnectivityNode.", own.boundaryPoints.get(object.id), notes);
        }
        names(object, notes);
        finish(object, out);
    }

    private void point(ModelObject point) {
        var node = point.value("eu:BoundaryPoint.ConnectivityNode");
        if (node == null || !point.id.equals(Identifiers.derived(Rule.B1, node))) {
            notes.item(Rule.B1, EntryKind.LOST, "The identifier of a boundary point has no place in version 2.4.15", point.id, null, point.id, null);
        }
        if (node != null && !own.boundaryNodes.containsKey(node)) {
            notes.item(Rule.B1, EntryKind.LOST, "The connectivity node of a boundary point is not in the boundary", point.id,
                    "eu:BoundaryPoint.ConnectivityNode", node, null);
        }
        var origin = node == null ? null : own.boundaryNodes.get(node);
        var description = origin == null ? null : origin.value(DESCRIPTION);
        if (point.isTrue("eu:BoundaryPoint.isDirectCurrent") && (description == null || !description.strip().startsWith("HVDC"))) {
            notes.item(Rule.B2, EntryKind.LOST, "The point is for direct current, but the description of the node does not show this", point.id,
                    "eu:BoundaryPoint.isDirectCurrent", "true", null);
        }
        if (point.isTrue("eu:BoundaryPoint.isExcludedFromAreaInterchange")) {
            notes.item(Rule.B3, EntryKind.LOST, "The point is not a part of the area interchange", point.id,
                    "eu:BoundaryPoint.isExcludedFromAreaInterchange", "true", null);
        }
        for (var property : point.properties) {
            if (Items.property(property.name()) == null) {
                notes.item(Rule.H3, EntryKind.LOST, "A statement about a boundary point has no place", point.id, property.name(), property.value(), null);
            }
        }
        notes.fact(Rule.B1, EntryKind.MOVED, "The values of a boundary point are at its connectivity node");
    }

    /** Writes the values of a boundary point to its connectivity node or its topological node. */
    static void ends(ModelObject node, String prefix, ModelObject point, Recorder notes) {
        node.text((prefix + "boundaryPoint").intern(), String.valueOf(point != null));
        for (var name : END_VALUES) {
            var value = point == null ? null : point.value("eu:BoundaryPoint." + name);
            if (value == null) {
                notes.item(Rule.B1, EntryKind.MISSING, "A node of the boundary has no " + name, node.id, prefix + name, null, null);
            } else {
                node.text((prefix + name).intern(), value);
            }
        }
        if (point != null) {
            for (var name : prefix.contains("Topological") ? java.util.List.of(NAME, DESCRIPTION, SHORT_NAME)
                    : java.util.List.of(NAME, DESCRIPTION, SHORT_NAME, EIC)) {
                if (!node.has(name)) {
                    node.text(name, point.value(name));
                }
            }
        }
    }

    /** The rule M4: the boundary of version 2.4.15 always has a description and a short name. */
    static void names(ModelObject object, Recorder notes) {
        var name = object.value(NAME);
        for (var other : java.util.List.of(DESCRIPTION, SHORT_NAME)) {
            if (name != null && object.defined && !object.has(other)) {
                object.text(other, name);
                notes.item(Rule.M4, EntryKind.ASSUMED, "An object of the boundary got its name as description or short name", object.id, other, null, name);
            }
        }
    }
}
