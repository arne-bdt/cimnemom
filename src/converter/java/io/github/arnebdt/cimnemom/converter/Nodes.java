package io.github.arnebdt.cimnemom.converter;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** The connectivity nodes for an export of a bus-branch grid to others (rule T3). */
// [impl->dsn~conversion-nodes~1]
final class Nodes {
    private final Rules rules;
    /** The connectivity node of the boundary for each topological node of the boundary. */
    private final Map<String, String> boundary = new HashMap<>();
    /** The topological nodes that need a new connectivity node. */
    final Set<String> used = new LinkedHashSet<>();

    Nodes(Rules rules) {
        this.rules = rules;
        for (var files : java.util.List.of(rules.boundaryFiles, rules.boundaryTopologyFiles, rules.topologyFiles)) {
            for (var file : files) {
                file.nodeOf.forEach((node, topological) -> {
                    if (file.kind != ModelKind.TP || rules.boundaryFiles.stream().anyMatch(bd -> bd.boundaryNodes.containsKey(node))) {
                        boundary.putIfAbsent(topological, node);
                    }
                });
            }
        }
    }

    /** Finds the topological nodes of all terminals that have no connectivity node. */
    void findUsed() {
        for (var equipment : rules.equipmentFiles) {
            equipment.terminals.forEach((id, terminal) -> {
                var node = terminal.node() == null ? topologicalNode(id) : null;
                if (node != null && !boundary.containsKey(node)) {
                    used.add(node);
                }
            });
        }
    }

    String topologicalNode(String terminal) {
        for (var topology : rules.topologyFiles) {
            var node = topology.terminalNodes.get(terminal);
            if (node != null) {
                return node;
            }
        }
        return null;
    }

    /** Gives a terminal its connectivity node. */
    void terminal(ModelObject terminal) {
        if (terminal.has(Rules.NODE) || !terminal.type.equals("cim:Terminal")) {
            return;
        }
        var node = topologicalNode(terminal.id);
        if (node == null) {
            rules.notes.item(Rule.T3, EntryKind.MISSING, "The terminal has no topological node, and thus it gets no connectivity node",
                    terminal.id, null, null, null);
            return;
        }
        var existing = boundary.get(node);
        terminal.object(Rules.NODE, existing != null ? existing : rules.expect(Identifiers.derived(Rule.T3, node)));
    }

    /** @return the new connectivity node for EQ, or null if no file contains the topological node */
    ModelObject equipmentNode(String topological) {
        for (var topology : rules.topologyFiles) {
            var origin = topology.topologicalNodes.get(topological);
            if (origin != null) {
                rules.notes.fact(Rule.T3, EntryKind.ADDED, "A connectivity node for a topological node");
                var name = origin.value(Rules.NAME);
                return rules.create("cim:ConnectivityNode", Rule.T3, topological).text(Rules.NAME, name == null ? topological : name)
                        .object("cim:ConnectivityNode.ConnectivityNodeContainer", origin.value("cim:TopologicalNode.ConnectivityNodeContainer"));
            }
        }
        rules.notes.item(Rule.T3, EntryKind.MISSING, "No file contains the topological node, and thus it gets no connectivity node",
                topological, null, null, null);
        return null;
    }

    /** Writes the links between the new nodes and the topological nodes for TP. */
    void links(FileIndex topology, java.util.function.Consumer<ModelObject> out) {
        for (var id : used) {
            if (topology.topologicalNodes.containsKey(id)) {
                rules.notes.fact(Rule.T3, EntryKind.ADDED, "A link between a new connectivity node and its topological node");
                out.accept(new ModelObject("cim:ConnectivityNode", rules.expect(Identifiers.derived(Rule.T3, id)), false).object(Rules.NODE_LINK, id));
            }
        }
    }
}
