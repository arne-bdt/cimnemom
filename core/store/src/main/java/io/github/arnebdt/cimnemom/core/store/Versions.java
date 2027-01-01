package io.github.arnebdt.cimnemom.core.store;

import io.github.arnebdt.cimnemom.core.store.GraphFiles.Key;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;

/** Writes and opens versions. Each one is complete, or it is a complete version with a small difference. */
final class Versions implements AutoCloseable {

    /** A large graph has many blocks. Thus many threads can encode it, and no value in the database becomes too large. */
    private static final int BLOCK = 100_000;
    /** A version with a larger part of different statements becomes complete. */
    private static final int DIFFERENT_PART = 3;
    /** Two threads that open the same graph use the same lock, and only one of them reads the database. */
    private static final int LOCKS = 1024;

    /** @param base the complete version, or null if this version is complete */
    private record Form(UUID base, int statements) {
    }

    /** A complete version together with all versions that are differences from it */
    private record Family(int versions, long statements) {
        Family with(Family other) {
            return new Family(versions + other.versions, statements + other.statements);
        }
    }

    private record Block(boolean isRemoved, int number, byte[] bytes) {
    }

    private final Database database;
    private final GraphFiles files;
    private final Map<UUID, Form> forms = new ConcurrentHashMap<>();
    /** For each complete version */
    private final Map<UUID, Family> families = new ConcurrentHashMap<>();
    private final Object[] locks = IntStream.range(0, LOCKS).mapToObj(i -> new Object()).toArray();

    Versions(Database database, Path folder) {
        this.database = database;
        database.transaction(connection -> {
            try (var statement = connection.createStatement(); var rows = statement.executeQuery("select id, base, statements from store.version")) {
                while (rows.next()) {
                    add(rows.getObject(1, UUID.class), new Form(rows.getObject(2, UUID.class), rows.getInt(3)));
                }
            }
            return null;
        });
        files = new GraphFiles(folder, forms.keySet(), GraphFiles.SIZE);
    }

    void write(NewVersion version) {
        if (forms.containsKey(version.id())) {
            return;
        }
        var base = version.similar() == null ? null : Objects.requireNonNullElse(form(version.similar()).base(), version.similar());
        var root = base == null ? null : graph(base);
        // A small change of the root needs no complete comparison.
        var graph = version.graph() instanceof ChangedGraph changed && changed.root() == root ? changed : packed(version.graph());
        if (base != null && Difference.size(root, graph) <= Math.min(graph.size() / DIFFERENT_PART, averageSize(base))) {
            var difference = Difference.between(root, graph);
            save(version, new Form(base, difference.size()), packed(difference.added()), packed(difference.removed()));
        } else {
            save(version, new Form(null, graph.size()), packed(graph), null);
        }
    }

    private void add(UUID version, Form form) {
        remove(version);
        forms.put(version, form);
        families.merge(form.base() == null ? version : form.base(), new Family(1, form.statements()), Family::with);
    }

    private void remove(UUID version) {
        var form = forms.remove(version);
        if (form != null) {
            families.computeIfPresent(form.base() == null ? version : form.base(), (base, family) -> family.versions() == 1 ? null : family.with(new Family(-1, -form.statements())));
        }
    }

    /**
     * The average number of saved statements of all versions on a base, with the base. If the next version needs more, a new base makes the average
     * smaller. Thus the daily versions of many years stay small.
     */
    private long averageSize(UUID base) {
        var family = families.get(base);
        return family == null ? 0 : family.statements() / family.versions();
    }

    private static PackedGraph packed(Graph graph) {
        if (graph instanceof PackedGraph packed) {
            return packed;
        }
        var packer = new GraphPacker();
        graph.find().forEachRemaining(packer);
        return (PackedGraph) packer.pack();
    }

    /** @param removed null if the version is complete */
    private void save(NewVersion version, Form form, PackedGraph added, PackedGraph removed) {
        var blocks = Stream.concat(blocks(added, false), removed == null ? Stream.empty() : blocks(removed, true)).parallel()
                .map(block -> new Block(block.isRemoved(), block.number(), Jelly.write((block.isRemoved() ? removed : added).triples(block.number() * BLOCK, (block.number() + 1) * BLOCK)))).toList();
        database.transaction(connection -> {
            try (var statement = connection.createStatement()) {
                // The commit of the save also makes all earlier transactions permanent. Nobody needs the version before.
                statement.execute("set local synchronous_commit = off");
            }
            if (insert(connection, version, form)) {
                insert(connection, version.id(), blocks);
            }
            return null;
        });
        add(new Key(version.id(), false), added);
        if (removed != null) {
            add(new Key(version.id(), true), removed);
        }
        add(version.id(), form);
    }

    private static Stream<Block> blocks(PackedGraph graph, boolean isRemoved) {
        return IntStream.range(0, (graph.size() + BLOCK - 1) / BLOCK).mapToObj(number -> new Block(isRemoved, number, null));
    }

    /** @return false if a different thread wrote the same version */
    private static boolean insert(Connection connection, NewVersion version, Form form) throws SQLException {
        try (var statement = connection.prepareStatement("insert into store.version (id, part, base, statements, inputs) values (?, ?, ?, ?, ?) on conflict (id) do nothing")) {
            statement.setObject(1, version.id());
            statement.setString(2, version.part());
            statement.setObject(3, form.base());
            statement.setInt(4, form.statements());
            statement.setArray(5, connection.createArrayOf("uuid", version.inputs().toArray()));
            return statement.executeUpdate() == 1;
        }
    }

    private static void insert(Connection connection, UUID version, List<Block> blocks) throws SQLException {
        try (var statement = connection.prepareStatement("insert into store.version_bytes (version, removed, block, bytes) values (?, ?, ?, ?)")) {
            for (var block : blocks) {
                statement.setObject(1, version);
                statement.setBoolean(2, block.isRemoved());
                statement.setInt(3, block.number());
                statement.setBytes(4, block.bytes());
                statement.executeUpdate();
            }
        }
    }

    private void add(Key key, PackedGraph graph) {
        if (graph.size() > 0) {
            files.add(key, graph.bytes());
        }
    }

    Graph graph(UUID version) {
        var form = form(version);
        if (form.base() == null) {
            return open(new Key(version, false));
        }
        var root = open(new Key(form.base(), false));
        return form.statements() == 0 ? root : ChangedGraph.of(root, new Difference(open(new Key(version, false)), open(new Key(version, true))));
    }

    private Form form(UUID version) {
        var form = forms.get(version);
        if (form == null) {
            throw new NoSuchElementException("The version " + version + " does not exist.");
        }
        return form;
    }

    private Graph open(Key key) {
        var graph = files.get(key);
        if (graph != null) {
            return graph;
        }
        synchronized (locks[Math.floorMod(key.hashCode(), LOCKS)]) {
            graph = files.get(key);
            return graph != null ? graph : load(key);
        }
    }

    private Graph load(Key key) {
        var packer = new GraphPacker();
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement("select bytes from store.version_bytes where version = ? and removed = ? order by block")) {
                statement.setFetchSize(1);
                statement.setObject(1, key.version());
                statement.setBoolean(2, key.isRemoved());
                try (var rows = statement.executeQuery()) {
                    while (rows.next()) {
                        Jelly.read(rows.getBytes(1), packer);
                    }
                }
            }
            return null;
        });
        var graph = (PackedGraph) packer.pack();
        return graph.size() == 0 ? graph : files.add(key, graph.bytes());
    }

    Set<UUID> inputs(UUID version) {
        form(version);
        return database.transaction(connection -> {
            try (var statement = connection.prepareStatement("select unnest(inputs) from store.version where id = ?")) {
                statement.setObject(1, version);
                return uuids(statement);
            }
        });
    }

    Set<UUID> unnamed() {
        return database.transaction(connection -> {
            try (var statement = connection.prepareStatement("select id from store.version v where not exists (select from store.entry where version = v.id)")) {
                return uuids(statement);
            }
        });
    }

    private static Set<UUID> uuids(PreparedStatement statement) throws SQLException {
        var found = new HashSet<UUID>();
        try (var rows = statement.executeQuery()) {
            while (rows.next()) {
                found.add(rows.getObject(1, UUID.class));
            }
        }
        return found;
    }

    /** First the versions with a base, because then possibly nothing needs the base. */
    void delete(Collection<UUID> versions) {
        for (var hasBase : List.of(true, false)) {
            var deleted = database.transaction(connection -> {
                // A transaction that uses a version at this moment locks its row. Such a version stays.
                try (var statement = connection.prepareStatement("""
                        delete from store.version where id in (
                          select id from store.version v where id = any (?) and (base is not null) = ?
                            and not exists (select from store.entry where version = v.id)
                            and not exists (select from store.version where base = v.id)
                          for update skip locked)
                        returning id""")) {
                    statement.setArray(1, connection.createArrayOf("uuid", versions.toArray()));
                    statement.setBoolean(2, hasBase);
                    return uuids(statement);
                }
            });
            deleted.forEach(this::remove);
            files.delete(deleted);
        }
    }

    @Override
    public void close() {
        files.close();
    }
}
