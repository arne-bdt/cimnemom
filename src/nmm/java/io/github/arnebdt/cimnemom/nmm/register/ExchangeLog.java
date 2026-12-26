package io.github.arnebdt.cimnemom.nmm.register;

import io.github.arnebdt.cimnemom.data.Database;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;

/** The permanent list of all imports and exports. */
// [impl->dsn~exchange-log~2]
public interface ExchangeLog {

    /**
     * One import or export.
     *
     * @param commit the new commit of an import, or the exported commit, or null if there is none
     * @param models the identifiers of the models that the server read or wrote
     * @param detail the cause of a failure, or null
     */
    record Entry(Instant time, Type type, Result result, String author, UUID commit, List<String> models, String detail) {
    }

    enum Type { IMPORT, EXPORT }

    enum Result { DONE, NO_CHANGE, FAILED }

    void add(String dataset, Entry entry);

    /** The entries of a dataset from new to old. */
    List<Entry> entries(String dataset, int limit);

    void delete(String dataset);

    /** A list for tests. The data is lost at the end of the process. */
    final class Memory implements ExchangeLog {

        private record Row(String dataset, Entry entry) {
        }

        private final ConcurrentLinkedDeque<Row> rows = new ConcurrentLinkedDeque<>();

        @Override
        public void add(String dataset, Entry entry) {
            rows.addFirst(new Row(dataset, entry));
        }

        @Override
        public void delete(String dataset) {
            rows.removeIf(row -> row.dataset().equalsIgnoreCase(dataset));
        }

        @Override
        public List<Entry> entries(String dataset, int limit) {
            return rows.stream().filter(row -> row.dataset().equalsIgnoreCase(dataset)).map(Row::entry).limit(limit).toList();
        }
    }

    /** The list in PostgreSQL. */
    record Postgres(Database database) implements ExchangeLog {

        @Override
        public void delete(String dataset) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("DELETE FROM exchange WHERE lower(dataset) = lower(?)")) {
                    statement.setString(1, dataset);
                    return statement.executeUpdate();
                }
            });
        }

        @Override
        public void add(String dataset, Entry entry) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("INSERT INTO exchange "
                        + "(dataset, time, type, result, author, commit, models, detail) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
                    statement.setString(1, dataset);
                    statement.setObject(2, entry.time().atOffset(ZoneOffset.UTC));
                    statement.setString(3, entry.type().name());
                    statement.setString(4, entry.result().name());
                    statement.setString(5, text(entry.author()));
                    statement.setObject(6, entry.commit());
                    statement.setArray(7, connection.createArrayOf("text", entry.models().stream().map(Postgres::text).toArray()));
                    statement.setString(8, text(entry.detail()));
                    return statement.executeUpdate();
                }
            });
        }

        /** PostgreSQL cannot store the character with the code 0. */
        private static String text(String text) {
            return text == null ? null : text.replace("\0", "");
        }

        @Override
        public List<Entry> entries(String dataset, int limit) {
            return database.read(connection -> {
                var entries = new ArrayList<Entry>();
                try (var statement = connection.prepareStatement("SELECT time, type, result, author, commit, models, detail "
                        + "FROM exchange WHERE lower(dataset) = lower(?) ORDER BY id DESC LIMIT ?")) {
                    statement.setString(1, dataset);
                    statement.setInt(2, limit);
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            entries.add(new Entry(rows.getObject(1, OffsetDateTime.class).toInstant(), Type.valueOf(rows.getString(2)),
                                    Result.valueOf(rows.getString(3)), rows.getString(4), rows.getObject(5, UUID.class),
                                    List.of((String[]) rows.getArray(6).getArray()), rows.getString(7)));
                        }
                    }
                }
                return entries;
            });
        }
    }
}
