package io.github.arnebdt.cimnemom.nmm.store;

import io.github.arnebdt.cimnemom.version.State;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.sparql.core.Quad;

/** The state of a commit in the store. It gets each graph when somebody reads it. One thread can use it. */
public final class RemoteState implements State {

    private final StoreClient store;
    private final String dataset;
    private final UUID commit;
    private final Map<Node, Long> sizes;
    private final Map<Node, Graph> graphs = new HashMap<>();

    public RemoteState(StoreClient store, String dataset, UUID commit) {
        this.store = store;
        this.dataset = dataset;
        this.commit = commit;
        this.sizes = store.graphs(dataset, commit);
    }

    public String dataset() {
        return dataset;
    }

    public UUID commit() {
        return commit;
    }

    @Override
    public Set<Node> graphNames() {
        var names = new LinkedHashSet<>(sizes.keySet());
        names.remove(Quad.defaultGraphIRI);
        return names;
    }

    @Override
    public Graph graph(Node name) {
        return sizes.containsKey(name) ? graphs.computeIfAbsent(name, n -> store.graph(dataset, commit, n)) : GraphMemFactory.empty();
    }

    @Override
    public long size(Node graph) {
        return sizes.getOrDefault(graph, 0L);
    }
}
