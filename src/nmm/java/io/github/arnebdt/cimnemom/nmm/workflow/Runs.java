package io.github.arnebdt.cimnemom.nmm.workflow;

import static io.github.arnebdt.cimnemom.data.Sql.json;
import static io.github.arnebdt.cimnemom.data.Sql.query;
import static io.github.arnebdt.cimnemom.data.Sql.update;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.data.Sql;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.nmm.workflow.Progress.Row;
import io.github.arnebdt.cimnemom.nmm.workflow.Progress.Status;
import io.github.arnebdt.cimnemom.nmm.workflow.Report.Kind;
import io.github.arnebdt.cimnemom.nmm.workflow.Work.Attempt;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Keeps the state of the runs in PostgreSQL. All methods are safe with more than one server.
 *
 * <p>A transaction with the lock of a run can wait for its branch, if this run has the status RUNNING. A transaction with the lock of a
 * branch waits only for a run with the status QUEUED. It never waits for a different run. The person comes before the branch, and the steps
 * come after their run, by their position. Only the database supplies the time.
 *
 * <p>A definition that this version of the service cannot read ends only its own run.
 */
// [impl->dsn~workflow-runs~2]
// [impl->dsn~workflow-leases~2]
public class Runs {

    private static final Logger LOG = LoggerFactory.getLogger(Runs.class);
    static final String QUEUED = "QUEUED";
    static final String WITHOUT_DATABASE = "Workflows need a PostgreSQL database. This service keeps its data only in memory.";
    private static final String UNREADABLE = "This version of the service cannot read the definition of the run. Start a new run.";
    /** The pause after which "Continue" looks again for the lock of its run. */
    private static final Duration LOCK_PAUSE = Duration.ofMillis(50);
    /** A step with an open operation of an old attempt stops all new steps on the same branch. */
    private static final String IS_CLOSED = "NOT EXISTS (SELECT FROM workflow_step c JOIN workflow_run o ON o.id = c.run "
            + "WHERE c.closing = 2 AND lower(o.dataset) = lower(r.dataset) AND o.branch = r.branch)";

    /**
     * The start of a run.
     *
     * @param source     the dataset with the definition
     * @param hash       the hash of the definition for its approval
     * @param commit     the commit with the definition
     * @param key        a text of the client. The same key gives the same run. Null for no key.
     * @param study      the values for the copy, or null
     */
    record Start(String dataset, String branch, String source, Definition definition, String hash, UUID commit, String key, Person person, Map<String, JsonNode> inputs, JsonNode study) {
    }

    /** What a server must know about changes, so that it does not wait until it looks again. */
    interface Listener {
        void ready();

        void ended(long run);
    }

    /**
     * An old attempt whose operation, branch and calculation can be open.
     *
     * @param commit  the commit that the engine found when it opened the operation, or null
     * @param attempt the values for the actions after the commit. Null if there is no commit, or if nobody can read the definition.
     */
    record Closing(long run, int position, int closing, String dataset, String operation, int number, JsonNode work, UUID commit, Attempt attempt) {
    }

    /** @param definition null if this version of the service cannot read it */
    private record Run(long id, UUID publicId, String dataset, String branch, Definition definition, String status) {
        private boolean isRunning() {
            return status.equals("RUNNING");
        }

        private boolean isOpen() {
            return isRunning() || status.equals(QUEUED);
        }

        private Run running() {
            return new Run(id, publicId, dataset, branch, definition, "RUNNING");
        }
    }

    private final Database database;
    private final WorkerLimits limits;
    private volatile List<Listener> listeners = List.of();

    /** @param database null if the service has no database. Then there are no workflows. */
    public Runs(Database database, WorkerLimits limits) {
        this.database = database;
        this.limits = limits;
    }

    boolean isAvailable() {
        return database != null;
    }

    void listen(Listener listener) {
        listeners = java.util.stream.Stream.concat(listeners.stream(), java.util.stream.Stream.of(listener)).toList();
    }

    Database database() {
        if (database == null) {
            throw new VersionException(Code.BUSY, WITHOUT_DATABASE);
        }
        return database;
    }

    private interface Change<T> {
        T execute(Connection connection, After after) throws SQLException;
    }

    /** What occurs after the commit. */
    private static final class After {
        private boolean isReady;
        private final Set<Long> ended = new HashSet<>();
    }

    private <T> T write(Change<T> change) {
        var after = new After();
        var result = database().write(connection -> {
            limitLocks(connection);
            return change.execute(connection, after);
        });
        listeners.forEach(listener -> after.ended.forEach(listener::ended));
        if (after.isReady) {
            listeners.forEach(Listener::ready);
        }
        return result;
    }

    /** A frozen server must not keep the lock of a run. */
    private void limitLocks(Connection connection) throws SQLException {
        var time = limits.transactionTimeout().toMillis() + "ms";
        query(connection, "SELECT set_config('idle_in_transaction_session_timeout', ?, true), set_config('lock_timeout', ?, true)", row -> null, time, time);
    }

    // Start

    /** Find the run of an earlier request with the same key. */
    Optional<UUID> find(String source, Person person, String key) {
        return key == null ? Optional.empty() : database().read(connection -> find(connection, source, person, key));
    }

    private static Optional<UUID> find(Connection connection, String source, Person person, String key) throws SQLException {
        return query(connection, "SELECT public_id FROM workflow_run WHERE lower(source) = lower(?) AND person ->> 'name' IS NOT DISTINCT FROM ? AND start_key = ?",
                row -> row.getObject(1, UUID.class), source, person.name(), key).stream().findFirst();
    }

    /** @param maximum the number of open runs of one person */
    // [impl->dsn~workflow-start~2]
    UUID start(Start start, int maximum) {
        return write((connection, after) -> {
            lockPerson(connection, start.person());
            if (start.key() != null) {
                var known = find(connection, start.source(), start.person(), start.key());
                if (known.isPresent()) {
                    return known.get();
                }
            }
            checkMaximum(connection, start.person(), maximum);
            lockBranch(connection, start.dataset(), start.branch());
            var id = UUID.randomUUID();
            long number = query(connection, "INSERT INTO workflow_run (public_id, dataset, branch, source, name, definition, definition_hash, definition_commit, start_key, person, starter, inputs, study, status, deadline) "
                            + "VALUES (?, ?, ?, ?, ?, ?::json, ?, ?, ?, ?::jsonb, ?, ?::json, ?::json, 'QUEUED', clock_timestamp() + ? * interval '1 second') RETURNING id", row -> row.getLong(1),
                    id, start.dataset(), start.branch(), start.source(), start.definition().name(), start.definition().json().toString(), start.hash(), start.commit(), start.key(), text(start.person()),
                    start.person().name(), text(start.inputs()), start.study() == null ? null : start.study().toString(), limits.longestTime().toSeconds()).getFirst();
            event(connection, number, null, null, "RUN_CREATED", null, start.person().name(), null, null, null);
            startNext(connection, after, start.dataset(), start.branch());
            return id;
        });
    }

    private static void lockPerson(Connection connection, Person person) throws SQLException {
        lock(connection, "person/" + person.name());
    }

    /** The caller has the lock of the person. */
    // [impl->dsn~workflow-interface~5]
    private static void checkMaximum(Connection connection, Person person, int maximum) throws SQLException {
        long open = query(connection, "SELECT count(*) FROM workflow_run WHERE status IN ('QUEUED', 'RUNNING') AND person ->> 'name' IS NOT DISTINCT FROM ?",
                row -> row.getLong(1), person.name()).getFirst();
        if (open >= maximum) {
            throw new VersionException(Code.TOO_MANY, "You have " + open + " open runs of workflows, and this is the maximum. Wait for one of them, or cancel it.");
        }
    }

    private static String text(Object value) {
        return JsonMapper.shared().writeValueAsString(value);
    }

    private static void lock(Connection connection, String name) throws SQLException {
        query(connection, "SELECT pg_advisory_xact_lock(hashtextextended(?, 7))", row -> null, name);
    }

    /** Without this lock, a start does not see the end of the run before it, and then waits forever. */
    private static void lockBranch(Connection connection, String dataset, String branch) throws SQLException {
        lock(connection, "branch/" + dataset.toLowerCase(java.util.Locale.ROOT) + "/" + branch);
    }

    private static boolean isBusy(Connection connection, String dataset, String branch) throws SQLException {
        return query(connection, "SELECT EXISTS (SELECT FROM workflow_run WHERE lower(dataset) = lower(?) AND branch = ? AND status = 'RUNNING')",
                row -> row.getBoolean(1), dataset, branch).getFirst();
    }

    /** The caller has the lock of the branch. */
    private void startNext(Connection connection, After after, String dataset, String branch) throws SQLException {
        while (!isBusy(connection, dataset, branch)) {
            var next = query(connection, "SELECT id FROM workflow_run WHERE lower(dataset) = lower(?) AND branch = ? AND status = 'QUEUED' ORDER BY id LIMIT 1",
                    row -> row.getLong(1), dataset, branch);
            if (next.isEmpty()) {
                return;
            }
            var run = lockRun(connection, next.getFirst()).orElse(null);
            // A cancel can be faster than this lock.
            if (run != null && run.status().equals(QUEUED) && run.definition() == null) {
                // The next run must not wait for a run that can never start.
                abandon(connection, after, run, Status.FAILED, UNREADABLE, null);
            } else if (run != null && run.status().equals(QUEUED)) {
                update(connection, "UPDATE workflow_run SET status = 'RUNNING', started_at = clock_timestamp(), deadline = least(deadline, clock_timestamp() + ? * interval '1 second') WHERE id = ?",
                        run.definition().timeLimit().toSeconds(), run.id());
                var rows = Progress.start(run.definition());
                for (var row : rows) {
                    update(connection, "INSERT INTO workflow_step (run, position, step_id, status, limit_s) VALUES (?, ?, ?, 'WAITING', ?)", run.id(), row.position,
                            run.definition().steps().get(row.position).id(), run.definition().steps().get(row.position).timeLimit().toSeconds());
                }
                event(connection, run.id(), null, null, "RUN_STARTED", null, null, null, null, null);
                follow(connection, after, run.running(), rows, null, progress -> { });
            }
        }
    }

    // Attempts

    private static final String ATTEMPT = "s.token, s.run, s.position, s.round, s.attempt, s.input_commit, s.work::text AS work, "
            + "r.public_id, r.dataset, r.branch, r.source, r.study::text AS study, r.name, r.definition::text AS definition, r.definition_hash, r.inputs::text AS inputs, r.person::text AS person, r.starter";

    /** One step that can start. The definition is null if this version of the service cannot read it. */
    private record Ready(long run, int position, Definition definition) {
    }

    /** Select steps, and make a new attempt for each one. */
    List<Attempt> claim(int limit, Duration lease) {
        return claim(limit, lease, Map.of(), limit);
    }

    /**
     * Select steps, and make a new attempt for each one.
     *
     * @param active  the number of steps that this server does now, for each name of a person
     * @param maximum the number of steps that one person can have in this server. It does not apply without a login.
     */
    List<Attempt> claim(int limit, Duration lease, Map<String, Integer> active, int maximum) {
        var unreadable = new HashSet<Long>();
        var claimed = write((connection, after) -> {
            var names = List.copyOf(active.keySet());
            // The lock of the run gives the entries of the history the correct sequence. A lock is not possible together with a window function.
            // A different server can have the first steps, thus the selection contains more of them.
            var found = query(connection, "SELECT s.run, s.position, r.definition::text AS definition FROM workflow_step s JOIN workflow_run r ON r.id = s.run WHERE (s.run, s.position) IN ("
                            + "SELECT f.run, f.position FROM (SELECT s.run, s.position, s.due, r.person ->> 'name' AS person, "
                            + "row_number() OVER (PARTITION BY r.person ->> 'name' ORDER BY s.due, s.run, s.position) + coalesce(a.steps, 0) AS number "
                            + "FROM workflow_step s JOIN workflow_run r ON r.id = s.run LEFT JOIN unnest(?::text[], ?::integer[]) AS a(person, steps) ON a.person = r.person ->> 'name' "
                            + "WHERE s.status = 'READY' AND s.due <= clock_timestamp() AND r.status = 'RUNNING' AND " + IS_CLOSED + ") f "
                            + "WHERE f.person IS NULL OR f.number <= ? ORDER BY f.due, f.run, f.position LIMIT ?) "
                            + "AND s.status = 'READY' AND r.status = 'RUNNING' ORDER BY s.due, s.run, s.position LIMIT ? FOR NO KEY UPDATE OF r, s SKIP LOCKED",
                    row -> new Ready(row.getLong(1), row.getInt(2), definition(row)), connection.createArrayOf("text", names.toArray()),
                    connection.createArrayOf("integer", names.stream().map(active::get).toArray()), maximum, 4 * limit, limit);
            var result = new ArrayList<Attempt>();
            for (var step : found) {
                if (step.definition() == null) {
                    unreadable.add(step.run());
                    continue;
                }
                // The first statement possibly started before a different step of this run ended. Thus this one examines the condition again.
                result.addAll(query(connection, "UPDATE workflow_step s SET status = 'RUNNING', attempt = attempt + 1, token = gen_random_uuid(), progress = NULL, "
                                + "lease_until = clock_timestamp() + ? * interval '1 millisecond', deadline = clock_timestamp() + limit_s * interval '1 second', "
                                + "started_at = coalesce(s.started_at, clock_timestamp()), ended_at = NULL FROM workflow_run r "
                                + "WHERE s.run = ? AND s.position = ? AND r.id = s.run AND " + IS_CLOSED + " RETURNING " + ATTEMPT,
                        row -> attempt(row, step.definition()), lease.toMillis(), step.run(), step.position()));
            }
            for (var attempt : result) {
                event(connection, attempt.run(), attempt.step().id(), attempt.number(), "STEP_STARTED", null, null, null, null, null);
            }
            return result;
        });
        // This needs the locks of the branches. Thus it must not be in the same transaction with the locks of many runs.
        unreadable.forEach(run -> end(run, Status.FAILED, UNREADABLE, null, ""));
        return claimed;
    }

    /** @return null if this version of the service cannot read the definition */
    static Definition definition(ResultSet row) throws SQLException {
        var text = row.getString("definition");
        try {
            return Definition.of(text);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Map<String, JsonNode> inputs(ResultSet row) throws SQLException {
        return json(row, "inputs").propertyStream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private static Attempt attempt(ResultSet row, Definition definition) throws SQLException {
        return new Attempt(row.getObject("token", UUID.class), row.getLong("run"), row.getObject("public_id", UUID.class), row.getString("dataset"), row.getString("branch"),
                row.getString("source"), json(row, "study"), definition.title(), row.getString("name"), row.getString("definition_hash"), definition.steps().get(row.getInt("position")), row.getInt("round"), row.getInt("attempt"), inputs(row),
                JsonMapper.shared().readValue(row.getString("person"), Person.class), row.getString("starter"), row.getObject("input_commit", UUID.class), json(row, "work"));
    }

    /**
     * The sign of life. The answer contains the attempts that are still valid. All others must stop.
     *
     * <p>This does not wait for a step that a different transaction has. If not, one long transaction could end the leases of all steps.
     */
    Set<UUID> renew(Collection<UUID> tokens, Duration lease) {
        if (tokens.isEmpty()) {
            return Set.of();
        }
        return write((connection, after) -> {
            var array = connection.createArrayOf("uuid", tokens.toArray());
            return new HashSet<>(query(connection, "WITH mine AS (SELECT run, position FROM workflow_step WHERE token = ANY (?) AND status = 'RUNNING' ORDER BY run, position FOR NO KEY UPDATE SKIP LOCKED), "
                    + "renewed AS (UPDATE workflow_step s SET lease_until = clock_timestamp() + ? * interval '1 millisecond' FROM mine WHERE s.run = mine.run AND s.position = mine.position) "
                    + "SELECT token FROM workflow_step WHERE token = ANY (?) AND status = 'RUNNING'", row -> row.getObject(1, UUID.class), array, lease.toMillis(), array));
        });
    }

    /** Test if an attempt still has its step. */
    boolean isRunning(UUID token) {
        return database().read(connection -> query(connection, "SELECT EXISTS (SELECT FROM workflow_step WHERE token = ? AND status = 'RUNNING')", row -> row.getBoolean(1), token)).getFirst();
    }

    /** @return false if the attempt is not valid now */
    boolean save(UUID token, UUID input, JsonNode work) {
        return write((connection, after) -> update(connection, "UPDATE workflow_step SET input_commit = ?, work = ?::jsonb, closing = 0 WHERE token = ? AND status = 'RUNNING'",
                input, work == null ? null : work.toString(), token)) > 0;
    }

    /** The time of the database. All leases use it. */
    Instant time() {
        return database().read(connection -> query(connection, "SELECT clock_timestamp() AS now", row -> Sql.time(row, "now"))).getFirst();
    }

    /**
     * Do changes of other tables of this database in one transaction, if the attempt still has its step. The step stays locked until the
     * end of the transaction. Thus either these changes come before the next attempt, or they do not occur.
     */
    // [impl->dsn~workflow-step-sequence~2]
    boolean protect(UUID token, Duration lease, Runnable action) {
        return protect("token = ? AND status = 'RUNNING'", connection -> {
            action.run();
            // During this transaction, nobody could renew the lease.
            return update(connection, "UPDATE workflow_step SET lease_until = clock_timestamp() + ? * interval '1 millisecond' WHERE token = ?", lease.toMillis(), token);
        }, token);
    }

    /** The same for the actions after the end of a step. */
    boolean protect(Closing closing, Runnable action) {
        return protect("run = ? AND position = ? AND attempt = ? AND closing = 1", connection -> {
            action.run();
            return 0;
        }, closing.run(), closing.position(), closing.number());
    }

    private boolean protect(String condition, Database.Action<Integer> action, Object... values) {
        return database().writeTogether(connection -> {
            limitLocks(connection);
            if (query(connection, "SELECT run FROM workflow_step WHERE " + condition + " FOR NO KEY UPDATE", row -> row.getLong(1), values).isEmpty()) {
                return false;
            }
            action.execute(connection);
            return true;
        });
    }

    /** The two numbers apply only together with the text. They can be null. */
    void progress(UUID token, String text, Integer done, Integer total) {
        write((connection, after) -> update(connection, "UPDATE workflow_step SET progress = ?, progress_done = ?, progress_total = ? WHERE token = ? AND status = 'RUNNING'", text, done, total, token));
    }

    /** @return false if the attempt was not valid. Then the report has no effect. */
    boolean report(UUID token, Report report) {
        return change(token, "", (run, progress, row, isLate) -> {
            var step = run.definition().steps().get(row.position);
            switch (report.kind()) {
                case DONE -> progress.done(row, report.result(), report.commit());
                case RESULT -> progress.failed(row, report.result(), report.message(), report.isOpen());
                case TECHNICAL -> technical(progress, row, step, report);
                case INTERRUPTED -> interrupted(progress, row, report, limits.interruptionPause().toMillis());
                case UNAVAILABLE -> {
                    row.waits++;
                    progress.again(row, report.message(), report.isOpen(), limits.pauseBefore(row.waits).toMillis());
                }
            }
            if (report.kind() != Kind.UNAVAILABLE) {
                row.waits = 0;
            }
        });
    }

    private static void technical(Progress progress, Row row, Definition.Step step, Report report) {
        if (++row.failures < step.attempts()) {
            progress.again(row, report.message(), report.isOpen(), step.pause().toMillis());
        } else {
            progress.failed(row, null, report.message(), report.isOpen());
        }
    }

    private void interrupted(Progress progress, Row row, Report report, long pause) {
        // A program that stops during a step again and again possibly stops because of this step.
        if (++row.interruptions < limits.interruptions()) {
            progress.again(row, report.message(), report.isOpen(), pause);
        } else {
            progress.failed(row, null, "Programs stopped during this step " + row.interruptions + " times. The last message: " + report.message(), report.isOpen());
        }
    }

    private interface Edit {
        void apply(Run run, Progress progress, Row row, boolean isLate);
    }

    /** Change the step with this token, if the attempt is valid. */
    private boolean change(UUID token, String condition, Edit edit, Object... values) {
        return write((connection, after) -> {
            var id = query(connection, "SELECT run FROM workflow_step WHERE token = ?", row -> row.getLong(1), token);
            var run = id.isEmpty() ? null : lockRun(connection, id.getFirst()).orElse(null);
            if (run == null) {
                return false;
            }
            // This locks all steps by their position. If the step with the token is the first one, a renewal and this change can wait for each other.
            var rows = rows(connection, run.id());
            // Before the lock, a different transaction could end this attempt.
            var found = query(connection, "SELECT position, deadline < clock_timestamp() FROM workflow_step WHERE token = ? AND status = 'RUNNING'" + condition,
                    row -> Map.entry(row.getInt(1), row.getBoolean(2)), Stream.concat(Stream.of(token), Arrays.stream(values)).toArray());
            if (found.isEmpty()) {
                return false;
            }
            follow(connection, after, run, rows, null, progress ->
                    edit.apply(run, progress, progress.rows.get(found.getFirst().getKey()), found.getFirst().getValue()));
            return true;
        });
    }

    /** The server stops. A different one or the next process does the step immediately. */
    void giveBack(UUID token) {
        write((connection, after) -> update(connection, "UPDATE workflow_step SET status = 'READY', token = NULL, due = clock_timestamp() WHERE token = ? AND status = 'RUNNING'", token));
    }

    /**
     * End the attempts without a sign of life, and all work after its time limit.
     *
     * @param now    the present time of the database, or null. With null, only the time limits apply. After an interruption or a new time of the
     *               database all leases are too old, but nobody stopped.
     * @param own    the attempts that this server does now. They live, also if the clock of the database made a jump.
     */
    void expire(Instant now, Collection<UUID> own) {
        var time = now == null ? null : now.atOffset(ZoneOffset.UTC);
        // A step that a different transaction has is not without a sign of life.
        var tokens = write((connection, after) -> query(connection, "SELECT token FROM workflow_step WHERE status = 'RUNNING' "
                + "AND (deadline < clock_timestamp() OR lease_until < ? AND token <> ALL (?)) LIMIT ? FOR NO KEY UPDATE SKIP LOCKED", row -> row.getObject(1, UUID.class), time,
                connection.createArrayOf("uuid", own.toArray()), limits.batch()));
        for (var token : tokens) {
            alone(() -> change(token, " AND (deadline < clock_timestamp() OR lease_until < ?)", (run, progress, row, isLate) -> {
                if (isLate) {
                    technical(progress, row, run.definition().steps().get(row.position), Report.known(Kind.TECHNICAL, "The time limit of the step ended."));
                } else {
                    interrupted(progress, row, Report.known(Kind.INTERRUPTED, "The server that did this step gave no sign of life."), 0);
                }
            }, time));
        }
        for (var id : database().read(connection -> query(connection, "SELECT id FROM workflow_run WHERE status IN ('QUEUED', 'RUNNING') AND deadline < clock_timestamp() LIMIT ?",
                row -> row.getLong(1), limits.batch()))) {
            alone(() -> end(id, Status.FAILED, "The time limit of the run ended.", null, " AND deadline < clock_timestamp()"));
        }
    }

    /** An error of one run must not stop the actions for all others. If the database does not answer, the caller tries all of them again. */
    private static void alone(Runnable action) {
        try {
            action.run();
        } catch (DatabaseException e) {
            if (Sql.isTemporary(e)) {
                throw e;
            }
            LOG.warn("The database rejects a change of a run: {}", e.getMessage());
        } catch (RuntimeException e) {
            LOG.warn("The workflow engine cannot change a run.", e);
        }
    }

    // Cancel and continue

    // [impl->dsn~workflow-cancel~2]
    boolean cancel(UUID id, String person) {
        var number = number(id);
        return end(number, Status.STOPPED, person == null ? "Canceled" : "Canceled by " + person, person, "");
    }

    private boolean end(long id, Status status, String reason, String person, String condition) {
        return write((connection, after) -> {
            var run = lockRun(connection, id).orElse(null);
            if (run == null || !run.isOpen() || query(connection, "SELECT id FROM workflow_run WHERE id = ?" + condition, row -> row.getLong(1), id).isEmpty()) {
                return false;
            }
            if (run.definition() == null) {
                abandon(connection, after, run, status, reason, person);
            } else {
                follow(connection, after, run, rows(connection, id), person, progress -> progress.end(status, reason, true));
            }
            return true;
        });
    }

    private long number(UUID id) {
        return database().read(connection -> query(connection, "SELECT id FROM workflow_run WHERE public_id = ?", row -> row.getLong(1), id)).stream().findFirst()
                .orElseThrow(() -> notFound(id));
    }

    static VersionException notFound(UUID id) {
        return new VersionException(Code.NOT_FOUND, "There is no run " + id + ".");
    }

    /**
     * Continue a run that ended.
     *
     * @param from    do this step and all steps after it again, or null
     * @param maximum the number of open runs of one person
     */
    // [impl->dsn~workflow-cancel~2]
    void resume(UUID id, String from, Person person, int maximum) {
        var number = number(id);
        // The transaction ends after each attempt.
        for (long start = System.nanoTime(); System.nanoTime() - start < limits.lockWait().toNanos(); ) {
            if (write((connection, after) -> resume(connection, after, number, from, person, maximum))) {
                return;
            }
            try {
                Thread.sleep(LOCK_PAUSE);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new VersionException(Code.EXISTS, "The server changes the run now. Try again.");
    }

    /** @return false if a different transaction has the run. It can wait for the branch, thus this one must not wait for the run. */
    private boolean resume(Connection connection, After after, long number, String from, Person person, int maximum) throws SQLException {
        lockPerson(connection, person);
        var place = query(connection, "SELECT dataset, branch, public_id, status FROM workflow_run WHERE id = ?", row ->
                new Run(number, row.getObject(3, UUID.class), row.getString(1), row.getString(2), null, row.getString(4)), number).getFirst();
        checkEnded(place, from);
        checkMaximum(connection, person, maximum);
        lockBranch(connection, place.dataset(), place.branch());
        var run = lockRun(connection, number, " SKIP LOCKED").orElse(null);
        if (run == null) {
            return false;
        }
        checkEnded(run, from);
        if (run.definition() == null) {
            throw new VersionException(Code.EXISTS, UNREADABLE);
        }
        var rows = rows(connection, number);
        if (rows.isEmpty()) {
            throw notContinued(run);
        }
        if (isBusy(connection, run.dataset(), run.branch())) {
            throw new VersionException(Code.EXISTS, "A different run operates on the branch " + run.branch() + " now. Wait for its end.");
        }
        if (from != null && run.definition().steps().get(run.definition().position(from)).task().equals(Definition.COPY)) {
            throw new VersionException(Code.EXISTS, "The copy cannot start again, because its dataset exists. Start again from a later step.");
        }
        // The key belongs to the person who started the run.
        update(connection, "UPDATE workflow_run SET status = 'RUNNING', ended_at = NULL, reason = NULL, reason_reader = NULL, deadline = clock_timestamp() + ? * interval '1 second', "
                        + "start_key = CASE WHEN person ->> 'name' IS NOT DISTINCT FROM ? THEN start_key END, person = ?::jsonb WHERE id = ?",
                run.definition().timeLimit().toSeconds(), person.name(), text(person), number);
        event(connection, number, from, null, "RUN_CONTINUED", null, person.name(), null, null, null);
        follow(connection, after, run.running(), rows, null, progress -> progress.restart(from));
        return true;
    }

    private static void checkEnded(Run run, String from) {
        if (run.isOpen() || run.status().equals("DONE") && from == null) {
            throw notContinued(run);
        }
    }

    private static VersionException notContinued(Run run) {
        return new VersionException(Code.EXISTS, "The run has the status " + run.status() + ". Only a run that started, and then failed or stopped, can continue.");
    }

    /**
     * What a run needs to continue.
     *
     * @param definition null if this version of the service cannot read it
     * @param hash       null for a run from before the permissions of workflows
     */
    record Content(Definition definition, String hash, Map<String, JsonNode> inputs) {
    }

    Content content(UUID id) {
        return database().read(connection -> query(connection, "SELECT definition::text AS definition, definition_hash, inputs::text AS inputs FROM workflow_run WHERE public_id = ?", row ->
                new Content(definition(row), row.getString("definition_hash"), inputs(row)), id)).stream().findFirst().orElseThrow(() -> notFound(id));
    }

    // Close steps

    /** This does not read the definition of the run, if the step has no commit. */
    List<Closing> closings(int limit) {
        return database().read(connection -> query(connection, "SELECT s.closing, s.step_id, s.result_commit, s.status, " + ATTEMPT
                + " FROM workflow_step s JOIN workflow_run r ON r.id = s.run WHERE s.closing > 0 AND s.status <> 'RUNNING' ORDER BY s.closing DESC, s.run, s.position LIMIT ?", row -> {
            // After "Continue", the next attempt does the actions after the commit.
            var commit = Status.valueOf(row.getString("status")).isFailure() ? row.getObject("result_commit", UUID.class) : null;
            return new Closing(row.getLong("run"), row.getInt("position"), row.getInt("closing"), row.getString("dataset"),
                    Attempt.operation(row.getObject("public_id", UUID.class), row.getString("step_id"), row.getInt("round")), row.getInt("attempt"), json(row, "work"), commit,
                    commit == null ? null : readable(row));
        }, limit));
    }

    private static Attempt readable(ResultSet row) throws SQLException {
        var definition = definition(row);
        try {
            return definition == null ? null : attempt(row, definition);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The operation is open for the present attempt. Thus no old attempt can save now. */
    // [impl->dsn~workflow-cancel~2]
    void closed(Closing closing, UUID commit) {
        write((connection, after) -> {
            // The entries of the history need the lock of the run.
            query(connection, "SELECT id FROM workflow_run WHERE id = ? FOR NO KEY UPDATE", row -> null, closing.run());
            var step = query(connection, "UPDATE workflow_step SET closing = 1, result_commit = CASE WHEN status IN ('FAILED', 'STOPPED') THEN ? ELSE result_commit END "
                    + "WHERE run = ? AND position = ? AND attempt = ? AND closing = 2 RETURNING step_id", row -> row.getString(1), commit, closing.run(), closing.position(), closing.number());
            if (!step.isEmpty()) {
                event(connection, closing.run(), step.getFirst(), closing.number(), "STEP_CLOSED", null, null,
                        commit == null ? null : "The step had a commit before its end: " + commit, null, commit);
                after.isReady = true;
            }
            return null;
        });
    }

    /** @param problem why the actions after the commit are not complete, or null */
    void cleaned(Closing closing, String problem) {
        write((connection, after) -> {
            query(connection, "SELECT id FROM workflow_run WHERE id = ? FOR NO KEY UPDATE", row -> null, closing.run());
            var step = query(connection, "UPDATE workflow_step SET closing = 0 WHERE run = ? AND position = ? AND attempt = ? AND closing = 1 RETURNING step_id", row -> row.getString(1),
                    closing.run(), closing.position(), closing.number());
            if (!step.isEmpty() && problem != null) {
                event(connection, closing.run(), step.getFirst(), closing.number(), "STEP_NOT_COMPLETE", null, null, problem, null, null);
            }
            return null;
        });
    }

    /** Test if an open run makes this dataset. */
    // [impl->dsn~workflow-start~2]
    boolean isPlanned(String dataset) {
        return database().read(connection -> query(connection, "SELECT EXISTS (SELECT FROM workflow_run WHERE study IS NOT NULL AND status IN ('QUEUED', 'RUNNING') AND lower(dataset) = lower(?))",
                row -> row.getBoolean(1), dataset)).getFirst();
    }

    /** The operations of the runs of this person that possibly made the dataset. Only the store knows if one of them made the present one. */
    // [impl->dsn~workflow-interface~5]
    List<String> copies(String dataset, String person) {
        return database().read(connection -> query(connection, "SELECT r.public_id, s.step_id, s.round FROM workflow_run r JOIN workflow_step s ON s.run = r.id AND s.position = 0 "
                        + "WHERE r.study IS NOT NULL AND s.attempt > 0 AND lower(r.dataset) = lower(?) AND (r.person ->> 'name' = ? OR r.starter = ?)",
                row -> Attempt.operation(row.getObject(1, UUID.class), row.getString(2), row.getInt(3)), dataset, person, person));
    }

    // Deletion

    /** Cancel the open runs of a dataset before its deletion. */
    void cancelAll(String dataset, String person) {
        for (var id : database().read(connection -> query(connection, "SELECT id FROM workflow_run WHERE lower(dataset) = lower(?) AND status IN ('QUEUED', 'RUNNING') ORDER BY id DESC",
                row -> row.getLong(1), dataset))) {
            end(id, Status.STOPPED, "Somebody deletes the dataset.", person, "");
        }
    }

    /** Delete the runs of a dataset that are closed. The others stay until the end of their time. */
    void forget(String dataset) {
        delete("lower(r.dataset) = lower(?)", dataset);
    }

    void deleteOld(Duration age) {
        delete("r.ended_at < clock_timestamp() - ? * interval '1 second'", age.toSeconds());
    }

    private void delete(String condition, Object value) {
        write((connection, after) -> update(connection, "DELETE FROM workflow_run r WHERE r.status NOT IN ('QUEUED', 'RUNNING') "
                + "AND NOT EXISTS (SELECT FROM workflow_step s WHERE s.run = r.id AND s.closing > 0) AND " + condition, value));
    }

    // Storage

    private static Optional<Run> lockRun(Connection connection, long id) throws SQLException {
        return lockRun(connection, id, "");
    }

    private static Optional<Run> lockRun(Connection connection, long id, String wait) throws SQLException {
        return query(connection, "SELECT id, public_id, dataset, branch, definition::text AS definition, status FROM workflow_run WHERE id = ? FOR NO KEY UPDATE" + wait, row ->
                new Run(row.getLong("id"), row.getObject("public_id", UUID.class), row.getString("dataset"), row.getString("branch"), definition(row), row.getString("status")), id).stream().findFirst();
    }

    private static List<Row> rows(Connection connection, long run) throws SQLException {
        return query(connection, "SELECT position, status, attempt, failures, interruptions, waits, round, result::text AS result, result_commit, error, error_reader FROM workflow_step WHERE run = ? "
                + "ORDER BY position FOR NO KEY UPDATE", found -> {
            var row = new Row(found.getInt("position"), Status.valueOf(found.getString("status")));
            row.attempt = found.getInt("attempt");
            row.failures = found.getInt("failures");
            row.interruptions = found.getInt("interruptions");
            row.waits = found.getInt("waits");
            row.round = found.getInt("round");
            row.result = json(found, "result");
            row.commit = found.getObject("result_commit", UUID.class);
            row.error = found.getString("error");
            row.isOpen = found.getString("error_reader") == null;
            return row;
        }, run);
    }

    /** Null for a text that all users of the run can read. Only users who can read all data can read the others. */
    // [impl->dsn~workflow-details~2]
    private static String reader(boolean isOpen) {
        return isOpen ? null : "";
    }

    /** End a run whose definition nobody can read. Its closing does not need the definition. */
    private void abandon(Connection connection, After after, Run run, Status status, String reason, String person) throws SQLException {
        query(connection, "SELECT position FROM workflow_step WHERE run = ? ORDER BY position FOR NO KEY UPDATE", row -> null, run.id());
        update(connection, "UPDATE workflow_step SET status = 'STOPPED', token = NULL, progress = NULL, ended_at = clock_timestamp(), closing = CASE WHEN attempt > 0 THEN 2 ELSE closing END, "
                + "attempt = CASE WHEN attempt > 0 THEN attempt + 1 ELSE 0 END WHERE run = ? AND status IN ('WAITING', 'READY', 'RUNNING')", run.id());
        event(connection, run.id(), null, null, "RUN_" + status, null, person, reason, null, null);
        finish(connection, after, run, status, reason, true);
    }

    /** Do a change and all changes that follow, and save them in this transaction. */
    private void follow(Connection connection, After after, Run run, List<Row> rows, String person, Consumer<Progress> change) throws SQLException {
        if (run.definition() == null) {
            abandon(connection, after, run, Status.FAILED, UNREADABLE, null);
            return;
        }
        var progress = new Progress(run.definition(), rows);
        change.accept(progress);
        // A run without rows waited for its branch. Only its end is possible.
        if (!rows.isEmpty()) {
            progress.advance();
        }
        for (var row : rows) {
            if (row.isChanged) {
                update(connection, "UPDATE workflow_step SET status = ?, attempt = ?, failures = ?, interruptions = ?, waits = ?, round = ?, result = ?::jsonb, result_commit = ?, error = ?, error_reader = ?, "
                                + "closing = CASE WHEN ? THEN 2 WHEN ? THEN 0 ELSE closing END, due = CASE WHEN ? THEN clock_timestamp() + ? * interval '1 millisecond' ELSE due END, "
                                + "token = CASE WHEN ? THEN NULL ELSE token END, ended_at = CASE WHEN ? THEN clock_timestamp() END, progress = NULL WHERE run = ? AND position = ?",
                        row.status.name(), row.attempt, row.failures, row.interruptions, row.waits, row.round, row.result == null ? null : row.result.toString(), row.commit, row.error, reader(row.isOpen),
                        row.isClosing, row.status == Status.DONE, row.status == Status.READY, row.pauseMillis, row.status == Status.READY, row.status.isEnd(), run.id(), row.position);
            }
        }
        for (var event : progress.events) {
            event(connection, run.id(), event.position() < 0 ? null : run.definition().steps().get(event.position()).id(), event.attempt(), event.type(), event.statusName(),
                    event.position() < 0 ? person : null, event.message(), reader(event.isOpen()), event.type().equals("STEP_DONE") ? rows.get(event.position()).commit : null);
        }
        if (progress.end == null) {
            after.isReady |= rows.stream().anyMatch(row -> row.status == Status.READY);
            return;
        }
        finish(connection, after, run, progress.end, progress.reason, progress.isReasonOpen);
    }

    private void finish(Connection connection, After after, Run run, Status status, String reason, boolean isOpen) throws SQLException {
        update(connection, "UPDATE workflow_run SET status = ?, reason = ?, reason_reader = ?, ended_at = clock_timestamp() WHERE id = ?", status.name(), reason, reader(isOpen), run.id());
        after.ended.add(run.id());
        // A run that waited did not have its branch. And a different transaction can have the branch and wait for this run.
        if (run.isRunning()) {
            lockBranch(connection, run.dataset(), run.branch());
            startNext(connection, after, run.dataset(), run.branch());
        }
    }

    // [impl->dsn~workflow-history~1]
    private static void event(Connection connection, long run, String step, Integer attempt, String type, String statusName, String person, String message, String reader, UUID commit) throws SQLException {
        update(connection, "INSERT INTO workflow_event (run, step, attempt, type, status_name, person, message, reader, result_commit) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", run, step, attempt, type,
                statusName, person, message, message == null ? null : reader, commit);
    }

    /**
     * Give the next positions to the entries of all runs that have none. Only one transaction at a time does this, thus a reader who sees a position
     * also sees all smaller ones. A transaction that ends late gets later positions. The entries of one run keep their sequence, because the
     * lock of the run gives it.
     *
     * <p>This waits for nothing: if a different server does it now, or somebody deletes an entry, the next call finds the others.
     *
     * @return true if there can be more entries
     */
    // [impl->dsn~workflow-events~1]
    boolean arrange(int limit) {
        return database().write(connection -> {
            limitLocks(connection);
            var last = query(connection, "SELECT last FROM workflow_position FOR NO KEY UPDATE SKIP LOCKED", row -> row.getLong(1));
            if (last.isEmpty()) {
                return false;
            }
            var positions = query(connection, "UPDATE workflow_event e SET position = ? + n.number FROM (SELECT id, row_number() OVER (ORDER BY id) AS number FROM "
                    + "(SELECT id FROM workflow_event WHERE position IS NULL ORDER BY id LIMIT ? FOR NO KEY UPDATE SKIP LOCKED) f) n WHERE e.id = n.id RETURNING e.position",
                    row -> row.getLong(1), last.getFirst(), limit);
            if (!positions.isEmpty()) {
                update(connection, "UPDATE workflow_position SET last = ?", Collections.max(positions));
            }
            return positions.size() == limit;
        });
    }
}
