package io.github.arnebdt.cimnemom.nmm.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.nmm.workflow.Progress.Status;
import io.github.arnebdt.cimnemom.nmm.workflow.Report.Kind;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Two engines do random workflows, and the test stops them at random points. The property "seed" repeats a test, and "seconds" makes it longer.
 * The threads have their own sequence, thus the same number does not give exactly the same stops.
 */
// [utest->dsn~workflow-leases~1]
class RandomStopsTest extends EngineTestBase {

    private static final int THREADS = 4;

    /** The steps with these numbers always fail. All others are always successful. */
    private static boolean isFailure(String step) {
        return step.equals("s3") || step.equals("s6");
    }

    /**
     * What the run must do.
     *
     * @param interrupted the steps that failed after their third interruption. If a different step does its work after this failure, the run
     *                    continues, and it can have a different end than without a stop.
     */
    static String expected(Definition definition, Set<String> interrupted) {
        var rows = Progress.start(definition);
        var progress = new Progress(definition, rows);
        progress.advance();
        while (progress.end == null) {
            var row = rows.stream().filter(item -> item.status == Status.READY).findFirst().orElseThrow();
            var step = definition.steps().get(row.position).id();
            if (isFailure(step) || interrupted.contains(step)) {
                progress.failed(row, null, "bad");
            } else {
                progress.done(row, null, null);
            }
            progress.advance();
        }
        return progress.end.name();
    }

    /** The database can be away at each time, thus try again. */
    private <T> T again(java.util.function.Supplier<T> action) throws InterruptedException {
        for (int i = 0; ; i++) {
            try {
                return action.get();
            } catch (DatabaseException e) {
                if (i == 200) {
                    throw e;
                }
                Thread.sleep(50);
            }
        }
    }

    /** Freeze the present thread. It does not see that somebody stops it. */
    private static void freeze(long millis) {
        long end = System.nanoTime() + millis * 1_000_000;
        while (System.nanoTime() < end) {
            java.util.concurrent.locks.LockSupport.parkNanos(end - System.nanoTime());
            Thread.interrupted();
        }
    }

    private static void sometimesFreeze() {
        var random = ThreadLocalRandom.current();
        if (random.nextInt(12) == 0) {
            freeze(LEASE.toMillis() * (1 + random.nextInt(3)));
        } else {
            freeze(random.nextInt(60));
        }
    }

    private Report work(Work.Call call) throws Exception {
        sometimesFreeze();
        if (isFailure(call.attempt().step().id())) {
            return Report.failed(Kind.RESULT, "bad");
        }
        var report = save(call, RandomStopsTest::sometimesFreeze);
        sometimesFreeze();
        return report;
    }

    // [utest->dsn~workflow-stops~1]
    @Test
    void theStateIsCorrectAfterRandomStops() throws Exception {
        long seed = Long.getLong("seed", System.nanoTime() % 1_000_000);
        long seconds = Long.getLong("seconds", 10);
        System.out.println("Random stops: seed " + seed + ", " + seconds + " s");
        var random = new Random(seed);
        for (int i = 0; i < 9; i++) {
            tasks.put("s" + i, this::work);
        }
        var living = new ArrayList<>(List.of(new Engine(THREADS).start(), new Engine(THREADS).start()));
        var runs = new LinkedHashMap<UUID, Definition>();
        var canceled = new HashSet<UUID>();
        int stops = 0;
        long end = System.nanoTime() + seconds * 1_000_000_000;
        while (System.nanoTime() < end) {
            var definition = ProgressTest.random(random);
            // The key makes sure that a lost answer does not start two runs.
            var start = start(definition, "grid" + random.nextInt(6), "ada", UUID.randomUUID().toString());
            runs.put(again(() -> client.runs.start(start, 10_000)), definition);
            Thread.sleep(random.nextInt(120));
            switch (random.nextInt(8)) {
                case 0 -> {
                    // The process ends without a last action. Its frozen tasks continue.
                    var dead = living.remove(random.nextInt(2));
                    dead.database.close();
                    living.add(new Engine(THREADS).start());
                    stops++;
                }
                case 1 -> {
                    var planned = living.remove(random.nextInt(2));
                    planned.close();
                    living.add(new Engine(THREADS).start());
                    stops++;
                }
                case 2 -> {
                    try (var admin = POSTGRES.createConnection("")) {
                        admin.createStatement().execute("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE pid <> pg_backend_pid() AND backend_type = 'client backend'");
                    } catch (SQLException e) {
                        // The database rejects a connection only for a moment.
                    }
                    stops++;
                }
                case 3 -> {
                    store.isAway = true;
                    Thread.sleep(random.nextInt(400));
                    store.isAway = false;
                    stops++;
                }
                case 4 -> {
                    var ids = List.copyOf(runs.keySet());
                    var id = ids.get(random.nextInt(ids.size()));
                    if (again(() -> client.runs.cancel(id, "ada"))) {
                        canceled.add(id);
                    }
                }
                default -> { }
            }
        }
        var message = "seed " + seed + ", " + runs.size() + " runs, " + stops + " stops";
        System.out.println(message);

        // Three interruptions fail a step. With so many stops this is correct, and a person continues the run.
        int continued = 0;
        for (var id : runs.keySet()) {
            waitUntil(() -> again2(() -> !get(id).isOpen()), 120);
            for (var run = get(id); run.status().equals("FAILED") && run.reason().contains("Programs stopped"); run = get(id)) {
                assertThat(++continued).as(message).isLessThan(runs.size());
                waitUntil(() -> count("SELECT count(*) FROM workflow_run WHERE status IN ('QUEUED', 'RUNNING')") == 0, 120);
                client.runs.resume(id, null, person("ada"));
                waitUntil(() -> !get(id).isOpen(), 60);
            }
        }
        System.out.println(continued + " runs continued after 3 interruptions, " + canceled.size() + " canceled, " + store.commits.size() + " commits");
        assertClosed();

        int handled = 0;
        for (var entry : runs.entrySet()) {
            var run = get(entry.getKey());
            var interrupted = run.steps().stream().filter(step -> step.error() != null && step.error().startsWith("Programs stopped")).map(RunLog.Step::id).collect(Collectors.toSet());
            handled += interrupted.size();
            assertThat(run.status()).as("%s, run %s: %s", message, run.id(), run.reason()).isIn(canceled.contains(run.id()) ? Set.of("STOPPED") : Set.of(expected(entry.getValue(), interrupted)));
        }
        System.out.println(handled + " steps failed after 3 interruptions, and a different step continued");
        assertThat(store.commits.stream().map(Saved::operation)).as(message).doesNotHaveDuplicates();
        Map<UUID, String> saved = store.commits.stream().collect(Collectors.toMap(Saved::id, Saved::operation));
        var known = client.database.read(connection -> Sql.query(connection, "SELECT s.result_commit, 'workflow/' || r.public_id || '/' || (r.definition #>> ARRAY['steps', s.position::text, 'id']) "
                + "|| '/' || s.round AS operation, s.status FROM workflow_step s JOIN workflow_run r ON r.id = s.run WHERE s.result_commit IS NOT NULL OR s.status = 'DONE'", row ->
                List.of(String.valueOf(row.getObject(1)), row.getString(2))));
        assertThat(known.stream().collect(Collectors.toMap(item -> item.get(0), item -> item.get(1)))).as(message)
                .isEqualTo(saved.entrySet().stream().collect(Collectors.toMap(item -> item.getKey().toString(), Map.Entry::getValue)));
    }

    private static boolean again2(java.util.function.BooleanSupplier condition) {
        try {
            return condition.getAsBoolean();
        } catch (DatabaseException e) {
            return false;
        }
    }
}
