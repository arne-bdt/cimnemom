package io.github.arnebdt.cimnemom.nmm.workflow;

import static io.github.arnebdt.cimnemom.nmm.workflow.ProgressTest.definition;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.nmm.workflow.Report.Kind;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.IOException;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.testcontainers.DockerClientFactory;
import tools.jackson.databind.JsonNode;

/** One run, one step or one person must not stop the others, and a problem of the database or of a clock must not stop the work. */
// [utest->dsn~workflow-runs~1]
// [utest->dsn~workflow-leases~1]
class RunsFaultsTest extends EngineTestBase {

    private static final Definition ONE = definition("a");

    /** A version of the service that comes later can write such a definition. */
    private void makeUnreadable(UUID run) {
        update("UPDATE workflow_run SET definition = replace(definition::text, 'SCENARIO', 'STUDY')::json WHERE public_id = '" + run + "'");
        assertThat(get(run).appliesTo()).isNull();
    }

    // Definitions that this version cannot read

    @Test
    void anUnreadableRunDoesNotStopItsBranch() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> save(call, latch::await));
        new Engine(4).start();
        var first = start(ONE, "grid");
        var unreadable = start(ONE, "grid");
        var last = start(ONE, "grid");
        makeUnreadable(unreadable);
        latch.countDown();
        assertThat(end(last).status()).isEqualTo("DONE");
        assertThat(end(first).status()).isEqualTo("DONE");
        var run = end(unreadable);
        assertThat(states(run)).isEqualTo("FAILED: ");
        assertThat(run.reason()).contains("cannot read the definition");
        assertThat(new RunLog(client.runs).list(null, null, null, 10)).hasSize(3);
        assertThatThrownBy(() -> client.runs.resume(unreadable, null, person("ada"), 9)).isInstanceOf(VersionException.class).hasMessageContaining("Start a new run");
        assertClosed();
    }

    @Test
    void anUnreadableRunFailsAtItsNextStep() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> save(call, latch::await));
        new Engine(4).start();
        var id = start(definition("a", "b after a:done"), "grid");
        var next = start(definition("x"), "grid");
        waitUntil(() -> store.branches.size() == 1);
        makeUnreadable(id);
        latch.countDown();
        assertThat(states(end(id))).isEqualTo("FAILED: STOPPED STOPPED");
        assertThat(get(id).steps()).extracting(RunLog.Step::id).containsExactly("a", "b");
        assertThat(end(next).status()).isEqualTo("DONE");
        assertClosed();
        // The steps of this run started, but nobody knows what they must do.
        assertThatThrownBy(() -> client.runs.resume(id, null, person("ada"), 9)).hasMessageContaining("Start a new run");
    }

    @Test
    void anUnreadableStepDoesNotStopTheOthers() throws Exception {
        var unreadable = start(ONE, "one");
        var other = start(ONE, "two");
        makeUnreadable(unreadable);
        new Engine(1).start();
        assertThat(end(other).status()).isEqualTo("DONE");
        assertThat(end(unreadable).status()).isEqualTo("FAILED");
        assertClosed();
    }

    @Test
    void anUnreadableRunDoesNotStopTheRepair() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> call.attempt().number() > 1 ? saveOne(call) : save(call, () -> latch.await(20, TimeUnit.SECONDS)));
        var dead = new Engine(8).start();
        var unreadable = start(ONE, "one");
        var canceled = start(ONE, "two");
        var other = start(ONE, "three");
        waitUntil(() -> store.branches.size() == 3);
        dead.database.close();
        makeUnreadable(unreadable);
        makeUnreadable(canceled);
        client.runs.cancel(canceled, "ada");
        new Engine(8).start();
        assertThat(end(other).status()).isEqualTo("DONE");
        assertThat(end(unreadable).reason()).contains("cannot read the definition");
        assertThat(end(canceled).status()).isEqualTo("STOPPED");
        assertClosed();
        latch.countDown();
    }

    /** With the type jsonb, the database writes each of these numbers with 300 digits. Then the definition was too large for the reader. */
    @Test
    void largeNumbersKeepTheirShortForm() throws Exception {
        var values = IntStream.range(0, 900).mapToObj(i -> "1E300").collect(Collectors.joining(","));
        new Engine(1).start();
        var id = client.runs.start(new Runs.Start("grid", "main", "grid", ONE, UUID.randomUUID(), null, person("ada"), Map.of("numbers", json("[" + values + "]")), null), 9);
        assertThat(end(id).status()).isEqualTo("DONE");
        assertThat(get(id).inputs().get("numbers").get(0).asDouble()).isEqualTo(1E300);
        assertThat(count("SELECT length(inputs::text) FROM workflow_run")).isLessThan(20_000);
    }

    // Changes of other tables

    // [utest->dsn~workflow-step-sequence~1]
    @Test
    void anOldAttemptChangesNoTable() throws Exception {
        var frozen = new CountDownLatch(1);
        var isChanged = new AtomicBoolean();
        var late = new CompletableFuture<Object>();
        tasks.put("a", call -> {
            if (call.attempt().number() > 1) {
                return saveOne(call);
            }
            frozen.await();
            try {
                call.protect(() -> isChanged.set(true));
                late.complete("changed");
            } catch (CancellationException e) {
                late.complete(e);
            }
            return Report.done(null, null);
        });
        new Engine(1).start();
        var id = start(ONE, "grid");
        waitUntil(() -> started.size() == 1);
        // A different server got the step.
        update("UPDATE workflow_step SET token = gen_random_uuid(), attempt = attempt + 1");
        frozen.countDown();
        assertThat(late.get(10, TimeUnit.SECONDS)).isInstanceOf(CancellationException.class);
        assertThat(isChanged).isFalse();
        assertThat(end(id).status()).isEqualTo("DONE");
    }

    /** While an attempt changes the tables, no other attempt can start, and the leases of all other steps continue. */
    // [utest->dsn~workflow-step-sequence~1]
    @Test
    void theNextAttemptWaitsForTheTables() throws Exception {
        var isInside = new CountDownLatch(1);
        var end = new CountDownLatch(1);
        tasks.put("a", call -> {
            call.protect(() -> {
                isInside.countDown();
                try {
                    end.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            });
            return Report.done(null, null);
        });
        var other = new CountDownLatch(1);
        tasks.put("b", call -> save(call, other::await));
        new Engine(4).start();
        new Engine(4).start();
        var first = start(ONE, "one");
        var second = start(definition("b"), "two");
        assertThat(isInside.await(10, TimeUnit.SECONDS)).isTrue();
        waitUntil(() -> store.branches.size() == 1);
        Thread.sleep(3 * LEASE.toMillis());
        assertThat(started).containsExactlyInAnyOrder("a/1", "b/1");
        end.countDown();
        other.countDown();
        assertThat(end(first).steps().getFirst().interruptions()).isZero();
        assertThat(end(second).steps().getFirst().interruptions()).isZero();
        assertClosed();
    }

    // Closing

    // [utest->dsn~workflow-cancel~1]
    @Test
    void aSlowCleaningStopsNoRun() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> save(call, () -> latch.await(60, TimeUnit.SECONDS)));
        var clean = new CountDownLatch(1);
        beforeClean = dataset -> {
            if (dataset.startsWith("slow")) {
                try {
                    clean.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        new Engine(16).start();
        var slow = new ArrayList<UUID>();
        for (int i = 0; i < 6; i++) {
            slow.add(start(ONE, "slow" + i));
        }
        waitUntil(() -> store.branches.size() == 6);
        slow.forEach(run -> client.runs.cancel(run, "ada"));
        Thread.sleep(500);
        var canceled = start(ONE, "grid");
        var next = start(definition("other"), "grid");
        waitUntil(() -> started.size() == 7);
        long start = System.nanoTime();
        client.runs.cancel(canceled, "ada");
        assertThat(end(next).status()).isEqualTo("DONE");
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
        clean.countDown();
        assertClosed();
    }

    /** The connection ends during the actions after a commit. The log tells the cause, and the server does the actions again. */
    // [utest->dsn~workflow-cancel~1]
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void theClosingTriesAgainAfterALostConnection(CapturedOutput output) throws Exception {
        outage = new IOException("no answer");
        tasks.put("a", call -> {
            saveOne(call);
            client.runs.cancel(call.attempt().runId(), "ada");
            throw new AwayException();
        });
        new Engine(2).start();
        var id = start(ONE, "grid");
        waitUntil(() -> output.getAll().contains("tries again: java.lang.IllegalStateException: The connection ended."));
        assertThat(completed).isEmpty();
        outage = null;
        assertClosed();
        assertThat(completed).containsExactly("workflow/" + id + "/a/0");
    }

    /** The commit was faster than the cancel, and the actions that follow it are missing. */
    // [utest->dsn~workflow-cancel~1]
    @Test
    void theClosingCompletesACommit() throws Exception {
        tasks.put("a", call -> {
            saveOne(call);
            store.isAway = true;
            client.runs.cancel(call.attempt().runId(), "ada");
            throw new AwayException();
        });
        new Engine(2).start();
        var id = start(ONE, "grid");
        waitUntil(() -> store.isAway && !get(id).isOpen());
        store.isAway = false;
        assertClosed();
        assertThat(completed).containsExactly("workflow/" + id + "/a/0");
        assertThat(get(id).steps().getFirst().commit()).isEqualTo(store.commits.getFirst().id());
    }

    // The database and its clock

    /** The outage is longer than the lease. A result of one hour must not disappear. */
    @Test
    void anOutageDoesNotEndTheWork() throws Exception {
        var latch = new CountDownLatch(1);
        var calculations = new ArrayList<Integer>();
        tasks.put("a", call -> {
            call.save(UUID.randomUUID(), json("{\"branch\":\"x\"}"));
            calculations.add(call.attempt().number());
            latch.await();
            // The calculation is complete, and the lease of this server is too old.
            call.check();
            call.save(UUID.randomUUID(), json("{\"branch\":\"x\"}"));
            call.protect(() -> { });
            store.open(call.attempt().operation(), call.attempt().number());
            return Report.done(null, store.merge(call.attempt().operation(), call.attempt().number()));
        });
        new Engine(2).start();
        var id = start(ONE, "grid");
        waitUntil(() -> calculations.size() == 1);
        var docker = DockerClientFactory.instance().client();
        docker.pauseContainerCmd(POSTGRES.getContainerId()).exec();
        try {
            Thread.sleep(LEASE.toMillis() * 3);
            latch.countDown();
            Thread.sleep(LEASE.toMillis() * 2);
        } finally {
            docker.unpauseContainerCmd(POSTGRES.getContainerId()).exec();
        }
        var run = end(id);
        assertThat(run.status()).isEqualTo("DONE");
        assertThat(calculations).containsExactly(1);
        assertThat(run.steps().getFirst().attempt()).isEqualTo(1);
    }

    /** A request to a database without an answer can also end with an error. The calculation is complete at this time, and it must not start again. */
    @Test
    void anErrorOfTheDatabaseDoesNotRepeatTheWork() throws Exception {
        var errors = new AtomicInteger(3);
        var calculations = new ArrayList<Integer>();
        tasks.put("a", call -> {
            calculations.add(call.attempt().number());
            call.save(UUID.randomUUID(), json("{\"branch\":\"x\"}"));
            return Report.done(null, null);
        });
        new Engine(2, database -> new Runs(database) {
            @Override
            boolean save(UUID token, UUID input, JsonNode work) {
                if (errors.getAndDecrement() > 0) {
                    throw new DatabaseException(new SQLException("The connection ended.", "08006"));
                }
                return super.save(token, input, work);
            }
        }).start();
        assertThat(end(start(ONE, "grid")).status()).isEqualTo("DONE");
        assertThat(calculations).containsExactly(1);
    }

    /** One server examines the leases with a clock that is one hour later. */
    private Engine withJump(int threads, AtomicReference<Duration> jump) {
        return new Engine(threads, database -> new Runs(database) {
            @Override
            Instant time() {
                return super.time().plus(jump.get());
            }
        });
    }

    @Test
    void aNewTimeDoesNotEndTheOwnSteps() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> save(call, latch::await));
        var jump = new AtomicReference<>(Duration.ZERO);
        withJump(2, jump).start();
        var id = start(ONE, "grid");
        waitUntil(() -> store.branches.size() == 1);
        jump.set(Duration.ofHours(1));
        Thread.sleep(LEASE.toMillis() * 4);
        latch.countDown();
        var run = end(id);
        assertThat(run.status()).isEqualTo("DONE");
        assertThat(run.steps().getFirst().interruptions()).isZero();
        assertThat(run.steps().getFirst().attempt()).isEqualTo(1);
    }

    /** The other servers need some seconds to renew their leases with the new time. */
    @Test
    void aNewTimeDoesNotEndTheStepsOfOtherServers() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> save(call, latch::await));
        new Engine(2).start();
        var id = start(ONE, "grid");
        waitUntil(() -> store.branches.size() == 1);
        var jump = new AtomicReference<>(Duration.ZERO);
        // This server only repairs.
        withJump(1, jump).start();
        Thread.sleep(2 * LEASE.toMillis());
        jump.set(Duration.ofHours(1));
        Thread.sleep(LEASE.toMillis() * 7 / 10);
        assertThat(get(id).steps().getFirst().interruptions()).isZero();
        // Without a new lease, the repair is correct.
        waitUntil(() -> get(id).steps().getFirst().interruptions() == 1);
        jump.set(Duration.ZERO);
        latch.countDown();
        end(id);
    }

    // Persons

    @Test
    void onePersonDoesNotUseAllThreads() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> save(call, latch::await));
        new Engine(4).start();
        var runs = new ArrayList<UUID>();
        for (int i = 0; i < 10; i++) {
            runs.add(client.runs.start(start(ONE, "ada" + i, "ada", null), 100));
        }
        waitUntil(() -> store.branches.size() == 2);
        Thread.sleep(1200);
        assertThat(store.branches).hasSize(2);
        // The steps of ada are older. But they do not use all threads.
        var other = client.runs.start(start(definition("b"), "ben", "ben", null), 100);
        long start = System.nanoTime();
        assertThat(end(other).status()).isEqualTo("DONE");
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(4));
        waitUntil(() -> runs.stream().filter(run -> String.valueOf(get(run).steps().getFirst().progress()).contains("steps of other runs")).count() == 8);
        latch.countDown();
        for (var run : runs) {
            assertThat(end(run).status()).isEqualTo("DONE");
        }
        assertClosed();
    }

    /** Without a login there are no persons. Then all runs can use all threads. */
    @Test
    void withoutALoginAllThreadsWork() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> save(call, latch::await));
        new Engine(4).start();
        var nobody = new Person(null, null, java.util.List.of(), java.util.List.of(), true);
        for (int i = 0; i < 4; i++) {
            client.runs.start(new Runs.Start("grid" + i, "main", "grid" + i, ONE, UUID.randomUUID(), null, nobody, Map.of(), null), 100);
        }
        waitUntil(() -> store.branches.size() == 4);
        latch.countDown();
        assertClosed();
    }

    // [utest->dsn~workflow-interface~1]
    @Test
    void continueCountsTheOpenRuns() throws Exception {
        tasks.put("a", call -> Report.failed(Kind.RESULT, "bad"));
        new Engine(4).start();
        var first = client.runs.start(start(ONE, "one", "ada", null), 1);
        end(first);
        var latch = new CountDownLatch(1);
        tasks.put("b", call -> save(call, latch::await));
        var second = client.runs.start(start(definition("b"), "two", "ada", null), 1);
        assertThatThrownBy(() -> client.runs.resume(first, null, person("ada"), 1)).isInstanceOfSatisfying(VersionException.class, e ->
                assertThat(e.code()).isEqualTo(VersionException.Code.TOO_MANY));
        latch.countDown();
        end(second);
        tasks.clear();
        client.runs.resume(first, null, person("ada"), 1);
        assertThat(end(first).status()).isEqualTo("DONE");
    }

    /** A transaction with the lock of the run can wait for the branch. "Continue" has the lock of the branch, thus it must not wait for the run. */
    // [utest->dsn~workflow-cancel~1]
    @Test
    void continueDoesNotWaitForItsRun() throws Exception {
        tasks.put("a", call -> Report.failed(Kind.RESULT, "bad"));
        new Engine(2).start();
        var id = start(ONE, "grid");
        end(id);
        try (var other = POSTGRES.createConnection("")) {
            other.setAutoCommit(false);
            other.createStatement().execute("SELECT id FROM nmm.workflow_run FOR UPDATE");
            assertThatThrownBy(() -> client.runs.resume(id, null, person("ada"), 10)).hasMessageContaining("The server changes the run now");
            other.rollback();
        }
        tasks.clear();
        client.runs.resume(id, null, person("ada"), 10);
        assertThat(end(id).status()).isEqualTo("DONE");
    }
}
