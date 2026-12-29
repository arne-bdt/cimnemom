package io.github.arnebdt.cimnemom.converter;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The objects that the conversion of EQ, TP or the boundary removes or replaces. The files with results refer to them, but
 * these files cannot see the conversion of the other ones (rule S1).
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
