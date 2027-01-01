package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.GraphFiles;
import io.github.arnebdt.cimnemom.version.GraphContent;
import io.github.arnebdt.cimnemom.version.GraphState;
import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.version.Replacement;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.core.Quad;
import tools.jackson.databind.json.JsonMapper;

/** Event logs in PostgreSQL. The tables are in the file V1__events.sql. */
// [impl->dsn~event-log~2]
public final class PostgresEventLogs implements EventLogs {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final int MAX_ATTEMPTS = 5;

    private final Database database;
    private final Contents contents;
    private final UnsavedContents unsaved;

    public PostgresEventLogs(Database database) {
        this(database, null);
    }

    /** @param files the files for large graphs, or null if all graphs are in memory */
    public PostgresEventLogs(Database database, GraphFiles files) {
        this(database, files, UnsavedContents.Limits.DEFAULT);
    }

    /** @param limits the limits for the contents of unsaved commits */
    public PostgresEventLogs(Database database, GraphFiles files, UnsavedContents.Limits limits) {
        this.database = database;
        this.contents = new Contents(database, files);
        this.unsaved = new UnsavedContents(database, contents, limits);
    }

    // [impl->dsn~unsaved-contents~2]
    @Override
    public void giveSign(Runnable discardLost) {
        unsaved.giveSign(discardLost);
    }

    // [impl->dsn~unsaved-contents~2]
    @Override
    public void cleanUnsaved() {
        unsaved.clean();
    }

    @Override
    public long unsavedSize() {
        return unsaved.size();
    }

    @Override
    public List<String> names() {
        return database.read(connection -> {
            var names = new ArrayList<String>();
            try (var statement = connection.prepareStatement("SELECT name FROM dataset ORDER BY lower(name)");
                 var rows = statement.executeQuery()) {
                while (rows.next()) {
                    names.add(rows.getString(1));
                }
            }
            return names;
        });
    }

    @Override
    public Map<EventLog, Long> newest(Collection<EventLog> logs) {
        var ids = new HashMap<Long, EventLog>();
        logs.forEach(log -> ids.put(((Log) log).dataset, log));
        return database.read(connection -> {
            var newest = new HashMap<EventLog, Long>();
            try (var statement = connection.prepareStatement(
                    "SELECT id, (SELECT coalesce(max(number), 0) FROM event WHERE dataset = id) FROM dataset WHERE id = ANY (?)")) {
                statement.setArray(1, connection.createArrayOf("bigint", ids.keySet().toArray()));
                try (var rows = statement.executeQuery()) {
                    while (rows.next()) {
                        newest.put(ids.get(rows.getLong(1)), rows.getLong(2));
                    }
                }
            }
            return newest;
        });
    }

    @Override
    public Map<String, Set<String>> loaded() {
        return database.read(connection -> {
            var loaded = new HashMap<String, Set<String>>();
            try (var statement = connection.prepareStatement("SELECT d.name, l.branch FROM loaded_branch l JOIN dataset d ON d.id = l.dataset");
                 var rows = statement.executeQuery()) {
                while (rows.next()) {
                    loaded.computeIfAbsent(rows.getString(1), name -> new HashSet<>()).add(rows.getString(2));
                }
            }
            return loaded;
        });
    }

    @Override
    public EventLog open(String name) {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement("SELECT id FROM dataset WHERE lower(name) = lower(?)")) {
                statement.setString(1, name);
                try (var rows = statement.executeQuery()) {
                    return rows.next() ? new Log(name, rows.getLong(1)) : null;
                }
            }
        });
    }

    @Override
    public EventLog create(String name) {
        int rows = database.write(connection -> {
            try (var statement = connection.prepareStatement("INSERT INTO dataset (name) VALUES (?) ON CONFLICT DO NOTHING")) {
                statement.setString(1, name);
                return statement.executeUpdate();
            }
        });
        return rows == 0 ? null : open(name);
    }

    // [impl->dsn~named-operations~1]
    @Override
    public Optional<EventLog> create(String name, Operation operation) {
        return database.write(connection -> {
            Long created;
            // A newer attempt must wait until the dataset exists. If not, it could end the operation, and the dataset then appears.
            try (var statement = connection.prepareStatement("SELECT created FROM operation WHERE dataset = lower(?) AND name = ? AND attempt = ? AND commit IS NULL FOR UPDATE")) {
                set(statement, name, operation.name(), operation.attempt());
                try (var rows = statement.executeQuery()) {
                    if (!rows.next()) {
                        throw operation.isOld();
                    }
                    created = rows.getObject(1, Long.class);
                }
            }
            try (var statement = connection.prepareStatement("INSERT INTO dataset (name) VALUES (?) ON CONFLICT DO NOTHING RETURNING id")) {
                statement.setString(1, name);
                try (var rows = statement.executeQuery()) {
                    if (rows.next()) {
                        long id = rows.getLong(1);
                        execute(connection, "UPDATE operation SET created = ?, changed = clock_timestamp() WHERE dataset = lower(?) AND name = ?", id, name, operation.name());
                        return Optional.of(new Log(name, id));
                    }
                }
            }
            try (var statement = connection.prepareStatement("SELECT id FROM dataset WHERE lower(name) = lower(?)")) {
                statement.setString(1, name);
                try (var rows = statement.executeQuery()) {
                    if (!rows.next() || created == null || rows.getLong(1) != created) {
                        throw new VersionException(Code.EXISTS, "The dataset " + name + " exists.");
                    }
                }
            }
            return Optional.empty();
        });
    }

    /**
     * If a transaction with the change of an earlier attempt is not complete, this statement waits for it and then sees its commit. Thus either
     * this attempt finds the commit, or the change of the earlier attempt finds no row.
     */
    // [impl->dsn~named-operations~1]
    @Override
    public Optional<UUID> openOperation(String dataset, Operation operation) {
        return database.write(connection -> {
            try (var statement = connection.prepareStatement("INSERT INTO operation (dataset, name, attempt) VALUES (lower(?), ?, ?) ON CONFLICT (dataset, name) "
                    + "DO UPDATE SET attempt = excluded.attempt, changed = clock_timestamp() WHERE operation.attempt <= excluded.attempt RETURNING commit")) {
                set(statement, dataset, operation.name(), operation.attempt());
                try (var rows = statement.executeQuery()) {
                    if (!rows.next()) {
                        throw operation.isOld();
                    }
                    return Optional.ofNullable(rows.getObject(1, UUID.class));
                }
            }
        });
    }

    // [impl->dsn~named-operations~1]
    @Override
    public boolean isMadeBy(String dataset, String operation) {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement("SELECT 1 FROM operation o JOIN dataset d ON d.id = o.created WHERE o.dataset = lower(?) AND o.name = ? AND lower(d.name) = o.dataset")) {
                set(statement, dataset, operation);
                try (var rows = statement.executeQuery()) {
                    return rows.next();
                }
            }
        });
    }

    @Override
    public int deleteOperations(Instant before) {
        return database.write(connection -> {
            try (var statement = connection.prepareStatement("DELETE FROM operation WHERE changed < ?")) {
                set(statement, before.atOffset(ZoneOffset.UTC));
                return statement.executeUpdate();
            }
        });
    }

    // [impl->dsn~delete-data~3]
    @Override
    public boolean delete(String name) {
        return delete(connection -> {
            long dataset;
            // The lock stops new events of other servers.
            try (var statement = connection.prepareStatement("SELECT id FROM dataset WHERE lower(name) = lower(?) FOR UPDATE")) {
                statement.setString(1, name);
                try (var rows = statement.executeQuery()) {
                    if (!rows.next()) {
                        return false;
                    }
                    dataset = rows.getLong(1);
                }
            }
            deleteCommits(connection, "dataset = ?", dataset);
            // Without its dataset, nobody can use the unsaved work, also the work in a different server.
            deleteContents(connection, delete(connection, "unsaved_content", "dataset = ?", "content", dataset));
            for (var table : List.of("loaded_branch WHERE dataset", "event WHERE dataset", "dataset WHERE id")) {
                execute(connection, "DELETE FROM " + table + " = ?", dataset);
            }
            return true;
        });
    }

    // [impl->dsn~snapshots~4]
    @Override
    public int deleteSnapshots(Instant before) {
        contents.clean();
        // The identifiers of the commits are in the sequence of their times.
        int number = delete(connection -> deleteSnapshots(connection, "created < ? AND content <> ALL (?) AND EXISTS (SELECT 1 FROM snapshot newer "
                + "WHERE newer.dataset = snapshot.dataset AND newer.graph = snapshot.graph AND newer.commit > snapshot.commit)",
                before.atOffset(ZoneOffset.UTC), connection.createArrayOf("bigint", contents.inFiles().toArray())));
        contents.cleanFiles();
        return number;
    }

    /**
     * Delete data. If a different transaction starts to use a content at the same time, the database rejects one of the
     * transactions. Then the second attempt keeps this content.
     */
    private <T> T delete(Database.Action<T> action) {
        return delete(database, action);
    }

    static <T> T delete(Database database, Database.Action<T> action) {
        for (int attempt = 1; ; attempt++) {
            try {
                return database.write(action);
            } catch (DatabaseException e) {
                if (!e.isReference() || attempt == MAX_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    /** Delete the snapshots and the changes of commits. */
    // [impl->dsn~delete-data~3]
    private static void deleteCommits(Connection connection, String condition, Object... parameters) throws SQLException {
        deleteSnapshots(connection, condition, parameters);
        deleteContents(connection, delete(connection, "delta", condition, "additions, deletions", parameters));
    }

    private static int deleteSnapshots(Connection connection, String condition, Object... parameters) throws SQLException {
        var contents = delete(connection, "snapshot", condition, "content", parameters);
        deleteContents(connection, contents);
        return contents.size();
    }

    /** Delete rows and find the contents that they used. */
    static List<Long> delete(Connection connection, String table, String condition, String columns, Object... parameters) throws SQLException {
        var contents = new ArrayList<Long>();
        try (var statement = connection.prepareStatement("DELETE FROM " + table + " WHERE " + condition + " RETURNING " + columns)) {
            set(statement, parameters);
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    for (int column = 1; column <= rows.getMetaData().getColumnCount(); column++) {
                        if (rows.getObject(column) != null) {
                            contents.add(rows.getLong(column));
                        }
                    }
                }
            }
        }
        return contents;
    }

    /** Delete contents, but keep each content that a different graph uses. */
    // [impl->dsn~graph-copies~2]
    static void deleteContents(Connection connection, List<Long> contents) throws SQLException {
        // After the deletion of a content, possibly nobody uses its base.
        for (var ids = contents; !ids.isEmpty(); ) {
            ids = delete(connection, "content", "id = ANY (?) AND NOT EXISTS (SELECT 1 FROM snapshot WHERE content = content.id) "
                    + "AND NOT EXISTS (SELECT 1 FROM delta WHERE additions = content.id) AND NOT EXISTS (SELECT 1 FROM delta WHERE deletions = content.id) "
                    + "AND NOT EXISTS (SELECT 1 FROM unsaved_content WHERE content = content.id) "
                    + "AND NOT EXISTS (SELECT 1 FROM content relative WHERE relative.base = content.id)", "base",
                    connection.createArrayOf("bigint", ids.toArray()));
        }
    }

    private static void execute(Connection connection, String sql, Object... parameters) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            set(statement, parameters);
            statement.executeUpdate();
        }
    }

    private static void set(PreparedStatement statement, Object... parameters) throws SQLException {
        for (int i = 0; i < parameters.length; i++) {
            statement.setObject(i + 1, parameters[i]);
        }
    }

    @Override
    public boolean isReady() {
        return database.isReady();
    }

    @Override
    public void close() {
        unsaved.close();
        contents.close();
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

        /** The changes with their contents. */
        private static final String DELTA = "a.id, a.base, a.data, r.data FROM delta d LEFT JOIN content a ON a.id = d.additions LEFT JOIN content r ON r.id = d.deletions ";
        private static final String WRITE_DELTA = "WITH new (added, deleted) AS (VALUES (?::bytea, ?::bytea)), "
                + "a AS (INSERT INTO content (data) SELECT added FROM new WHERE added IS NOT NULL RETURNING id), "
                + "r AS (INSERT INTO content (data) SELECT deleted FROM new WHERE deleted IS NOT NULL RETURNING id) "
                + "INSERT INTO delta (dataset, commit, graph, additions, deletions) SELECT ?, ?, ?, (SELECT id FROM a), (SELECT id FROM r)";
        private static final String WRITE_CREATED = "INSERT INTO delta (dataset, commit, graph, additions) VALUES (?, ?, ?, ?)";
        private static final String WRITE_SNAPSHOT = "INSERT INTO snapshot (content, dataset, commit, graph) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING";
        private static final String COPY = "INSERT INTO delta (dataset, commit, graph, additions) "
                + "SELECT ?, ?, k.graph, coalesce(s.content, d.additions) FROM unnest(?::text[], ?::bigint[], ?::uuid[], ?::boolean[]) AS k(graph, dataset, commit, snapshot) "
                + "LEFT JOIN snapshot s ON k.snapshot AND s.dataset = k.dataset AND s.commit = k.commit AND s.graph = k.graph "
                + "LEFT JOIN delta d ON NOT k.snapshot AND d.dataset = k.dataset AND d.commit = k.commit AND d.graph = k.graph "
                + "WHERE coalesce(s.content, d.additions) IS NOT NULL";

        private static final String LOAD = "INSERT INTO loaded_branch (dataset, author, branch) SELECT ?, ?, unnest(?::text[]) ON CONFLICT DO NOTHING";
        private static final String UNLOAD = "DELETE FROM loaded_branch WHERE dataset = ? AND branch = ANY (?::text[])";

        @Override
        public Set<String> loaded() {
            return database.read(connection -> {
                var branches = new HashSet<String>();
                try (var statement = connection.prepareStatement("SELECT branch FROM loaded_branch WHERE dataset = ?")) {
                    statement.setLong(1, dataset);
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            branches.add(rows.getString(1));
                        }
                    }
                }
                return branches;
            });
        }

        @Override
        public void setLoaded(Collection<String> branches, boolean loaded, String author) {
            var names = branches.toArray(String[]::new);
            database.write(connection -> {
                if (loaded) {
                    execute(connection, LOAD, dataset, author, names);
                } else {
                    execute(connection, UNLOAD, dataset, names);
                }
                return null;
            });
        }

        private final long dataset;

        private final String name;

        private Log(String name, long dataset) {
            this.name = name;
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
        public void append(LongSupplier number, List<Entry> entries, Collection<UUID> deleted, Operation operation) {
            var deltas = new HashMap<Event, Map<Node, Encoded>>();
            for (var entry : entries) {
                if (entry.event().commit() != null) {
                    var omitted = new HashSet<>(entry.created().keySet());
                    omitted.addAll(entry.changes().replacements().keySet());
                    deltas.put(entry.event(), Encoded.of(entry.changes(), omitted));
                }
            }
            var used = entries.stream().flatMap(Log::contents).toList();
            var commits = entries.stream().map(entry -> entry.event().commit()).filter(Objects::nonNull).map(Commit::id).toList();
            boolean hasCopies = entries.stream().anyMatch(entry -> !entry.copies().isEmpty());
            try {
                contents.write(used, Map.of(), !hasCopies && deleted.isEmpty(), connection -> {
                    unsaved.lock(connection, commits);
                    return null;
                }, sizes -> {
                    long first = number.getAsLong();
                    return (connection, ids) -> {
                        long next = first;
                        for (var entry : entries) {
                            append(connection, next++, entry, deltas.getOrDefault(entry.event(), Map.of()), ids);
                        }
                        // The changes now refer to the contents of the commits that were unsaved.
                        unsaved.save(connection, commits);
                        if (!deleted.isEmpty()) {
                            deleteCommits(connection, "dataset = ? AND commit = ANY (?)", dataset, connection.createArrayOf("uuid", deleted.toArray()));
                        }
                        if (operation != null) {
                            // This is the last statement, thus a newer attempt does not wait for a large commit.
                            complete(connection, operation, entries.getLast().event().target());
                        }
                    };
                });
            } catch (DatabaseException e) {
                if (e.isReference() && hasCopies) {
                    throw new MissingCopyException();
                }
                // After a conflict about a content, the caller tries again.
                throw e.isDuplicate() || e.isReference() && !deleted.isEmpty() ? new OutdatedException(e) : e;
            }
            unsaved.saved(commits);
        }

        /** The contents that the changes and the snapshots of a commit refer to. */
        // [impl->dsn~replaced-graphs~1]
        private static Stream<GraphContent> contents(Entry entry) {
            var differences = entry.changes() == null ? Stream.<GraphContent>empty() : entry.changes().replacements().values().stream().flatMap(item -> item.differences().stream());
            return Stream.of(entry.created().values().stream().map(GraphState::content), differences, entry.replaced().values().stream()).flatMap(item -> item);
        }

        // [impl->dsn~named-operations~1]
        private void complete(Connection connection, Operation operation, UUID commit) throws SQLException {
            try (var statement = connection.prepareStatement("UPDATE operation SET commit = ?, changed = clock_timestamp() "
                    + "WHERE dataset = lower(?) AND name = ? AND attempt = ? AND commit IS NULL")) {
                set(statement, commit, name, operation.name(), operation.attempt());
                if (statement.executeUpdate() == 0) {
                    throw operation.isOld();
                }
            }
        }

        // [impl->dsn~replaced-graphs~1]
        @Override
        public boolean isStored(GraphContent content) {
            return content.id(contents) != null;
        }

        // [impl->dsn~unsaved-contents~2]
        @Override
        public long writeUnsaved(UUID commit, Map<GraphContent, byte[]> graphs, LongConsumer claim) {
            return unsaved.write(dataset, commit, graphs, claim);
        }

        @Override
        public boolean canWriteUnsaved() {
            return true;
        }

        @Override
        public void discardUnsaved(Collection<UUID> commits) {
            unsaved.discard(commits);
        }

        @Override
        public void savedUnsaved(Collection<UUID> commits) {
            unsaved.saved(commits);
        }

        @Override
        public Changes changes(UUID commit) {
            var found = new HashMap<Node, Delta>();
            database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT d.graph, " + DELTA + "WHERE d.dataset = ? AND d.commit = ?")) {
                    set(statement, dataset, commit);
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            found.put(graph(rows.getString(1)), delta(rows, 2));
                        }
                    }
                }
                return null;
            });
            var changes = new Changes();
            found.forEach((name, delta) -> changes.graphs().put(name, read(name, delta)));
            return changes;
        }

        /** @param relative the content of the added triples if it has a base, or null */
        private record Delta(Encoded changes, Contents.Reference relative) {
        }

        private static Delta delta(ResultSet rows, int column) throws SQLException {
            var base = rows.getObject(column + 1, Long.class);
            var relative = base == null ? null : new Contents.Reference(rows.getLong(column), base, null);
            return new Delta(new Encoded(relative == null ? rows.getBytes(column + 2) : null, rows.getBytes(column + 3)), relative);
        }

        private GraphChange read(Node name, Delta delta) {
            var change = delta.changes().read();
            if (delta.relative() != null) {
                contents.read(Map.of(name, delta.relative())).get(name).view().find().forEachRemaining(change::add);
            }
            return change;
        }

        private record Key(String graph, UUID commit) {
        }

        @Override
        public Map<Node, List<GraphChange>> changes(Map<Node, List<UUID>> commits) {
            var keys = new ArrayList<Key>();
            commits.forEach((graph, ids) -> ids.forEach(id -> keys.add(new Key(name(graph), id))));
            var found = new HashMap<Key, Delta>();
            if (!keys.isEmpty()) {
                database.read(connection -> {
                    try (var statement = connection.prepareStatement("SELECT d.graph, d.commit, " + DELTA
                            + "JOIN unnest(?::text[], ?::uuid[]) AS k(graph, commit) ON d.commit = k.commit AND d.graph = k.graph WHERE d.dataset = ?")) {
                        setKeys(connection, statement, keys);
                        try (var rows = statement.executeQuery()) {
                            while (rows.next()) {
                                var key = new Key(rows.getString(1), rows.getObject(2, UUID.class));
                                found.put(key, delta(rows, 3));
                            }
                        }
                    }
                    return null;
                });
            }
            // The connection is free again before the server reads the blobs.
            var changes = new HashMap<Node, List<GraphChange>>();
            commits.forEach((graph, ids) -> changes.put(graph, ids.stream().map(id -> {
                var delta = found.remove(new Key(name(graph), id));
                if (delta == null) {
                    throw new IllegalStateException("The changes of the commit " + id + " in the graph " + graph + " are missing.");
                }
                return read(graph, delta);
            }).toList()));
            return changes;
        }

        private void append(Connection connection, long number, Entry entry, Map<Node, Encoded> deltas, Map<GraphContent, Long> ids) throws SQLException {
            var event = entry.event();
            // The primary key stops a second event with the same number.
            execute(connection, "INSERT INTO event (dataset, number, time, content) VALUES (?, ?, ?, ?::jsonb)",
                    dataset, number, event.time().atOffset(ZoneOffset.UTC), JSON.writeValueAsString(event));
            if (!deltas.isEmpty()) {
                try (var statement = connection.prepareStatement(WRITE_DELTA)) {
                    for (var delta : deltas.entrySet()) {
                        statement.setBytes(1, delta.getValue().additions());
                        statement.setBytes(2, delta.getValue().deletions());
                        statement.setLong(3, dataset);
                        statement.setObject(4, event.commit().id());
                        statement.setString(5, name(delta.getKey()));
                        statement.addBatch();
                    }
                    statement.executeBatch();
                }
            }
            if (!entry.created().isEmpty()) {
                try (var statement = connection.prepareStatement(WRITE_CREATED)) {
                    for (var graph : entry.created().entrySet()) {
                        set(statement, dataset, event.commit().id(), name(graph.getKey()), ids.get(graph.getValue().content()));
                        statement.addBatch();
                    }
                    statement.executeBatch();
                }
            }
            writeReplaced(connection, entry, ids);
            if (!entry.copies().isEmpty()) {
                copy(connection, event.commit().id(), List.copyOf(entry.copies().entrySet()));
            }
            if (event.namesBranch(number)) {
                execute(connection, LOAD, dataset, event.author(), new String[] {event.name()});
            } else if (event.deletesBranch()) {
                execute(connection, UNLOAD, dataset, new String[] {event.name()});
            }
        }

        /** Usually, the database contains all these contents already. */
        // [impl->dsn~replaced-graphs~1]
        private void writeReplaced(Connection connection, Entry entry, Map<GraphContent, Long> ids) throws SQLException {
            var replacements = entry.changes() == null ? Map.<Node, Replacement>of() : entry.changes().replacements();
            if (!replacements.isEmpty()) {
                try (var statement = connection.prepareStatement("INSERT INTO delta (dataset, commit, graph, additions, deletions) VALUES (?, ?, ?, ?::bigint, ?::bigint)")) {
                    for (var graph : replacements.entrySet()) {
                        set(statement, dataset, entry.event().commit().id(), name(graph.getKey()), ids.get(graph.getValue().added()), ids.get(graph.getValue().deleted()));
                        statement.addBatch();
                    }
                    statement.executeBatch();
                }
            }
            if (!entry.replaced().isEmpty()) {
                try (var statement = connection.prepareStatement(WRITE_SNAPSHOT)) {
                    for (var graph : entry.replaced().entrySet()) {
                        set(statement, ids.get(graph.getValue()), dataset, entry.event().commit().id(), name(graph.getKey()));
                        statement.addBatch();
                    }
                    statement.executeBatch();
                }
            }
        }

        /** Only the reference to the content is new. */
        // [impl->dsn~graph-copies~2]
        private void copy(Connection connection, UUID commit, List<Map.Entry<Node, Stored>> copies) throws SQLException {
            try (var statement = connection.prepareStatement(COPY)) {
                set(statement, dataset, commit, connection.createArrayOf("text", copies.stream().map(copy -> name(copy.getKey())).toArray()),
                        connection.createArrayOf("bigint", copies.stream().map(copy -> ((Log) copy.getValue().log()).dataset).toArray()),
                        connection.createArrayOf("uuid", copies.stream().map(copy -> copy.getValue().commit()).toArray()),
                        connection.createArrayOf("boolean", copies.stream().map(copy -> copy.getValue().isSnapshot()).toArray()));
                if (statement.executeUpdate() != copies.size()) {
                    throw new MissingCopyException();
                }
            }
        }

        private void setKeys(Connection connection, PreparedStatement statement, List<Key> keys) throws SQLException {
            set(statement, connection.createArrayOf("text", keys.stream().map(Key::graph).toArray()),
                    connection.createArrayOf("uuid", keys.stream().map(Key::commit).toArray()), dataset);
        }

        @Override
        public Map<UUID, Set<Node>> snapshots() {
            return database.read(connection -> {
                var snapshots = new HashMap<UUID, Set<Node>>();
                try (var statement = connection.prepareStatement("SELECT commit, graph FROM snapshot WHERE dataset = ?")) {
                    statement.setLong(1, dataset);
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            snapshots.computeIfAbsent(rows.getObject(1, UUID.class), id -> new HashSet<>()).add(graph(rows.getString(2)));
                        }
                    }
                }
                return snapshots;
            });
        }

        @Override
        public Map<Node, GraphState> graphs(Map<Node, Stored> stored) {
            if (stored.isEmpty()) {
                return Map.of();
            }
            var references = new HashMap<Node, Contents.Reference>();
            database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT k.graph, c.id, c.base, encode(coalesce(b.hash, c.hash), 'hex'), coalesce(b.triples, c.triples) FROM unnest(?::text[], ?::uuid[], ?::boolean[]) AS k(graph, commit, snapshot) "
                        + "LEFT JOIN snapshot s ON k.snapshot AND s.dataset = ? AND s.commit = k.commit AND s.graph = k.graph "
                        + "LEFT JOIN delta d ON NOT k.snapshot AND d.dataset = ? AND d.commit = k.commit AND d.graph = k.graph "
                        + "JOIN content c ON c.id = coalesce(s.content, d.additions) LEFT JOIN content b ON b.id = c.base")) {
                    var entries = List.copyOf(stored.entrySet());
                    set(statement, connection.createArrayOf("text", entries.stream().map(entry -> name(entry.getKey())).toArray()),
                            connection.createArrayOf("uuid", entries.stream().map(entry -> entry.getValue().commit()).toArray()),
                            connection.createArrayOf("boolean", entries.stream().map(entry -> entry.getValue().isSnapshot()).toArray()), dataset, dataset);
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            references.put(graph(rows.getString(1)), new Contents.Reference(rows.getLong(2), rows.getObject(3, Long.class),
                                    rows.getString(4) == null ? null : new Contents.Description(rows.getString(4), rows.getInt(5))));
                        }
                    }
                }
                return null;
            });
            var graphs = new HashMap<Node, GraphState>();
            contents.read(references).forEach((name, content) -> graphs.put(name, GraphState.of(content)));
            return graphs;
        }

        // [impl->dsn~snapshots~4]
        @Override
        public void writeSnapshot(UUID commit, Node name, GraphState state) {
            contents.write(List.of(state.content()), true, () -> (connection, ids) -> execute(connection, WRITE_SNAPSHOT, ids.get(state.content()), dataset, commit, name(name)));
        }
    }
}
