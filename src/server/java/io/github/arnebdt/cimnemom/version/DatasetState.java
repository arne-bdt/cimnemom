package io.github.arnebdt.cimnemom.version;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphMapLink;
import org.apache.jena.sparql.core.DatasetGraphReadOnly;
import org.apache.jena.sparql.core.GraphView;
import org.apache.jena.sparql.core.Quad;

/** All graphs of a dataset at one commit. It never changes. A graph without triples does not exist. */
public final class DatasetState {

    static final DatasetState EMPTY = new DatasetState(Map.of());

    private final Map<Node, GraphState> graphs;

    private DatasetState(Map<Node, GraphState> graphs) {
        this.graphs = graphs;
    }

    /** The names of the named graphs. */
    public Set<Node> graphNames() {
        var names = new LinkedHashSet<>(graphs.keySet());
        names.remove(Quad.defaultGraphIRI);
        return names;
    }

    public boolean contains(Node graph) {
        return graphs.containsKey(Changes.key(graph));
    }

    /** Read a graph. The caller must not change it. */
    public Graph graph(Node name) {
        return state(name).view();
    }

    public long size() {
        return graphs.values().stream().mapToLong(GraphState::size).sum();
    }

    private GraphState state(Node name) {
        return graphs.getOrDefault(Changes.key(name), GraphState.EMPTY);
    }

    /** Remove the changes that have no effect on this state. */
    public Changes effective(Changes changes) {
        var effective = new Changes();
        changes.graphs().forEach((name, change) -> {
            var kept = change.effectiveOn(graph(name));
            if (!kept.isEmpty()) {
                effective.graphs().put(name, kept);
            }
        });
        return effective;
    }

    /** Make the state after the changes. */
    public DatasetState with(Changes changes) {
        return apply(effective(changes));
    }

    /** Make the state after the changes. The changes must be effective. */
    DatasetState apply(Changes changes) {
        var next = new HashMap<>(graphs);
        changes.graphs().forEach((name, change) -> {
            var graph = state(name).apply(change);
            if (graph.size() == 0) {
                next.remove(name);
            } else {
                next.put(name, graph);
            }
        });
        return new DatasetState(next);
    }

    /** Find the changes that make this state equal to the other state. */
    public Changes changesTo(DatasetState other) {
        var changes = new Changes();
        var names = new LinkedHashSet<>(graphs.keySet());
        names.addAll(other.graphs.keySet());
        for (var name : names) {
            var change = state(name).changesTo(other.state(name));
            if (!change.isEmpty()) {
                changes.graphs().put(name, change);
            }
        }
        return changes;
    }

    /** The dataset with its own default graph. */
    public DatasetGraph asDataset() {
        return withDefaultGraph(graph(Quad.defaultGraphIRI));
    }

    /** The dataset for queries. Its default graph contains the triples of all graphs. */
    // [impl->dsn~union-default-graph~1]
    public DatasetGraph asQueryDataset() {
        var names = graphNames();
        if (names.isEmpty()) {
            return asDataset();
        }
        if (names.size() == 1 && !contains(Quad.defaultGraphIRI)) {
            return withDefaultGraph(graph(names.iterator().next()));
        }
        var all = new DatasetGraphMapLink(graph(Quad.defaultGraphIRI));
        names.forEach(name -> all.addGraph(name, graph(name)));
        if (contains(Quad.defaultGraphIRI)) {
            all.addGraph(Quad.defaultGraphNodeGenerated, graph(Quad.defaultGraphIRI));
        }
        return withDefaultGraph(GraphView.createUnionGraph(all));
    }

    private DatasetGraph withDefaultGraph(Graph defaultGraph) {
        var dataset = new DatasetGraphMapLink(defaultGraph);
        graphNames().forEach(name -> dataset.addGraph(name, graph(name)));
        return new DatasetGraphReadOnly(dataset);
    }
}
