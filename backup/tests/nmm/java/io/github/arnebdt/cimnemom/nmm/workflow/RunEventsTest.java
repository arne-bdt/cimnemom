package io.github.arnebdt.cimnemom.nmm.workflow;

import static io.github.arnebdt.cimnemom.nmm.workflow.ProgressTest.definition;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.data.Sql;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** The sequence of the events of all runs. A reader that knows a position must not miss an event before it. */
// [utest->dsn~workflow-events~1]
class RunEventsTest extends EngineTestBase {

    private static final Definition TWO = definition("a", "b after a:done");

    private List<RunLog.Event> after(long position) {
        return new RunLog(client.runs).events(position, 10_000).events();
    }

    private long arrange() {
        assertThat(client.runs.arrange(10_000)).isFalse();
        return new RunLog(client.runs).position();
    }

    @Test
    void anEntryThatEndsLateGetsALatePosition() throws Exception {
        long before = arrange();
        var slow = start(TWO, "slow");
        long known = arrange();
        assertThat(after(before)).extracting(RunLog.Event::type).containsExactly("RUN_CREATED", "RUN_STARTED");
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl() + "&currentSchema=nmm", POSTGRES.getUsername(), POSTGRES.getPassword())) {
            connection.setAutoCommit(false);
            var text = "INSERT INTO workflow_event (run, type) SELECT id, 'LATE' FROM workflow_run WHERE public_id = ? RETURNING id";
            long small = Sql.query(connection, text, row -> row.getLong(1), slow).getFirst();
            var fast = start(TWO, "fast");
            // The open transaction does not stop the events of other runs.
            long next = arrange();
            assertThat(after(known)).extracting(RunLog.Event::run).containsExactly(fast, fast);
            assertThat(count("SELECT min(id) FROM workflow_event WHERE position > " + known)).isGreaterThan(small);
            connection.commit();
            assertThat(arrange()).isEqualTo(next + 1);
            assertThat(after(next)).singleElement().satisfies(event -> assertThat(List.of(event.type(), event.run())).containsExactly("LATE", slow));
        }
    }

    @Test
    void onlyOneServerGivesPositionsAtATime() throws Exception {
        start(TWO, "grid");
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl() + "&currentSchema=nmm", POSTGRES.getUsername(), POSTGRES.getPassword())) {
            connection.setAutoCommit(false);
            Sql.query(connection, "SELECT last FROM workflow_position FOR NO KEY UPDATE", row -> null);
            // The second server does not wait, and it finds the events later.
            assertThat(client.runs.arrange(100)).isFalse();
            assertThat(count("SELECT count(*) FROM workflow_event WHERE position IS NULL")).isEqualTo(2);
            connection.rollback();
        }
        assertThat(client.runs.arrange(1)).isTrue();
        arrange();
        assertThat(count("SELECT count(*) FROM workflow_event WHERE position IS NULL")).isZero();
    }

    /** Two servers do many runs, and two other ones give the positions. A reader reads them during this time. */
    @Test
    void aReaderGetsEachEventOneTimeInItsSequence() throws Exception {
        long position = arrange();
        for (int i = 0; i < 2; i++) {
            new Engine(4).start();
        }
        var isEnd = new CountDownLatch(1);
        var arrangers = new ArrayList<CompletableFuture<Void>>();
        for (int i = 0; i < 2; i++) {
            var server = new Engine(0);
            arrangers.add(CompletableFuture.runAsync(() -> {
                try {
                    while (!isEnd.await(3, TimeUnit.MILLISECONDS)) {
                        server.runs.arrange(7);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
        }
        var runs = new ArrayList<UUID>();
        for (int i = 0; i < 30; i++) {
            runs.add(start(TWO, "grid" + i));
        }
        var log = new RunLog(client.runs);
        var found = new ArrayList<RunLog.Event>();
        // Each run has 2 events at its start, 2 for each step, and 1 at its end.
        for (long end = System.nanoTime() + Duration.ofSeconds(60).toNanos(); found.size() < 7 * runs.size() && System.nanoTime() < end; ) {
            var part = log.events(position, 11);
            found.addAll(part.events());
            position = part.events().isEmpty() ? position : part.events().getLast().position();
            assertThat(part.places().keySet()).containsAll(part.events().stream().map(RunLog.Event::run).toList());
        }
        isEnd.countDown();
        for (var arranger : arrangers) {
            arranger.get();
        }
        assertThat(found).extracting(RunLog.Event::position).isSorted().doesNotHaveDuplicates();
        var types = found.stream().collect(Collectors.groupingBy(RunLog.Event::run, Collectors.mapping(RunLog.Event::type, Collectors.toList())));
        assertThat(types.keySet()).containsExactlyInAnyOrderElementsOf(runs);
        assertThat(types.values()).allSatisfy(list -> assertThat(list).containsExactly("RUN_CREATED", "RUN_STARTED", "STEP_STARTED", "STEP_DONE", "STEP_STARTED", "STEP_DONE", "RUN_DONE"));
        assertThat(found).filteredOn(event -> event.type().equals("STEP_DONE")).hasSize(60).allSatisfy(event -> assertThat(store.commits).extracting(Saved::id).contains(event.commit()));
        assertClosed();
    }

    /** A step can have a commit before its cancel. A client that waits for a commit must not use the result of this step. */
    @Test
    void onlyACompleteStepTellsItsCommit() throws Exception {
        long before = arrange();
        var id = start(TWO, "grid");
        update("UPDATE workflow_step SET status = 'STOPPED', attempt = 1, closing = 2 WHERE position = 0");
        var commit = UUID.randomUUID();
        client.runs.closed(client.runs.closings(1).getFirst(), commit);
        arrange();
        assertThat(after(before)).filteredOn(event -> event.type().equals("STEP_CLOSED")).singleElement().satisfies(event -> assertThat(event.commit()).isNull());
        // The history of the run still names it.
        assertThat(get(id).history()).extracting(RunLog.Entry::message).contains("The step had a commit before its end: " + commit);
        update("UPDATE workflow_step SET closing = 0");
    }

    /** The clean-up deletes old runs, also if their events have no position. */
    @Test
    void theDeletionOfARunDoesNotDisturb() throws Exception {
        new Engine(2).start();
        var first = start(TWO, "grid");
        end(first);
        assertClosed();
        client.runs.forget("grid");
        long before = arrange();
        assertThat(after(0)).isEmpty();
        var next = start(TWO, "grid");
        end(next);
        assertThat(arrange()).isEqualTo(before + 7);
        assertThat(after(before)).extracting(RunLog.Event::run).containsOnly(next);
    }
}
