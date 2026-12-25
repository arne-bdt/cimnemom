package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.version.GraphContent;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import io.github.arnebdt.cimnemom.version.NodePool;
import java.lang.ref.WeakReference;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;

/**
 * Reads and writes the complete graphs in the table "content". A graph that is similar to a different graph contains only the
 * differences. All datasets share the graphs in memory: the server reads each content only one time.
 */
// [impl->dsn~content-base~1]
final class Contents {

    private static final int MAX_ATTEMPTS = 5;

    /** @param base the identifier of the complete graph, or null if the content is complete */
    record Reference(long id, Long base) {
    }

    /** An action in the same transaction, after the server wrote the contents. */
    interface Action {
        void execute(Connection connection, Map<GraphContent, Long> ids) throws SQLException;
    }

    /** @param removed the removed triples of the base, or null if the content is complete */
    private record Row(GraphContent content, byte[] data, byte[] removed) {
    }

    private final Database database;
    /** The contents in memory. The map does not keep them there. */
    private final Map<Long, WeakReference<GraphContent>> known = new ConcurrentHashMap<>();
    /** Two threads must not read the same large graph at the same time. */
    private final Object[] locks = IntStream.range(0, 64).mapToObj(i -> new Object()).toArray();

    Contents(Database database) {
        this.database = database;
    }

    // Read

    Map<Node, GraphContent> read(Map<Node, Reference> references) {
        var result = new ConcurrentHashMap<Node, GraphContent>();
        var relative = new HashMap<Node, Reference>();
        references.forEach((name, reference) -> {
            var content = inMemory(reference.id());
            if (content != null) {
                result.put(name, content);
            } else if (reference.base() == null) {
                result.put(name, readComplete(name, reference.id(), false));
            } else {
                relative.put(name, reference);
            }
        });
        var blobs = blobs(relative.values().stream().map(Reference::id).toList());
        relative.forEach((name, reference) -> {
            var blob = blobs.get(reference.id());
            var base = readComplete(name, reference.base(), true);
            result.put(name, remember(reference.id(), GraphContent.relative(base, Blobs.readTriples(blob.additions()), Blobs.readTriples(blob.deletions()))));
        });
        return result;
    }

    private GraphContent inMemory(long id) {
        var reference = known.get(id);
        return reference == null ? null : reference.get();
    }

    private GraphContent remember(long id, GraphContent content) {
        content.setId(this, id);
        known.put(id, new WeakReference<>(content));
        return content;
    }

    /**
     * Read a content without a base.
     *
     * @param asBase if false, the graph in memory can use a similar graph as its base
     */
    private GraphContent readComplete(Node name, long id, boolean asBase) {
        synchronized (locks[(int) (id % locks.length)]) {
            var content = inMemory(id);
            if (content != null && (content.isComplete() || !asBase)) {
                return content;
            }
            var blob = blobs(List.of(id)).get(id);
            if (!asBase && GraphContent.hasSimilar(name)) {
                return remember(id, GraphContent.of(name, Blobs.readTriples(blob.additions())));
            }
            return remember(id, GraphContent.complete(name, target -> Blobs.read(blob.additions(), new NodePool(), target)));
        }
    }

    private Map<Long, Encoded> blobs(Collection<Long> ids) {
        var blobs = new HashMap<Long, Encoded>();
        if (!ids.isEmpty()) {
            database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT id, data, removed FROM content WHERE id = ANY (?)")) {
                    statement.setArray(1, connection.createArrayOf("bigint", ids.toArray()));
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            blobs.put(rows.getLong(1), new Encoded(rows.getBytes(2), rows.getBytes(3)));
                        }
                    }
                }
                return null;
            });
            if (!blobs.keySet().containsAll(ids)) {
                throw new IllegalStateException("A content is missing in the database: " + ids);
            }
        }
        return blobs;
    }

    /** Forget the contents that are not in memory now. */
    void clean() {
        known.values().removeIf(reference -> reference.refersTo(null));
    }

    // Write

    /**
     * Write contents that are not in the database, and execute an action in the same transaction.
     *
     * @param repeat if true, the method tries again after a different transaction deleted a content. If not, it throws the exception.
     */
    void write(Collection<GraphContent> contents, boolean repeat, Action action) {
        for (int attempt = 1; ; attempt++) {
            try {
                writeOnce(contents, action);
                return;
            } catch (DatabaseException e) {
                if (!repeat || !e.isReference() || attempt == MAX_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    private void writeOnce(Collection<GraphContent> contents, Action action) {
        forgetDeleted(contents);
        var ids = new IdentityHashMap<GraphContent, Long>();
        Set<GraphContent> added = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var content : contents) {
            if (content.id(this) == null) {
                added.add(content);
            } else {
                ids.put(content, content.id(this));
            }
        }
        var complete = Collections.synchronizedList(new ArrayList<Row>());
        var relative = Collections.synchronizedList(new ArrayList<Row>());
        GraphTasks.forEach(added, content -> {
            var root = content.root();
            if (!content.isComplete() && (added.contains(root) || root.id(this) != null)) {
                relative.add(new Row(content, Blobs.writeChecked(content.added()), Blobs.writeChecked(content.removed())));
            } else {
                complete.add(new Row(content, Blobs.writeChecked(new HashSet<>(content.view().find().toList())), null));
            }
        });
        database.write(connection -> {
            var rows = Stream.concat(complete.stream(), relative.stream()).toList();
            var next = nextIds(connection, rows.size());
            for (int i = 0; i < rows.size(); i++) {
                ids.put(rows.get(i).content(), next.get(i));
            }
            try (var statement = connection.prepareStatement("INSERT INTO content (id, base, data, removed) OVERRIDING SYSTEM VALUE VALUES (?, ?, ?, ?)")) {
                for (var row : rows) {
                    statement.setLong(1, ids.get(row.content()));
                    if (row.removed() == null) {
                        statement.setNull(2, Types.BIGINT);
                    } else {
                        var root = row.content().root();
                        statement.setLong(2, ids.containsKey(root) ? ids.get(root) : root.id(this));
                    }
                    statement.setBytes(3, row.data());
                    statement.setBytes(4, row.removed());
                    statement.addBatch();
                }
                statement.executeBatch();
            }
            action.execute(connection, ids);
            return null;
        });
        added.forEach(content -> remember(ids.get(content), content));
    }

    private static List<Long> nextIds(Connection connection, int number) throws SQLException {
        var ids = new ArrayList<Long>();
        try (var statement = connection.prepareStatement("SELECT nextval(pg_get_serial_sequence('content', 'id')) FROM generate_series(1, ?)")) {
            statement.setInt(1, number);
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    ids.add(rows.getLong(1));
                }
            }
        }
        return ids;
    }

    /** A content in memory can have an identifier that the database deleted, because its last dataset does not exist now. */
    private void forgetDeleted(Collection<GraphContent> contents) {
        var used = new HashMap<Long, GraphContent>();
        contents.stream().flatMap(content -> Stream.of(content, content.root())).filter(content -> content.id(this) != null)
                .forEach(content -> used.put(content.id(this), content));
        if (used.isEmpty()) {
            return;
        }
        database.read(connection -> {
            try (var statement = connection.prepareStatement("SELECT id FROM content WHERE id = ANY (?)")) {
                statement.setArray(1, connection.createArrayOf("bigint", used.keySet().toArray()));
                try (var rows = statement.executeQuery()) {
                    while (rows.next()) {
                        used.remove(rows.getLong(1));
                    }
                }
            }
            return null;
        });
        used.values().forEach(content -> content.setId(this, null));
    }
}
