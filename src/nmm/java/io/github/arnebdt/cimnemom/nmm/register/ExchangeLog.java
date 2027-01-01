package io.github.arnebdt.cimnemom.nmm.register;

import io.github.arnebdt.cimnemom.data.Database;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/** The permanent list of all imports and exports. */
// [impl->dsn~exchange-log~5]
public interface ExchangeLog {

    /**
     * One import or export.
     *
     * @param id       the number of the exchange. A later exchange has a higher number. It is 0 for a new entry.
     * @param commit   the new commit of an import, or the exported commit, or null if there is none
     * @param models   the identifiers of the models that the server read or wrote
     * @param detail   the cause of a failure, or a text about models that an export left out, or null
     * @param receiver the system or the organization that gets an export, or null
     */
    record Entry(long id, Instant time, Type type, Result result, String author, UUID commit, List<String> models, String detail, String receiver) {
    }

    enum Type {
        IMPORT, EXPORT,
        /**
         * Only for an entry of the {@link Register} in a study: the source of the study knows this model, but the study does not contain this version. The
         * commit of the entry is in the source.
         */
        SOURCE
    }

    /** With the result SAVING, the store has the import, but the database does not. The row then changes to DONE or FAILED. */
    enum Result { DONE, NO_CHANGE, FAILED, SAVING }

    void add(String dataset, Entry entry);

    /** The entries of a dataset from new to old. */
    List<Entry> entries(String dataset, int limit);

    /**
     * The models that a receiver got with successful exports, from the last to the first export.
     *
     * @param models the identifiers that the client needs. The list does not contain others.
     * @param last   the number of the last exchange that counts
     */
    List<String> sent(String dataset, String receiver, Collection<String> models, long last);

    Optional<Entry> find(String dataset, long id);

    void delete(String dataset);

    /** A list for tests. The data is lost at the end of the process. */
    final class Memory implements ExchangeLog {

        record Row(String dataset, Entry entry) {
        }

        /** From new to old. */
        final List<Row> rows = new CopyOnWriteArrayList<>();
        private final AtomicLong number = new AtomicLong();

        @Override
        public void add(String dataset, Entry entry) {
            insert(dataset, entry);
        }

        synchronized long insert(String dataset, Entry entry) {
            long id = number.incrementAndGet();
            rows.add(0, new Row(dataset, new Entry(id, entry.time(), entry.type(), entry.result(), entry.author(), entry.commit(), entry.models(), entry.detail(), entry.receiver())));
            return id;
        }

        /** The entry keeps its place. */
        void replace(Row old, Entry entry) {
            rows.replaceAll(row -> row.equals(old) ? new Row(row.dataset(), entry) : row);
        }

        @Override
        public void delete(String dataset) {
            rows.removeIf(row -> row.dataset().equalsIgnoreCase(dataset));
        }

        @Override
        public List<Entry> entries(String dataset, int limit) {
            return rows.stream().filter(row -> row.dataset().equalsIgnoreCase(dataset)).map(Row::entry).limit(limit).toList();
        }

        @Override
        public Optional<Entry> find(String dataset, long id) {
            return entries(dataset, Integer.MAX_VALUE).stream().filter(entry -> entry.id() == id).findFirst();
        }

        @Override
        public List<String> sent(String dataset, String receiver, Collection<String> models, long last) {
            return entries(dataset, Integer.MAX_VALUE).stream().filter(entry -> entry.id() <= last && receiver.equals(entry.receiver()) && entry.type() == Type.EXPORT && entry.result() == Result.DONE)
                    .flatMap(entry -> entry.models().stream()).filter(models::contains).distinct().toList();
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
                        + "(dataset, time, type, result, author, commit, models, detail, receiver) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    statement.setString(1, dataset);
                    statement.setObject(2, entry.time().atOffset(ZoneOffset.UTC));
                    statement.setString(3, entry.type().name());
                    statement.setString(4, entry.result().name());
                    statement.setString(5, text(entry.author()));
                    statement.setObject(6, entry.commit());
                    statement.setArray(7, connection.createArrayOf("text", entry.models().stream().map(Postgres::text).toArray()));
                    statement.setString(8, text(entry.detail()));
                    statement.setString(9, text(entry.receiver()));
                    return statement.executeUpdate();
                }
            });
        }

        /** PostgreSQL cannot store the character with the code 0. */
        static String text(String text) {
            return text == null ? null : text.replace("\0", "");
        }

        @Override
        public List<Entry> entries(String dataset, int limit) {
            return select(dataset, "ORDER BY id DESC LIMIT ?", limit);
        }

        @Override
        public Optional<Entry> find(String dataset, long id) {
            return select(dataset, "AND id = ?", id).stream().findFirst();
        }

        List<Entry> select(String dataset, String condition, Object value) {
            return database.read(connection -> {
                var entries = new ArrayList<Entry>();
                try (var statement = connection.prepareStatement("SELECT id, time, type, result, author, commit, models, detail, receiver "
                        + "FROM exchange WHERE lower(dataset) = lower(?) " + condition)) {
                    statement.setString(1, dataset);
                    statement.setObject(2, value);
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            entries.add(new Entry(rows.getLong(1), rows.getObject(2, OffsetDateTime.class).toInstant(), Type.valueOf(rows.getString(3)),
                                    Result.valueOf(rows.getString(4)), rows.getString(5), rows.getObject(6, UUID.class),
                                    List.of((String[]) rows.getArray(7).getArray()), rows.getString(8), rows.getString(9)));
                        }
                    }
                }
                return entries;
            });
        }

        @Override
        public List<String> sent(String dataset, String receiver, Collection<String> models, long last) {
            return database.read(connection -> {
                var found = new ArrayList<String>();
                try (var statement = connection.prepareStatement("SELECT model FROM exchange, unnest(models) AS model WHERE lower(dataset) = lower(?) AND receiver = ? "
                        + "AND type = 'EXPORT' AND result = 'DONE' AND model = ANY(?) AND id <= ? GROUP BY model ORDER BY max(id) DESC")) {
                    statement.setString(1, dataset);
                    statement.setString(2, text(receiver));
                    statement.setArray(3, connection.createArrayOf("text", models.toArray()));
                    statement.setLong(4, last);
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            found.add(rows.getString(1));
                        }
                    }
                }
                return found;
            });
        }
    }
}
