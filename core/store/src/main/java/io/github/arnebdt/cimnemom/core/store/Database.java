package io.github.arnebdt.cimnemom.core.store;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import javax.sql.DataSource;

/** Transactions, and the lock that stops a second process with the same database. */
final class Database implements AutoCloseable {

    /** The number of the lock. It only must be different from the other locks in this database. */
    private static final long ONE_PROCESS = 0x63696d6e656d6f6dL;

    interface Work<T> {
        T run(Connection connection) throws SQLException;
    }

    private final DataSource source;
    private Connection lock;

    /** @throws IllegalStateException if a different process uses the database */
    Database(DataSource source) {
        this.source = source;
        requireOnlyProcess();
    }

    /** If the connection with the lock broke, for example after a restart of the database, get the lock again. */
    synchronized void requireOnlyProcess() {
        try {
            if (lock != null && lock.isValid(0)) {
                return;
            }
            close();
            lock = source.getConnection();
            try (var statement = lock.createStatement(); var result = statement.executeQuery("select pg_try_advisory_lock(" + ONE_PROCESS + ")")) {
                result.next();
                if (!result.getBoolean(1)) {
                    close();
                    throw new IllegalStateException("A different server uses the database. Only one server can use it at a time.");
                }
            }
        } catch (SQLException e) {
            throw failure(e);
        }
    }

    <T> T transaction(Work<T> work) {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                var result = work.run(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException | Error e) {
                rollback(connection, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure(e);
        }
    }

    private static void rollback(Connection connection, Throwable reason) {
        try {
            connection.rollback();
        } catch (SQLException e) {
            reason.addSuppressed(e);
        }
    }

    private static StoreException failure(SQLException e) {
        return new StoreException("The database does not do its work: " + e.getMessage(), e);
    }

    /** Wait for the end of each open save of this history, also of one with a broken connection. */
    static void lock(Connection connection, UUID history) throws SQLException {
        try (var statement = connection.prepareStatement("select pg_advisory_xact_lock(?)")) {
            statement.setLong(1, history.getMostSignificantBits() ^ history.getLeastSignificantBits());
            statement.execute();
        }
    }

    static String text(Instant time) {
        return time.equals(Instant.MIN) ? "-infinity" : time.equals(Instant.MAX) ? "infinity" : time.toString();
    }

    static Instant time(OffsetDateTime time) {
        return time.equals(OffsetDateTime.MIN) ? Instant.MIN : time.equals(OffsetDateTime.MAX) ? Instant.MAX : time.toInstant();
    }

    @Override
    public synchronized void close() {
        if (lock != null) {
            // A connection can go back to a pool. Thus its end is not sufficient to release the lock.
            try (var closed = lock; var statement = closed.createStatement()) {
                statement.execute("select pg_advisory_unlock_all()");
            } catch (SQLException e) {
                // The connection is broken, and the database released the lock.
            } finally {
                lock = null;
            }
        }
    }
}
