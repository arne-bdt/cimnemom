package io.github.arnebdt.cimnemom.converter;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The objects that the conversion of EQ, TP or the boundary removes or replaces. The files with results refer to them, but
 * these files cannot see the conversion of the other ones (rules S1, Y4 and C5).
 */
// [impl->dsn~conversion-results~1]
final class References {
    /** The new object for each replaced one. The value is null for an object that has no place in the target version. */
    private final Map<String, String> changed = new HashMap<>();
    /** The nodes that take the place of a different one. */
    private final Set<String> merged = new HashSet<>();

    References(Rules rules) {
        // For the way back, the other files are the source files, and no rule changed them.
        if (rules.check) {
            return;
        }
        if (rules.target == CgmesVersion.V3_0) {
            unusedNodes(rules);
        } else {
            mergedNodes(rules);
            if (rules.own.kind.isPicture()) {
                madeObjects(rules);
            }
        }
        for (var files : java.util.List.of(rules.equipmentFiles, rules.boundaryFiles)) {
            files.forEach(file -> file.oneVersion.forEach(id -> changed.putIfAbsent(id, null)));
        }
    }

    /** The rule B4: only the nodes of the boundary that a grid uses go into TP. */
    private void unusedNodes(Rules rules) {
        if (rules.topologyFiles.isEmpty()) {
            return;
        }
        for (var file : rules.boundaryTopologyFiles) {
            var unused = new HashSet<>(file.topologicalNodes.keySet());
            for (var topology : rules.topologyFiles) {
                topology.terminalNodes.values().forEach(unused::remove);
                unused.removeAll(topology.topologicalNodes.keySet());
            }
            unused.forEach(node -> changed.put(node, null));
            if (rules.own.kind.isPicture()) {
                // The boundary point itself is in the output, and a picture can show it.
                file.nodeOf.forEach((point, node) -> {
                    if (unused.contains(node)) {
                        changed.put(node, point);
                    }
                });
            }
        }
    }

    /** The rules T3, T6 and B1: a picture of version 3.0 can show objects that only a rule made. */
    private void madeObjects(Rules rules) {
        for (var topology : rules.topologyFiles) {
            topology.nodeOf.forEach((node, topological) -> {
                if (node.equals(Identifiers.derived(Rule.T3, topological))) {
                    changed.put(node, topological);
                }
            });
        }
        for (var file : rules.equipmentFiles) {
            file.equipment.forEach((id, equipment) -> {
                if (equipment.type().equals("cim:ACLineSegment") && Identifiers.derived(Rule.T6, id).equals(equipment.container())) {
                    changed.put(equipment.container(), id);
                }
            });
        }
        for (var file : rules.boundaryFiles) {
            file.boundaryPoints.forEach((node, point) -> changed.put(point.id, node));
        }
    }

    /** The rule B5: a boundary point has only one topological node. */
    private void mergedNodes(Rules rules) {
        for (var point : rules.boundaryNodes()) {
            var first = BoundaryTopologyTo2.topologicalNode(point, rules.topologyFiles);
            for (var topology : rules.topologyFiles) {
                var node = topology.nodeOf.get(point);
                if (node != null && !node.equals(first)) {
                    changed.put(node, first);
                    merged.add(first);
                }
            }
        }
    }

    /** @return true if the output has a different object, or none */
    boolean isChanged(String id) {
        return changed.containsKey(id);
    }

    /** @return the object of the output, or null */
    String target(String id) {
        return changed.containsKey(id) ? changed.get(id) : id;
    }

    boolean isMerged(String node) {
        return merged.contains(node);
    }
}
