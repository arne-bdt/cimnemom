package io.github.arnebdt.cimnemom.version;

import de.soptim.opencgmes.cimxml.graph.FastDeltaGraph;
import java.util.HashSet;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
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

    static final GraphState EMPTY = new GraphState(newGraph(), newGraph(), newGraph(), Replay.NONE);
    private static final int MAX_DIFFERENCES_PART_OF_BASE = 3;
    private static final int VERSIONS_FOR_SNAPSHOT = 10;

    private final Graph base;
    private final Graph additions;
    private final Graph deletions;
    private final Graph view;
    private final Replay replay;
    private volatile boolean hasSnapshot;

    private GraphState(Graph base, Graph additions, Graph deletions, Replay replay) {
        this.replay = replay;
        this.base = base;
        this.additions = additions;
        this.deletions = deletions;
        this.view = additions.isEmpty() && deletions.isEmpty() ? base : new FastDeltaGraph(base, additions, deletions);
    }

    /**
     * Make a state with this content. If there is a similar base graph, the method does not make a complete graph. This is much
     * faster.
     */
    // [impl->dsn~similar-graphs~2]
    private static GraphState of(String series, Set<Triple> content, Replay replay, NodePool pool) {
        var similar = BaseGraphs.find(series, content).map(base -> relativeTo(base, content, replay));
        if (similar.isPresent() && !needsNewBase(similar.get().base, similar.get().differences())) {
            return similar.get();
        }
        var graph = newGraph();
        content.forEach(triple -> graph.add(pool.share(triple)));
        BaseGraphs.add(series, graph);
        return new GraphState(graph, newGraph(), newGraph(), replay);
    }

    private static GraphState relativeTo(Graph base, Set<Triple> content, Replay replay) {
        // The added triples use the nodes of the base graph if possible. Thus they need less memory.
        var pool = new NodePool();
        var deletions = newGraph();
        base.find().filterDrop(content::contains).forEachRemaining(triple -> {
            deletions.add(pool.share(triple));
        });
        var additions = newGraph();
        content.stream().filter(triple -> !base.contains(triple)).forEach(triple -> additions.add(pool.share(triple)));
        return new GraphState(base, additions, deletions, replay);
    }

    static boolean needsNewBase(Graph base, int differences) {
        return differences > Math.max(BaseGraphs.MIN_TRIPLES, base.size() / MAX_DIFFERENCES_PART_OF_BASE);
    }

    private int differences() {
        return additions.size() + deletions.size();
    }

    /**
     * Calculate a state from a complete graph and all changes after it. This makes only one graph, also for thousands of changes.
     *
     * @param content a complete graph, or an empty set if the changes start with the first triples. The method changes it.
     */
    // [impl->dsn~old-states~3]
    static GraphState replay(String series, Set<Triple> content, Iterable<GraphChange> changes, NodePool pool) {
        var replay = Replay.NONE;
        for (var change : changes) {
            replay = content.isEmpty() ? Replay.NONE : new Replay(replay.versions() + 1, replay.changes() + change.size());
            change.deletions().forEach(content::remove);
            content.addAll(change.additions());
        }
        return of(series, content, replay, pool);
    }

    /** The changes after this state, as one step. */
    GraphState replay(String series, Iterable<GraphChange> changes, NodePool pool) {
        var all = new GraphChange();
        var next = hasSnapshot ? Replay.NONE : replay;
        for (var change : changes) {
            next = new Replay(next.versions() + 1, next.changes() + change.size());
            change.deletions().forEach(all::delete);
            change.additions().forEach(all::add);
        }
        return apply(series, all.effectiveOn(view), next, pool);
    }

    /** The same content for a different dataset. The database has a complete copy of it. */
    // [impl->dsn~graph-copies~1]
    GraphState copied() {
        return new GraphState(base, additions, deletions, Replay.NONE);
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
        return base == other.base;
    }

    /** Make an empty graph. Many threads can read it, but only if nobody changes it at the same time. */
    public static Graph newGraph() {
        return GraphMemFactory.createDefaultGraphSameTerm();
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
    GraphState apply(String series, GraphChange change, NodePool pool) {
        if (change.isEmpty()) {
            return this;
        }
        var last = hasSnapshot ? Replay.NONE : replay;
        return apply(series, change, size() == 0 ? Replay.NONE : new Replay(last.versions() + 1, last.changes() + change.size()), pool);
    }

    private GraphState apply(String series, GraphChange change, Replay next, NodePool pool) {
        if (needsNewBase(base, differences() + change.additions().size() + change.deletions().size())) {
            if (size() == 0) {
                return of(series, change.additions(), next, pool);
            }
            var content = new HashSet<Triple>();
            view.find().filterDrop(change.deletions()::contains).forEachRemaining(content::add);
            content.addAll(change.additions());
            return of(series, content, next, pool);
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
        return new GraphState(base, newAdditions, newDeletions, next);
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
