package io.github.arnebdt.cimnemom.nmm.workflow;

import static io.github.arnebdt.cimnemom.nmm.workflow.Sql.json;
import static io.github.arnebdt.cimnemom.nmm.workflow.Sql.query;
import static io.github.arnebdt.cimnemom.nmm.workflow.Sql.update;

import io.github.arnebdt.cimnemom.data.Database;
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
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Keeps the state of the runs in PostgreSQL. All methods are safe with more than one server.
 *
 * <p>The sequence of the locks is always the same: the person, the branch, the run, and then its steps by their position. A transaction that
 * has the lock of a run asks for its branch only if this run has the status RUNNING. Only the database supplies the time.
 */
// [impl->dsn~workflow-runs~1]
// [impl->dsn~workflow-leases~1]
public class Runs {

    static final String QUEUED = "QUEUED";
    /** A program that stops during a step again and again possibly stops because of this step. */
    static final int MAX_INTERRUPTIONS = 3;
    private static final Duration INTERRUPTION_PAUSE = Duration.ofSeconds(10);
    private static final int MAX_WAIT_SECONDS = 30;
    /** A step with an open operation of an old attempt stops all new steps on the same branch. */
    private static final String IS_CLOSED = "NOT EXISTS (SELECT FROM workflow_step c JOIN workflow_run o ON o.id = c.run "
            + "WHERE c.closing = 2 AND lower(o.dataset) = lower(r.dataset) AND o.branch = r.branch)";

    /**
     * The start of a run.
     *
     * @param source     the dataset with the definition
     * @param commit     the commit with the definition
     * @param key        a text of the client. The same key gives the same run. Null for no key.
     * @param scenario   the values for the copy, or null
     */
    record Start(String dataset, String branch, String source, Definition definition, UUID commit, String key, Person person, Map<String, JsonNode> inputs, JsonNode scenario) {
    }

    /** What a server must know about changes, so that it does not wait until it looks again. */
    interface Listener {
        void ready();

        void ended(long run);
    }

    /** An old attempt whose operation, branch and calculation can be open. */
    record Closing(long run, int position, int closing, String dataset, String operation, int attempt, JsonNode work) {
    }

    private record Run(long id, UUID publicId, String dataset, String branch, Definition definition, String status) {
        private boolean isRunning() {
            return status.equals("RUNNING");
        }

        private boolean isOpen() {
            return isRunning() || status.equals(QUEUED);
        }
    }

    private final Database database;
    private volatile List<Listener> listeners = List.of();

    /** @param database null if the service has no database. Then there are no workflows. */
    public Runs(Database database) {
        this.database = database;
    }

    boolean isAvailable() {
        return database != null;
    }

    void listen(Listener listener) {
        listeners = java.util.stream.Stream.concat(listeners.stream(), java.util.stream.Stream.of(listener)).toList();
    }

    Database database() {
        if (database == null) {
            throw new VersionException(Code.BUSY, "Workflows need a PostgreSQL database. This service keeps its data only in memory.");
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
            // A frozen server must not keep the lock of a run.
            query(connection, "SELECT set_config('idle_in_transaction_session_timeout', '10s', true), set_config('lock_timeout', '10s', true)", row -> null);
            return change.execute(connection, after);
        });
        listeners.forEach(listener -> after.ended.forEach(listener::ended));
        if (after.isReady) {
            listeners.forEach(Listener::ready);
        }
        return result;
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
    // [impl->dsn~workflow-start~1]
    UUID start(Start start, int maximum) {
        return write((connection, after) -> {
            lock(connection, "person/" + start.person().name());
            if (start.key() != null) {
                var known = find(connection, start.source(), start.person(), start.key());
                if (known.isPresent()) {
                    return known.get();
                }
            }
            long open = query(connection, "SELECT count(*) FROM workflow_run WHERE status IN ('QUEUED', 'RUNNING') AND person ->> 'name' IS NOT DISTINCT FROM ?",
                    row -> row.getLong(1), start.person().name()).getFirst();
            if (open >= maximum) {
                throw new VersionException(Code.TOO_MANY, "You have " + open + " open runs of workflows, and this is the maximum. Wait for one of them, or cancel it.");
            }
            lockBranch(connection, start.dataset(), start.branch());
            var id = UUID.randomUUID();
            long number = query(connection, "INSERT INTO workflow_run (public_id, dataset, branch, source, name, definition, definition_commit, start_key, person, inputs, scenario, status, deadline) "
                            + "VALUES (?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, 'QUEUED', clock_timestamp() + ? * interval '1 second') RETURNING id", row -> row.getLong(1),
                    id, start.dataset(), start.branch(), start.source(), start.definition().name(), start.definition().json().toString(), start.commit(), start.key(), text(start.person()),
                    text(start.inputs()), start.scenario() == null ? null : start.scenario().toString(), Definition.MAX_TIME.toSeconds()).getFirst();
            event(connection, number, null, null, "RUN_CREATED", null, start.person().name(), null);
            startNext(connection, after, start.dataset(), start.branch());
            return id;
        });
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
            if (run != null && run.status().equals(QUEUED)) {
                update(connection, "UPDATE workflow_run SET status = 'RUNNING', started_at = clock_timestamp(), deadline = least(deadline, clock_timestamp() + ? * interval '1 second') WHERE id = ?",
                        run.definition().timeLimit().toSeconds(), run.id());
                var rows = Progress.start(run.definition());
                for (var row : rows) {
                    update(connection, "INSERT INTO workflow_step (run, position, status, limit_s) VALUES (?, ?, 'WAITING', ?)", run.id(), row.position,
                            run.definition().steps().get(row.position).timeLimit().toSeconds());
                }
                event(connection, run.id(), null, null, "RUN_STARTED", null, null, null);
                follow(connection, after, new Run(run.id(), run.publicId(), run.dataset(), run.branch(), run.definition(), "RUNNING"), rows, null, progress -> { });
            }
        }
    }

    // Attempts

    /** Select steps, and make a new attempt for each one. */
    List<Attempt> claim(int limit, Duration lease) {
        return write((connection, after) -> {
            // The lock of the run gives the entries of the history the correct sequence.
            var found = query(connection, "SELECT s.run, s.position FROM workflow_step s JOIN workflow_run r ON r.id = s.run WHERE s.status = 'READY' AND s.due <= clock_timestamp() "
                            + "AND r.status = 'RUNNING' AND " + IS_CLOSED + " ORDER BY s.due, s.run, s.position LIMIT ? FOR NO KEY UPDATE OF r, s SKIP LOCKED",
                    row -> new long[] {row.getLong(1), row.getLong(2)}, limit);
            var result = new ArrayList<Attempt>();
            for (var key : found) {
                // The first statement possibly started before a different step of this run ended. Thus this one examines the condition again.
                result.addAll(query(connection, "UPDATE workflow_step s SET status = 'RUNNING', attempt = attempt + 1, token = gen_random_uuid(), progress = NULL, "
                                + "lease_until = clock_timestamp() + ? * interval '1 millisecond', deadline = clock_timestamp() + limit_s * interval '1 second', "
                                + "started_at = coalesce(s.started_at, clock_timestamp()), ended_at = NULL FROM workflow_run r "
                                + "WHERE s.run = ? AND s.position = ? AND r.id = s.run AND " + IS_CLOSED + " RETURNING s.token, s.run, s.position, s.round, s.attempt, s.input_commit, s.work::text AS work, "
                                + "r.public_id, r.dataset, r.branch, r.source, r.scenario::text AS scenario, r.name, r.definition::text AS definition, r.inputs::text AS inputs, r.person::text AS person",
                        Runs::attempt, lease.toMillis(), key[0], key[1]));
            }
            for (var attempt : result) {
                event(connection, attempt.run(), attempt.step().id(), attempt.number(), "STEP_STARTED", null, null, null);
            }
            return result;
        });
    }

    private static Attempt attempt(ResultSet row) throws SQLException {
        var definition = Definition.of(row.getString("definition"));
        var inputs = json(row, "inputs").propertyStream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        return new Attempt(row.getObject("token", UUID.class), row.getLong("run"), row.getObject("public_id", UUID.class), row.getString("dataset"), row.getString("branch"),
                row.getString("source"), json(row, "scenario"), definition.title(), definition.steps().get(row.getInt("position")), row.getInt("round"), row.getInt("attempt"), inputs,
                JsonMapper.shared().readValue(row.getString("person"), Person.class), row.getObject("input_commit", UUID.class), json(row, "work"));
    }

    /** The sign of life. The answer contains the attempts that are still valid. All others must stop. */
    Set<UUID> renew(Collection<UUID> tokens, Duration lease) {
        if (tokens.isEmpty()) {
            return Set.of();
        }
        return write((connection, after) -> {
            var array = connection.createArrayOf("uuid", tokens.toArray());
            return new HashSet<>(query(connection, "WITH mine AS (SELECT run, position FROM workflow_step WHERE token = ANY (?) AND status = 'RUNNING' ORDER BY run, position FOR NO KEY UPDATE) "
                    + "UPDATE workflow_step s SET lease_until = clock_timestamp() + ? * interval '1 millisecond' FROM mine WHERE s.run = mine.run AND s.position = mine.position "
                    + "RETURNING s.token", row -> row.getObject(1, UUID.class), array, lease.toMillis()));
        });
    }

    /** @return false if the attempt is not valid now */
    boolean save(UUID token, UUID input, JsonNode work) {
        return write((connection, after) -> update(connection, "UPDATE workflow_step SET input_commit = ?, work = ?::jsonb, closing = 0 WHERE token = ? AND status = 'RUNNING'",
                input, work == null ? null : work.toString(), token)) > 0;
    }

    void progress(UUID token, String text) {
        write((connection, after) -> update(connection, "UPDATE workflow_step SET progress = ? WHERE token = ? AND status = 'RUNNING'", text, token));
    }

    /** @return false if the attempt was not valid. Then the report has no effect. */
    boolean report(UUID token, Report report) {
        return change(token, "", (run, progress, row, isLate) -> {
            var step = run.definition().steps().get(row.position);
            switch (report.kind()) {
                case DONE -> progress.done(row, report.result(), report.commit());
                case RESULT -> progress.failed(row, report.result(), report.message());
                case TECHNICAL -> technical(progress, row, step, report.message());
                case INTERRUPTED -> interrupted(progress, row, report.message(), INTERRUPTION_PAUSE.toMillis());
                case UNAVAILABLE -> {
                    row.waits++;
                    progress.again(row, report.message(), Math.min(MAX_WAIT_SECONDS, 1 << Math.min(10, row.waits - 1)) * 1000L);
                }
            }
            if (report.kind() != Kind.UNAVAILABLE) {
                row.waits = 0;
            }
        });
    }

    private static void technical(Progress progress, Row row, Definition.Step step, String message) {
        if (++row.failures < step.attempts()) {
            progress.again(row, message, step.pause().toMillis());
        } else {
            progress.failed(row, null, message);
        }
    }

    private static void interrupted(Progress progress, Row row, String message, long pause) {
        if (++row.interruptions < MAX_INTERRUPTIONS) {
            progress.again(row, message, pause);
        } else {
            progress.failed(row, null, "Programs stopped during this step " + row.interruptions + " times. The last message: " + message);
        }
    }

    private interface Edit {
        void apply(Run run, Progress progress, Row row, boolean isLate);
    }

    /** Change the step with this token, if the attempt is valid. */
    private boolean change(UUID token, String condition, Edit edit) {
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
                    row -> Map.entry(row.getInt(1), row.getBoolean(2)), token);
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
     * @param isLost if false, only the time limits apply. After an interruption of the database all leases are too old, but nobody stopped.
     */
    void expire(boolean isLost) {
        var tokens = database().read(connection -> query(connection, "SELECT token FROM workflow_step WHERE status = 'RUNNING' "
                + "AND (deadline < clock_timestamp() OR ? AND lease_until < clock_timestamp()) LIMIT 100", row -> row.getObject(1, UUID.class), isLost));
        for (var token : tokens) {
            change(token, " AND (deadline < clock_timestamp() OR lease_until < clock_timestamp())", (run, progress, row, isLate) -> {
                if (isLate) {
                    technical(progress, row, run.definition().steps().get(row.position), "The time limit of the step ended.");
                } else {
                    interrupted(progress, row, "The server that did this step gave no sign of life.", 0);
                }
            });
        }
        for (var id : database().read(connection -> query(connection, "SELECT id FROM workflow_run WHERE status IN ('QUEUED', 'RUNNING') AND deadline < clock_timestamp() LIMIT 100",
                row -> row.getLong(1)))) {
            end(id, Status.FAILED, "The time limit of the run ended.", null, " AND deadline < clock_timestamp()");
        }
    }

    // Cancel and continue

    // [impl->dsn~workflow-cancel~1]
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
            follow(connection, after, run, rows(connection, id), person, progress -> progress.end(status, reason));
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

    /** @param from do this step and all steps after it again, or null */
    // [impl->dsn~workflow-cancel~1]
    void resume(UUID id, String from, Person person) {
        var number = number(id);
        write((connection, after) -> {
            var place = query(connection, "SELECT dataset, branch FROM workflow_run WHERE id = ?", row -> List.of(row.getString(1), row.getString(2)), number)
                    .stream().findFirst().orElseThrow(() -> notFound(id));
            // A run that ended does not ask for its branch. Thus this sequence of the locks is safe.
            lockBranch(connection, place.getFirst(), place.getLast());
            var run = lockRun(connection, number).orElseThrow(() -> notFound(id));
            var rows = rows(connection, number);
            if (run.isOpen() || run.status().equals("DONE") && from == null || rows.isEmpty()) {
                throw new VersionException(Code.EXISTS, "The run has the status " + run.status() + ". Only a run that started, and then failed or stopped, can continue.");
            }
            if (isBusy(connection, run.dataset(), run.branch())) {
                throw new VersionException(Code.EXISTS, "A different run operates on the branch " + run.branch() + " now. Wait for its end.");
            }
            if (from != null && run.definition().steps().get(run.definition().position(from)).task().equals(Definition.COPY)) {
                throw new VersionException(Code.EXISTS, "The copy cannot start again, because its dataset exists. Start again from a later step.");
            }
            // The key belongs to the person who started the run.
            update(connection, "UPDATE workflow_run SET status = 'RUNNING', ended_at = NULL, reason = NULL, deadline = clock_timestamp() + ? * interval '1 second', "
                            + "start_key = CASE WHEN person ->> 'name' IS NOT DISTINCT FROM ? THEN start_key END, person = ?::jsonb WHERE id = ?",
                    run.definition().timeLimit().toSeconds(), person.name(), text(person), number);
            event(connection, number, from, null, "RUN_CONTINUED", null, person.name(), null);
            follow(connection, after, new Run(run.id(), run.publicId(), run.dataset(), run.branch(), run.definition(), "RUNNING"), rows, null, progress -> progress.restart(from));
            return null;
        });
    }

    // Close steps

    List<Closing> closings(int limit) {
        return database().read(connection -> query(connection, "SELECT s.run, s.position, s.closing, r.dataset, r.public_id, r.definition::text AS definition, s.round, s.attempt, s.work::text AS work "
                + "FROM workflow_step s JOIN workflow_run r ON r.id = s.run WHERE s.closing > 0 AND s.status <> 'RUNNING' ORDER BY s.closing DESC, s.run, s.position LIMIT ?", row ->
                new Closing(row.getLong("run"), row.getInt("position"), row.getInt("closing"), row.getString("dataset"),
                        Attempt.operation(row.getObject("public_id", UUID.class), Definition.of(row.getString("definition")).steps().get(row.getInt("position")).id(), row.getInt("round")),
                        row.getInt("attempt"), json(row, "work")), limit));
    }

    /** The operation is open for the present attempt. Thus no old attempt can save now. */
    // [impl->dsn~workflow-cancel~1]
    void closed(Closing closing, UUID commit) {
        write((connection, after) -> {
            var run = lockRun(connection, closing.run()).orElse(null);
            if (run != null && update(connection, "UPDATE workflow_step SET closing = 1, result_commit = CASE WHEN status IN ('FAILED', 'STOPPED') THEN ? ELSE result_commit END "
                    + "WHERE run = ? AND position = ? AND attempt = ? AND closing = 2", commit, closing.run(), closing.position(), closing.attempt()) > 0) {
                event(connection, run.id(), run.definition().steps().get(closing.position()).id(), closing.attempt(), "STEP_CLOSED", null, null,
                        commit == null ? null : "The step had a commit before its end: " + commit);
                after.isReady = true;
            }
            return null;
        });
    }

    void cleaned(Closing closing) {
        write((connection, after) -> update(connection, "UPDATE workflow_step SET closing = 0 WHERE run = ? AND position = ? AND attempt = ? AND closing = 1",
                closing.run(), closing.position(), closing.attempt()));
    }

    /** Test if an open run makes this dataset. */
    // [impl->dsn~workflow-start~1]
    boolean isPlanned(String dataset) {
        return exists("scenario IS NOT NULL AND status IN ('QUEUED', 'RUNNING') AND lower(dataset) = lower(?)", dataset);
    }

    /** Test if a run of this person made the dataset. */
    // [impl->dsn~workflow-interface~1]
    boolean isMaker(String dataset, String person) {
        return exists("scenario IS NOT NULL AND lower(dataset) = lower(?) AND person ->> 'name' IS NOT DISTINCT FROM ?", dataset, person);
    }

    private boolean exists(String condition, Object... values) {
        return database().read(connection -> query(connection, "SELECT EXISTS (SELECT FROM workflow_run WHERE " + condition + ")", row -> row.getBoolean(1), values)).getFirst();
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
        return query(connection, "SELECT id, public_id, dataset, branch, definition::text AS definition, status FROM workflow_run WHERE id = ? FOR NO KEY UPDATE", row ->
                new Run(row.getLong("id"), row.getObject("public_id", UUID.class), row.getString("dataset"), row.getString("branch"), Definition.of(row.getString("definition")),
                        row.getString("status")), id).stream().findFirst();
    }

    private static List<Row> rows(Connection connection, long run) throws SQLException {
        return query(connection, "SELECT position, status, attempt, failures, interruptions, waits, round, result::text AS result, result_commit, error FROM workflow_step WHERE run = ? "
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
            return row;
        }, run);
    }

    /** Do a change and all changes that follow, and save them in this transaction. */
    private void follow(Connection connection, After after, Run run, List<Row> rows, String person, Consumer<Progress> change) throws SQLException {
        var progress = new Progress(run.definition(), rows);
        change.accept(progress);
        // A run without rows waited for its branch. Only its end is possible.
        if (!rows.isEmpty()) {
            progress.advance();
        }
        for (var row : rows) {
            if (row.isChanged) {
                update(connection, "UPDATE workflow_step SET status = ?, attempt = ?, failures = ?, interruptions = ?, waits = ?, round = ?, result = ?::jsonb, result_commit = ?, error = ?, "
                                + "closing = CASE WHEN ? THEN 2 WHEN ? THEN 0 ELSE closing END, due = CASE WHEN ? THEN clock_timestamp() + ? * interval '1 millisecond' ELSE due END, "
                                + "token = CASE WHEN ? THEN NULL ELSE token END, ended_at = CASE WHEN ? THEN clock_timestamp() END, progress = NULL WHERE run = ? AND position = ?",
                        row.status.name(), row.attempt, row.failures, row.interruptions, row.waits, row.round, row.result == null ? null : row.result.toString(), row.commit, row.error,
                        row.isClosing, row.status == Status.DONE, row.status == Status.READY, row.pauseMillis, row.status == Status.READY, row.status.isEnd(), run.id(), row.position);
            }
        }
        for (var event : progress.events) {
            event(connection, run.id(), event.position() < 0 ? null : run.definition().steps().get(event.position()).id(), event.attempt(), event.type(), event.statusName(),
                    event.position() < 0 ? person : null, event.message());
        }
        if (progress.end == null) {
            after.isReady |= rows.stream().anyMatch(row -> row.status == Status.READY);
            return;
        }
        update(connection, "UPDATE workflow_run SET status = ?, reason = ?, ended_at = clock_timestamp() WHERE id = ?", progress.end.name(), progress.reason, run.id());
        after.ended.add(run.id());
        // A run that waited did not have its branch. And a different transaction can have the branch and wait for this run.
        if (run.isRunning()) {
            lockBranch(connection, run.dataset(), run.branch());
            startNext(connection, after, run.dataset(), run.branch());
        }
    }

    // [impl->dsn~workflow-history~1]
    private static void event(Connection connection, long run, String step, Integer attempt, String type, String statusName, String person, String message) throws SQLException {
        update(connection, "INSERT INTO workflow_event (run, step, attempt, type, status_name, person, message) VALUES (?, ?, ?, ?, ?, ?, ?)", run, step, attempt, type, statusName, person, message);
    }
}
