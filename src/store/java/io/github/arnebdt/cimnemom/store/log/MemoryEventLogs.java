package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.GraphContent;
import io.github.arnebdt.cimnemom.version.GraphState;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import org.apache.jena.graph.Node;

/** Event logs for tests and for a first look at the server. The data is lost at the end of the process. */
public final class MemoryEventLogs implements EventLogs {

    private final Map<String, Log> logs = new ConcurrentSkipListMap<>(String.CASE_INSENSITIVE_ORDER);

    @Override
    public List<String> names() {
        return List.copyOf(logs.keySet());
    }

    @Override
    public Map<EventLog, Long> newest(Collection<EventLog> open) {
        var newest = new HashMap<EventLog, Long>();
        logs.values().stream().filter(open::contains).forEach(log -> newest.put(log, log.newest()));
        return newest;
    }

    @Override
    public Map<String, Set<String>> loaded() {
        var loaded = new HashMap<String, Set<String>>();
        logs.forEach((name, log) -> {
            if (!log.loaded.isEmpty()) {
                loaded.put(name, log.loaded());
            }
        });
        return loaded;
    }

    @Override
    public EventLog open(String name) {
        return logs.get(name);
    }

    @Override
    public EventLog create(String name) {
        var log = new Log();
        return logs.putIfAbsent(name, log) == null ? log : null;
    }

    @Override
    public boolean delete(String name) {
        return logs.remove(name) != null;
    }

    @Override
    public int deleteSnapshots(Instant before) {
        return logs.values().stream().mapToInt(log -> log.deleteSnapshots(before)).sum();
    }

    @Override
    public boolean isReady() {
        return true;
    }

    @Override
    public void close() {
        // There is nothing to close.
    }

    /** The log of one dataset. It keeps the same bytes as the database. */
    private static final class Log implements EventLog {

        private record Snapshot(byte[] data, Instant created) {
        }

        private final List<Event> events = new ArrayList<>();
        private final Map<UUID, Map<Node, Encoded>> deltas = new ConcurrentHashMap<>();
        private final Map<UUID, Map<Node, Snapshot>> snapshots = new ConcurrentHashMap<>();

        private final Set<String> loaded = ConcurrentHashMap.newKeySet();

        @Override
        public Set<String> loaded() {
            return Set.copyOf(loaded);
        }

        @Override
        public void setLoaded(Collection<String> branches, boolean isLoaded, String author) {
            if (isLoaded) {
                loaded.addAll(branches);
            } else {
                loaded.removeAll(branches);
            }
        }

        private synchronized long newest() {
            return events.size();
        }

        @Override
        public synchronized List<Event> read(long after) {
            return List.copyOf(events.subList((int) after, events.size()));
        }

        @Override
        public synchronized void append(long number, List<Entry> entries, Collection<UUID> deleted) {
            if (number != events.size() + 1) {
                throw new OutdatedException(null);
            }
            var blobs = new HashMap<UUID, Map<Node, Encoded>>();
            for (var entry : entries) {
                if (entry.event().commit() != null) {
                    var graphs = Encoded.of(entry.changes());
                    entry.copies().forEach((name, stored) -> graphs.put(name, ((Log) stored.log()).copy(name, stored)));
                    blobs.put(entry.event().commit().id(), graphs);
                }
            }
            deltas.putAll(blobs);
            deleted.forEach(deltas::remove);
            deleted.forEach(snapshots::remove);
            for (var entry : entries) {
                events.add(entry.event());
                if (entry.event().namesBranch(events.size())) {
                    loaded.add(entry.event().name());
                } else if (entry.event().deletesBranch()) {
                    loaded.remove(entry.event().name());
                }
            }
        }

        private Encoded copy(Node name, Stored stored) {
            var snapshot = snapshots.getOrDefault(stored.commit(), Map.of()).get(name);
            var delta = deltas.getOrDefault(stored.commit(), Map.of()).get(name);
            if (stored.isSnapshot() ? snapshot == null : delta == null) {
                throw new MissingCopyException();
            }
            return stored.isSnapshot() ? new Encoded(snapshot.data(), null) : delta;
        }

        @Override
        public Changes changes(UUID commit) {
            var changes = new Changes();
            deltas.get(commit).forEach((graph, blob) -> changes.graphs().put(graph, blob.read()));
            return changes;
        }

        @Override
        public Map<Node, List<GraphChange>> changes(Map<Node, List<UUID>> commits) {
            var changes = new HashMap<Node, List<GraphChange>>();
            commits.forEach((graph, ids) -> changes.put(graph, ids.stream().map(id -> deltas.get(id).get(graph).read()).toList()));
            return changes;
        }

        @Override
        public Map<UUID, Set<Node>> snapshots() {
            var names = new HashMap<UUID, Set<Node>>();
            snapshots.forEach((commit, graphs) -> names.put(commit, Set.copyOf(graphs.keySet())));
            return names;
        }

        @Override
        public Map<Node, GraphState> graphs(Map<Node, Stored> stored) {
            var graphs = new HashMap<Node, GraphState>();
            stored.forEach((name, source) -> {
                var snapshot = snapshots.getOrDefault(source.commit(), Map.of()).get(name);
                var blob = !source.isSnapshot() ? deltas.get(source.commit()).get(name).additions() : snapshot == null ? null : snapshot.data();
                if (blob != null) {
                    graphs.put(name, GraphState.of(GraphContent.of(name, Blobs.readTriples(blob))));
                }
            });
            return graphs;
        }

        @Override
        public void writeSnapshot(UUID commit, Node name, GraphState state) {
            var snapshot = new Snapshot(Blobs.write(state.content().view().stream()), Instant.now());
            snapshots.computeIfAbsent(commit, id -> new ConcurrentHashMap<>()).put(name, snapshot);
        }

        private int deleteSnapshots(Instant before) {
            var newest = new HashMap<Node, String>();
            snapshots.forEach((commit, graphs) -> graphs.keySet().forEach(name -> newest.merge(name, commit.toString(), (a, b) -> a.compareTo(b) > 0 ? a : b)));
            int number = 0;
            for (var entry : snapshots.entrySet()) {
                int size = entry.getValue().size();
                entry.getValue().entrySet().removeIf(snapshot -> snapshot.getValue().created().isBefore(before)
                        && !newest.get(snapshot.getKey()).equals(entry.getKey().toString()));
                number += size - entry.getValue().size();
            }
            snapshots.values().removeIf(Map::isEmpty);
            return number;
        }
    }
}
