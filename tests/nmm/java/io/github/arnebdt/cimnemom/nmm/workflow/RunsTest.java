package io.github.arnebdt.cimnemom.nmm.workflow;

import static io.github.arnebdt.cimnemom.nmm.workflow.ProgressTest.definition;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.nmm.workflow.Report.Kind;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;

/** The errors that a prototype of the engine had, and the errors that a review of the design found. */
// [utest->dsn~workflow-runs~2]
// [utest->dsn~workflow-leases~2]
class RunsTest extends EngineTestBase {

    private static final Definition ONE = definition("a");
    private static final Definition TWO = definition("a", "b after a:done");

    private static void ignoreInterrupts(CountDownLatch latch) {
        for (boolean isOpen = false; !isOpen; ) {
            try {
                isOpen = latch.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                // A frozen program does not see it.
            }
        }
    }

    private static Report wait(Work.Call call, CountDownLatch latch) throws InterruptedException {
        latch.await();
        return Report.done(null, null);
    }

    @Test
    void doesTheStepsInTheirSequence() throws Exception {
        new Engine(4).start();
        var run = end(start(definition("a", "b after a:done", "c after a:done", "d after b:done c:done", "e after d:failed"), "grid"));
        assertThat(states(run)).isEqualTo("DONE: DONE DONE DONE DONE SKIPPED");
        assertThat(store.commits).hasSize(4);
        assertThat(run.steps().getFirst().commit()).isEqualTo(store.commits.getFirst().id());
        assertThat(run.steps().getFirst().statusName()).isEqualTo("a done");
        assertThat(run.history().stream().map(RunLog.Entry::type)).startsWith("RUN_CREATED", "RUN_STARTED", "STEP_STARTED", "STEP_DONE").endsWith("RUN_DONE");
        assertThat(run.history()).extracting(RunLog.Entry::number).isSorted();
        assertThat(run.history().getLast().statusName()).isEqualTo("complete");
        assertThat(new RunLog(client.runs).get(run.id(), run.history().get(2).number()).history()).hasSize(run.history().size() - 3);
        assertClosed();
    }

    // [utest->dsn~workflow-checks~1]
    // [utest->dsn~workflow-remarks~1]
    @Test
    void aCheckSelectsTheNextSteps() throws Exception {
        tasks.put("a", call -> Report.done(ProgressTest.answer("no"), null));
        tasks.put("bad", call -> Report.failed(Kind.RESULT, "bad"));
        new Engine(4).start();
        var run = end(start(definition("a?", "b after a:yes", "c after a:no", "d after b:done", "bad after a:done", "last after bad:failed"), "grid"));
        assertThat(states(run)).isEqualTo("DONE: DONE SKIPPED DONE SKIPPED FAILED DONE");
        assertThat(run.steps()).extracting(RunLog.Step::statusName).containsExactly("No", null, "c done", null, null, "last done");
        assertThat(run.steps()).extracting(RunLog.Step::skipped).containsExactly(null, "a? No.", null, "b: not necessary.", null, null);
        assertThat(run.history()).anySatisfy(entry -> assertThat(List.of(entry.type(), String.valueOf(entry.statusName()))).containsExactly("STEP_DONE", "No"));
        // All users of the run can read the remarks.
        assertThat(run.reason()).isEqualTo("a? No. bad: failed.");
        assertThat(count("SELECT count(*) FROM workflow_run WHERE reason_reader IS NULL")).isEqualTo(1);
        assertThat(run.history().getLast().statusName()).isEqualTo("complete, with remarks");
        assertClosed();

        // "Do again" removes the old remarks.
        tasks.put("a", call -> Report.done(ProgressTest.answer("yes"), null));
        tasks.put("bad", this::saveOne);
        client.runs.resume(run.id(), "a", person("ada"), 10);
        run = end(run.id());
        assertThat(states(run)).isEqualTo("DONE: DONE DONE SKIPPED DONE DONE SKIPPED");
        assertThat(run.reason()).isNull();
        assertThat(run.steps().getLast().skipped()).isEqualTo("bad: bad done.");
    }

    // [utest->dsn~workflow-start~2]
    @Test
    void onlyOneRunOperatesOnABranch() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> wait(call, latch));
        new Engine(8).start();
        var runs = new ArrayList<CompletableFuture<UUID>>();
        for (int i = 0; i < 10; i++) {
            var name = i % 2 == 0 ? "grid" : "GRID";
            runs.add(CompletableFuture.supplyAsync(() -> start(ONE, name)));
        }
        for (var run : runs) {
            run.get();
        }
        assertThat(count("SELECT count(*) FROM workflow_run WHERE status = 'RUNNING'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM workflow_run WHERE status = 'QUEUED'")).isEqualTo(9);
        latch.countDown();
        for (var run : runs) {
            assertThat(end(run.get()).status()).isEqualTo("DONE");
        }
        assertClosed();
    }

    // [utest->dsn~workflow-start~2]
    @Test
    void theSameKeyGivesTheSameRun() throws Exception {
        var ids = new ArrayList<CompletableFuture<UUID>>();
        for (int i = 0; i < 8; i++) {
            ids.add(CompletableFuture.supplyAsync(() -> client.runs.start(start(ONE, "grid", "ada", "k"), 1)));
        }
        for (var id : ids) {
            assertThat(id.get()).isEqualTo(ids.getFirst().get());
        }
        assertThat(client.runs.find("GRID", person("ada"), "k")).contains(ids.getFirst().get());
        assertThat(client.runs.start(start(ONE, "grid", "ben", "k"), 1)).isNotEqualTo(ids.getFirst().get());
        assertThatThrownBy(() -> client.runs.start(start(ONE, "grid", "ada", "other"), 1)).isInstanceOfSatisfying(VersionException.class, e ->
                assertThat(e.code()).isEqualTo(VersionException.Code.TOO_MANY));
        // Without a login, the name of the person is null.
        var local = new Runs.Start("x", "main", "x", ONE, "hash", UUID.randomUUID(), "k", new Person(null, null, true), java.util.Map.of(), null);
        assertThat(client.runs.start(local, 5)).isEqualTo(client.runs.start(local, 5));
    }

    /** Error 2 of the prototype. */
    @Test
    void anInterruptionIsNoAttempt() throws Exception {
        var calls = new AtomicInteger();
        tasks.put("a", call -> {
            int number = calls.incrementAndGet();
            if (number == 1) {
                throw new AwayException();
            }
            if (number == 2) {
                return Report.failed(Kind.INTERRUPTED, "The module started again.");
            }
            return saveOne(call);
        });
        new Engine(2).start();
        var id = start(ONE, "grid");
        waitUntil(() -> calls.get() == 2);
        // The usual pause is too long for a test.
        waitUntil(() -> get(id).steps().getFirst().interruptions() == 1);
        update("UPDATE workflow_step SET due = clock_timestamp()");
        var run = end(id);
        assertThat(run.status()).isEqualTo("DONE");
        assertThat(run.steps().getFirst().failures()).isZero();
        assertThat(run.steps().getFirst().interruptions()).isEqualTo(1);
        assertClosed();
    }

    @Test
    void technicalFailuresHaveALimit() throws Exception {
        tasks.put("a", call -> {
            throw new IllegalStateException("broken " + call.attempt().number());
        });
        new Engine(2).start();
        var run = end(start(definition(3, "a"), "grid"));
        assertThat(run.status()).isEqualTo("FAILED");
        assertThat(run.steps().getFirst().failures()).isEqualTo(3);
        assertThat(run.reason()).contains("a: ", "broken 3");
        assertClosed();
    }

    @Test
    void aStepThatStopsItsServerFails() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> {
            ignoreInterrupts(latch);
            return Report.done(null, null);
        });
        new Engine(8).start();
        var id = start(ONE, "grid");
        for (int i = 1; i <= LIMITS.interruptions(); i++) {
            int attempt = i;
            waitUntil(() -> started.contains("a/" + attempt));
            // The server continues to renew its lease. Thus use the engine directly, with a time after the end of each lease.
            // If a renewal has the step at that moment, this does nothing. The next call then ends the attempt.
            waitUntil(() -> {
                client.runs.expire(client.runs.time().plusSeconds(60), Set.of());
                return get(id).steps().getFirst().interruptions() == attempt;
            });
        }
        var run = end(id);
        latch.countDown();
        assertThat(run.status()).isEqualTo("FAILED");
        assertThat(run.reason()).contains("3 times");
    }

    /** Error 4 of the prototype. */
    @Test
    void aRejectedResultFailsTheStep() throws Exception {
        tasks.put("a", call -> Report.done(json("{\"n\":\"a\\u0000b\"}"), null));
        new Engine(2).start();
        var run = end(start(ONE, "grid"));
        assertThat(run.status()).isEqualTo("FAILED");
        assertThat(run.reason()).contains("rejects the result");
        assertThat(started).hasSize(1);
    }

    /** Error 8 of the prototype. */
    // [utest->dsn~workflow-history~1]
    @Test
    void aLongTransactionDoesNotStopTheReader() throws Exception {
        new Engine(2).start();
        try (var foreign = POSTGRES.createConnection("")) {
            foreign.setAutoCommit(false);
            foreign.createStatement().execute("CREATE TABLE IF NOT EXISTS nmm.foreign_work (n int)");
            foreign.commit();
            foreign.createStatement().execute("INSERT INTO nmm.foreign_work VALUES (1)");
            var run = end(start(TWO, "grid"));
            assertThat(run.history()).hasSize(7);
            foreign.rollback();
        }
    }

    // [utest->dsn~workflow-history~1]
    @Test
    void noReaderMissesAnEntry() throws Exception {
        new Engine(8).start();
        new Engine(8).start();
        var random = new java.util.Random(7);
        tasks.put("s0", call -> Report.failed(Kind.UNAVAILABLE, "away"));
        var steps = new ArrayList<String>();
        for (int i = 1; i < 30; i++) {
            steps.add("s" + i + (i > 8 ? " after s" + (i - 8) + ":done" : ""));
        }
        var log = new RunLog(client.runs);
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var readers = new ArrayList<java.util.concurrent.Future<Integer>>();
            for (int i = 0; i < 6; i++) {
                var id = start(definition(steps.toArray(String[]::new)), "grid" + i);
                boolean isCanceled = i % 2 == 0;
                int pause = random.nextInt(300);
                readers.add(threads.submit(() -> {
                    long last = 0;
                    var seen = new ArrayList<Long>();
                    for (boolean isOpen = true; isOpen; ) {
                        isOpen = log.get(id, Long.MAX_VALUE).isOpen();
                        for (var entry : log.get(id, last).history()) {
                            seen.add(entry.number());
                            last = entry.number();
                        }
                    }
                    waitUntil(() -> count("SELECT count(*) FROM workflow_step WHERE closing > 0") == 0);
                    log.get(id, last).history().forEach(entry -> seen.add(entry.number()));
                    assertThat(seen).isEqualTo(log.get(id, 0).history().stream().map(RunLog.Entry::number).toList());
                    return seen.size();
                }));
                if (isCanceled) {
                    threads.submit(() -> {
                        Thread.sleep(pause);
                        return client.runs.cancel(id, "ada");
                    });
                }
            }
            for (var reader : readers) {
                assertThat(reader.get(60, TimeUnit.SECONDS)).isGreaterThan(2);
            }
        }
        assertClosed();
    }

    /** Error 9 of the prototype. "Continue" takes the locks of the branch and of the run in a different sequence. */
    // [utest->dsn~workflow-cancel~2]
    @Test
    void cancelAndEndAtTheSameTime() throws Exception {
        tasks.put("a", call -> Report.done(null, null));
        new Engine(4).start();
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 200; i++) {
                var first = start(ONE, "grid");
                var second = start(ONE, "grid");
                var cancel = List.of(threads.submit(() -> client.runs.cancel(second, "ada")), threads.submit(() -> client.runs.cancel(first, "ada")),
                        threads.submit(() -> resume(first)), threads.submit(() -> resume(second)));
                for (var future : cancel) {
                    future.get(20, TimeUnit.SECONDS);
                }
                end(first);
                end(second);
            }
        }
        assertClosed();
    }

    private Object resume(UUID id) {
        try {
            client.runs.resume(id, null, person("ada"), 1000);
        } catch (VersionException e) {
            // The run is open, or it did not start, or a different run has the branch.
            assertThat(e.code()).isEqualTo(VersionException.Code.EXISTS);
        }
        return null;
    }

    /** Error 10 of the prototype. */
    // [utest->dsn~workflow-step-sequence~2]
    @Test
    void aCompleteStepAgainMakesANewCommit() throws Exception {
        new Engine(4).start();
        var id = start(TWO, "grid");
        end(id);
        assertThatThrownBy(() -> client.runs.resume(id, null, person("ada"), 1000)).hasMessageContaining("DONE");
        client.runs.resume(id, "b", person("ben"), 1000);
        var run = end(id);
        assertThat(run.person()).isEqualTo("ben");
        assertThat(store.commits).extracting(Saved::operation).containsExactly("workflow/" + id + "/a/0", "workflow/" + id + "/b/0", "workflow/" + id + "/b/1");
        assertThat(run.steps().getLast().commit()).isEqualTo(store.commits.getLast().id());
    }

    /** The commit exists, but the report does not. */
    // [utest->dsn~workflow-step-sequence~2]
    @Test
    void anInterruptedStepMakesNoSecondCommit() throws Exception {
        tasks.put("a", call -> {
            var report = saveOne(call);
            return call.attempt().number() == 1 ? Report.failed(Kind.UNAVAILABLE, "x") : report;
        });
        new Engine(2).start();
        var run = end(start(ONE, "grid"));
        assertThat(started).containsExactly("a/1", "a/2");
        assertThat(store.commits).singleElement().satisfies(saved -> assertThat(saved.id()).isEqualTo(run.steps().getFirst().commit()));
    }

    /** Error 12 of the prototype. The outage is longer than the lease. */
    @Test
    void afterAnOutageLivingStepsContinue() throws Exception {
        var latch = new CountDownLatch(1);
        for (var step : List.of("a", "b", "c")) {
            tasks.put(step, call -> save(call, latch::await));
        }
        new Engine(4).start();
        new Engine(4).start();
        var id = start(definition("a", "b", "c"), "grid");
        waitUntil(() -> store.branches.size() == 3);
        var docker = DockerClientFactory.instance().client();
        docker.pauseContainerCmd(POSTGRES.getContainerId()).exec();
        try {
            Thread.sleep(LEASE.toMillis() * 4);
            // The work ends while the database is away.
            latch.countDown();
            Thread.sleep(500);
        } finally {
            docker.unpauseContainerCmd(POSTGRES.getContainerId()).exec();
        }
        var run = end(id);
        assertThat(run.status()).isEqualTo("DONE");
        assertThat(run.steps()).allMatch(step -> step.interruptions() == 0 && step.attempt() == 1);
        assertThat(store.commits).hasSize(3);
    }

    /** Errors 1 and 13 of the prototype: the database stops, and nobody sends a message. */
    @Test
    void aStepStartsWithoutAWake() throws Exception {
        new Engine(2).start();
        Thread.sleep(1500);
        long start = System.nanoTime();
        end(start(ONE, "grid"));
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
    }

    @Test
    void lostConnectionsAreNoFailure() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> save(call, latch::await));
        new Engine(2).start();
        var id = start(TWO, "grid");
        waitUntil(() -> store.branches.size() == 1);
        for (int i = 0; i < 5; i++) {
            try (var admin = POSTGRES.createConnection("")) {
                admin.createStatement().execute("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE pid <> pg_backend_pid() AND backend_type = 'client backend'");
            }
            Thread.sleep(200);
        }
        latch.countDown();
        waitUntil(() -> {
            try {
                return !get(id).isOpen();
            } catch (RuntimeException e) {
                return false;
            }
        });
        assertThat(get(id).status()).isEqualTo("DONE");
        assertThat(store.commits).hasSize(2);
    }

    /** Error 14 of the prototype. */
    @Test
    void noConnectionKeepsALock() throws Exception {
        new Engine(8).start();
        var runs = new ArrayList<UUID>();
        for (int i = 0; i < 50; i++) {
            runs.add(start(ONE, "grid" + i));
        }
        for (var run : runs) {
            end(run);
        }
        assertClosed();
    }

    /** The old attempt continues after the end of its step. */
    // [utest->dsn~workflow-cancel~2]
    // [utest->dsn~workflow-step-sequence~2]
    @Test
    void anEndedStepIsClosed() throws Exception {
        for (var status : List.of("READY", "RUNNING", "FAILED")) {
            store.commits.clear();
            started.clear();
            var frozen = new CountDownLatch(1);
            var answer = new CompletableFuture<String>();
            tasks.put("a", call -> {
                try {
                    var report = save(call, () -> ignoreInterrupts(frozen));
                    answer.complete("saved");
                    return report;
                } catch (OldAttemptException e) {
                    answer.complete("old");
                    throw e;
                }
            });
            var engine = new Engine(1).start();
            var id = start(TWO, "grid-" + status.toLowerCase());
            waitUntil(() -> store.branches.size() == 1);
            switch (status) {
                case "READY" -> {
                    // The only thread of the engine is frozen, thus no new attempt starts.
                    update("UPDATE workflow_step SET status = 'READY', token = NULL, due = clock_timestamp() WHERE status = 'RUNNING'");
                    client.runs.cancel(id, "ada");
                }
                case "RUNNING" -> client.runs.cancel(id, "ada");
                default -> update("UPDATE workflow_step SET deadline = clock_timestamp() WHERE status = 'RUNNING'");
            }
            assertThat(end(id).status()).isEqualTo(status.equals("FAILED") ? "FAILED" : "STOPPED");
            assertClosed();
            frozen.countDown();
            assertThat(answer.get(10, TimeUnit.SECONDS)).as(status).isEqualTo("old");
            assertThat(store.commits).as(status).isEmpty();
            assertThat(get(id).history()).extracting(RunLog.Entry::type).contains("STEP_CLOSED");
            engine.close();
            engines.remove(engine);
            tasks.clear();
        }
    }

    /** The commit was faster than the cancel. */
    // [utest->dsn~workflow-cancel~2]
    @Test
    void theCloseFindsACommit() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> {
            var report = saveOne(call);
            ignoreInterrupts(latch);
            return report;
        });
        new Engine(2).start();
        var id = start(TWO, "grid");
        waitUntil(() -> store.commits.size() == 1);
        client.runs.cancel(id, "ada");
        assertClosed();
        assertThat(get(id).steps().getFirst().commit()).isEqualTo(store.commits.getFirst().id());
        latch.countDown();
        tasks.clear();
        client.runs.resume(id, null, person("ada"), 1000);
        assertThat(end(id).status()).isEqualTo("DONE");
        assertThat(store.commits).hasSize(2);
    }

    // [utest->dsn~workflow-cancel~2]
    @Test
    void noStepStartsBeforeTheClosing() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> save(call, () -> ignoreInterrupts(latch)));
        new Engine(4).start();
        var first = start(ONE, "grid");
        waitUntil(() -> store.branches.size() == 1);
        var second = start(definition("other"), "grid");
        var elsewhere = start(definition("other"), "different");
        end(elsewhere);
        store.isAway = true;
        long start = System.nanoTime();
        client.runs.cancel(first, "ada");
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
        Thread.sleep(2500);
        assertThat(get(second).status()).isEqualTo("RUNNING");
        assertThat(started).containsExactlyInAnyOrder("a/1", "other/1");
        assertThat(get(first).steps().getFirst().progress()).contains("no step starts");
        store.isAway = false;
        assertThat(end(second).status()).isEqualTo("DONE");
        latch.countDown();
        assertClosed();
        assertThat(store.commits).hasSize(2);
    }

    // [utest->dsn~workflow-cancel~2]
    @Test
    void continueDuringTheClosing() throws Exception {
        var first = new CountDownLatch(1);
        var second = new CountDownLatch(1);
        tasks.put("a", call -> save(call, () -> ignoreInterrupts(call.attempt().number() == 1 ? first : second)));
        new Engine(4).start();
        var id = start(ONE, "grid");
        waitUntil(() -> store.branches.size() == 1);
        var old = store.branches.getFirst();
        store.isAway = true;
        client.runs.cancel(id, "ada");
        client.runs.resume(id, null, person("ada"), 1000);
        Thread.sleep(1500);
        assertThat(started).hasSize(1);
        store.isAway = false;
        waitUntil(() -> started.size() == 2 && store.branches.size() == 1 && !store.branches.contains(old));
        // The close of the old attempt does not delete the new branch.
        Thread.sleep(1500);
        assertThat(store.branches).hasSize(1);
        first.countDown();
        second.countDown();
        assertThat(end(id).status()).isEqualTo("DONE");
        assertThat(store.commits).hasSize(1);
        assertClosed();
    }

    /** The server freezes between its last examination and the merge. A second server completes the step. */
    // [utest->dsn~workflow-step-sequence~2]
    @Test
    void aFrozenAttemptSavesNothing() throws Exception {
        var frozen = new CountDownLatch(1);
        var late = new CompletableFuture<Object>();
        tasks.put("a", call -> {
            if (call.attempt().number() > 1) {
                return saveOne(call);
            }
            try {
                var report = save(call, () -> {
                    call.check();
                    ignoreInterrupts(frozen);
                });
                late.complete(report);
                return report;
            } catch (OldAttemptException e) {
                late.complete(e);
                throw e;
            }
        });
        var first = new Engine(1).start();
        var id = start(ONE, "grid");
        waitUntil(() -> store.branches.size() == 1);
        // The process has no connection now, the same as a frozen one.
        first.database.close();
        new Engine(2).start();
        var run = end(id);
        assertThat(run.status()).isEqualTo("DONE");
        assertThat(run.steps().getFirst().interruptions()).isEqualTo(1);
        frozen.countDown();
        assertThat(late.get(10, TimeUnit.SECONDS)).isInstanceOf(OldAttemptException.class);
        assertThat(store.commits).hasSize(1);
        assertClosed();
    }

    /** A server freezes while it has the lock of a run. */
    @Test
    void aFrozenTransactionEnds() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> wait(call, latch));
        new Engine(2).start();
        var id = start(TWO, "grid");
        waitUntil(() -> started.size() == 1);
        var frozen = CompletableFuture.supplyAsync(() -> {
            try {
                return client.database.write(connection -> {
                    connection.createStatement().execute("SELECT set_config('idle_in_transaction_session_timeout', '10s', true)");
                    connection.createStatement().execute("SELECT * FROM workflow_run FOR NO KEY UPDATE");
                    ignoreInterrupts(new CountDownLatch(1) {
                        @Override
                        public boolean await(long time, TimeUnit unit) throws InterruptedException {
                            Thread.sleep(14_000);
                            return true;
                        }
                    });
                    return "complete";
                });
            } catch (RuntimeException e) {
                return "ended";
            }
        });
        Thread.sleep(300);
        long start = System.nanoTime();
        latch.countDown();
        assertThat(end(id).status()).isEqualTo("DONE");
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(15));
        assertThat(frozen.get()).isEqualTo("ended");
    }

    @Test
    void aPlannedStopGivesTheStepsBack() throws Exception {
        var isFirst = new AtomicBoolean(true);
        tasks.put("a", call -> {
            if (isFirst.getAndSet(false)) {
                Thread.sleep(60_000);
            }
            return saveOne(call);
        });
        var first = new Engine(2).start();
        var id = start(ONE, "grid");
        waitUntil(() -> started.size() == 1);
        first.worker.stop();
        assertThat(get(id).steps().getFirst().status()).isEqualTo("READY");
        new Engine(2).start();
        var run = end(id);
        assertThat(run.steps().getFirst().interruptions()).isZero();
        assertThat(run.steps().getFirst().failures()).isZero();
        assertThat(run.status()).isEqualTo("DONE");
    }

    @Test
    void aRunThatWaitsTooLongFailsWithoutAStart() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> wait(call, latch));
        new Engine(2).start();
        var first = start(ONE, "grid");
        var second = start(ONE, "grid");
        update("UPDATE workflow_run SET deadline = clock_timestamp() WHERE status = 'QUEUED'");
        var run = end(second);
        assertThat(states(run)).isEqualTo("FAILED: STOPPED");
        assertThat(run.reason()).contains("time limit");
        assertThatThrownBy(() -> client.runs.resume(second, null, person("ada"), 1000)).isInstanceOf(VersionException.class);
        latch.countDown();
        assertThat(end(first).status()).isEqualTo("DONE");
    }

    // [utest->dsn~workflow-cancel~2]
    @Test
    void continueNeedsAFreeBranch() throws Exception {
        tasks.put("a", call -> Report.failed(Kind.RESULT, "bad"));
        var latch = new CountDownLatch(1);
        tasks.put("other", call -> wait(call, latch));
        new Engine(2).start();
        var first = start(ONE, "grid");
        assertThat(end(first).status()).isEqualTo("FAILED");
        var second = start(definition("other"), "grid");
        assertThatThrownBy(() -> client.runs.resume(first, null, person("ada"), 1000)).hasMessageContaining("A different run");
        latch.countDown();
        end(second);
        tasks.clear();
        client.runs.resume(first, null, person("ada"), 1000);
        assertThat(end(first).status()).isEqualTo("DONE");
        assertThatThrownBy(() -> client.runs.cancel(UUID.randomUUID(), "ada")).hasMessageContaining("no run");
        assertThat(client.runs.cancel(first, "ada")).isFalse();
    }

    @Test
    void deletesOnlyClosedRuns() throws Exception {
        var latch = new CountDownLatch(1);
        tasks.put("a", call -> save(call, () -> ignoreInterrupts(latch)));
        new Engine(2).start();
        var id = start(ONE, "grid");
        waitUntil(() -> store.branches.size() == 1);
        store.isAway = true;
        client.runs.forget("grid");
        client.runs.cancelAll("GRID", "ada");
        client.runs.forget("grid");
        assertThat(get(id).status()).isEqualTo("STOPPED");
        store.isAway = false;
        assertClosed();
        client.runs.deleteOld(Duration.ofHours(1));
        assertThat(count("SELECT count(*) FROM workflow_run")).isEqualTo(1);
        client.runs.forget("Grid");
        assertThat(count("SELECT count(*) FROM workflow_run")).isZero();
        latch.countDown();
    }
}
