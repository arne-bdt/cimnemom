package io.github.arnebdt.cimnemom.core.store;

import java.sql.Array;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Stream;

/** The changes and the entries of all histories. The newest state of each used history is in the memory. */
final class Histories {

    private final Database database;
    private final Map<UUID, State> newest = new ConcurrentHashMap<>();
    private final Map<UUID, Object> locks = new ConcurrentHashMap<>();

    Histories(Database database) {
        this.database = database;
    }

    State newest(UUID history) {
        return newest.computeIfAbsent(history, id -> database.transaction(connection -> {
            // If a save lost its connection, its end can come later. Wait for it.
            Database.lock(connection, id);
            try (var statement = connection.prepareStatement("select coalesce(max(number), 0) from store.change where history = ?")) {
                statement.setObject(1, id);
                try (var rows = statement.executeQuery()) {
                    rows.next();
                    return read(connection, id, rows.getInt(1));
                }
            }
        }));
    }

    State state(UUID history, int number) {
        var last = newest(history);
        if (number < 0 || number > last.number()) {
            throw new IllegalArgumentException("The history has no change " + number + ".");
        }
        return number == last.number() ? last : database.transaction(connection -> read(connection, history, number));
    }

    private static State read(Connection connection, UUID history, int number) throws SQLException {
        try (var statement = connection.prepareStatement("""
                select part, from_time, until_time, version from store.entry
                where history = ? and since <= ? and (ended is null or ended > ?)""")) {
            statement.setObject(1, history);
            statement.setInt(2, number);
            statement.setInt(3, number);
            var entries = new ArrayList<Entry>();
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    entries.add(new Entry(rows.getString(1), time(rows, 2), time(rows, 3), rows.getObject(4, UUID.class)));
                }
            }
            return new State(history, number, Entries.of(entries));
        }
    }

    private static Instant time(ResultSet rows, int column) throws SQLException {
        return Database.time(rows.getObject(column, OffsetDateTime.class));
    }

    List<SavedChange> changes(UUID history) {
        return database.transaction(connection -> changes(connection, null, history));
    }

    Optional<SavedChange> change(UUID id) {
        return database.transaction(connection -> changes(connection, id, null)).stream().findFirst();
    }

    /** One change or all changes of a history. The other parameter is null. */
    private static List<SavedChange> changes(Connection connection, UUID change, UUID ofHistory) throws SQLException {
        try (var statement = connection.prepareStatement("select id, history, number, at, who, text, parts from store.change where id = ? or history = ? order by number desc")) {
            statement.setObject(1, change);
            statement.setObject(2, ofHistory);
            var found = new ArrayList<SavedChange>();
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    found.add(new SavedChange(rows.getObject(1, UUID.class), rows.getObject(2, UUID.class), rows.getInt(3), time(rows, 4), rows.getString(5), rows.getString(6),
                            Set.of((String[]) rows.getArray(7).getArray())));
                }
            }
            return found;
        }
    }

    SavedChange save(State before, Entries after, UUID id, String who, String text, Store.Addition addition) throws OutdatedException {
        var history = before.history();
        synchronized (locks.computeIfAbsent(history, key -> new Object())) {
            var known = change(id);
            if (known.isPresent()) {
                return known.get();
            }
            var present = newest(history);
            if (present.number() != before.number()) {
                throw new OutdatedException(present);
            }
            var ended = without(present.entries(), after);
            var added = without(after, present.entries());
            var parts = new TreeSet<String>();
            Stream.of(ended, added).flatMap(List::stream).map(Entry::part).forEach(parts::add);
            var change = new SavedChange(id, history, before.number() + 1, Instant.now().truncatedTo(ChronoUnit.MICROS), who, text, parts);
            try {
                database.transaction(connection -> {
                    Database.lock(connection, history);
                    write(connection, change, ended, added);
                    addition.write(connection);
                    return null;
                });
            } catch (StoreException e) {
                // The answer to the commit can be lost. Only the database knows if it saved the change.
                newest.remove(history);
                var saved = database.transaction(connection -> {
                    Database.lock(connection, history);
                    return changes(connection, id, null);
                });
                if (saved.isEmpty()) {
                    throw e;
                }
                return saved.getFirst();
            }
            newest.put(history, new State(history, change.number(), after));
            return change;
        }
    }

    private static List<Entry> without(Entries entries, Entries others) {
        var known = new HashSet<>(others.all());
        return entries.all().stream().filter(entry -> !known.contains(entry)).toList();
    }

    private static void write(Connection connection, SavedChange change, List<Entry> ended, List<Entry> added) throws SQLException {
        try (var statement = connection.prepareStatement("insert into store.change (id, history, number, at, who, text, parts) values (?, ?, ?, ?, ?, ?, ?)")) {
            statement.setObject(1, change.id());
            statement.setObject(2, change.history());
            statement.setInt(3, change.number());
            statement.setObject(4, change.at().atOffset(ZoneOffset.UTC));
            statement.setString(5, change.who());
            statement.setString(6, change.text());
            statement.setArray(7, connection.createArrayOf("text", change.parts().toArray()));
            statement.executeUpdate();
        }
        try (var statement = connection.prepareStatement("""
                update store.entry e set ended = ? from unnest(?::text[], ?::timestamptz[]) as old (part, from_time)
                where e.history = ? and e.ended is null and e.part = old.part and e.from_time = old.from_time""")) {
            statement.setInt(1, change.number());
            statement.setArray(2, texts(connection, ended, Entry::part));
            statement.setArray(3, texts(connection, ended, entry -> Database.text(entry.from())));
            statement.setObject(4, change.history());
            statement.executeUpdate();
        }
        try (var statement = connection.prepareStatement("""
                insert into store.entry (history, part, from_time, until_time, version, since)
                select ?, part, from_time, until_time, version, ?
                from unnest(?::text[], ?::timestamptz[], ?::timestamptz[], ?::uuid[]) as new (part, from_time, until_time, version)""")) {
            statement.setObject(1, change.history());
            statement.setInt(2, change.number());
            statement.setArray(3, texts(connection, added, Entry::part));
            statement.setArray(4, texts(connection, added, entry -> Database.text(entry.from())));
            statement.setArray(5, texts(connection, added, entry -> Database.text(entry.until())));
            statement.setArray(6, texts(connection, added, entry -> entry.version().toString()));
            statement.executeUpdate();
        }
    }

    private static Array texts(Connection connection, List<Entry> entries, Function<Entry, String> value) throws SQLException {
        return connection.createArrayOf("text", entries.stream().map(value).toArray());
    }
}
