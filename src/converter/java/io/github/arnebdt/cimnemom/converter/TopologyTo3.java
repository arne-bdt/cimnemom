package io.github.arnebdt.cimnemom.converter;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** TP from version 2.4.15 to 3.0. The output also contains the used topological nodes of the boundary (rule B4). */
// [impl->dsn~conversion-topology~1]
final class TopologyTo3 extends Rules {
    /** The properties of a topological node that are at the boundary point in version 3.0. */
    static final List<String> BOUNDARY_VALUES = java.util.stream.Stream.concat(java.util.stream.Stream.of("boundaryPoint"), END_VALUES.stream())
            .map(name -> "eu:TopologicalNode." + name).toList();
    private final Nodes nodes;

    TopologyTo3(FileIndex own, Dependencies dependencies, Options options, Recorder notes, boolean check) {
        super(own, CgmesVersion.V3_0, dependencies, options, notes, check);
        nodes = options.connectivityNodes() && !check ? new Nodes(this) : null;
    }

    @Override
    void start() {
        needEquipment();
        if (nodes != null) {
            nodes.findUsed();
        }
        if (check) {
            return;
        }
        if (boundaryTopologyFiles.isEmpty() && !own.topologicalNodes.keySet().containsAll(own.terminalNodes.values())) {
            notes.fact(Rule.H15, EntryKind.WARNING, "No TPBD is given, but some terminals are at nodes that are not in TP. The output does not contain these nodes");
        }
        switches();
        controls();
        for (var file : equipmentFiles) {
            file.equipment.forEach((id, equipment) -> {
                if (equipment.regulating() && terminalsOf(id).stream().map(own.terminalNodes::get)
                        .anyMatch(node -> node != null && boundaryTopologyFiles.stream().anyMatch(boundary -> boundary.topologicalNodes.containsKey(node)))) {
                    notes.item(Rule.V7, EntryKind.WARNING, "An injection at the boundary can control the voltage", id, null, null, null);
                }
            });
        }
    }

    /** The rule R3. */
    private void controls() {
        var controlled = new java.util.TreeMap<String, List<String>>();
        for (var file : equipmentFiles) {
            file.controls.forEach((id, control) -> {
                var node = control.terminal() == null ? null : own.terminalNodes.get(control.terminal());
                if (node != null) {
                    controlled.computeIfAbsent(node, key -> new java.util.ArrayList<>()).add(id);
                }
            });
        }
        controlled.forEach((node, controls) -> {
            if (controls.size() > 1) {
                var all = String.join(", ", controls.stream().sorted().toList());
                notes.item(Rule.R3, EntryKind.WARNING, "One node has more than one control", node, null, all, all);
            }
        });
    }

    /** The rule T10. */
    private void switches() {
        for (var file : equipmentFiles) {
            file.equipment.forEach((id, equipment) -> {
                if (!equipment.isSwitch() || equipment.retains() || stateFiles.stream().noneMatch(state -> ModelObject.isFalse(state.open.get(id)))) {
                    return;
                }
                if (terminalsOf(id).stream().map(own.terminalNodes::get).filter(java.util.Objects::nonNull).distinct().count() > 1) {
                    notes.fact(Rule.T10, EntryKind.WARNING, "A closed switch that is not retained is between two topological nodes");
                }
            });
        }
    }

    @Override
    void object(ModelObject object, Consumer<ModelObject> out) {
        if (object.type.equals("cim:ConnectivityNode") && !object.has(NODE_LINK)) {
            notes.item(Rule.T5, EntryKind.MISSING, "A connectivity node has no topological node", object.id, NODE_LINK, null, null);
        }
        finish(object, out);
    }

    @Override
    void end(Consumer<ModelObject> out) {
        Set<String> used = new LinkedHashSet<>(own.terminalNodes.values());
        var written = new java.util.HashMap<String, ModelObject>();
        for (var file : boundaryTopologyFiles) {
            file.nodeOf.forEach((node, topological) -> {
                var origin = file.topologicalNodes.get(topological);
                if (origin == null || !used.contains(topological) || own.topologicalNodes.containsKey(topological)) {
                    return;
                }
                var earlier = written.putIfAbsent(topological, origin);
                if (earlier != null) {
                    if (!Restorer.sameStatements(earlier.properties, origin.properties)) {
                        notes.item(Rule.B4, EntryKind.WARNING, "Two TPBD files have different values for one node. The converter uses the first file",
                                topological, null, null, null);
                    }
                    return;
                }
                var copy = origin.copy();
                BOUNDARY_VALUES.forEach(copy::remove);
                expect(topological);
                notes.fact(Rule.B4, EntryKind.MOVED, "A topological node of the boundary is in TP");
                finish(new ModelObject(copy.type, topological, true, copy.properties), out);
                if (!own.nodeOf.containsKey(node)) {
                    finish(new ModelObject("cim:ConnectivityNode", node, false).object(NODE_LINK, topological), out);
                }
            });
        }
        if (nodes != null) {
            nodes.links(own, object -> finish(object, out));
        }
    }
}
