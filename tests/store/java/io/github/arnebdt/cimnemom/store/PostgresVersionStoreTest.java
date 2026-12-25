package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.PostgresEventLogs;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Runs all tests of the version store with a PostgreSQL database. */
// [utest->dsn~event-log~2]
// [utest->dsn~jelly-blobs~1]
@Testcontainers
class PostgresVersionStoreTest extends VersionStoreTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    private Database database;

    @Override
    EventLogs logs() {
        database = Database.open(new Database.Settings(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 4), "store")
                .orElseThrow();
        database.write(connection -> connection.createStatement()
                .execute("TRUNCATE dataset, event, delta, snapshot, content, loaded_branch"));
        return new PostgresEventLogs(database);
    }

    @AfterEach
    void close() {
        database.close();
    }

    // [utest->dsn~loaded-branches~1]
    @Test
    void theBranchesOfAnOldDatabaseStayInMemory() throws Exception {
        try (var connection = POSTGRES.createConnection(""); var statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE old");
        }
        var url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/old");
        Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()).schemas("store").createSchemas(true)
                .locations("classpath:db/store").target("1").load().migrate();
        try (var connection = DriverManager.getConnection(url, POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.createStatement()) {
            statement.execute("INSERT INTO store.dataset (name) VALUES ('grid')");
            var id = "\"01a2aa12-4837-7883-adf1-3bdf5c63ee8d\"";
            int number = 0;
            for (var event : List.of("BRANCH main " + id, "BRANCH study " + id, "BRANCH gone " + id, "TAG t " + id, "BRANCH gone null")) {
                var parts = event.split(" ");
                statement.execute("INSERT INTO store.event VALUES (1, " + ++number + ", now(), '{\"type\":\"" + parts[0] + "\",\"name\":\"" + parts[1]
                        + "\",\"target\":" + parts[2] + "}')");
            }
        }
        try (var migrated = Database.open(new Database.Settings(url, POSTGRES.getUsername(), POSTGRES.getPassword(), 2), "store").orElseThrow()) {
            assertThat(new PostgresEventLogs(migrated).loaded()).isEqualTo(Map.of("grid", Set.of("main", "study")));
        }
    }
}
