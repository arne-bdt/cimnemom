package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.GraphChange;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import org.apache.jena.graph.Node;

/** Event logs for tests and for a first look at the server. The data is lost at the end of the process. */
public final class MemoryEventLogs implements EventLogs {

    private final Map<String, Log> logs = new ConcurrentSkipListMap<>(String.CASE_INSENSITIVE_ORDER);

    @Override
    public Map<String, Long> names() {
        var names = new TreeMap<String, Long>();
        logs.forEach((name, log) -> names.put(name, (long) log.events.size()));
        return names;
    }

    @Override
    public EventLog open(String name) {
        return logs.get(name);
    }

    @Override
    public EventLog create(String name) {
        var log = new Log();
        logs.put(name, log);
        return log;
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

        private record Blob(byte[] additions, byte[] deletions) {
        }

        private final List<Event> events = new ArrayList<>();
        private final Map<UUID, Map<Node, Blob>> deltas = new ConcurrentHashMap<>();
        private final Map<UUID, DatasetState> snapshots = new ConcurrentHashMap<>();

        @Override
        public synchronized List<Event> read(long after) {
            return List.copyOf(events.subList((int) after, events.size()));
        }

        @Override
        public synchronized void append(long number, Event event, Changes changes) {
            if (number != events.size() + 1) {
                throw new OutdatedException(null);
            }
            if (event.commit() != null) {
                var blobs = new LinkedHashMap<Node, Blob>();
                changes.graphs().forEach((graph, change) -> blobs.put(graph,
                        new Blob(Blobs.writeChecked(change.additions()), Blobs.writeChecked(change.deletions()))));
                deltas.put(event.commit().id(), blobs);
            }
            events.add(event);
        }

        @Override
        public List<Changes> changes(List<UUID> commits) {
            return commits.stream().map(id -> {
                var changes = new Changes();
                deltas.get(id).forEach((graph, blob) -> changes.graphs().put(graph,
                        new GraphChange(Blobs.readTriples(blob.additions()), Blobs.readTriples(blob.deletions()))));
                return changes;
            }).toList();
        }

        @Override
        public Set<UUID> snapshots() {
            return Set.copyOf(snapshots.keySet());
        }

        @Override
        public DatasetState snapshot(UUID commit) {
            return snapshots.get(commit);
        }

        @Override
        public void writeSnapshot(UUID commit, DatasetState state) {
            snapshots.put(commit, state);
        }
    }
}
