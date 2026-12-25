package io.github.arnebdt.cimnemom.data;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;
import org.flywaydb.core.Flyway;

/** The PostgreSQL database of one service. */
public final class Database implements AutoCloseable {

    /** The address for a service without a database. All its data is lost at the end of the process. */
    public static final String MEMORY = "memory:";

    /**
     * The connection to the database.
     *
     * @param url  a JDBC address, or "memory:"
     * @param pool the maximum number of connections
     */
    public record Settings(String url, String user, String password, Integer pool) {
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

        /** The other process was faster, or the name exists. */
        public boolean isDuplicate() {
            return "23505".equals(((SQLException) getCause()).getSQLState());
        }
    }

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
    // [impl->dsn~database-setting~1]
    public static Optional<Database> open(Settings settings, String schema) {
        if (settings == null || settings.url() == null || settings.url().isBlank()) {
            throw new IllegalArgumentException("The setting database.url is missing. Use a JDBC address of PostgreSQL. "
                    + "For a test, \"" + MEMORY + "\" keeps the data only until the end of the process.");
        }
        if (settings.url().equals(MEMORY)) {
            return Optional.empty();
        }
        var source = new HikariDataSource();
        source.setJdbcUrl(settings.url());
        source.setUsername(settings.user());
        source.setPassword(settings.password());
        source.setMaximumPoolSize(settings.pool() == null ? 10 : settings.pool());
        source.setSchema(schema);
        source.setPoolName(schema);
        Flyway.configure(Database.class.getClassLoader()).dataSource(source).schemas(schema).createSchemas(true)
                .locations("classpath:db/" + schema).load().migrate();
        return Optional.of(new Database(source));
    }

    public <T> T read(Action<T> action) {
        try (var connection = source.getConnection()) {
            return action.execute(connection);
        } catch (SQLException e) {
            throw new DatabaseException(e);
        }
    }

    /** Execute all changes or none of them. */
    public <T> T write(Action<T> action) {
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
