package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.ResultModule.Behavior;
import io.github.arnebdt.cimnemom.nmm.StoreProxy.Fault;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;

import static org.assertj.core.api.Assertions.assertThat;

/** The store, the database or the module does not answer, or its answer gets lost. */
class WorkflowFaultsTest extends WorkflowModuleTestBase {

    // [utest->dsn~workflow-step-sequence~2]
    // [utest->dsn~workflow-tasks~3]
    @Test
    void lostAnswersMakeNoSecondCommit() throws Exception {
        hours();
        save(study(COPY, FLOW.formatted("copy", "")));
        var name = name();
        var lost = new AtomicInteger();
        store.plan(request -> {
            if (request.startsWith("PUT /datasets/" + name) && lost.compareAndSet(0, 1) || request.contains("/version/copies") && lost.compareAndSet(1, 2)) {
                return Fault.LOST;
            }
            // The merge of the results moves the branch, or it makes a commit.
            if (isMerge(request, name)) {
                int number = lost.incrementAndGet();
                return number < 5 ? Fault.AWAY : number == 5 ? Fault.LOST : Fault.NONE;
            }
            return Fault.NONE;
        });
        var run = end(start(name).get("id").asString());
        assertStatus(run, "DONE");
        assertThat(store.faults).as(store.faults.toString()).hasSize(5);
        for (var step : run.get("steps")) {
            assertThat(step.get("attempt").asInt()).isEqualTo(1);
        }
        assertThat(MODULE.started).hasSize(2);
        assertThat(commits(name).getFirst().get("id")).isEqualTo(step(run, "flow").get("commit"));
        // Also the actions after the commits are complete.
        assertThat(send("GET", "/" + name + "/models", null).body()).contains("\"version\":\"1\"");
        assertClosed(name);
    }

    /** The commit is in the store, but the service does not know it when the user cancels the run. */
    // [utest->dsn~workflow-cancel~2]
    @Test
    void aCancelAfterTheCopyCompletesTheStudy() throws Exception {
        hours();
        save(study(COPY, FLOW.formatted("copy", "")));
        var name = name();
        var isSaved = new AtomicBoolean();
        var isCanceled = new AtomicBoolean();
        store.plan(request -> {
            if (request.contains("/version/copies") && !isSaved.getAndSet(true)) {
                return Fault.LOST;
            }
            return isSaved.get() && !isCanceled.get() && request.contains(name) ? Fault.AWAY : Fault.NONE;
        });
        var id = start(name).get("id").asString();
        waitUntil(isSaved::get);
        assertStatus(json(send("POST", "/runs/" + id + "/stop", null)), "STOPPED");
        isCanceled.set(true);
        assertClosed(name);
        assertThat(step(get(id), "copy").get("commit")).isEqualTo(commits(name).getFirst().get("id"));
        // The register knows the models. Without it, the service gives their versions and their headers to nobody.
        assertThat(send("GET", "/" + name + "/models", null).body()).contains("\"version\":\"1\"");
        assertThat(MODULE.started).isEmpty();
    }

    /** The lease of the server is 5 seconds. A calculation of one hour must not start again. */
    // [utest->dsn~workflow-leases~2]
    @Test
    void anOutageOfTheDatabaseKeepsTheCalculation() throws Exception {
        hours();
        var latch = new CountDownLatch(1);
        MODULE.behavior = request -> {
            try {
                latch.await(90, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Behavior.DONE;
        };
        save(study(COPY, FLOW.formatted("copy", "")));
        var name = name();
        var id = start(name).get("id").asString();
        waitUntil(() -> MODULE.started.size() == 2);
        var docker = DockerClientFactory.instance().client();
        docker.pauseContainerCmd(POSTGRES.getContainerId()).exec();
        try {
            Thread.sleep(16_000);
        } finally {
            docker.unpauseContainerCmd(POSTGRES.getContainerId()).exec();
        }
        latch.countDown();
        var run = end(id);
        assertStatus(run, "DONE");
        assertThat(MODULE.started).hasSize(2);
        assertThat(step(run, "flow").get("attempt").asInt()).isEqualTo(1);
        assertClosed(name);
    }

    /** The store can be busy with a large import. A calculation of one hour must not start again. */
    // [utest->dsn~workflow-step-sequence~2]
    @Test
    void aSlowMergeDoesNotRepeatTheCalculation() throws Exception {
        hours();
        save(study(COPY, FLOW.formatted("copy", "")));
        var name = name();
        var requests = new AtomicInteger();
        var merges = new CopyOnWriteArrayList<StoreProxy.Traffic>();
        store.traffic = merges;
        store.plan(request -> {
            if (isMerge(request, name) && requests.incrementAndGet() == 1) {
                // The service stops waiting at its time limit. The store does the first merge after the second one.
                for (int i = 0; i < 1200 && merges.stream().noneMatch(item -> isMerge(item.request(), name)); i++) {
                    Thread.sleep(50);
                }
            }
            return Fault.NONE;
        });
        var run = end(start(name).get("id").asString());
        assertStatus(run, "DONE");
        assertThat(requests.get()).isGreaterThan(1);
        assertThat(MODULE.started).hasSize(2);
        waitUntil(() -> merges.stream().filter(item -> isMerge(item.request(), name)).count() > 1);
        assertThat(commits(name).getFirst().get("id")).isEqualTo(step(run, "flow").get("commit"));
    }

    // [utest->dsn~workflow-leases~2]
    // [utest->dsn~workflow-tasks~3]
    // [utest->dsn~calculation-keys~5]
    @Test
    void theSignsOfAStopStartTheCalculationAgain() throws Exception {
        hours();
        save(study(COPY, FLOW.formatted("copy", "")));
        var name = name();
        // First, the module forgets the calculation. Then the store does not answer a request of the module.
        MODULE.behavior = request -> MODULE.started.size() <= 2 ? Behavior.FORGOTTEN : Behavior.DONE;
        var lost = new AtomicInteger();
        store.plan(request -> MODULE.started.size() > 2 && request.matches("POST /" + name + "/data.*") && lost.incrementAndGet() < 5 ? Fault.AWAY
                : MODULE.started.size() > 2 && MODULE.started.size() < 5 && request.matches("GET /" + name + "/version/branches/temporary-.*") ? Fault.AWAY : Fault.NONE);
        var run = end(start(name).get("id").asString());
        assertStatus(run, "DONE");
        assertThat(step(run, "flow").get("interruptions").asInt()).as(run.toPrettyString()).isEqualTo(2);
        assertThat(step(run, "flow").get("failures").asInt()).isZero();
        assertClosed(name);
    }

    // [utest->dsn~workflow-tasks~3]
    @Test
    void aShortStopOfTheModuleIsNoFailure() throws Exception {
        hours();
        save(study(COPY, FLOW.formatted("copy", "")));
        MODULE.isAway = true;
        var id = start(name()).get("id").asString();
        Thread.sleep(4000);
        MODULE.isAway = false;
        var run = end(id);
        assertStatus(run, "DONE");
        assertThat(step(run, "flow").get("attempt").asInt()).isEqualTo(1);
    }

    /** The first request waits in the module until the service sends it again. Then the module already has the calculation. */
    // [utest->dsn~workflow-tasks~3]
    // [utest->dsn~calculation-module-interface~11]
    @Test
    void aLateStartInTheModuleIsNoFailure() throws Exception {
        hours();
        save(study(COPY, FLOW.formatted("copy", "")));
        MODULE.isLate = true;
        var run = end(start(name()).get("id").asString());
        assertStatus(run, "DONE");
        assertThat(step(run, "flow").get("attempt").asInt()).isEqualTo(1);
        assertThat(MODULE.started).hasSize(2);
    }

    /** The database ends all connections again and again. */
    // [utest->dsn~workflow-leases~2]
    @Test
    void survivesTheLossOfTheDatabase() throws Exception {
        hours();
        rules();
        save(study(COPY, RULES, FLOW.formatted("rules", "")));
        var name = name();
        var id = start(name).get("id").asString();
        for (int i = 0; i < 40; i++) {
            count("SELECT count(pg_terminate_backend(pid)) FROM pg_stat_activity WHERE pid <> pg_backend_pid() AND usename = current_user AND backend_type = 'client backend'");
            Thread.sleep(100);
        }
        for (int i = 0; send("GET", "/runs/" + id, null).statusCode() != 200; i++) {
            assertThat(i).isLessThan(20);
            Thread.sleep(500);
        }
        var run = end(id);
        assertStatus(run, "DONE");
        assertThat(commits(name).stream().filter(commit -> commit.get("message").asString().startsWith("Save the result"))).hasSizeLessThanOrEqualTo(1);
        assertClosed(name);
    }
}
