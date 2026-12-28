package io.github.arnebdt.cimnemom.converter;

import java.util.Objects;
import java.util.function.Consumer;

/** EQBD from version 2.4.15 to 3.0: each boundary point becomes an object (rule B1). */
// [impl->dsn~conversion-boundary~1]
final class BoundaryTo3 extends Rules {
    BoundaryTo3(FileIndex own, Dependencies dependencies, Options options, Recorder notes, boolean check) {
        super(own, CgmesVersion.V3_0, dependencies, options, notes, check);
    }

    /** The rule B4: only one of the two boundary files can keep its values. */
    @Override
    void start() {
        for (var file : boundaryTopologyFiles) {
            file.nodeOf.forEach((id, topological) -> {
                var node = own.boundaryNodes.get(id);
                var other = file.topologicalNodes.get(topological);
                if (node == null || other == null) {
                    return;
                }
                for (var name : END_VALUES) {
                    var value = other.value("eu:TopologicalNode." + name);
                    if (value != null && !Objects.equals(value, node.value("eu:ConnectivityNode." + name))) {
                        notes.item(Rule.B4, EntryKind.LOST, "The two boundary files have different values. The converter uses EQBD", topological,
                                "eu:TopologicalNode." + name, value, node.value("eu:ConnectivityNode." + name));
                    }
                }
            });
        }
    }

    @Override
    void object(ModelObject object, Consumer<ModelObject> out) {
        if (object.type.equals("eu:EnergySchedulingType")) {
            object.type = "cim:EnergySchedulingType";
        }
        if (!object.type.equals("cim:ConnectivityNode") || !object.has("eu:ConnectivityNode.boundaryPoint")) {
            finish(object, out);
            return;
        }
        boolean isPoint = object.isTrue("eu:ConnectivityNode.boundaryPoint");
        var point = isPoint ? create("eu:BoundaryPoint", Rule.B1, object.id) : new ModelObject("eu:BoundaryPoint", object.id, true);
        point.object("eu:BoundaryPoint.ConnectivityNode", object.id).text(NAME, object.value(NAME)).text(DESCRIPTION, object.value(DESCRIPTION))
                .text(SHORT_NAME, object.value(SHORT_NAME)).text(EIC, object.value(EIC));
        for (var name : END_VALUES) {
            var value = object.value("eu:ConnectivityNode." + name);
            object.remove("eu:ConnectivityNode." + name);
            if (isPoint) {
                point.text("eu:BoundaryPoint." + name, value);
                if (value == null) {
                    notes.item(Rule.B1, EntryKind.MISSING, "A boundary point has no " + name, object.id, "eu:ConnectivityNode." + name, null, null);
                }
            } else if (value != null && !value.isEmpty()) {
                notes.item(Rule.B1, EntryKind.LOST, "The node is no boundary point, thus its values have no place", object.id,
                        "eu:ConnectivityNode." + name, value, null);
            }
        }
        object.remove("eu:ConnectivityNode.boundaryPoint");
        finish(object, out);
        if (!isPoint) {
            notes.fact(Rule.B1, EntryKind.CHANGED, "A node of the boundary file is no boundary point");
            return;
        }
        notes.fact(Rule.B1, EntryKind.ADDED, "A boundary point for a connectivity node");
        var description = object.value(DESCRIPTION);
        if (description != null && description.strip().startsWith("HVDC")) {
            point.text("eu:BoundaryPoint.isDirectCurrent", "true");
            notes.item(Rule.B2, EntryKind.ASSUMED, "The description of the node starts with HVDC, thus the point is for direct current", object.id,
                    "eu:BoundaryPoint.isDirectCurrent", null, "true");
        }
        finish(point, out);
    }
}
