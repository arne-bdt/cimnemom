package io.github.arnebdt.cimnemom.nmm.workflow;

import static io.github.arnebdt.cimnemom.data.Sql.json;
import static io.github.arnebdt.cimnemom.data.Sql.query;
import static io.github.arnebdt.cimnemom.data.Sql.time;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.workflow.Definition.Outcome;
import io.github.arnebdt.cimnemom.nmm.workflow.Progress.Status;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads the runs for the pages. It locks nothing. */
// [impl->dsn~workflow-history~1]
@Component
public class RunLog {

    /**
     * One run.
     *
     * @param appliesTo the type of the data of this workflow
     * @param branch    the branch that the run operates on
     * @param source    the dataset with the definition
     * @param reason    why the run failed or stopped, or the remarks of a success
     * @param person    the login name of the person who started or continued the run, or null without a login
     * @param deadline  the time when the run fails at the latest
     * @param done      the number of steps that ended
     * @param current   the titles of the steps that operate now
     * @param inputs    null in a list
     * @param history   the entries after the number that the client knows. Null in a list.
     * @param inputTitles the titles of the inputs from the definition
     * @param waitsFor  the run that operates on the branch now, if this one waits for it
     * @param starter   the login name of the person who started the run and gave the inputs. "Continue" does not change it.
     * @param isReasonOpen true if each user of the run can read the reason
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Run(UUID id, String workflow, String title, String appliesTo, String dataset, String branch, String source, String status, String reason, String person, Instant created,
                      Instant started, Instant ended, Instant deadline, int done, int total, List<String> current, JsonNode inputs, JsonNode study, List<Step> steps, List<Entry> history,
                      Map<String, String> inputTitles, Other waitsFor, String starter, @JsonIgnore boolean isReasonOpen) {

        @JsonIgnore
        public boolean isOpen() {
            return status.equals("QUEUED") || status.equals("RUNNING");
        }

        private Run withoutDetails() {
            return new Run(id, workflow, title, appliesTo, dataset, branch, source, status, reason, person, created, started, ended, deadline, done, total, current, null, null, null, null, null, null, starter, isReasonOpen);
        }

        /**
         * The run for a user.
         *
         * @param text       gives the text for the user. Its first parameter is true if each user of the run can read the text.
         * @param hasResults true if the user can see the numbers of the results
         * @param hasInputs  true if the user can see the inputs
         * @param hasWork    true if the user can see the identifiers of the calculation
         */
        // [impl->dsn~workflow-details~2]
        Run with(BiFunction<Boolean, String, String> text, boolean hasResults, boolean hasInputs, boolean hasWork, Other waitsFor) {
            return new Run(id, workflow, title, appliesTo, dataset, branch, source, status, text.apply(isReasonOpen, reason), person, created, started, ended, deadline, done, total, current,
                    hasInputs ? inputs : null, hasInputs ? study : null, steps == null ? null : steps.stream().map(step -> step.with(text, hasResults, hasWork)).toList(),
                    history == null ? null : history.stream().map(entry -> entry.with(text.apply(entry.isOpen(), entry.message()))).toList(),
                    hasInputs ? inputTitles : null, waitsFor, starter, isReasonOpen);
        }
    }

    /** A short form of a different run. */
    public record Other(UUID id, String title) {
    }

    /**
     * One step.
     *
     * @param statusName the name from the definition for the end of the step. For a check, it is the title of the answer.
     * @param skipped    why the step was not necessary, or null. The text comes from the definition.
     * @param progress   what the step does now, or why it waits
     * @param input      the commit that the step reads
     * @param commit     the commit of the step
     * @param work       the identifiers of the calculation
     * @param count      the complete parts of the present work, or null
     * @param conditions the conditions of the step from the definition of the run
     * @param answers    the titles of the possible answers of a check. Null for all other steps.
     * @param isProgressOpen true if each user of the run can read the progress
     * @param isErrorOpen true if each user of the run can read the error
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Step(String id, String title, String task, List<String> after, String status, String statusName, String skipped, String progress, String error, int attempt, int failures,
                       int interruptions, int round, Instant due, Instant started, Instant ended, UUID input, UUID commit, JsonNode result, JsonNode work, Count count, List<Condition> conditions, List<String> answers,
                       @JsonIgnore boolean isProgressOpen, @JsonIgnore boolean isErrorOpen) {

        /** The progress is not a problem. Thus a user who cannot read it gets no text about this. */
        private Step with(BiFunction<Boolean, String, String> text, boolean hasResults, boolean hasWork) {
            return new Step(id, title, task, after, status, statusName, skipped, isProgressOpen || hasResults ? text.apply(isProgressOpen, progress) : null, text.apply(isErrorOpen, error), attempt, failures, interruptions, round, due, started, ended, input, commit,
                    hasResults ? result : limited(result), hasWork ? work : null, hasResults ? count : null, conditions, answers, isProgressOpen, isErrorOpen);
        }

        private Step because(String reason) {
            return new Step(id, title, task, after, status, statusName, reason, progress, error, attempt, failures, interruptions, round, due, started, ended, input, commit, result, work, count, conditions, answers, isProgressOpen, isErrorOpen);
        }
    }

    /** For example 14 of 24 scenario times. */
    public record Count(int done, int total) {
    }

    /**
     * What a step needs from a step before it. One of the values must agree.
     *
     * @param on      "done", "failed", or the two of them. The first one includes each answer of a check.
     * @param answers the titles of the answers of a check
     */
    // [impl->dsn~workflow-interface~5]
    public record Condition(String step, List<String> on, List<String> answers) {

        private static List<Condition> of(Definition definition, Definition.Step step) {
            return step.after().stream().map(after -> new Condition(after.step(), Stream.of(Outcome.DONE, Outcome.FAILED).map(Outcome::text).filter(after.on()::contains).toList(),
                    definition.steps().get(definition.position(after.step())).answers().stream().filter(answer -> after.on().contains(answer.name())).map(Definition.Answer::title).toList())).toList();
        }
    }

    private static List<String> answers(Definition.Step step) {
        return step.answers().isEmpty() ? null : step.answers().stream().map(Definition.Answer::title).toList();
    }

    /** Each user of the run must know that the validation did not examine all data. */
    private static JsonNode limited(JsonNode result) {
        return result == null || !result.path(Report.LIMITED).asBoolean(false) ? null : JsonMapper.shared().createObjectNode().put(Report.LIMITED, true);
    }

    /** @param isOpen true if each user of the run can read the message */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Entry(long number, String step, Integer attempt, String type, String statusName, String person, String message, Instant at, @JsonIgnore boolean isOpen) {

        private Entry with(String text) {
            return new Entry(number, step, attempt, type, statusName, person, text, at, isOpen);
        }
    }

    /** After this time, a step that can start waits for the threads of the servers. */
    private static final int LATE_SECONDS = 5;
    private static final String RUN = "SELECT id, public_id, name, dataset, branch, source, status, reason, reason_reader, starter, person ->> 'name' AS person, created_at, started_at, ended_at, deadline, "
            + "definition::text AS definition, inputs::text AS inputs, study::text AS study FROM workflow_run ";

    private final Runs runs;

    RunLog(Runs runs) {
        this.runs = runs;
    }

    /** The runs from new to old. A parameter with the value null selects nothing. */
    public List<Run> list(String dataset, String branch, String status, int limit) {
        return list(dataset, branch, status, limit, run -> true);
    }

    /** @param isVisible gets the complete run */
    List<Run> list(String dataset, String branch, String status, int limit, Predicate<Run> isVisible) {
        var result = new ArrayList<Run>();
        for (var before = new AtomicLong(Long.MAX_VALUE); ; ) {
            // The test of a run can ask the store. Thus it must not have a connection to the database.
            var page = runs.database().read(connection -> {
                var all = new ArrayList<Run>();
                for (var found : query(connection, RUN + "WHERE id < ? AND (?::text IS NULL OR lower(dataset) = lower(?)) AND (?::text IS NULL OR branch = ?) AND (?::text IS NULL OR status = ?) "
                        + "ORDER BY id DESC LIMIT ?", RunLog::found, before.get(), dataset, dataset, branch, branch, status, status, limit)) {
                    all.add(found.run(steps(connection, found), null));
                    before.set(found.number);
                }
                return all;
            });
            page.stream().filter(isVisible).limit(limit - result.size()).map(Run::withoutDetails).forEach(result::add);
            if (page.size() < limit || result.size() >= limit) {
                return result;
            }
        }
    }

    /** @param after only the entries of the history after this number */
    public Run get(UUID id, long after) {
        return runs.database().read(connection -> {
            var found = query(connection, RUN + "WHERE public_id = ?", RunLog::found, id).stream().findFirst().orElseThrow(() -> Runs.notFound(id));
            // Read the history first. Thus it is never newer than the state.
            var history = history(connection, found.number, after);
            var again = query(connection, RUN + "WHERE public_id = ?", RunLog::found, id).stream().findFirst().orElseThrow(() -> Runs.notFound(id));
            return again.run(steps(connection, again), history);
        });
    }

    public boolean hasNewer(UUID id, long after) {
        return runs.database().read(connection -> query(connection, "SELECT EXISTS (SELECT FROM workflow_event e JOIN workflow_run r ON r.id = e.run WHERE r.public_id = ? AND e.id > ?)",
                row -> row.getBoolean(1), id, after)).getFirst();
    }

    /** The entries of one run become visible in the sequence of their numbers, because each writer has the lock of the run. */
    private static List<Entry> history(Connection connection, long run, long after) throws SQLException {
        return query(connection, "SELECT id, step, attempt, type, status_name, person, message, reader, at FROM workflow_event WHERE run = ? AND id > ? ORDER BY id", row ->
                new Entry(row.getLong("id"), row.getString("step"), row.getObject("attempt", Integer.class), row.getString("type"), row.getString("status_name"), row.getString("person"),
                        row.getString("message"), time(row, "at"), row.getString("reader") == null), run, after);
    }

    /**
     * One entry of the history for a subscription to all runs. It contains no text of a module and no data of the grid.
     *
     * @param position   the place in the sequence of the entries of all runs
     * @param step       the identifier of the step, or null for the run
     * @param statusName the name from the definition, or the title of the answer of a check
     * @param commit     the commit of a complete step. No other type of entry has one.
     */
    // [impl->dsn~workflow-events~1]
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Event(long position, UUID run, String workflow, String dataset, String branch, String step, String type, String statusName, UUID commit, Instant at) {
    }

    /**
     * The datasets that decide if a user can see a run.
     *
     * @param source  the dataset with the definition
     * @param dataset the dataset of the run. Before the copy it does not exist, then this is null, and only the source decides.
     */
    // [impl->dsn~workflow-details~2]
    record Place(String source, String dataset) {

        static Place of(Run run) {
            boolean hasDataset = run.dataset().equalsIgnoreCase(run.source()) || run.steps().stream().anyMatch(step -> step.commit() != null)
                    || run.appliesTo() != null && run.steps().stream().noneMatch(step -> step.task().equals(Definition.COPY));
            return new Place(run.source(), hasDataset ? run.dataset() : null);
        }
    }

    /** The events of all runs. A user can see an event only if this user can see the place of its run. A complete run would need much more memory. */
    public record Events(List<Event> events, Map<UUID, Place> places) {
    }

    /** The largest position of all entries */
    long position() {
        return runs.database().read(connection -> query(connection, "SELECT last FROM workflow_position", row -> row.getLong(1))).getFirst();
    }

    Events events(long after, int limit) {
        return runs.database().read(connection -> {
            var events = query(connection, "SELECT e.position, r.public_id, r.name, r.dataset, r.branch, e.step, e.type, e.status_name, e.result_commit, e.at FROM workflow_event e "
                    + "JOIN workflow_run r ON r.id = e.run WHERE e.position > ? ORDER BY e.position LIMIT ?", row -> new Event(row.getLong("position"), row.getObject("public_id", UUID.class),
                    row.getString("name"), row.getString("dataset"), row.getString("branch"), row.getString("step"), row.getString("type"), row.getString("status_name"),
                    row.getObject("result_commit", UUID.class), time(row, "at")), after, limit);
            var all = new HashMap<UUID, Place>();
            for (var id : events.stream().map(Event::run).distinct().toList()) {
                // Somebody can delete a run at this moment. Then nobody gets its events.
                for (var found : query(connection, RUN + "WHERE public_id = ?", RunLog::found, id)) {
                    all.put(id, Place.of(found.run(steps(connection, found), null)));
                }
            }
            return new Events(events, all);
        });
    }

    /** The run that has the branch now. */
    public Optional<Run> active(String dataset, String branch) {
        return runs.database().read(connection -> {
            var found = query(connection, RUN + "WHERE lower(dataset) = lower(?) AND branch = ? AND status = 'RUNNING'", RunLog::found, dataset, branch).stream().findFirst();
            return found.isEmpty() ? Optional.empty() : Optional.of(found.get().run(steps(connection, found.get()), null));
        });
    }

    private static List<Step> steps(Connection connection, Found found) throws SQLException {
        var steps = new ArrayList<Step>();
        steps.addAll(query(connection, "SELECT s.*, s.result::text AS result_text, s.work::text AS work_text, s.status = 'READY' AND s.due < clock_timestamp() - ? * interval '1 second' AS is_late FROM workflow_step s WHERE run = ? ORDER BY position", row -> {
            var step = found.definition == null ? unknown(row.getString("step_id")) : found.definition.steps().get(row.getInt("position"));
            var status = Status.valueOf(row.getString("status"));
            var result = json(row, "result_text");
            var name = status == Status.DONE ? step.nameOf(Outcome.DONE, result) : status == Status.FAILED ? step.nameOf(Outcome.FAILED, null) : null;
            var progress = row.getString("progress");
            // Only a task writes this text during its work.
            var isOpen = false;
            if (row.getBoolean("is_late")) {
                progress = "The server does the steps of other runs now.";
                isOpen = true;
            }
            if (row.getInt("closing") == 2 && !found.status.equals("DONE")) {
                progress = "The server ends an attempt that possibly continues. Until then, no step starts on this branch.";
                isOpen = true;
            }
            var total = progress == null || progress.isEmpty() ? null : row.getObject("progress_total", Integer.class);
            var count = total == null || status != Status.RUNNING ? null : new Count(row.getInt("progress_done"), total);
            return new Step(step.id(), step.title(), step.task(), step.after().stream().map(Definition.After::step).toList(), status.name(), name, null, progress, row.getString("error"),
                    row.getInt("attempt"), row.getInt("failures"), row.getInt("interruptions"), row.getInt("round"), status == Status.READY ? time(row, "due") : null, time(row, "started_at"),
                    time(row, "ended_at"), row.getObject("input_commit", UUID.class), row.getObject("result_commit", UUID.class), result, json(row, "work_text"),
                    count, found.definition == null ? null : Condition.of(found.definition, step), answers(step), isOpen, row.getString("error_reader") == null);
        }, LATE_SECONDS, found.number));
        if (steps.isEmpty() && found.definition != null) {
            // The run waits for its branch.
            found.definition.steps().forEach(step -> steps.add(new Step(step.id(), step.title(), step.task(), step.after().stream().map(Definition.After::step).toList(),
                    found.status.equals("QUEUED") ? Status.WAITING.name() : Status.STOPPED.name(), null, null, null, null, 0, 0, 0, 0, null, null, null, null, null, null, null,
                    null, Condition.of(found.definition, step), answers(step), true, true)));
        }
        if (found.definition != null) {
            steps.replaceAll(step -> step.status().equals(Status.SKIPPED.name()) ? step.because(whySkipped(found.definition, steps, step)) : step);
        }
        return steps;
    }

    /** The first condition that did not apply. For example: "Is there a power flow result? Each scenario time has a result.". */
    // [impl->dsn~workflow-checks~1]
    private static String whySkipped(Definition definition, List<Step> steps, Step skipped) {
        for (var after : definition.steps().get(definition.position(skipped.id())).after()) {
            int position = definition.position(after.step());
            var before = steps.get(position);
            var status = Status.valueOf(before.status());
            if (!Progress.isPermitted(after, status, definition.steps().get(position).answer(before.result()))) {
                return Definition.sentence(before.title(), status == Status.SKIPPED ? "not necessary" : before.statusName() != null ? before.statusName() : status == Status.DONE ? "successful" : "failed");
            }
        }
        return null;
    }

    /** Only the identifier of the step is known. */
    private static Definition.Step unknown(String id) {
        return new Definition.Step(id, id, "?", List.of(), Map.of(), null, null, false, 0, null, null, Map.of(), List.of());
    }

    /** @param definition null if this version of the service cannot read it */
    private record Found(long number, UUID id, String name, String dataset, String branch, String source, String status, String reason, String person, Instant created, Instant started,
                         Instant ended, Instant deadline, Definition definition, JsonNode inputs, JsonNode study, String starter, boolean isReasonOpen) {

        private Run run(List<Step> steps, List<Entry> history) {
            var titles = definition == null ? null : definition.inputs().stream().collect(Collectors.toMap(Definition.Input::name, Definition.Input::title, (one, two) -> one, LinkedHashMap::new));
            return new Run(id, name, definition == null ? name : definition.title(), definition == null ? null : definition.appliesTo().name(), dataset, branch, source, status, reason, person, created, started, ended, deadline,
                    (int) steps.stream().filter(step -> Status.valueOf(step.status()).isEnd()).count(), steps.size(),
                    steps.stream().filter(step -> step.status().equals("RUNNING") || step.status().equals("READY")).map(Step::title).toList(), inputs, study, steps, history, titles, null, starter, isReasonOpen);
        }
    }

    private static Found found(ResultSet row) throws SQLException {
        return new Found(row.getLong("id"), row.getObject("public_id", UUID.class), row.getString("name"), row.getString("dataset"), row.getString("branch"), row.getString("source"),
                row.getString("status"), row.getString("reason"), row.getString("person"), time(row, "created_at"), time(row, "started_at"), time(row, "ended_at"), time(row, "deadline"),
                Runs.definition(row), json(row, "inputs"), json(row, "study"), row.getString("starter"), row.getString("reason_reader") == null);
    }
}
