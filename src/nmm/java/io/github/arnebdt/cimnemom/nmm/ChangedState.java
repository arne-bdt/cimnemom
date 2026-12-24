package io.github.arnebdt.cimnemom.nmm;

import de.soptim.opencgmes.cimxml.graph.FastDeltaGraph;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.State;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;

/** A state with changes that are not in the store. */
final class ChangedState implements State {

    private final State start;
    private final Map<Node, Graph> changed = new HashMap<>();

    ChangedState(State start) {
        this.start = start;
    }

    void apply(Changes changes) {
        changes.graphs().forEach((name, change) -> {
            var graph = changed.computeIfAbsent(name, n -> new FastDeltaGraph(start.graph(n)));
            change.deletions().forEach(graph::delete);
            change.additions().forEach(graph::add);
        });
    }

    /** All changes together. */
    Changes changes() {
        var changes = new Changes();
        changed.forEach((name, graph) -> {
            var change = Changes.replace(start, name, graph).in(name);
            if (!change.isEmpty()) {
                changes.graphs().put(name, change);
            }
        });
        return changes;
    }

    @Override
    public Set<Node> graphNames() {
        var names = new LinkedHashSet<>(start.graphNames());
        changed.forEach((name, graph) -> {
            if (graph.isEmpty()) {
                names.remove(name);
            } else {
                names.add(name);
            }
        });
        return names;
    }

    @Override
    public Graph graph(Node name) {
        var graph = changed.get(name);
        return graph == null ? start.graph(name) : graph;
    }

    @Override
    public long size(Node graph) {
        return changed.containsKey(graph) ? changed.get(graph).size() : start.size(graph);
    }
}
