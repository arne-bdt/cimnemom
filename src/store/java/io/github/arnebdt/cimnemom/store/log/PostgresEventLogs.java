package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.NodePool;
import java.lang.ref.WeakReference;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.core.Quad;
import tools.jackson.databind.json.JsonMapper;

/** Event logs in PostgreSQL. The tables are in the file V1__events.sql. */
// [impl->dsn~event-log~1]
public final class PostgresEventLogs implements EventLogs {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Database database;

    public PostgresEventLogs(Database database) {
        this.database = database;
    }

    @Override
    public Map<String, Long> names() {
        return database.read(connection -> {
            var names = new TreeMap<String, Long>();
            try (var statement = connection.prepareStatement(
                    "SELECT name, coalesce((SELECT max(number) FROM event WHERE dataset = id), 0) FROM dataset");
                 var rows = statement.executeQuery()) {
                while (rows.next()) {
                    names.put(rows.getString(1), rows.getLong(2));
                }
            }
            return names;
        });
    }

    @Override
    public EventLog open(String name) {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement("SELECT id FROM dataset WHERE lower(name) = lower(?)")) {
                statement.setString(1, name);
                try (var rows = statement.executeQuery()) {
                    return rows.next() ? new Log(rows.getLong(1)) : null;
                }
            }
        });
    }

    @Override
    public EventLog create(String name) {
        database.write(connection -> {
            // A different server can make the same dataset at the same time. The two then share it.
            try (var statement = connection.prepareStatement("INSERT INTO dataset (name) VALUES (?) ON CONFLICT DO NOTHING")) {
                statement.setString(1, name);
                return statement.executeUpdate();
            }
        });
        return open(name);
    }

    @Override
    public boolean isReady() {
        return database.isReady();
    }

    @Override
    public void close() {
        database.close();
    }

    private static String name(Node graph) {
        return Quad.isDefaultGraph(graph) ? "" : graph.getURI();
    }

    private static Node graph(String name) {
        return name.isEmpty() ? Quad.defaultGraphIRI : NodeFactory.createURI(name);
    }

    /** The log of one dataset. */
    private final class Log implements EventLog {

        private record Delta(String graph, byte[] additions, byte[] deletions) {
        }

        /** The content of a graph in the newest snapshot. A graph without a change does not need a second copy in the database. */
        private record Saved(WeakReference<Object> content, long id) {
        }

        private final long dataset;
        private Map<Node, Saved> saved = Map.of();

        private Log(long dataset) {
            this.dataset = dataset;
        }

        @Override
        public List<Event> read(long after) {
            return database.read(connection -> {
                var events = new ArrayList<Event>();
                try (var statement = connection.prepareStatement(
                        "SELECT number, content FROM event WHERE dataset = ? AND number > ? ORDER BY number")) {
                    statement.setLong(1, dataset);
                    statement.setLong(2, after);
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            if (rows.getLong(1) != after + events.size() + 1) {
                                throw new IllegalStateException("The event " + (after + events.size() + 1) + " is missing.");
                            }
                            events.add(JSON.readValue(rows.getString(2), Event.class));
                        }
                    }
                }
                return events;
            });
        }

        @Override
        public void append(long number, Event event, Changes changes) {
            var deltas = new ArrayList<Delta>();
            if (event.commit() != null) {
                changes.graphs().forEach((graph, change) -> deltas.add(new Delta(name(graph),
                        Blobs.writeChecked(change.additions()), Blobs.writeChecked(change.deletions()))));
            }
            try {
                database.write(connection -> {
                    // The primary key stops a second event with the same number.
                    try (var statement = connection.prepareStatement(
                            "INSERT INTO event (dataset, number, time, content) VALUES (?, ?, ?, ?::jsonb)")) {
                        statement.setLong(1, dataset);
                        statement.setLong(2, number);
                        statement.setObject(3, event.time().atOffset(ZoneOffset.UTC));
                        statement.setString(4, JSON.writeValueAsString(event));
                        statement.executeUpdate();
                    }
                    try (var statement = connection.prepareStatement(
                            "INSERT INTO delta (dataset, commit, graph, additions, deletions) VALUES (?, ?, ?, ?, ?)")) {
                        for (var delta : deltas) {
                            statement.setLong(1, dataset);
                            statement.setObject(2, event.commit().id());
                            statement.setString(3, delta.graph());
                            statement.setBytes(4, delta.additions());
                            statement.setBytes(5, delta.deletions());
                            statement.executeUpdate();
                        }
                    }
                    return null;
                });
            } catch (DatabaseException e) {
                throw e.isDuplicate() ? new OutdatedException(e) : e;
            }
        }

        @Override
        public List<Changes> changes(List<UUID> commits) {
            var found = database.read(connection -> {
                var changes = new HashMap<UUID, Changes>();
                try (var statement = connection.prepareStatement(
                        "SELECT commit, graph, additions, deletions FROM delta WHERE dataset = ? AND commit = ANY (?)")) {
                    statement.setLong(1, dataset);
                    statement.setArray(2, connection.createArrayOf("uuid", commits.toArray()));
                    statement.setFetchSize(100);
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            changes.computeIfAbsent(rows.getObject(1, UUID.class), id -> new Changes()).graphs().put(graph(rows.getString(2)),
                                    new GraphChange(Blobs.readTriples(rows.getBytes(3)), Blobs.readTriples(rows.getBytes(4))));
                        }
                    }
                }
                return changes;
            });
            return commits.stream().map(id -> found.getOrDefault(id, new Changes())).toList();
        }

        @Override
        public Set<UUID> snapshots() {
            return database.read(connection -> {
                var commits = new HashSet<UUID>();
                try (var statement = connection.prepareStatement("SELECT DISTINCT commit FROM snapshot WHERE dataset = ?")) {
                    statement.setLong(1, dataset);
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            commits.add(rows.getObject(1, UUID.class));
                        }
                    }
                }
                return commits;
            });
        }

        @Override
        public DatasetState snapshot(UUID commit) {
            return database.read(connection -> {
                var state = new DatasetState.Builder();
                var pool = new NodePool();
                try (var statement = connection.prepareStatement(
                        "SELECT s.graph, c.data FROM snapshot s JOIN content c ON c.id = s.content WHERE s.dataset = ? AND s.commit = ?")) {
                    statement.setLong(1, dataset);
                    statement.setObject(2, commit);
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            state.add(graph(rows.getString(1)), Blobs.readGraph(rows.getBytes(2), pool));
                        }
                    }
                }
                return state.build();
            });
        }

        // [impl->dsn~snapshots~1]
        @Override
        public synchronized void writeSnapshot(UUID commit, DatasetState state) {
            var contents = state.contents();
            var blobs = new HashMap<Node, byte[]>();
            contents.forEach((graph, content) -> {
                if (!isSaved(graph, content)) {
                    blobs.put(graph, Blobs.write(state.graph(graph).stream()));
                }
            });
            saved = database.write(connection -> {
                var next = new HashMap<Node, Saved>();
                for (var entry : contents.entrySet()) {
                    var graph = entry.getKey();
                    var blob = blobs.get(graph);
                    long id = blob == null ? saved.get(graph).id() : insert(connection, blob);
                    next.put(graph, new Saved(new WeakReference<>(entry.getValue()), id));
                    try (var statement = connection.prepareStatement(
                            "INSERT INTO snapshot (dataset, commit, graph, content) VALUES (?, ?, ?, ?)")) {
                        statement.setLong(1, dataset);
                        statement.setObject(2, commit);
                        statement.setString(3, name(graph));
                        statement.setLong(4, id);
                        statement.executeUpdate();
                    }
                }
                return next;
            });
        }

        private boolean isSaved(Node graph, Object content) {
            return saved.containsKey(graph) && saved.get(graph).content().refersTo(content);
        }

        private static long insert(Connection connection, byte[] blob) throws SQLException {
            try (var statement = connection.prepareStatement("INSERT INTO content (data) VALUES (?) RETURNING id")) {
                statement.setBytes(1, blob);
                try (var rows = statement.executeQuery()) {
                    rows.next();
                    return rows.getLong(1);
                }
            }
        }
    }
}
