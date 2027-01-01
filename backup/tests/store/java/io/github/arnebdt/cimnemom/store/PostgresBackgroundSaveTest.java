package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.store.SaveQueue.State;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.PostgresEventLogs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import java.sql.DriverManager;
import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs all tests of the save in the background with a PostgreSQL database. */
// [utest->dsn~background-saving~2]
@Testcontainers
class PostgresBackgroundSaveTest extends BackgroundSaveTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    private Database database;

    @Override
    EventLogs logs() {
        database = Database.open(Database.Settings.of(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 4), "store").orElseThrow();
        database.write(connection -> connection.createStatement().execute("TRUNCATE dataset, event, delta, snapshot, content, loaded_branch, server, unsaved_content"));
        return new PostgresEventLogs(database);
    }

    /** During a failover, the database answers but accepts no change. */
    @Test
    void aReadOnlyDatabaseOnlyDelaysTheSave() throws Exception {
        try (var admin = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()); var statement = admin.createStatement()) {
            statement.execute("ALTER SYSTEM SET default_transaction_read_only = on");
            statement.execute("SELECT pg_reload_conf()");
            var store = new VersionStore(new PostgresEventLogs(database).open("one"), Clock.systemUTC(), "", Duration.ofSeconds(30), new SaveLimit(10_000_000), Duration.ofMillis(20));
            try {
                awaitReadOnly("on");
                var changes = new Changes();
                changes.in(G).add(value(1));
                var commit = store.commitLater(Selector.MAIN, null, new VersionStore.NewCommit(null, null, false), new Commit.Info("Ada", "import"), changes, state -> { }).orElseThrow();
                // This is sufficient for more than five attempts.
                assertThat(store.saving(commit.id(), Duration.ofSeconds(3)).state()).isEqualTo(State.SAVING);
                assertThat(store.saving(commit.id(), Duration.ZERO).problem()).contains("cannot save data now");
                statement.execute("SET default_transaction_read_only = off");
                statement.execute("ALTER SYSTEM RESET default_transaction_read_only");
                statement.execute("SELECT pg_reload_conf()");
                assertThat(store.saving(commit.id(), Duration.ofSeconds(30)).state()).isEqualTo(State.SAVED);
            } finally {
                statement.execute("SET default_transaction_read_only = off");
                statement.execute("ALTER SYSTEM RESET default_transaction_read_only");
                statement.execute("SELECT pg_reload_conf()");
                awaitReadOnly("off");
            }
        }
    }

    private void awaitReadOnly(String value) throws InterruptedException {
        while (!value.equals(database.read(connection -> {
            try (var rows = connection.createStatement().executeQuery("SHOW default_transaction_read_only")) {
                rows.next();
                return rows.getString(1);
            }
        }))) {
            Thread.sleep(20);
        }
    }

    /** The queue needs the database until its end. */
    @AfterEach
    @Override
    void close() {
        super.close();
        database.close();
    }
}
