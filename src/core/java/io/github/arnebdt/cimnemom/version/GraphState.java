package io.github.arnebdt.cimnemom.version;

import de.soptim.opencgmes.cimxml.graph.FastDeltaGraph;
import java.util.HashMap;
import java.util.List;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * One version of one graph. It never changes after its construction, thus many threads can read it.
 *
 * <p>Versions share a large base graph and keep only their differences from it. When the differences
 * become large, the next version uses a different base graph. This can be the base graph of a similar graph,
 * for example of the same model for a different hour or in a different dataset.
 */
// [impl->dsn~immutable-states~2]
public final class GraphState {

    static final GraphState EMPTY = new GraphState(newGraph(), newGraph(), newGraph());
    private static final int MAX_DIFFERENCES_PART_OF_BASE = 2;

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

    /** Make a state with the content of the graph. The caller must not change the graph later. */
    // [impl->dsn~similar-graphs~1]
    static GraphState of(Graph graph) {
        var similar = SimilarGraphs.find(graph).map(base -> relativeTo(base, graph));
        if (similar.isPresent() && !needsNewBase(similar.get().base, similar.get().differences())) {
            return similar.get();
        }
        SimilarGraphs.add(graph);
        return new GraphState(graph, newGraph(), newGraph());
    }

    private static GraphState relativeTo(Graph base, Graph content) {
        // The added triples use the nodes of the base graph if possible. Thus they need less memory.
        var nodes = new HashMap<Node, Node>();
        var deletions = newGraph();
        base.find().filterDrop(content::contains).forEachRemaining(triple -> {
            deletions.add(triple);
            for (var node : List.of(triple.getSubject(), triple.getPredicate(), triple.getObject())) {
                nodes.put(node, node);
            }
        });
        var additions = newGraph();
        content.find().filterDrop(base::contains).forEachRemaining(triple -> additions.add(Triple.create(
                nodes.computeIfAbsent(triple.getSubject(), node -> node),
                nodes.computeIfAbsent(triple.getPredicate(), node -> node),
                nodes.computeIfAbsent(triple.getObject(), node -> node))));
        return new GraphState(base, additions, deletions);
    }

    private static boolean needsNewBase(Graph base, int differences) {
        return differences > Math.max(SimilarGraphs.MIN_TRIPLES, base.size() / MAX_DIFFERENCES_PART_OF_BASE);
    }

    private int differences() {
        return additions.size() + deletions.size();
    }

    boolean sharesBaseWith(GraphState other) {
        return base == other.base;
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
        if (needsNewBase(base, differences() + change.additions().size() + change.deletions().size())) {
            var content = newGraph();
            view.find().filterDrop(change.deletions()::contains).forEachRemaining(content::add);
            change.additions().forEach(content::add);
            return of(content);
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
