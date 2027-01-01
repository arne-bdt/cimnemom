package io.github.arnebdt.cimnemom.version;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.mem.GraphMemFast;
import org.apache.jena.util.iterator.ExtendedIterator;
import org.apache.jena.util.iterator.WrappedIterator;

/**
 * A graph that consists of a complete graph and one change. Nobody can change it. The change of such a graph gives a graph with the same
 * complete graph, thus a long chain of changes needs only one complete graph.
 */
// [impl->dsn~import-differences~1]
public final class ChangedGraph extends GraphBase {

    private final Graph full;
    private final GraphChange change;

    private ChangedGraph(Graph full, GraphChange change) {
        this.full = full;
        this.change = change;
    }

    /**
     * Make the graph after a change.
     *
     * @param change the graph must contain all its deletions and none of its additions
     */
    public static Graph of(Graph graph, GraphChange change) {
        var all = change(graph).then(change);
        return all.isEmpty() ? full(graph) : new ChangedGraph(full(graph), all);
    }

    private static Graph full(Graph graph) {
        return graph instanceof ChangedGraph changed ? changed.full : graph;
    }

    private static GraphChange change(Graph graph) {
        return graph instanceof ChangedGraph changed ? changed.change : new GraphChange();
    }

    /** Find the change that makes one graph equal to the other one. If they have the same complete graph, the method does not read it. */
    static GraphChange between(Graph graph, Graph other) {
        if (full(graph) == full(other)) {
            return change(graph).opposite().then(change(other));
        }
        var result = new GraphChange();
        graph.find().filterDrop(other::contains).forEachRemaining(result.deletions()::add);
        other.find().filterDrop(graph::contains).forEachRemaining(result.additions()::add);
        return result;
    }

    /** The same graph without a relation to a different graph. */
    static Graph complete(Graph graph) {
        if (!(graph instanceof ChangedGraph changed)) {
            return graph;
        }
        Graph copy;
        if (changed.full instanceof GraphMemFast fast) {
            // This is much faster than an addition of each triple.
            copy = fast.copy();
        } else {
            copy = GraphContent.newGraph();
            changed.full.find().forEachRemaining(copy::add);
        }
        changed.change.deletions().forEach(copy::delete);
        changed.change.additions().forEach(copy::add);
        return copy;
    }

    @Override
    protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
        return full.find(pattern).filterDrop(change.deletions()::contains)
                .andThen(WrappedIterator.create(change.additions().iterator()).filterKeep(pattern::matches));
    }

    @Override
    protected boolean graphBaseContains(Triple triple) {
        return triple.isConcrete() ? change.additions().contains(triple) || full.contains(triple) && !change.deletions().contains(triple)
                : graphBaseFind(triple).hasNext();
    }

    @Override
    protected int graphBaseSize() {
        return full.size() + change.additions().size() - change.deletions().size();
    }
}
