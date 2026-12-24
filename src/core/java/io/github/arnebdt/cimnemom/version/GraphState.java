package io.github.arnebdt.cimnemom.version;

import de.soptim.opencgmes.cimxml.graph.FastDeltaGraph;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;

/**
 * One version of one graph. It never changes after its construction, thus many threads can read it.
 *
 * <p>Versions share a large base graph and keep only their differences from it. When the differences
 * become large, the next version gets its own base graph.
 */
// [impl->dsn~immutable-states~1]
public final class GraphState {

    static final GraphState EMPTY = new GraphState(newGraph(), newGraph(), newGraph());
    private static final int MIN_DIFFERENCES_FOR_NEW_BASE = 10_000;
    private static final int MAX_DIFFERENCES_PART_OF_BASE = 5;

    private final Graph base;
    private final Graph additions;
    private final Graph deletions;
    private final Graph view;

    private GraphState(Graph base, Graph additions, Graph deletions) {
        this.base = base;
        this.additions = additions;
        this.deletions = deletions;
        this.view = additions.isEmpty() && deletions.isEmpty() ? base : new FastDeltaGraph(base, additions, deletions);
    }

    static GraphState of(Graph graph) {
        return new GraphState(copy(graph), newGraph(), newGraph());
    }

    /** Make an empty graph for a large number of triples. */
    public static Graph newGraph() {
        return GraphMemFactory.createGraphMemRoaring();
    }

    private static Graph copy(Graph graph) {
        var copy = newGraph();
        graph.find().forEachRemaining(copy::add);
        return copy;
    }

    Graph view() {
        return view;
    }

    int size() {
        return base.size() + additions.size() - deletions.size();
    }

    /** Make the next version. The change must contain only effective additions and deletions. */
    GraphState apply(GraphChange change) {
        if (change.isEmpty()) {
            return this;
        }
        int differences = additions.size() + deletions.size() + change.additions().size() + change.deletions().size();
        if (differences > Math.max(MIN_DIFFERENCES_FOR_NEW_BASE, base.size() / MAX_DIFFERENCES_PART_OF_BASE)) {
            var newBase = newGraph();
            view.find().filterDrop(change.deletions()::contains).forEachRemaining(newBase::add);
            change.additions().forEach(newBase::add);
            return new GraphState(newBase, newGraph(), newGraph());
        }
        var newAdditions = copy(additions);
        var newDeletions = copy(deletions);
        for (var triple : change.deletions()) {
            if (newAdditions.contains(triple)) {
                newAdditions.delete(triple);
            } else {
                newDeletions.add(triple);
            }
        }
        for (var triple : change.additions()) {
            if (newDeletions.contains(triple)) {
                newDeletions.delete(triple);
            } else {
                newAdditions.add(triple);
            }
        }
        return new GraphState(base, newAdditions, newDeletions);
    }

    /** Find the changes that make this version equal to the other version. */
    GraphChange changesTo(GraphState other) {
        var change = new GraphChange();
        if (this == other) {
            return change;
        }
        if (base == other.base) {
            // A triple can be different only if one of the versions contains it in its differences.
            for (var graph : new Graph[] {additions, deletions, other.additions, other.deletions}) {
                graph.find().forEachRemaining(triple -> {
                    boolean before = view.contains(triple);
                    boolean after = other.view.contains(triple);
                    if (before && !after) {
                        change.deletions().add(triple);
                    } else if (after && !before) {
                        change.additions().add(triple);
                    }
                });
            }
            return change;
        }
        view.find().filterDrop(other.view::contains).forEachRemaining(change.deletions()::add);
        other.view.find().filterDrop(view::contains).forEachRemaining(change.additions()::add);
        return change;
    }
}
