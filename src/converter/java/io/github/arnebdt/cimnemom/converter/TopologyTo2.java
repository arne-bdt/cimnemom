package io.github.arnebdt.cimnemom.converter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/** TP from version 3.0 to 2.4.15. The topological nodes of the boundary go into the TPBD (rule B5). */
// [impl->dsn~conversion-topology~1]
final class TopologyTo2 extends Rules {
    private final Set<String> boundary;
    private final Set<String> boundaryTopological = new HashSet<>();
    private final Set<String> described = new HashSet<>();
    private final java.util.Map<String, String> replaced = new java.util.HashMap<>();

    TopologyTo2(FileIndex own, Dependencies dependencies, Options options, Recorder notes, boolean check) {
        super(own, CgmesVersion.V2_4_15, dependencies, options, notes, check);
        boundary = boundaryNodes();
    }

    @Override
    void start() {
        needEquipment();
        for (var node : boundary) {
            var mine = own.nodeOf.get(node);
            if (mine == null) {
                continue;
            }
            boundaryTopological.add(mine);
            var first = check ? mine : BoundaryTopologyTo2.topologicalNode(node, topologyFiles);
            if (!mine.equals(first)) {
                replaced.put(mine, first);
                notes.item(Rule.B5, EntryKind.CHANGED, "Two TP files have different nodes for one boundary point. Only one of them is in the output", mine,
                        null, mine, first);
            }
        }
        if (check) {
            return;
        }
        if (boundaryFiles.isEmpty() && own.nodeOf.keySet().stream().anyMatch(node -> !own.defines(node)
                && equipmentFiles.stream().noneMatch(file -> file.defines(node)))) {
            notes.fact(Rule.H15, EntryKind.WARNING, "No EQBD is given, but TP refers to connectivity nodes that are not in EQ. "
                    + "The topological nodes of the boundary stay in TP");
        }
        var missing = new ArrayList<String>();
        for (var file : equipmentFiles) {
            file.terminals.forEach((id, terminal) -> {
                if (terminal.type().equals("cim:Terminal") && node(id) == null) {
                    missing.add(id);
                }
            });
        }
        if (!missing.isEmpty()) {
            throw error(Rule.T1, missing.size() + " terminals have no topological node and no connectivity node with one, for example "
                    + String.join(", ", missing.subList(0, Math.min(3, missing.size()))));
        }
    }

    private String node(String id) {
        var node = own.terminalNodes.get(id);
        var point = connectivityNode(id);
        if (node == null && point != null) {
            node = own.nodeOf.get(point);
            if (node == null && !check && boundary.contains(point)) {
                return expect(BoundaryTopologyTo2.anyNode(point, topologyFiles, records, identifiers));
            }
        }
        return node == null ? null : replaced.getOrDefault(node, node);
    }

    private String connectivityNode(String terminal) {
        var found = terminal(terminal);
        return found == null ? null : found.node();
    }

    /** Tells where the topological node of a terminal comes from. */
    private void assumed(String terminal) {
        if (own.nodeOf.containsKey(connectivityNode(terminal))) {
            notes.fact(Rule.T1, EntryKind.ASSUMED, "The topological node of a terminal comes from its connectivity node");
        } else {
            notes.item(Rule.B5, EntryKind.ASSUMED, "TP contains no topological node for a terminal at a boundary point. The node is in the TPBD", terminal,
                    TOPOLOGICAL_NODE, null, node(terminal));
        }
    }

    @Override
    void object(ModelObject object, Consumer<ModelObject> out) {
        switch (object.type) {
            case "cim:ConnectivityNode" -> {
                var node = object.value(NODE_LINK);
                if (boundary.contains(object.id) || node != null && object.id.equals(Identifiers.derived(Rule.T3, node))) {
                    return;
                }
            }
            case "cim:TopologicalNode" -> {
                if (boundaryTopological.contains(object.id)) {
                    notes.fact(Rule.B5, EntryKind.MOVED, "A topological node of the boundary is in the TPBD");
                    return;
                }
            }
            case "cim:Terminal" -> {
                described.add(object.id);
                var node = node(object.id);
                if (!object.has(TOPOLOGICAL_NODE) && node != null) {
                    object.object(TOPOLOGICAL_NODE, node);
                    assumed(object.id);
                } else if (node != null && !node.equals(object.value(TOPOLOGICAL_NODE))) {
                    object.set(TOPOLOGICAL_NODE, node);
                }
            }
            default -> {
                // Only the mechanical rules apply.
            }
        }
        finish(object, out);
    }

    @Override
    void end(Consumer<ModelObject> out) {
        for (var file : equipmentFiles) {
            file.terminals.forEach((id, terminal) -> {
                if (terminal.type().equals("cim:Terminal") && !described.contains(id) && node(id) != null) {
                    assumed(id);
                    finish(new ModelObject("cim:Terminal", id, false).object(TOPOLOGICAL_NODE, node(id)), out);
                }
            });
        }
    }
}
