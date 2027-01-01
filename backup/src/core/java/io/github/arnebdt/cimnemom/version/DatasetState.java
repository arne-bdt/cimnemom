package io.github.arnebdt.cimnemom.version;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphMapLink;
import org.apache.jena.sparql.core.Quad;

/** All graphs of a dataset at one commit. It never changes. A graph without triples does not exist. */
public final class DatasetState implements State {

    public static final DatasetState EMPTY = new DatasetState(Map.of());

    private final Map<Node, GraphState> graphs;

    private DatasetState(Map<Node, GraphState> graphs) {
        this.graphs = graphs;
    }

    /** Makes a state from an earlier state and the changes after it. Many threads can use it at the same time. */
    // [impl->dsn~old-states~3]
    public static final class Replay {

        private final ConcurrentHashMap<Node, GraphState> graphs;

        public Replay(DatasetState start) {
            graphs = new ConcurrentHashMap<>(start.graphs);
        }

        /** Tell if the state contains a graph now. */
        public boolean contains(Node name) {
            return graphs.containsKey(Changes.key(name));
        }

        /**
         * Calculate one graph.
         *
         * @param complete a complete graph that replaces the graph of the earlier state, or null
         * @param changes  the changes after the complete graph or after the earlier state
         */
        public void add(Node name, GraphState complete, Iterable<GraphChange> changes) {
            var key = Changes.key(name);
            var start = complete != null ? complete : graphs.getOrDefault(key, GraphState.EMPTY);
            var state = start.replay(BaseGraphs.series(key), changes, new NodePool());
            if (state.size() == 0) {
                graphs.remove(key);
            } else {
                graphs.put(key, state);
            }
        }

        public DatasetState build() {
            return new DatasetState(new HashMap<>(graphs));
        }
    }

    /** Forget information about graphs that are not in memory now. */
    public static void clean() {
        BaseGraphs.clean();
    }

    /** Tell if a search could not get a graph from the database. A new calculation of the state is then necessary. */
    // [impl->dsn~graph-files~3]
    public boolean isMissingGraph() {
        return graphs.values().stream().anyMatch(graph -> graph.content().isMissing());
    }

    /** Test if the database must get a complete copy of a graph. */
    public boolean needsSnapshot(Node name) {
        return state(name).needsSnapshot();
    }

    /** Record that the database has a complete copy of a graph. */
    public void hasSnapshotNow(Node name) {
        state(name).hasSnapshotNow();
    }

    /** The names of all graphs, also of the default graph. */
    public Set<Node> names() {
        return Set.copyOf(graphs.keySet());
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

    public GraphState state(Node name) {
        return graphs.getOrDefault(Changes.key(name), GraphState.EMPTY);
    }

    /** Remove the changes that have no effect on this state. */
    public Changes effective(Changes changes) {
        return changes.effective((name, change) -> change.resultFrom(state(name).content()).isPresent() ? change : change.effectiveOn(graph(name)));
    }

    /** Make the state after the changes. */
    public DatasetState with(Changes changes) {
        return apply(effective(changes));
    }

    /** Make the state after the changes. The changes must be effective. */
    public DatasetState apply(Changes changes) {
        var next = new ConcurrentHashMap<>(graphs);
        Consumer<Node> work = name -> {
            // The content of a new graph can exist already.
            var graph = changes.content(name).filter(content -> !contains(name)).map(GraphState::of)
                    .orElseGet(() -> state(name).apply(BaseGraphs.series(name), changes.graphs().get(name), new NodePool()));
            if (graph.size() == 0) {
                next.remove(name);
            } else {
                next.put(name, graph);
            }
        };
        if (changes.isLarge()) {
            GraphTasks.forEachSeries(changes.graphs().keySet(), 1, names -> work.accept(names.getFirst()));
        } else {
            changes.graphs().keySet().forEach(work);
        }
        return new DatasetState(new HashMap<>(next));
    }

    /**
     * Find the changes that made a new large content from an existing graph.
     *
     * @param before  the state before the changes. This state is the result.
     * @param smallest the minimum number of the triples of the new content
     */
    // [impl->dsn~replaced-graphs~1]
    public Map<Node, Replacement> replacements(DatasetState before, Changes changes, int smallest) {
        var result = new HashMap<Node, Replacement>();
        changes.graphs().forEach((name, change) -> {
            var known = change.replacement();
            var after = state(name);
            if (known.isPresent()) {
                result.put(name, known.get());
            } else if (before.contains(name) && after.size() >= smallest && after.content().isComplete()) {
                var replacement = Replacement.of(before.state(name).content(), after.content(), change.additions().size(), change.deletions().size());
                after.comesFrom(replacement);
                result.put(name, replacement);
            }
        });
        return result;
    }

    /** Make the state with graphs from other states. The states share the graphs, thus this needs almost no memory. */
    // [impl->dsn~graph-copies~2]
    public DatasetState withCopies(Map<Node, DatasetState> sources) {
        var next = new HashMap<>(graphs);
        sources.forEach((name, source) -> next.put(name, source.state(name).copied()));
        return new DatasetState(next);
    }

    /** Find the changes that make this state equal to the other state. */
    public Changes changesTo(DatasetState other) {
        return changesTo(other, name -> true);
    }

    /** Find the changes in some of the graphs. */
    public Changes changesTo(DatasetState other, Predicate<Node> filter) {
        var changes = new Changes();
        var names = new LinkedHashSet<>(graphs.keySet());
        names.addAll(other.graphs.keySet());
        names.removeIf(filter.negate());
        for (var name : names) {
            if (!contains(name)) {
                changes.adopt(name, other.state(name).content());
                continue;
            }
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
        return new ReadOnlyDataset(dataset);
    }
}
