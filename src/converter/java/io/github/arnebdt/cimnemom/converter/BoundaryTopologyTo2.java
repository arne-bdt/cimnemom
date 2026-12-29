package io.github.arnebdt.cimnemom.converter;

import java.util.List;
import java.util.function.Consumer;

/** Makes the TPBD of version 2.4.15 from the EQBD and all TP files of version 3.0 (rule B5). */
// [impl->dsn~conversion-boundary~1]
final class BoundaryTopologyTo2 extends Rules {
    private final Restorer originals;

    BoundaryTopologyTo2(FileIndex boundary, Dependencies dependencies, Options options, Recorder notes, Restorer originals) {
        super(boundary, CgmesVersion.V2_4_15, dependencies, options, notes, false);
        this.originals = originals;
    }

    /** @return the topological node of a boundary point. If the files contain different ones, the first in alphabetical order */
    static String topologicalNode(String node, List<FileIndex> topologyFiles) {
        return topologyFiles.stream().map(file -> file.nodeOf.get(node)).filter(java.util.Objects::nonNull).sorted().findFirst().orElse(null);
    }

    /** @return the node in the TPBD for a boundary point. TP and TPBD must find the same one, also if no TP contains the point */
    static String anyNode(String node, List<FileIndex> topologyFiles, List<ConversionRecord> records, java.util.function.UnaryOperator<String> identifiers) {
        var found = topologicalNode(node, topologyFiles);
        if (found != null) {
            return found;
        }
        var id = identifiers.apply(node);
        return records.stream().filter(record -> record.kind() == ModelKind.TPBD && record.from().equals(CgmesVersion.V2_4_15.toString()))
                .flatMap(record -> record.restore().stream()).filter(entry -> entry.object().equals(id)).flatMap(entry -> entry.original().stream())
                .filter(property -> property.name().equals(NODE_LINK)).map(Property::value).findFirst().orElseGet(() -> Identifiers.derived(Rule.B5, node));
    }

    @Override
    void object(ModelObject object, Consumer<ModelObject> out) {
        // The objects of the EQBD are in a different file.
    }

    @Override
    void end(Consumer<ModelObject> out) {
        own.boundaryPoints.forEach((id, point) -> {
            var node = own.boundaryNodes.get(id);
            if (node == null) {
                return;
            }
            var topological = topologicalNode(id, topologyFiles);
            var origin = topologyFiles.stream().map(file -> topological == null ? null : file.topologicalNodes.get(topological))
                    .filter(java.util.Objects::nonNull).findFirst().orElse(null);
            if (topological == null && originals != null && originals.original(id, NODE_LINK) != null) {
                // The record contains the topological node and the link to it.
                var known = originals.original(id, NODE_LINK).value();
                for (var name : END_VALUES) {
                    var original = originals.original(known, "eu:TopologicalNode." + name);
                    var value = point.value("eu:BoundaryPoint." + name);
                    if (original != null && !original.value().equals(value)) {
                        notes.item(Rule.B5, EntryKind.WARNING, Restorer.OTHER_VALUE, known, original.name(), value, original.value());
                    }
                }
                finish(new ModelObject("cim:ConnectivityNode", id, false), out);
                return;
            }
            ModelObject object;
            if (origin != null) {
                object = new ModelObject(origin.type, topological, true, origin.copy().properties);
                expect(topological);
                notes.fact(Rule.B5, EntryKind.MOVED, "A topological node of the boundary is in the TPBD");
            } else {
                object = topological == null ? create("cim:TopologicalNode", Rule.B5, id) : new ModelObject("cim:TopologicalNode", expect(topological), true);
                object.text(NAME, node.value(NAME)).text(DESCRIPTION, node.value(DESCRIPTION)).text(SHORT_NAME, node.value(SHORT_NAME))
                        .object("cim:TopologicalNode.ConnectivityNodeContainer", node.value("cim:ConnectivityNode.ConnectivityNodeContainer"));
                var voltage = connectedVoltage(id);
                object.object("cim:TopologicalNode.BaseVoltage", voltage);
                notes.item(Rule.B5, voltage == null ? EntryKind.MISSING : EntryKind.ASSUMED, voltage == null
                        ? "No TP contains the boundary point. The new topological node has no base voltage"
                        : "No TP contains the boundary point. The new topological node has the base voltage of the connected line", id, null, null, object.id);
            }
            BoundaryTo2.ends(object, "eu:TopologicalNode.", point, notes);
            for (var name : List.of(NAME, DESCRIPTION, SHORT_NAME)) {
                if (!object.has(name)) {
                    object.text(name, node.value(name));
                }
            }
            BoundaryTo2.names(object, notes);
            finish(object, out);
            finish(new ModelObject("cim:ConnectivityNode", id, false).object(NODE_LINK, object.id), out);
        });
    }

    private String connectedVoltage(String node) {
        for (var file : equipmentFiles) {
            for (var terminal : file.terminals.values()) {
                if (node.equals(terminal.node())) {
                    var voltage = file.segmentVoltages.get(terminal.equipment());
                    if (voltage != null) {
                        return voltage;
                    }
                }
            }
        }
        return null;
    }
}
