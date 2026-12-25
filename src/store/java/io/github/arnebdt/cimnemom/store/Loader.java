package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.store.log.EventLog;
import io.github.arnebdt.cimnemom.store.log.EventLog.Stored;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import io.github.arnebdt.cimnemom.version.Vocabulary;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.core.Quad;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Calculates a state from the snapshots and the changes in the database. */
// [impl->dsn~old-states~3]
final class Loader {

    private static final Logger LOG = LoggerFactory.getLogger(Loader.class);
    private static final int GRAPHS_IN_ONE_READ = 8;
    private static final int COMMITS_IN_ONE_READ = 50;
    /** The work for one graph: the commit of its snapshot, or null, and the later commits that changed it. */
    private static final class Plan {
        private final Deque<UUID> commits = new ArrayDeque<>();
        private UUID snapshot;
    }

    private final EventLog log;
    private final String vocabulary;

    /** @param vocabulary the start of the names of the graphs with schemas */
    Loader(EventLog log, String vocabulary) {
        this.log = log;
        this.vocabulary = vocabulary;
    }

    /**
     * Calculate a state.
     *
     * @param start   an earlier state, or an empty state
     * @param commits the commits after the earlier state, from new to old
     */
    DatasetState load(DatasetState start, List<Commit> commits) {
        try {
            return load(start, commits, log.snapshots());
        } catch (RuntimeException e) {
            // For example, a cleanup deleted a snapshot a moment ago. The changes are always sufficient.
            LOG.warn("The server could not use the snapshots. It now uses all changes.", e);
            return load(start, commits, Map.of());
        }
    }

    private DatasetState load(DatasetState start, List<Commit> commits, Map<UUID, Set<Node>> snapshots) {
        var plans = plans(commits, snapshots);
        var replay = new DatasetState.Replay(start);
        // The names of the schemas must be known before the server reads the graphs that use them.
        var schemas = plans.keySet().stream().filter(this::isVocabulary).toList();
        GraphTasks.parts(schemas, GRAPHS_IN_ONE_READ).forEach(part -> load(part, plans, replay));
        var state = replay.build();
        schemas.forEach(name -> Vocabulary.add(state.graph(name)));

        var others = plans.keySet().stream().filter(name -> !isVocabulary(name)).toList();
        GraphTasks.forEachSeries(others, GRAPHS_IN_ONE_READ, part -> load(part, plans, replay));
        return replay.build();
    }

    /**
     * Find a complete copy of graphs in the database. If the database has none, write a snapshot.
     *
     * @param state   the state that contains the graphs
     * @param commits all commits up to this state, from new to old
     */
    // [impl->dsn~graph-copies~1]
    Map<Node, Stored> stored(DatasetState state, List<Commit> commits, Collection<Node> names) {
        var plans = plans(commits, log.snapshots());
        var stored = new ConcurrentHashMap<Node, Stored>();
        GraphTasks.forEach(names, name -> {
            var plan = plans.get(name);
            if (plan.snapshot != null && plan.commits.isEmpty()) {
                stored.put(name, new Stored(log, plan.snapshot, true));
            } else if (plan.snapshot == null && plan.commits.size() == 1) {
                stored.put(name, new Stored(log, plan.commits.getFirst(), false));
            } else {
                var last = plan.commits.getLast();
                log.writeSnapshot(last, name, state.state(name));
                state.hasSnapshotNow(name);
                stored.put(name, new Stored(log, last, true));
            }
        });
        return stored;
    }

    boolean isVocabulary(Node name) {
        return !vocabulary.isEmpty() && name.toString().startsWith(vocabulary);
    }

    private static Map<Node, Plan> plans(List<Commit> commits, Map<UUID, Set<Node>> snapshots) {
        var plans = new HashMap<Node, Plan>();
        for (var commit : commits) {
            var saved = snapshots.getOrDefault(commit.id(), Set.of());
            var names = new LinkedHashSet<>(saved);
            commit.graphs().forEach(name -> names.add(name.equals(Commit.DEFAULT_GRAPH) ? Quad.defaultGraphIRI : NodeFactory.createURI(name)));
            for (var name : names) {
                var plan = plans.computeIfAbsent(name, key -> new Plan());
                if (plan.snapshot == null) {
                    if (saved.contains(name)) {
                        plan.snapshot = commit.id();
                    } else {
                        plan.commits.addFirst(commit.id());
                    }
                }
            }
        }
        return plans;
    }

    private void load(List<Node> part, Map<Node, Plan> plans, DatasetState.Replay replay) {
        var stored = new HashMap<Node, Stored>();
        for (var name : part) {
            var plan = plans.get(name);
            if (plan.snapshot != null) {
                stored.put(name, new Stored(log, plan.snapshot, true));
            } else if (!replay.contains(name)) {
                // The first commit of a graph added all its triples.
                stored.put(name, new Stored(log, plan.commits.removeFirst(), false));
            }
        }
        var graphs = log.graphs(stored);
        var few = part.stream().filter(name -> plans.get(name).commits.size() <= COMMITS_IN_ONE_READ)
                .collect(Collectors.toMap(name -> name, name -> List.copyOf(plans.get(name).commits)));
        var changes = log.changes(few);
        for (var name : part) {
            if (stored.containsKey(name) && !graphs.containsKey(name)) {
                throw new IllegalStateException("The graph " + name + " at the commit " + stored.get(name).commit() + " is missing.");
            }
            replay.add(name, graphs.get(name), few.containsKey(name) ? changes.get(name) : inParts(name, plans.get(name).commits));
        }
    }

    /** Read a long history in small parts. Only one part at a time is in memory. */
    private Iterable<GraphChange> inParts(Node name, Collection<UUID> commits) {
        return GraphTasks.parts(new ArrayList<>(commits), COMMITS_IN_ONE_READ).stream()
                .flatMap(part -> log.changes(Map.of(name, part)).get(name).stream())::iterator;
    }
}
