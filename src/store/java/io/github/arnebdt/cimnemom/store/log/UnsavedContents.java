package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.version.GraphContent;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.LongConsumer;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The contents of the graphs of unsaved commits. The commits are only in the memory of this server. Thus each content has an owner in the database: the
 * server that has the commit. If a server stops without a cleanup, a different one deletes its contents.
 */
// [impl->dsn~unsaved-contents~1]
public final class UnsavedContents {

    /**
     * @param total   the maximum number of the bytes of all servers together
     * @param timeout the time without a sign of life, after which a server lost its contents
     * @param grace   the time between the discard of a commit and the deletion of its contents. A query can still read them.
     */
    public record Limits(long total, Duration timeout, Duration grace) {
        /** The time between two signs of life. It is much shorter than the timeout, thus a slow sign or a lost one has no effect. */
        public Duration signInterval() {
            return timeout.dividedBy(SIGNS);
        }

        /** The time between two cleanups. Thus discarded contents stay for a maximum of approximately two times the grace time. */
        public Duration cleanupInterval() {
            var shortest = grace.compareTo(SHORTEST_CLEANUP) < 0 ? SHORTEST_CLEANUP : grace;
            return shortest.compareTo(signInterval()) < 0 ? shortest : signInterval();
        }

        static final Limits DEFAULT = new Limits(Long.MAX_VALUE, Duration.ofMinutes(5), Duration.ofMinutes(1));
    }

    /** How to divide the timeout. This is no limit, and the operator changes the timeout itself. */
    private static final int SIGNS = 10;
    /** A shorter time between two cleanups only makes work for the database. */
    private static final Duration SHORTEST_CLEANUP = Duration.ofSeconds(1);
    private static final Logger LOG = LoggerFactory.getLogger(UnsavedContents.class);

    /** A content that this server wrote. */
    private static final class Held {
        private final long size;
        /** The number of the unsaved commits that use it. */
        private int commits;

        private Held(long size) {
            this.size = size;
        }
    }

    /** @param due the time of the deletion, from {@link System#nanoTime} */
    private record Discarded(List<UUID> writes, long due) {
    }

    /** @param id the identifier of the transaction in the database. A second attempt for the same commit gets a new one. */
    private record Written(UUID id, List<Long> contents) {
    }

    /** @param since the time of the first check that found this number */
    private record Sign(long beat, long since) {
    }

    private final Database database;
    private final Contents contents;
    private final Limits limits;
    private final Queue<Discarded> discarded = new ConcurrentLinkedQueue<>();
    /** The signs of life of the other servers. Only {@link #clean} uses them. */
    private final Map<UUID, Sign> signs = new HashMap<>();
    /** The time of the last check, or null before the first one. Only {@link #clean} uses it. */
    private Long lastCheck;

    // Use the next fields only with the lock of this object.
    /** The identifier of this process in the database. */
    private UUID server = UUID.randomUUID();
    private boolean isKnown;
    private final Map<Long, Held> held = new HashMap<>();
    private final Map<UUID, Written> commits = new HashMap<>();
    /** The bytes of the contents that an unsaved commit uses. */
    private long used;
    /** The bytes of the transactions that are not complete. */
    private long reserved;
    /** The bytes of the other servers at the last check. */
    private long others;

    UnsavedContents(Database database, Contents contents, Limits limits) {
        this.database = database;
        this.contents = contents;
        this.limits = limits;
    }

    /** The bytes of the contents of this server. */
    synchronized long size() {
        return used;
    }

    /** Only a server with unsaved contents has a row. */
    private synchronized UUID register() {
        if (!isKnown) {
            var id = server;
            // If the answer of the first attempt got lost, the row exists.
            database.write(connection -> execute(connection, "INSERT INTO server (id) VALUES (?) ON CONFLICT DO NOTHING", id));
            isKnown = true;
        }
        return server;
    }

    /** @see EventLog#writeUnsaved */
    long write(long dataset, UUID commit, Map<GraphContent, byte[]> graphs, LongConsumer claim) {
        var owner = register();
        var known = graphs.entrySet().stream().filter(entry -> entry.getValue() != null).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        var written = new long[1];
        var rows = new HashMap<Long, Long>();
        var write = UUID.randomUUID();
        try {
            contents.write(graphs.keySet(), known, true, connection -> requireOwner(connection, owner), sizes -> {
                // This can be a second attempt.
                reserve(-written[0]);
                written[0] = 0;
                long bytes = sizes.values().stream().mapToLong(size -> size).sum();
                // An earlier unsaved commit can have the same content.
                claim.accept(graphs.keySet().stream().mapToLong(content -> sizes.getOrDefault(content, size(content.id(contents)))).sum());
                reserve(bytes);
                written[0] = bytes;
                return (connection, ids) -> {
                    rows.clear();
                    graphs.keySet().forEach(content -> rows.put(ids.get(content), sizes.getOrDefault(content, size(ids.get(content)))));
                    insert(connection, owner, dataset, write, rows);
                };
            });
            hold(owner, commit, new Written(write, List.copyOf(rows.keySet())), rows);
        } catch (DatabaseException e) {
            // Possibly only the answer got lost, and the database contains the rows. Nobody uses them.
            discarded.add(new Discarded(List.of(write), System.nanoTime() + limits.grace().toNanos()));
            throw e;
        } finally {
            reserve(-written[0]);
        }
        return rows.values().stream().mapToLong(size -> size).sum();
    }

    /**
     * Lock the row of the owner before all contents. The deletion of the data of a stopped server uses the same sequence. Otherwise each of the two
     * transactions can wait for the other one.
     */
    private static Void requireOwner(Connection connection, UUID owner) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT 1 FROM server WHERE id = ? FOR KEY SHARE")) {
            statement.setObject(1, owner);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) {
                    throw lost();
                }
            }
        }
        return null;
    }

    private static VersionException lost() {
        return new VersionException(Code.BUSY, "The server had no connection to the database for a long time, and its unsaved work is lost. It discards this work now. Try again in a moment.");
    }

    private synchronized void hold(UUID owner, UUID commit, Written written, Map<Long, Long> rows) {
        if (!owner.equals(server)) {
            throw lost();
        }
        commits.put(commit, written);
        rows.forEach((id, size) -> {
            if (size > 0 && held.computeIfAbsent(id, key -> new Held(size)).commits++ == 0) {
                used += size;
            }
        });
    }

    private static void insert(Connection connection, UUID owner, long dataset, UUID write, Map<Long, Long> rows) throws SQLException {
        try (var statement = connection.prepareStatement("INSERT INTO unsaved_content (server, dataset, write, content, size) VALUES (?, ?, ?, ?, ?)")) {
            for (var row : rows.entrySet()) {
                statement.setObject(1, owner);
                statement.setLong(2, dataset);
                statement.setObject(3, write);
                statement.setLong(4, row.getKey());
                statement.setLong(5, row.getValue());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private synchronized long size(Long content) {
        var known = held.get(content);
        return known == null ? 0 : known.size;
    }

    // [impl->dsn~temporary-limits~1]
    private synchronized void reserve(long bytes) {
        if (bytes > 0 && used + reserved + others > limits.total() - bytes) {
            throw new VersionException(Code.NO_SPACE, "The unsaved work of all users needs more space than the limit of the server. Save or discard unsaved work and calculated results, "
                    + "or calculate fewer times. The operator can increase store.temporary-data.limit (now " + megabytes(limits.total()) + ").");
        }
        reserved += bytes;
    }

    /** A size for a message to a person. */
    // [impl->dsn~temporary-limits~1]
    public static String megabytes(long bytes) {
        return (bytes >> 20) + " MB";
    }

    /** Do this before a transaction that uses the contents of these commits. */
    void lock(Connection connection, List<UUID> commits) throws SQLException {
        UUID owner;
        synchronized (this) {
            if (commits.stream().noneMatch(this.commits::containsKey)) {
                return;
            }
            owner = server;
        }
        requireOwner(connection, owner);
    }

    /** The changes of these commits are permanent, and refer to the contents. */
    void save(Connection connection, List<UUID> saved) throws SQLException {
        List<UUID> known;
        synchronized (this) {
            known = saved.stream().map(commits::get).filter(Objects::nonNull).map(Written::id).toList();
        }
        if (!known.isEmpty()) {
            execute(connection, "DELETE FROM unsaved_content WHERE write = ANY (?)", connection.createArrayOf("uuid", known.toArray()));
        }
    }

    /** The transaction of {@link #save} is complete. */
    synchronized void saved(Collection<UUID> saved) {
        release(saved.stream().map(commits::remove).filter(Objects::nonNull).toList()).forEach(held::remove);
    }

    /** @return the contents that no commit uses now */
    private synchronized List<Long> release(Collection<Written> old) {
        return old.stream().map(Written::contents).flatMap(List::stream).filter(id -> {
            var content = held.get(id);
            if (content == null || --content.commits > 0) {
                return false;
            }
            used -= content.size;
            return true;
        }).toList();
    }

    /** @see EventLog#discardUnsaved */
    synchronized void discard(Collection<UUID> old) {
        var known = old.stream().map(commits::remove).filter(Objects::nonNull).toList();
        if (!known.isEmpty()) {
            release(known);
            discarded.add(new Discarded(known.stream().map(Written::id).toList(), System.nanoTime() + limits.grace().toNanos()));
        }
    }

    /** @see EventLogs#giveSign */
    void giveSign(Runnable discardLost) {
        UUID id;
        synchronized (this) {
            if (!isKnown) {
                return;
            }
            id = server;
        }
        if (database.write(connection -> execute(connection, "UPDATE server SET beat = beat + 1 WHERE id = ?", id)) > 0) {
            return;
        }
        LOG.error("This server gave no sign of life for a long time, and a different server deleted its temporary data. The temporary branches with this data disappear.");
        // Until the end of this action, the server keeps its old identifier. Thus it cannot write, and after an error the next sign does this again.
        discardLost.run();
        synchronized (this) {
            server = UUID.randomUUID();
            isKnown = false;
            held.clear();
            commits.clear();
            discarded.clear();
            used = 0;
        }
    }

    /** @see EventLogs#cleanUnsaved */
    void clean() {
        deleteDiscarded();
        long now = System.nanoTime();
        if (lastCheck == null || now - lastCheck > limits.timeout().toNanos() / 2) {
            // After an interruption of the database, no server could give a sign. Now each one gets the complete time again.
            signs.clear();
        }
        deleteLost(now);
        long bytes = readOthers();
        synchronized (this) {
            others = bytes;
        }
        lastCheck = now;
    }

    private void deleteDiscarded() {
        for (var item : discarded) {
            if (System.nanoTime() - item.due() < 0) {
                continue;
            }
            var deleted = PostgresEventLogs.delete(database, connection -> {
                var found = PostgresEventLogs.delete(connection, "unsaved_content", "write = ANY (?)", "content", connection.createArrayOf("uuid", item.writes().toArray()));
                PostgresEventLogs.deleteContents(connection, found);
                return found;
            });
            synchronized (this) {
                deleted.forEach(id -> held.computeIfPresent(id, (key, content) -> content.commits == 0 ? null : content));
            }
            discarded.remove(item);
        }
    }

    /** Only the clock of this server is important. Thus different times of two computers cause no deletion. */
    private void deleteLost(long now) {
        var beats = database.read(connection -> {
            var found = new HashMap<UUID, Long>();
            try (var statement = connection.prepareStatement("SELECT id, beat FROM server"); var rows = statement.executeQuery()) {
                while (rows.next()) {
                    found.put(rows.getObject(1, UUID.class), rows.getLong(2));
                }
            }
            return found;
        });
        synchronized (this) {
            beats.remove(server);
        }
        signs.keySet().retainAll(beats.keySet());
        beats.forEach((id, beat) -> {
            var sign = signs.get(id);
            if (sign == null || sign.beat() != beat) {
                signs.put(id, new Sign(beat, now));
            } else if (now - sign.since() >= limits.timeout().toNanos()) {
                int number = delete(id, beat);
                signs.remove(id);
                LOG.info("A server stopped without a cleanup. This server deleted its {} unsaved graphs from the database.", number);
            }
        });
    }

    /** @param beat the last sign of life, or null for this server */
    private int delete(UUID owner, Long beat) {
        return PostgresEventLogs.delete(database, connection -> {
            // The lock stops new contents of this owner.
            try (var statement = connection.prepareStatement("SELECT beat FROM server WHERE id = ? FOR UPDATE")) {
                statement.setObject(1, owner);
                try (var rows = statement.executeQuery()) {
                    if (!rows.next() || beat != null && rows.getLong(1) != beat) {
                        return 0;
                    }
                }
            }
            var deleted = new ArrayList<>(PostgresEventLogs.delete(connection, "unsaved_content", "server = ?", "content", owner));
            PostgresEventLogs.deleteContents(connection, deleted);
            execute(connection, "DELETE FROM server WHERE id = ?", owner);
            return deleted.size();
        });
    }

    /** More than one commit can use the same content. */
    private long readOthers() {
        UUID own;
        synchronized (this) {
            own = server;
        }
        return database.read(connection -> {
            try (var statement = connection.prepareStatement("SELECT coalesce(sum(size), 0) FROM (SELECT max(size) AS size FROM unsaved_content WHERE server <> ? GROUP BY content) AS c")) {
                statement.setObject(1, own);
                try (var rows = statement.executeQuery()) {
                    rows.next();
                    return rows.getLong(1);
                }
            }
        });
    }

    /** The unsaved commits disappear with this process. */
    synchronized void close() {
        if (isKnown) {
            try {
                delete(server, null);
            } catch (RuntimeException e) {
                LOG.warn("The server could not delete its temporary data from the database. A different server or the next start does this later.", e);
            }
        }
    }

    private static int execute(Connection connection, String sql, Object... parameters) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) {
                statement.setObject(i + 1, parameters[i]);
            }
            return statement.executeUpdate();
        }
    }
}
