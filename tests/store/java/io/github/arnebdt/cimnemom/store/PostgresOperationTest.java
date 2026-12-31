package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.PostgresEventLogs;
import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** The database decides which of two servers saves a change. */
// [utest->dsn~named-operations~1]
@Testcontainers
class PostgresOperationTest extends OperationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    private Database database;

    @Override
    EventLogs logs() {
        database = Database.open(Database.Settings.of(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 8), "store").orElseThrow();
        database.write(connection -> connection.createStatement().execute("TRUNCATE dataset, event, delta, snapshot, content, loaded_branch, server, unsaved_content, operation"));
        return new PostgresEventLogs(database);
    }

    @AfterEach
    void close() {
        database.close();
    }

    private static Optional<UUID> commit(Datasets server, Operation operation, String value) {
        try {
            return server.get("grid").commit("main", null, VersionStore.NewCommit.DEFAULT, INFO, operation, state -> change(value)).map(io.github.arnebdt.cimnemom.version.Commit::id);
        } catch (VersionException e) {
            assertThat(e.code()).isEqualTo(VersionException.Code.OLD_ATTEMPT);
            return Optional.empty();
        }
    }

    /** The new attempt waits for a change that is not complete, and then finds its commit. */
    @Test
    void aNewAttemptWaitsForACommitInProgress() throws Exception {
        datasets.openOperation("grid", attempt(1));
        var id = UUID.randomUUID();
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<Optional<UUID>> opened = database.write(connection -> {
                connection.createStatement().executeUpdate("UPDATE operation SET commit = '" + id + "' WHERE attempt = 1 AND commit IS NULL");
                var waiting = threads.submit(() -> datasets.openOperation("grid", attempt(2)));
                try {
                    Thread.sleep(300);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                assertThat(waiting.isDone()).isFalse();
                return waiting;
            });
            assertThat(opened.get(10, TimeUnit.SECONDS)).contains(id);
        }
    }

    /** An open operation must not wait for the lock of the dataset, because a large import can have it. */
    @Test
    void openingDoesNotWaitForTheDataset() throws Exception {
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var importing = threads.submit(() -> datasets.get("grid").commit("main", null, INFO, state -> {
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return change("import");
            }));
            Thread.sleep(200);
            long start = System.nanoTime();
            datasets.openOperation("grid", attempt(1));
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));
            assertThat(importing.isDone()).isFalse();
            importing.get();
        }
    }

    @Test
    void eitherTheCommitOrTheNewAttemptIsFirst() throws Exception {
        var other = server(new PostgresEventLogs(database));
        int commits = 0;
        int refused = 0;
        // After a commit, the next attempt comes earlier, and otherwise later. Thus the two requests stay near to each other on each computer.
        long delay = 4_000_000;
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 300; i++) {
                var name = "race/" + i;
                var value = "v" + i;
                datasets.openOperation("grid", new Operation(name, 1));
                var saved = threads.submit(() -> {
                    Thread.sleep(Duration.ofNanos(ThreadLocalRandom.current().nextLong(4_000_000)));
                    return commit(datasets, new Operation(name, 1), value);
                });
                long longest = 2 * delay;
                var seen = threads.submit(() -> {
                    Thread.sleep(Duration.ofNanos(ThreadLocalRandom.current().nextLong(longest)));
                    return other.openOperation("grid", new Operation(name, 2));
                });
                assertThat(seen.get()).isEqualTo(saved.get());
                if (saved.get().isPresent()) {
                    commits++;
                    delay = Math.max(100_000, delay * 9 / 10);
                } else {
                    refused++;
                    delay = delay * 10 / 9;
                }
            }
        }
        assertThat(commits).isPositive();
        assertThat(refused).isPositive();
        // Exactly the commits that the operations know are in the branch. One more is the start of the dataset.
        other.get("grid").refresh();
        assertThat(other.get("grid").history(io.github.arnebdt.cimnemom.version.Selector.DEFAULT, commit -> true, 1000)).hasSize(commits + 1);
    }
}
