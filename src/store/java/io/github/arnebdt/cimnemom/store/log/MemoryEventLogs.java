package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.GraphContent;
import io.github.arnebdt.cimnemom.version.GraphState;
import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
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
        var log = new Log(name);
        return logs.putIfAbsent(name, log) == null ? log : null;
    }

    private record Key(String dataset, String name) {
        private static Key of(String dataset, Operation operation) {
            return new Key(dataset.toLowerCase(Locale.ROOT), operation.name());
        }
    }

    /** @param created the dataset that this operation made, or null */
    private record Opened(int attempt, UUID commit, EventLog created, Instant changed) {
    }

    /** The lock of this map protects its entries. */
    private final Map<Key, Opened> operations = new HashMap<>();

    @Override
    public Optional<EventLog> create(String name, Operation operation) {
        synchronized (operations) {
            var opened = require(name, operation);
            var present = logs.get(name);
            if (present != null) {
                if (present != opened.created()) {
                    throw new VersionException(Code.EXISTS, "The dataset " + name + " exists.");
                }
                return Optional.empty();
            }
            var log = create(name);
            operations.put(Key.of(name, operation), new Opened(opened.attempt(), null, log, Instant.now()));
            return Optional.of(log);
        }
    }

    private Opened require(String dataset, Operation operation) {
        var opened = operations.get(Key.of(dataset, operation));
        if (opened == null || opened.attempt() != operation.attempt() || opened.commit() != null) {
            throw operation.isOld();
        }
        return opened;
    }

    @Override
    public Optional<UUID> openOperation(String dataset, Operation operation) {
        synchronized (operations) {
            var old = operations.getOrDefault(Key.of(dataset, operation), new Opened(0, null, null, null));
            if (old.attempt() > operation.attempt()) {
                throw operation.isOld();
            }
            operations.put(Key.of(dataset, operation), new Opened(operation.attempt(), old.commit(), old.created(), Instant.now()));
            return Optional.ofNullable(old.commit());
        }
    }

    @Override
    public boolean isMadeBy(String dataset, String operation) {
        synchronized (operations) {
            var opened = operations.get(new Key(dataset.toLowerCase(Locale.ROOT), operation));
            return opened != null && opened.created() != null && opened.created() == logs.get(dataset);
        }
    }

    @Override
    public int deleteOperations(Instant before) {
        synchronized (operations) {
            int size = operations.size();
            operations.values().removeIf(opened -> opened.changed().isBefore(before));
            return size - operations.size();
        }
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
    public void giveSign(Runnable discardLost) {
        // No other server can use this memory.
    }

    @Override
    public void cleanUnsaved() {
        // Unsaved commits need no cleanup here.
    }

    @Override
    public long unsavedSize() {
        return 0;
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
    private final class Log implements EventLog {

        private final String name;

        private Log(String name) {
            this.name = name;
        }

        private record Snapshot(byte[] data, Instant created) {
        }

        private final List<Event> events = new ArrayList<>();
        private final Map<UUID, Map<Node, Encoded>> deltas = new ConcurrentHashMap<>();
        private final Map<UUID, Map<Node, Snapshot>> snapshots = new ConcurrentHashMap<>();

        private final Set<String> loaded = ConcurrentHashMap.newKeySet();

        @Override
        public long writeUnsaved(UUID commit, Map<GraphContent, byte[]> contents, LongConsumer claim) {
            throw new UnsupportedOperationException("There is no database.");
        }

        @Override
        public boolean isStored(GraphContent content) {
            return false;
        }

        @Override
        public boolean canWriteUnsaved() {
            return false;
        }

        @Override
        public void discardUnsaved(Collection<UUID> commits) {
            // These commits are only in the memory of the store.
        }

        @Override
        public void savedUnsaved(Collection<UUID> commits) {
            // The store itself has the only data about them.
        }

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
        public void append(LongSupplier number, List<Entry> entries, Collection<UUID> deleted, Operation operation) {
            var blobs = new HashMap<UUID, Map<Node, Encoded>>();
            for (var entry : entries) {
                if (entry.event().commit() != null) {
                    var graphs = Encoded.of(entry.changes());
                    entry.copies().forEach((name, stored) -> graphs.put(name, ((Log) stored.log()).copy(name, stored)));
                    blobs.put(entry.event().commit().id(), graphs);
                }
            }
            append(number.getAsLong(), entries, blobs, deleted, operation);
        }

        private synchronized void append(long number, List<Entry> entries, Map<UUID, Map<Node, Encoded>> blobs, Collection<UUID> deleted, Operation operation) {
            if (number != events.size() + 1) {
                throw new OutdatedException(null);
            }
            if (operation != null) {
                synchronized (operations) {
                    var opened = require(name, operation);
                    operations.put(Key.of(name, operation), new Opened(opened.attempt(), entries.getLast().event().target(), opened.created(), Instant.now()));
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
