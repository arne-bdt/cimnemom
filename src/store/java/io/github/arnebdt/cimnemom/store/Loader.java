package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.store.log.EventLog;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.GraphChange;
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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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
    private static final ExecutorService THREADS = Executors.newFixedThreadPool(Math.min(8, Runtime.getRuntime().availableProcessors()),
            Thread.ofPlatform().daemon().name("loader-", 0).factory());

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
        load(schemas, plans, replay);
        var state = replay.build();
        schemas.forEach(name -> Vocabulary.add(state.graph(name)));

        // The graphs of one series share their base. Thus one thread calculates them one after the other.
        var series = plans.keySet().stream().filter(name -> !isVocabulary(name)).sorted((a, b) -> a.toString().compareTo(b.toString()))
                .collect(Collectors.groupingBy(DatasetState::series));
        if (series.size() < 2) {
            series.values().forEach(names -> load(names, plans, replay));
        } else {
            var tasks = series.values().stream().map(names -> THREADS.submit(() -> load(names, plans, replay))).toList();
            RuntimeException failure = null;
            for (var task : tasks) {
                try {
                    task.get();
                } catch (ExecutionException e) {
                    failure = e.getCause() instanceof RuntimeException cause ? cause : new IllegalStateException(e.getCause());
                } catch (InterruptedException e) {
                    tasks.forEach(other -> other.cancel(true));
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("The server stopped to load the data.", e);
                }
            }
            if (failure != null) {
                throw failure;
            }
        }
        return replay.build();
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

    private void load(List<Node> names, Map<Node, Plan> plans, DatasetState.Replay replay) {
        for (var part : parts(names, GRAPHS_IN_ONE_READ)) {
            var snapshots = log.snapshots(part.stream().filter(name -> plans.get(name).snapshot != null)
                    .collect(Collectors.toMap(name -> name, name -> plans.get(name).snapshot)));
            var few = part.stream().filter(name -> plans.get(name).commits.size() <= COMMITS_IN_ONE_READ)
                    .collect(Collectors.toMap(name -> name, name -> List.copyOf(plans.get(name).commits)));
            var changes = log.changes(few);
            for (var name : part) {
                var plan = plans.get(name);
                var snapshot = snapshots.get(name);
                if (plan.snapshot != null && snapshot == null) {
                    throw new IllegalStateException("The snapshot of the graph " + name + " at the commit " + plan.snapshot + " is missing.");
                }
                replay.add(name, snapshot, few.containsKey(name) ? changes.get(name) : inParts(name, plan.commits));
            }
        }
    }

    /** Read a long history in small parts. Only one part at a time is in memory. */
    private Iterable<GraphChange> inParts(Node name, Collection<UUID> commits) {
        return parts(new ArrayList<>(commits), COMMITS_IN_ONE_READ).stream()
                .flatMap(part -> log.changes(Map.of(name, part)).get(name).stream())::iterator;
    }

    private static <T> List<List<T>> parts(List<T> all, int size) {
        return IntStream.iterate(0, start -> start < all.size(), start -> start + size)
                .mapToObj(start -> all.subList(start, Math.min(all.size(), start + size))).toList();
    }
}
