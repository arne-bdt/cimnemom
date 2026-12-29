package io.github.arnebdt.cimnemom.data;

import com.zaxxer.hikari.HikariDataSource;
import io.github.arnebdt.cimnemom.settings.Range;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;

/** The PostgreSQL database of one service. */
public final class Database implements AutoCloseable {

    /** The address for a service without a database. All its data is lost at the end of the process. */
    public static final String MEMORY = "memory:";

    /**
     * The connection to the database.
     *
     * @param url  a JDBC address, or "memory:"
     * @param pool the maximum number of connections
     * @param timeout the time limit for one statement, or null for the default
     */
    public record Settings(String url, String user, String password, Integer pool, Duration timeout) {

        /** @param service the start of the names of these settings */
        // [impl->dsn~limit-settings~1]
        public void examine(String service) {
            Range.number(service + ".database.pool", pool, 1, Range.MANY);
            Range.time(service + ".database.timeout", timeout, Range.SHORT, Range.DAY);
        }
    }

    /** An action with a connection. */
    public interface Action<T> {
        T execute(Connection connection) throws SQLException;
    }

    /** The database did not do the action. */
    public static final class DatabaseException extends RuntimeException {
        public DatabaseException(SQLException cause) {
            super("The database did not do the action: " + cause.getMessage(), cause);
        }

        /** The row refers to a row that does not exist, or a different row still refers to it. */
        public boolean isReference() {
            return "23503".equals(((SQLException) getCause()).getSQLState());
        }

        /**
         * The database does not accept the values: they are incorrect (class 22), they do not agree with a rule of a table (23), or they are too large
         * (54). All other errors come from the state of the database. Then the same action can succeed later.
         */
        // [impl->dsn~background-saving~2]
        public boolean isAboutData() {
            var state = ((SQLException) getCause()).getSQLState();
            return state != null && (state.startsWith("22") || state.startsWith("23") || state.startsWith("54"));
        }

        /** The other process was faster, or the name exists. */
        public boolean isDuplicate() {
            return "23505".equals(((SQLException) getCause()).getSQLState());
        }
    }

    /** The time limit for a connection to the server. */
    private static final int CONNECT_SECONDS = 10;
    private static final Duration TIMEOUT = Duration.ofMinutes(5);
    /** The database ends a statement first, and then the connection can continue. */
    private static final int MORE_SECONDS = 15;

    private final HikariDataSource source;

    private Database(HikariDataSource source) {
        this.source = source;
    }

    /**
     * Open the database and update its tables.
     *
     * @param schema the PostgreSQL schema of the service. Its migrations are in the folder db/SCHEMA.
     * @return empty if the operator selected the memory
     */
    // [impl->dsn~database-setting~2]
    public static Optional<Database> open(Settings settings, String schema) {
        if (settings != null) {
            settings.examine(schema);
        }
        if (settings == null || settings.url() == null || settings.url().isBlank()) {
            throw new IllegalArgumentException("The setting database.url is missing. Use a JDBC address of PostgreSQL. "
                    + "For a test, \"" + MEMORY + "\" keeps the data only until the end of the process.");
        }
        if (settings.url().equals(MEMORY)) {
            return Optional.empty();
        }
        var connect = Map.of("connectTimeout", String.valueOf(CONNECT_SECONDS), "loginTimeout", String.valueOf(CONNECT_SECONDS), "tcpKeepAlive", "true");
        // An update of the tables can copy all data. Thus its statements have no time limit.
        var tables = Flyway.configure(Database.class.getClassLoader()).dataSource(settings.url(), settings.user(), settings.password()).jdbcProperties(connect)
                .schemas(schema).createSchemas(true).locations("classpath:db/" + schema).load();
        requireKnownTables(tables, schema);
        tables.migrate();
        var timeout = settings.timeout() == null ? TIMEOUT : settings.timeout();
        var source = new HikariDataSource();
        connect.forEach(source::addDataSourceProperty);
        source.addDataSourceProperty("options", "-c statement_timeout=" + timeout.toMillis());
        // Without this limit, a lost connection stops all changes of a dataset.
        source.addDataSourceProperty("socketTimeout", String.valueOf(timeout.plusMillis(999).toSeconds() + MORE_SECONDS));
        source.setJdbcUrl(settings.url());
        source.setUsername(settings.user());
        source.setPassword(settings.password());
        source.setMaximumPoolSize(settings.pool() == null ? 10 : settings.pool());
        source.setSchema(schema);
        source.setPoolName(schema);
        return Optional.of(new Database(source));
    }

    /** Flyway only writes a warning if a newer version of cimnemom changed the tables. This version could then damage the data. */
    // [impl->dsn~newer-tables~1]
    private static void requireKnownTables(Flyway tables, String schema) {
        var newer = Arrays.stream(tables.info().applied()).filter(change -> change.getState() == MigrationState.FUTURE_SUCCESS || change.getState() == MigrationState.FUTURE_FAILED).toList();
        if (!newer.isEmpty()) {
            throw new IllegalStateException("A newer version of cimnemom changed the tables in the schema " + schema + " (version " + newer.getLast().getVersion()
                    + "). Use that version or a newer one, or restore a backup from before the update.");
        }
    }

    /** The connection of the transaction that all actions of the present thread belong to. */
    private final ScopedValue<Connection> joined = ScopedValue.newInstance();

    private <T> T join(Action<T> action) {
        try {
            return action.execute(joined.get());
        } catch (SQLException e) {
            throw new DatabaseException(e);
        }
    }

    /** Execute an action. All other actions with this database in the same thread, until its end, belong to the same transaction. */
    public <T> T writeTogether(Action<T> action) {
        return write(connection -> ScopedValue.where(joined, connection).call(() -> action.execute(connection)));
    }

    public <T> T read(Action<T> action) {
        if (joined.isBound()) {
            return join(action);
        }
        try (var connection = source.getConnection()) {
            return action.execute(connection);
        } catch (SQLException e) {
            throw new DatabaseException(e);
        }
    }

    /** Execute all changes or none of them. */
    public <T> T write(Action<T> action) {
        if (joined.isBound()) {
            return join(action);
        }
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                var result = action.execute(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new DatabaseException(e);
        }
    }

    public boolean isReady() {
        return read(connection -> connection.isValid(2));
    }

    @Override
    public void close() {
        source.close();
    }
}
