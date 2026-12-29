package io.github.arnebdt.cimnemom.nmm.register;

import io.github.arnebdt.cimnemom.data.Database;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The rows of the exchange log for the imports that the store saves in the background. Each action also changes the entries of these imports in the
 * register, in the same transaction.
 */
// [impl->dsn~import-saving~1]
// [impl->dsn~exchange-log~4]
public interface SavingLog {

    /**
     * An import whose commit the database possibly does not contain.
     *
     * @param before      the newest commit of the branch before the import
     * @param description what the import contained, for a person who must send it again
     */
    record Saving(String dataset, String branch, UUID before, UUID commit, String author, String description) {
    }

    /** Write the row and the entries before the commit. After an exception, the row possibly exists, because a connection can break after the transaction. */
    void start(Saving saving, List<String> models, List<Register.Entry> entries);

    /** Delete the row and the entries. The commit never existed. */
    void cancel(Saving saving);

    /**
     * Write the result.
     *
     * @param problem the text for the author, or null if the database contains the commit. With a text, the entries disappear.
     * @return false if there is no row, for example because somebody deleted the dataset. Then nothing changes. A repetition of the same action gives true.
     */
    boolean end(Saving saving, String problem);

    /** All imports without a result, from old to new. */
    List<Saving> open();

    /** The import that made a commit. */
    Optional<ExchangeLog.Entry> find(String dataset, UUID commit);

    private static ExchangeLog.Entry row(Saving saving, List<String> models) {
        return new ExchangeLog.Entry(0, Instant.now().truncatedTo(ChronoUnit.MILLIS), ExchangeLog.Type.IMPORT, ExchangeLog.Result.SAVING, saving.author(), saving.commit(), models, null, null);
    }

    private static ExchangeLog.Result result(String problem) {
        return problem == null ? ExchangeLog.Result.DONE : ExchangeLog.Result.FAILED;
    }

    /** For a service without a database. */
    final class Memory implements SavingLog {

        private final ExchangeLog.Memory log;
        private final Register register;
        private final Map<UUID, Saving> open = new LinkedHashMap<>();

        public Memory(ExchangeLog.Memory log, Register register) {
            this.log = log;
            this.register = register;
        }

        @Override
        public synchronized void start(Saving saving, List<String> models, List<Register.Entry> entries) {
            log.insert(saving.dataset(), row(saving, models));
            open.put(saving.commit(), saving);
            register.add(saving.dataset(), entries);
        }

        @Override
        public synchronized void cancel(Saving saving) {
            open.remove(saving.commit());
            if (log.rows.removeIf(row -> saving.commit().equals(row.entry().commit()) && row.entry().result() == ExchangeLog.Result.SAVING)) {
                register.delete(saving.dataset(), List.of(saving.commit()));
            }
        }

        @Override
        public synchronized boolean end(Saving saving, String problem) {
            open.remove(saving.commit());
            var result = result(problem);
            var row = log.rows.stream().filter(item -> saving.commit().equals(item.entry().commit()) && item.entry().type() == ExchangeLog.Type.IMPORT).findFirst().orElse(null);
            if (row == null || row.entry().result() != ExchangeLog.Result.SAVING) {
                return row != null && row.entry().result() == result;
            }
            var old = row.entry();
            log.replace(row, new ExchangeLog.Entry(old.id(), old.time(), old.type(), result, old.author(), old.commit(), old.models(), problem, null));
            if (problem != null) {
                register.delete(saving.dataset(), List.of(saving.commit()));
            }
            return true;
        }

        @Override
        public synchronized List<Saving> open() {
            return List.copyOf(open.values());
        }

        @Override
        public Optional<ExchangeLog.Entry> find(String dataset, UUID commit) {
            return log.entries(dataset, Integer.MAX_VALUE).stream().filter(entry -> entry.type() == ExchangeLog.Type.IMPORT && commit.equals(entry.commit())).findFirst();
        }
    }

    /** The rows in PostgreSQL. */
    record Postgres(Database database) implements SavingLog {

        @Override
        public void start(Saving saving, List<String> models, List<Register.Entry> entries) {
            database.write(connection -> {
                Register.Postgres.insert(connection, saving.dataset(), entries);
                return insert(connection, saving, row(saving, models));
            });
        }

        private static int insert(Connection connection, Saving saving, ExchangeLog.Entry row) throws SQLException {
            try (var statement = connection.prepareStatement("INSERT INTO exchange (dataset, time, type, result, author, commit, models, branch, before_commit, description) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                statement.setString(1, saving.dataset());
                statement.setObject(2, row.time().atOffset(ZoneOffset.UTC));
                statement.setString(3, row.type().name());
                statement.setString(4, row.result().name());
                statement.setString(5, ExchangeLog.Postgres.text(saving.author()));
                statement.setObject(6, saving.commit());
                statement.setArray(7, connection.createArrayOf("text", row.models().stream().map(ExchangeLog.Postgres::text).toArray()));
                statement.setString(8, saving.branch());
                statement.setObject(9, saving.before());
                statement.setString(10, ExchangeLog.Postgres.text(saving.description()));
                return statement.executeUpdate();
            }
        }

        @Override
        public void cancel(Saving saving) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("DELETE FROM exchange WHERE type = 'IMPORT' AND commit = ? AND result = 'SAVING'")) {
                    statement.setObject(1, saving.commit());
                    return statement.executeUpdate() == 0 ? 0 : Register.Postgres.delete(connection, saving.dataset(), List.of(saving.commit()));
                }
            });
        }

        @Override
        public boolean end(Saving saving, String problem) {
            return database.write(connection -> {
                try (var statement = connection.prepareStatement("UPDATE exchange SET result = ?, detail = ? WHERE type = 'IMPORT' AND commit = ? AND result = 'SAVING'")) {
                    statement.setString(1, result(problem).name());
                    statement.setString(2, ExchangeLog.Postgres.text(problem));
                    statement.setObject(3, saving.commit());
                    if (statement.executeUpdate() == 0) {
                        // Possibly, an earlier attempt was successful, but its answer was lost.
                        return hasResult(connection, saving, result(problem));
                    }
                }
                if (problem != null) {
                    Register.Postgres.delete(connection, saving.dataset(), List.of(saving.commit()));
                }
                return true;
            });
        }

        private static boolean hasResult(Connection connection, Saving saving, ExchangeLog.Result result) throws SQLException {
            try (var statement = connection.prepareStatement("SELECT 1 FROM exchange WHERE type = 'IMPORT' AND commit = ? AND result = ?")) {
                statement.setObject(1, saving.commit());
                statement.setString(2, result.name());
                try (var rows = statement.executeQuery()) {
                    return rows.next();
                }
            }
        }

        @Override
        public List<Saving> open() {
            return database.read(connection -> {
                var found = new ArrayList<Saving>();
                try (var statement = connection.prepareStatement("SELECT dataset, branch, before_commit, commit, author, description FROM exchange WHERE result = 'SAVING' ORDER BY id");
                     var rows = statement.executeQuery()) {
                    while (rows.next()) {
                        found.add(new Saving(rows.getString(1), rows.getString(2), rows.getObject(3, UUID.class), rows.getObject(4, UUID.class), rows.getString(5), rows.getString(6)));
                    }
                }
                return found;
            });
        }

        @Override
        public Optional<ExchangeLog.Entry> find(String dataset, UUID commit) {
            return new ExchangeLog.Postgres(database).select(dataset, "AND type = 'IMPORT' AND commit = ? ORDER BY id DESC LIMIT 1", commit).stream().findFirst();
        }
    }
}
