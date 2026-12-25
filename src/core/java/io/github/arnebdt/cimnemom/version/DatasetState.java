package io.github.arnebdt.cimnemom.version;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphMapLink;
import org.apache.jena.sparql.core.DatasetGraphReadOnly;
import org.apache.jena.sparql.core.GraphView;
import org.apache.jena.sparql.core.Quad;

/** All graphs of a dataset at one commit. It never changes. A graph without triples does not exist. */
public final class DatasetState implements State {

    public static final DatasetState EMPTY = new DatasetState(Map.of());

    private final Map<Node, GraphState> graphs;

    private DatasetState(Map<Node, GraphState> graphs) {
        this.graphs = graphs;
    }

    /** Makes a state from complete graphs, one after the other. Thus similar graphs are not all in memory at the same time. */
    public static final class Builder {

        private final Map<Node, GraphState> graphs = new HashMap<>();

        /** Add a graph. The caller must not change it later. */
        public void add(Node name, Graph graph) {
            graphs.put(Changes.key(name), GraphState.of(graph));
        }

        public DatasetState build() {
            return new DatasetState(new HashMap<>(graphs));
        }
    }

    /**
     * All graphs, also the default graph. The keys are the names. States with the same content object for a name
     * have the same triples in this graph.
     */
    public Map<Node, Object> contents() {
        return Map.copyOf(graphs);
    }

    @Override
    public Set<Node> graphNames() {
        var names = new LinkedHashSet<>(graphs.keySet());
        names.remove(Quad.defaultGraphIRI);
        return names;
    }

    @Override
    public boolean contains(Node graph) {
        return graphs.containsKey(Changes.key(graph));
    }

    @Override
    public Graph graph(Node name) {
        return state(name).view();
    }

    @Override
    public long size(Node graph) {
        return state(graph).size();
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
    public DatasetState apply(Changes changes) {
        var next = new HashMap<>(graphs);
        var pool = new NodePool();
        changes.graphs().forEach((name, change) -> {
            var graph = state(name).apply(change, pool);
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

    /** The dataset for queries. Nobody can change it. */
    // [impl->dsn~default-graph~1]
    public DatasetGraph asDataset() {
        var dataset = new DatasetGraphMapLink(graph(Quad.defaultGraphIRI));
        graphNames().forEach(name -> dataset.addGraph(name, graph(name)));
        return new DatasetGraphReadOnly(dataset);
    }

    /** One graph with the triples of the selected graphs. */
    public Graph union(Collection<Node> names) {
        if (names.size() == 1) {
            return graph(names.iterator().next());
        }
        var selected = new DatasetGraphMapLink(GraphMemFactory.empty());
        names.forEach(name -> selected.addGraph(Quad.isDefaultGraph(name) ? Quad.defaultGraphNodeGenerated : name, graph(name)));
        return GraphView.createUnionGraph(selected);
    }
}
