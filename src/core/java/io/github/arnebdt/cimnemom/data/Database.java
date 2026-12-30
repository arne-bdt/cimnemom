package io.github.arnebdt.cimnemom.data;

import com.zaxxer.hikari.HikariDataSource;
import io.github.arnebdt.cimnemom.settings.Range;
import java.sql.BatchUpdateException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** The PostgreSQL database of one service. */
public final class Database implements AutoCloseable {

    /** The address for a service without a database. All its data is lost at the end of the process. */
    public static final String MEMORY = "memory:";

    /**
     * The connection to the database.
     *
     * @param url            a JDBC address, or "memory:"
     * @param pool           the maximum number of connections
     * @param timeout        the time limit for one statement
     * @param connectTimeout the time limit for a new connection
     * @param answerReserve  the time after the limit of a statement until the service closes a connection without an answer. The database ends a
     *                       statement first, and then the connection can continue.
     * @param poolWait       the time that a request waits for a free connection
     * @param minIdle        the number of connections that stay open without work. The default is the size of the pool.
     * @param idle           the time after which the pool closes one of the other connections without work
     * @param lifetime       the time after which the pool replaces a connection
     * @param readyTimeout   the time limit for the examination if the database is ready
     */
    public record Settings(String url, String user, String password, Integer pool, @DefaultValue("5m") Duration timeout, @DefaultValue("10s") Duration connectTimeout,
            @DefaultValue("15s") Duration answerReserve, @DefaultValue("30s") Duration poolWait, Integer minIdle, @DefaultValue("10m") Duration idle,
            @DefaultValue("30m") Duration lifetime, @DefaultValue("2s") Duration readyTimeout) {

        /** The settings with the defaults for all other values */
        public static Settings of(String url, String user, String password, int pool) {
            return of(url, user, password, pool, Duration.ofMinutes(5));
        }

        public static Settings of(String url, String user, String password, int pool, Duration timeout) {
            return new Settings(url, user, password, pool, timeout, Duration.ofSeconds(10), Duration.ofSeconds(15), Duration.ofSeconds(30), null,
                    Duration.ofMinutes(10), Duration.ofMinutes(30), Duration.ofSeconds(2));
        }

        /** Use a size for the pool that comes from the number of threads, if the operator did not select one. */
        public Settings withPool(int standard) {
            int size = pool == null ? standard : pool;
            return new Settings(url, user, password, size, timeout, connectTimeout, answerReserve, poolWait, minIdle == null ? Integer.valueOf(size) : minIdle, idle, lifetime, readyTimeout);
        }

        /** @param service the start of the names of these settings */
        // [impl->dsn~limit-settings~1]
        private void examine(String service) {
            var name = service + ".database.";
            Range.number(name + "pool", pool, 1, Range.MANY);
            Range.time(name + "timeout", timeout, Range.SHORT, Range.DAY);
            Range.time(name + "connect-timeout", connectTimeout, SECOND, HOUR);
            Range.time(name + "answer-reserve", answerReserve, SECOND, HOUR);
            Range.time(name + "pool-wait", poolWait, Duration.ofMillis(250), HOUR);
            Range.number(name + "min-idle", minIdle, 0, pool);
            Range.time(name + "idle", idle, Duration.ofSeconds(10), Range.DAY);
            Range.time(name + "lifetime", lifetime, Duration.ofSeconds(30), Range.DAY);
            Range.time(name + "ready-timeout", readyTimeout, SECOND, Duration.ofMinutes(1));
        }
    }

    /** An action with a connection. */
    public interface Action<T> {
        T execute(Connection connection) throws SQLException;
    }

    /** The database did not do the action. */
    public static final class DatabaseException extends RuntimeException {
        /** The code of the error from the SQL standard, or null. */
        private final String state;

        public DatabaseException(SQLException cause) {
            super("The database did not do the action: " + first(cause).getMessage(), first(cause));
            state = first(cause).getSQLState();
        }

        /** The error of a batch contains the statement with all its bytes. That is too much for a log. */
        private static SQLException first(SQLException cause) {
            return cause instanceof BatchUpdateException && cause.getNextException() != null ? cause.getNextException() : cause;
        }

        /** The row refers to a row that does not exist, or a different row still refers to it. */
        public boolean isReference() {
            return "23503".equals(state);
        }

        /**
         * The database does not accept the values: they are incorrect (class 22), they do not agree with a rule of a table (23), or they are too large
         * (54). All other errors come from the state of the database. Then the same action can succeed later.
         */
        // [impl->dsn~background-saving~2]
        public boolean isAboutData() {
            return state != null && (state.startsWith("22") || state.startsWith("23") || state.startsWith("54"));
        }

        /** The disk of the database, or the space that it can use, is full. */
        // [impl->dsn~temporary-limits~1]
        public boolean isFull() {
            return "53100".equals(state);
        }

        /** The other process was faster, or the name exists. */
        public boolean isDuplicate() {
            return "23505".equals(state);
        }
    }

    private static final Logger LOG = LoggerFactory.getLogger(Database.class);
    /** The database driver counts complete seconds, and it reads zero as "no limit". */
    private static final Duration SECOND = Duration.ofSeconds(1);
    private static final Duration HOUR = Duration.ofHours(1);

    /** A service with few threads also has many small requests at the same time. */
    public static final int SMALLEST_POOL = 10;

    private final HikariDataSource source;
    private final Duration readyTimeout;

    private Database(HikariDataSource source, Duration readyTimeout) {
        this.source = source;
        this.readyTimeout = readyTimeout;
    }

    /**
     * Open the database and update its tables.
     *
     * @param schema the PostgreSQL schema of the service. Its migrations are in the folder db/SCHEMA.
     * @return empty if the operator selected the memory
     */
    // [impl->dsn~database-setting~3]
    public static Optional<Database> open(Settings settings, String schema) {
        if (settings == null || settings.url() == null || settings.url().isBlank()) {
            throw new IllegalArgumentException("The setting database.url is missing. Use a JDBC address of PostgreSQL. "
                    + "For a test, \"" + MEMORY + "\" keeps the data only until the end of the process.");
        }
        var checked = settings.withPool(SMALLEST_POOL);
        checked.examine(schema);
        if (settings.url().equals(MEMORY)) {
            return Optional.empty();
        }
        var connectSeconds = String.valueOf(seconds(checked.connectTimeout()));
        var connect = Map.of("connectTimeout", connectSeconds, "loginTimeout", connectSeconds, "tcpKeepAlive", "true");
        // An update of the tables can copy all data. Thus its statements have no time limit.
        var tables = Flyway.configure(Database.class.getClassLoader()).dataSource(settings.url(), settings.user(), settings.password()).jdbcProperties(connect)
                .schemas(schema).createSchemas(true).locations("classpath:db/" + schema).load();
        requireKnownTables(tables, schema);
        tables.migrate();
        examineConnections(tables, checked.pool(), schema);
        var timeout = checked.timeout();
        var source = new HikariDataSource();
        connect.forEach(source::addDataSourceProperty);
        source.addDataSourceProperty("options", "-c statement_timeout=" + timeout.toMillis());
        // Without this limit, a lost connection stops all changes of a dataset.
        source.addDataSourceProperty("socketTimeout", String.valueOf(seconds(timeout) + seconds(checked.answerReserve())));
        source.setJdbcUrl(settings.url());
        source.setUsername(settings.user());
        source.setPassword(settings.password());
        source.setMaximumPoolSize(checked.pool());
        source.setMinimumIdle(checked.minIdle());
        source.setConnectionTimeout(checked.poolWait().toMillis());
        // The test of a connection before its use must not need more time than the request can wait.
        source.setValidationTimeout(Math.min(source.getValidationTimeout(), checked.poolWait().toMillis()));
        source.setMaxLifetime(checked.lifetime().toMillis());
        source.setIdleTimeout(checked.idle().toMillis());
        source.setSchema(schema);
        source.setPoolName(schema);
        return Optional.of(new Database(source, checked.readyTimeout()));
    }

    private static int seconds(Duration time) {
        return Math.toIntExact(time.plusMillis(999).toSeconds());
    }

    /**
     * The connections of all services and of the backup together must not be more than the server permits. A service does not know the settings of
     * the other ones, thus it counts their open connections.
     */
    // [impl->dsn~database-limits~1]
    private static void examineConnections(Flyway tables, int pool, String schema) {
        try (var connection = tables.getConfiguration().getDataSource().getConnection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT current_setting('max_connections')::int - current_setting('superuser_reserved_connections')::int "
                     + "- current_setting('reserved_connections')::int, (SELECT count(*) FROM pg_stat_activity WHERE datid IS NOT NULL AND pid <> pg_backend_pid())")) {
            rows.next();
            int most = rows.getInt(1);
            int others = rows.getInt(2);
            if (pool + others > most) {
                LOG.warn("The setting {}.database.pool permits {} connections, and other programs have {} open connections. The database permits {}. Increase max_connections in "
                        + "config/postgresql.conf, or decrease the pools. Otherwise requests can fail.", schema, pool, others, most);
            }
        } catch (SQLException e) {
            // This is only advice. An older server does not know all of these settings.
            LOG.debug("The number of connections is not known.", e);
        }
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

    /** If requests use all connections, the database operates. Then the examination must not wait for one of them. */
    // [impl->dsn~health~2]
    public boolean isReady() {
        var pool = source.getHikariPoolMXBean();
        if (pool != null && pool.getActiveConnections() >= source.getMaximumPoolSize()) {
            return true;
        }
        return read(connection -> connection.isValid(seconds(readyTimeout)));
    }

    @Override
    public void close() {
        source.close();
    }
}
