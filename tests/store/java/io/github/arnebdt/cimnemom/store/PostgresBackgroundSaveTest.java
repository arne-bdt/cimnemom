package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.PostgresEventLogs;
import org.junit.jupiter.api.AfterEach;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Runs all tests of the save in the background with a PostgreSQL database. */
// [utest->dsn~background-saving~1]
@Testcontainers
class PostgresBackgroundSaveTest extends BackgroundSaveTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    private Database database;

    @Override
    EventLogs logs() {
        database = Database.open(new Database.Settings(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 4, null), "store").orElseThrow();
        database.write(connection -> connection.createStatement().execute("TRUNCATE dataset, event, delta, snapshot, content, loaded_branch"));
        return new PostgresEventLogs(database);
    }

    /** The queue needs the database until its end. */
    @AfterEach
    @Override
    void close() {
        super.close();
        database.close();
    }
}
