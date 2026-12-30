package io.github.arnebdt.cimnemom.nmm.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.data.Sql;
import io.github.arnebdt.cimnemom.nmm.config.TestSettings;
import io.github.arnebdt.cimnemom.nmm.workflow.Report.Kind;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Engines with a real database, and with a store in memory that has the same rule for attempts. */
@Testcontainers
abstract class EngineTestBase {

    static final Duration LEASE = Duration.ofSeconds(1);

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    /** The store does not answer. */
    static final class AwayException extends RuntimeException {
    }

    static final class OldAttemptException extends RuntimeException {
    }

    record Saved(String operation, int attempt, UUID id) {
    }

    /** The part of the store that the engine needs. */
    static final class TestStore {
        private final Map<String, Integer> attempts = new ConcurrentHashMap<>();
        final List<Saved> commits = new CopyOnWriteArrayList<>();
        final List<String> branches = new CopyOnWriteArrayList<>();
        volatile boolean isAway;

        synchronized Optional<UUID> open(String operation, int attempt) {
            if (isAway) {
                throw new AwayException();
            }
            if (attempts.getOrDefault(operation, 0) > attempt) {
                throw new OldAttemptException();
            }
            attempts.put(operation, attempt);
            return commit(operation);
        }

        private Optional<UUID> commit(String operation) {
            return commits.stream().filter(saved -> saved.operation().equals(operation)).map(Saved::id).findFirst();
        }

        synchronized UUID merge(String operation, int attempt) {
            if (isAway) {
                throw new AwayException();
            }
            if (attempts.getOrDefault(operation, 0) != attempt || commit(operation).isPresent()) {
                throw new OldAttemptException();
            }
            var id = UUID.randomUUID();
            commits.add(new Saved(operation, attempt, id));
            return id;
        }
    }

    static final WorkerLimits LIMITS = WorkflowEngine.limitsOf(TestSettings.with(Map.of()).engine());

    interface Task {
        Report execute(Work.Call call) throws Exception;
    }

    /** One server. */
    final class Engine implements Work {
        final Database database;
        final Runs runs;
        final Worker worker;

        Engine(int threads) {
            this(threads, database -> new Runs(database, LIMITS));
        }

        Engine(int threads, Function<Database, Runs> maker) {
            database = Database.open(Database.Settings.of(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 6, Duration.ofSeconds(20)), "nmm").orElseThrow();
            runs = maker.apply(database);
            worker = threads == 0 ? null : new Worker(runs, this, LEASE, threads, WorkflowEngine.limitsOf(TestSettings.with(Map.of("nmm.workflow-threads", String.valueOf(threads))).engine()));
            engines.add(this);
        }

        Engine start() {
            worker.start();
            return this;
        }

        @Override
        public Report execute(Call call) throws Exception {
            started.add(call.attempt().step().id() + "/" + call.attempt().number());
            try {
                return tasks.getOrDefault(call.attempt().step().id(), EngineTestBase.this::saveOne).execute(call);
            } catch (AwayException e) {
                return Report.failed(Kind.UNAVAILABLE, "The store does not answer.");
            } catch (OldAttemptException e) {
                return Report.failed(Kind.TECHNICAL, "old");
            }
        }

        @Override
        public Optional<UUID> open(String dataset, String operation, int attempt) {
            return store.open(operation, attempt);
        }

        @Override
        public void complete(Call call, UUID commit) throws Exception {
            if (store.isAway) {
                throw new AwayException();
            }
            var error = outage;
            if (error != null) {
                throw error;
            }
            call.protect(() -> completed.add(call.attempt().operation()));
        }

        @Override
        public boolean isTemporary(Exception error) {
            return error instanceof AwayException || error instanceof IOException;
        }

        @Override
        public void clean(String dataset, JsonNode work) {
            beforeClean.accept(dataset);
            store.branches.remove(work.get("branch").asString());
        }

        void close() {
            if (worker != null) {
                worker.stop();
            }
            database.close();
        }
    }

    final TestStore store = new TestStore();
    final Map<String, Task> tasks = new ConcurrentHashMap<>();
    final List<String> started = new CopyOnWriteArrayList<>();
    /** The steps whose last actions occurred after their end. */
    final List<String> completed = new CopyOnWriteArrayList<>();
    /** The error of the actions after a commit, or null. The other functions of the store operate. */
    volatile Exception outage;
    volatile Consumer<String> beforeClean = dataset -> { };
    final List<Engine> engines = new ArrayList<>();
    /** It changes and reads the runs, but it does no steps. */
    Engine client;

    @BeforeEach
    void open() {
        client = new Engine(0);
        client.database.write(connection -> connection.createStatement().execute("TRUNCATE workflow_run CASCADE"));
    }

    @AfterEach
    void close() {
        engines.forEach(Engine::close);
    }

    /** The usual sequence of a step that changes data. */
    Report saveOne(Work.Call call) throws Exception {
        return save(call, () -> { });
    }

    interface Action {
        void execute() throws Exception;
    }

    Report save(Work.Call call, Action beforeMerge) throws Exception {
        var attempt = call.attempt();
        var known = store.open(attempt.operation(), attempt.number());
        if (attempt.work() != null) {
            store.branches.remove(attempt.work().get("branch").asString());
        }
        if (known.isPresent()) {
            return Report.done(null, known.get());
        }
        var branch = UUID.randomUUID().toString();
        call.save(UUID.randomUUID(), json("{\"branch\":\"" + branch + "\"}"));
        store.branches.add(branch);
        try {
            beforeMerge.execute();
            return Report.done(json("{\"n\":1}"), store.merge(attempt.operation(), attempt.number()));
        } finally {
            store.branches.remove(branch);
        }
    }

    static JsonNode json(String text) {
        return JsonMapper.shared().readTree(text);
    }

    static Person person(String name) {
        return new Person(name, name, false);
    }

    static Runs.Start start(Definition definition, String dataset, String person, String key) {
        return new Runs.Start(dataset, "main", dataset, definition, "hash", UUID.randomUUID(), key, person(person), Map.of(), null);
    }

    UUID start(Definition definition, String dataset) {
        return client.runs.start(start(definition, dataset, "ada", null), 1000);
    }

    RunLog.Run get(UUID id) {
        return new RunLog(client.runs).get(id, 0);
    }

    RunLog.Run end(UUID id) throws Exception {
        waitUntil(() -> !get(id).isOpen());
        return get(id);
    }

    static String states(RunLog.Run run) {
        return run.status() + ": " + String.join(" ", run.steps().stream().map(RunLog.Step::status).toList());
    }

    static void waitUntil(BooleanSupplier condition) throws Exception {
        waitUntil(condition, 30);
    }

    static void waitUntil(BooleanSupplier condition, int seconds) throws Exception {
        long end = System.nanoTime() + Duration.ofSeconds(seconds).toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("The condition did not become true.").isLessThan(end);
            Thread.sleep(20);
        }
    }

    long count(String sql) {
        return client.database.read(connection -> Sql.query(connection, sql, row -> row.getLong(1))).getFirst();
    }

    void update(String sql) {
        client.database.write(connection -> Sql.update(connection, sql));
    }

    /** No old attempt, branch or lease stays. */
    void assertClosed() throws Exception {
        waitUntil(() -> count("SELECT count(*) FROM workflow_step WHERE closing > 0 OR status = 'RUNNING'") == 0);
        waitUntil(() -> store.branches.isEmpty());
        assertThat(count("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory'")).isZero();
        assertThat(count("SELECT deadlocks FROM pg_stat_database WHERE datname = current_database()")).isZero();
    }
}
