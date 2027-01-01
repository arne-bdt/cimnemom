package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.version.GraphContent;
import io.github.arnebdt.cimnemom.version.GraphFiles;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import io.github.arnebdt.cimnemom.version.MissingGraphException;
import io.github.arnebdt.cimnemom.version.NodePool;
import java.lang.ref.WeakReference;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads and writes the complete graphs in the table "content". A graph that is similar to a different graph contains only the
 * differences. All datasets share the graphs in memory: the server reads each content only one time.
 */
// [impl->dsn~content-base~1]
final class Contents {

    private static final Logger LOG = LoggerFactory.getLogger(Contents.class);
    private static final int MAX_ATTEMPTS = 5;

    /**
     * @param base the identifier of the complete graph, or null if the content is complete
     * @param file the description of the complete graph, or null if it is not known
     */
    record Reference(long id, Long base, Description file) {
    }

    /** @param hash the SHA-256 value of the data in the database */
    record Description(String hash, int triples) {
        static Description of(byte[] data, int triples) {
            try {
                return new Description(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)), triples);
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /** An action in the same transaction, after the server wrote the contents. */
    interface Action {
        void execute(Connection connection, Map<GraphContent, Long> ids) throws SQLException;
    }

    /** Makes the action after the encoding, directly before the transaction. */
    interface Preparation {
        /** @param bytes the size of each content that the database gets now */
        Action prepare(Map<GraphContent, Long> bytes);
    }

    /** @param removed the removed triples of the base, or null if the content is complete */
    private record Row(GraphContent content, byte[] data, byte[] removed, Description description) {
    }

    private final Database database;
    /** The files for large graphs, or null. */
    private final GraphFiles files;
    /** The contents in memory. The map does not keep them there. */
    private final Map<Long, WeakReference<GraphContent>> known = new ConcurrentHashMap<>();
    /** The contents whose data does not have the correct hash value. */
    private final Set<Long> damaged = ConcurrentHashMap.newKeySet();
    /** Two threads must not read the same large graph at the same time. */
    private final Object[] locks = IntStream.range(0, GraphTasks.settings().tuning().locks()).mapToObj(i -> new Object()).toArray();

    Contents(Database database, GraphFiles files) {
        this.database = database;
        this.files = files;
    }

    // Read

    Map<Node, GraphContent> read(Map<Node, Reference> references) {
        references.values().forEach(reference -> {
            if (damaged.contains(reference.id()) || reference.base() != null && damaged.contains(reference.base())) {
                throw new MissingGraphException("The content " + reference.id() + " is damaged.");
            }
        });
        var result = new ConcurrentHashMap<Node, GraphContent>();
        var relative = new HashMap<Node, Reference>();
        references.forEach((name, reference) -> {
            var content = inMemory(reference.id());
            if (content != null) {
                result.put(name, content);
            } else if (reference.base() == null) {
                result.put(name, readComplete(name, reference.id(), reference.file(), false));
            } else {
                relative.put(name, reference);
            }
        });
        var blobs = blobs(relative.values().stream().map(Reference::id).toList());
        relative.forEach((name, reference) -> {
            var blob = blobs.get(reference.id());
            var base = readComplete(name, reference.base(), reference.file(), true);
            result.put(name, remember(reference.id(), GraphContent.relative(base, Blobs.readTriples(blob.additions()), Blobs.readTriples(blob.deletions()))));
        });
        return result;
    }

    private GraphContent inMemory(long id) {
        var reference = known.get(id);
        var content = reference == null ? null : reference.get();
        return content == null || content.isMissing() ? null : content;
    }

    private GraphContent remember(long id, GraphContent content) {
        content.setId(this, id);
        known.put(id, new WeakReference<>(content));
        return content;
    }

    /**
     * Read a content without a base.
     *
     * @param file   the description from the database, or null
     * @param asBase if false, the graph in memory can use a similar graph as its base
     */
    private GraphContent readComplete(Node name, long id, Description file, boolean asBase) {
        synchronized (locks[(int) (id % locks.length)]) {
            var content = inMemory(id);
            if (content != null && (content.isComplete() || !asBase)) {
                return content;
            }
            if (files != null && files.accepts(name.toString())) {
                var known = file != null ? file : describe(id);
                if (files.accepts(name.toString(), known.triples())) {
                    return remember(id, GraphContent.inFile(name, known.triples(), source(id, known.hash())));
                }
            }
            var blob = blobs(List.of(id)).get(id);
            if (!asBase && GraphContent.hasSimilar(name)) {
                return remember(id, GraphContent.of(name, Blobs.readTriples(blob.additions())));
            }
            return remember(id, GraphContent.complete(name, target -> Blobs.read(blob.additions(), new NodePool(), target)));
        }
    }

    // [impl->dsn~graph-files~3]
    private Supplier<Graph> source(long id, String hash) {
        return () -> files.open(hash, () -> {
            var data = blobs(List.of(id)).get(id).additions();
            if (!Description.of(data, 0).hash().equals(hash)) {
                // The next calculation of the state must not use this content again.
                damaged.add(id);
                throw new MissingGraphException("The content " + id + " is damaged.");
            }
            return data;
        });
    }

    /** Get the description of a content. The first commit of a graph can store the content without it. */
    // [impl->dsn~graph-files~3]
    private Description describe(long id) {
        var known = database.read(connection -> {
            try (var statement = connection.prepareStatement("SELECT encode(hash, 'hex'), triples FROM content WHERE id = ? AND hash IS NOT NULL")) {
                statement.setLong(1, id);
                try (var rows = statement.executeQuery()) {
                    return rows.next() ? new Description(rows.getString(1), rows.getInt(2)) : null;
                }
            }
        });
        if (known != null) {
            return known;
        }
        var data = blobs(List.of(id)).get(id).additions();
        var triples = new int[1];
        Blobs.read(data, NodePool.NONE, triple -> triples[0]++);
        var description = Description.of(data, triples[0]);
        database.write(connection -> {
            try (var statement = connection.prepareStatement("UPDATE content SET hash = decode(?, 'hex'), triples = ? WHERE id = ?")) {
                statement.setString(1, description.hash());
                statement.setInt(2, description.triples());
                statement.setLong(3, id);
                return statement.executeUpdate();
            }
        });
        return description;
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
                throw new MissingGraphException("A content is missing in the database: " + ids);
            }
        }
        return blobs;
    }

    /** Forget the contents that are not in memory now. */
    void clean() {
        known.values().removeIf(reference -> reference.refersTo(null));
    }

    /** The contents whose triples are not in the memory. The database must keep them while a state uses them. */
    // [impl->dsn~graph-files~3]
    List<Long> inFiles() {
        return known.entrySet().stream().filter(entry -> {
            var content = entry.getValue().get();
            return content != null && content.usesFile();
        }).map(Map.Entry::getKey).toList();
    }

    void close() {
        if (files != null) {
            files.close();
        }
    }

    /** Delete the files of the contents that the database does not contain now. */
    // [impl->dsn~graph-files~3]
    void cleanFiles() {
        if (files == null) {
            return;
        }
        files.clean(hashes -> database.read(connection -> {
            var found = new HashSet<String>();
            try (var statement = connection.prepareStatement("SELECT encode(hash, 'hex') FROM content WHERE encode(hash, 'hex') = ANY (?)")) {
                statement.setArray(1, connection.createArrayOf("text", hashes.toArray()));
                try (var rows = statement.executeQuery()) {
                    while (rows.next()) {
                        found.add(rows.getString(1));
                    }
                }
            }
            return found;
        }));
    }

    // Write

    /**
     * Write contents that are not in the database, and execute an action in the same transaction.
     *
     * @param repeat if true, the method tries again after a different transaction deleted a content. If not, it throws the exception.
     */
    void write(Collection<GraphContent> contents, boolean repeat, Supplier<Action> action) {
        write(contents, Map.of(), repeat, connection -> null, bytes -> action.get());
    }

    /**
     * @param known the bytes of complete contents that a client sent. The method does not make them again.
     * @param first the first action of the transaction, for example a lock
     */
    void write(Collection<GraphContent> contents, Map<GraphContent, byte[]> known, boolean repeat, Database.Action<?> first, Preparation action) {
        for (int attempt = 1; ; attempt++) {
            try {
                writeOnce(contents, known, first, action);
                return;
            } catch (DatabaseException e) {
                if (!repeat || !e.isReference() || attempt == MAX_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    private void writeOnce(Collection<GraphContent> contents, Map<GraphContent, byte[]> known, Database.Action<?> first, Preparation preparation) {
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
        // The complete graphs, for example of the last time, are the largest work. Thus they come first.
        GraphTasks.forEach(added.stream().sorted(Comparator.comparing(content -> !content.isComplete())).toList(), content -> {
            var root = content.root();
            if (!content.isComplete() && (added.contains(root) || root.id(this) != null)) {
                relative.add(new Row(content, Blobs.writeChecked(content.added()), Blobs.writeChecked(content.removed()), null));
            } else {
                var data = content.isComplete() ? known.get(content) : null;
                if (data == null) {
                    data = Blobs.writeChecked(new HashSet<>(content.view().find().toList()));
                } else {
                    Blobs.requireCorrect(content.view().stream());
                }
                complete.add(new Row(content, data, null, Description.of(data, content.size())));
            }
        });
        var sizes = new IdentityHashMap<GraphContent, Long>();
        Stream.concat(complete.stream(), relative.stream()).forEach(row -> sizes.put(row.content(), row.data().length + (row.removed() == null ? 0L : row.removed().length)));
        var action = preparation.prepare(sizes);
        database.write(connection -> {
            first.execute(connection);
            var rows = Stream.concat(complete.stream(), relative.stream()).toList();
            var next = nextIds(connection, rows.size());
            for (int i = 0; i < rows.size(); i++) {
                ids.put(rows.get(i).content(), next.get(i));
            }
            try (var statement = connection.prepareStatement("INSERT INTO content (id, base, data, removed, hash, triples) "
                    + "OVERRIDING SYSTEM VALUE VALUES (?, ?, ?, ?, decode(?, 'hex'), ?)")) {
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
                    statement.setString(5, row.description() == null ? null : row.description().hash());
                    statement.setObject(6, row.description() == null ? null : row.description().triples(), Types.INTEGER);
                    statement.addBatch();
                }
                statement.executeBatch();
            }
            action.execute(connection, ids);
            return null;
        });
        added.forEach(content -> remember(ids.get(content), content));
        complete.stream().filter(row -> row.content().series() != null && files != null && files.accepts(row.content().series(), row.content().size()))
                .forEach(row -> row.content().moveToFile(source(ids.get(row.content()), row.description().hash())));
        if (!known.isEmpty()) {
            makeFiles(complete);
        }
    }

    /** Make the files of calculated results before a user needs them. The bytes are still in memory. */
    // [impl->dsn~unsaved-contents~2]
    private void makeFiles(List<Row> complete) {
        var rows = complete.stream().filter(row -> row.content().isComplete() && row.content().usesFile()).toList();
        if (!rows.isEmpty()) {
            Thread.ofVirtual().name("make-files").start(() -> GraphTasks.forEach(rows, row -> {
                try {
                    files.open(row.description().hash(), row::data);
                } catch (RuntimeException e) {
                    // The first search tries again, for example with the bytes from the database.
                    LOG.debug("The server could not make the file of a new graph.", e);
                }
            }));
        }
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
