package io.github.arnebdt.cimnemom.version;

import java.util.HashSet;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;

/**
 * One version of one graph. It never changes after its construction, thus many threads can read it.
 *
 * <p>Versions share a large base graph and keep only their differences from it. When the differences
 * become large, the next version uses a different base graph. This can be the base graph of a similar graph,
 * for example of the same model for a different hour or in a different dataset.
 */
// [impl->dsn~immutable-states~3]
public final class GraphState {

    /** The length of the replay from the last complete copy of a graph in the database. */
    private record Replay(int versions, long changes) {
        private static final Replay NONE = new Replay(0, 0);
    }

    static final GraphState EMPTY = new GraphState(GraphContent.EMPTY, Replay.NONE);
    static final int MAX_DIFFERENCES_PART_OF_BASE = 3;
    private static final int VERSIONS_FOR_SNAPSHOT = 10;

    private final GraphContent content;
    private final Replay replay;
    private volatile boolean hasSnapshot;

    private GraphState(GraphContent content, Replay replay) {
        this.content = content;
        this.replay = replay;
    }

    /** A graph that the database contains as one content. */
    public static GraphState of(GraphContent content) {
        return new GraphState(content, Replay.NONE);
    }

    public GraphContent content() {
        return content;
    }

    /** Calculate the state after more changes. This makes only one graph, also for thousands of changes. */
    // [impl->dsn~old-states~3]
    GraphState replay(String series, Iterable<GraphChange> changes, NodePool pool) {
        var all = new GraphChange();
        var next = hasSnapshot ? Replay.NONE : replay;
        for (var change : changes) {
            next = new Replay(next.versions() + 1, next.changes() + change.size());
            change.deletions().forEach(all::delete);
            change.additions().forEach(all::add);
        }
        return next.versions() == 0 ? this : apply(series, all.effectiveOn(view()), next, pool);
    }

    /** The same content for a different dataset. The database has a complete copy of it. */
    // [impl->dsn~graph-copies~1]
    GraphState copied() {
        return of(content);
    }

    /** Test if a complete copy of this graph in the database saves sufficient time for a later replay. */
    // [impl->dsn~snapshots~2]
    boolean needsSnapshot() {
        return !hasSnapshot && (replay.versions() >= VERSIONS_FOR_SNAPSHOT
                || replay.changes() > Math.max(BaseGraphs.MIN_TRIPLES, size() / MAX_DIFFERENCES_PART_OF_BASE));
    }

    void hasSnapshotNow() {
        hasSnapshot = true;
    }

    boolean sharesBaseWith(GraphState other) {
        return content.root() == other.content.root();
    }

    /** Make an empty graph. Many threads can read it, but only if nobody changes it at the same time. */
    public static Graph newGraph() {
        return GraphContent.newGraph();
    }

    private static Graph copy(Graph graph) {
        var copy = newGraph();
        graph.find().forEachRemaining(copy::add);
        return copy;
    }

    Graph view() {
        return content.view();
    }

    int size() {
        return content.size();
    }

    /** Make the next version. The change must contain only effective additions and deletions. */
    GraphState apply(String series, GraphChange change, NodePool pool) {
        if (change.isEmpty()) {
            return this;
        }
        var last = hasSnapshot ? Replay.NONE : replay;
        return apply(series, change, size() == 0 ? Replay.NONE : new Replay(last.versions() + 1, last.changes() + change.size()), pool);
    }

    private GraphState apply(String series, GraphChange change, Replay next, NodePool pool) {
        if (GraphContent.needsNewBase(content.root(), content.differences() + change.additions().size() + change.deletions().size())) {
            if (size() == 0) {
                return new GraphState(GraphContent.of(series, change.additions(), pool), next);
            }
            var triples = new HashSet<Triple>();
            view().find().filterDrop(change.deletions()::contains).forEachRemaining(triples::add);
            triples.addAll(change.additions());
            return new GraphState(GraphContent.of(series, triples, pool), next);
        }
        var newAdditions = copy(content.additions());
        var newDeletions = copy(content.deletions());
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
        return new GraphState(GraphContent.relative(content.root(), newAdditions, newDeletions), next);
    }

    /** Find the changes that make this version equal to the other version. */
    GraphChange changesTo(GraphState other) {
        var change = new GraphChange();
        if (this == other) {
            return change;
        }
        if (sharesBaseWith(other)) {
            // A triple can be different only if one of the versions contains it in its differences.
            for (var graph : new Graph[] {content.additions(), content.deletions(), other.content.additions(), other.content.deletions()}) {
                graph.find().forEachRemaining(triple -> {
                    boolean before = view().contains(triple);
                    boolean after = other.view().contains(triple);
                    if (before && !after) {
                        change.deletions().add(triple);
                    } else if (after && !before) {
                        change.additions().add(triple);
                    }
                });
            }
            return change;
        }
        view().find().filterDrop(other.view()::contains).forEachRemaining(change.deletions()::add);
        other.view().find().filterDrop(view()::contains).forEachRemaining(change.additions()::add);
        return change;
    }
}
