package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.workflow.Definition.Outcome;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * Decides what follows after a change of a run. It has no database, no clock and no thread. Thus a test can examine all sequences.
 * The caller has the lock of the run.
 */
// [impl->dsn~workflow-runs~2]
final class Progress {

    enum Status {
        WAITING, READY, RUNNING, DONE, FAILED, SKIPPED, STOPPED;

        /** The step ended, and a person can continue it. */
        boolean isFailure() {
            return this == FAILED || this == STOPPED;
        }

        boolean isEnd() {
            return ordinal() >= DONE.ordinal();
        }
    }

    /** The state of one step. */
    static final class Row {
        final int position;
        Status status;
        int attempt;
        int failures;
        int interruptions;
        int waits;
        int round;
        JsonNode result;
        UUID commit;
        String error;
        /** Each user of the run can read the error. */
        boolean isOpen;
        boolean isChanged;
        /** The engine must open the operation for an old attempt. */
        boolean isClosing;
        long pauseMillis;

        Row(int position, Status status) {
            this.position = position;
            this.status = status;
        }

        void to(Status next) {
            status = next;
            isChanged = true;
            if ((next == Status.FAILED || next == Status.STOPPED) && attempt > 0) {
                // The old attempt possibly continues, also if the step was READY after the end of its lease.
                attempt++;
                isClosing = true;
            }
        }
    }

    /**
     * @param position the position of the step, or -1 for the run
     * @param isOpen   true if each user of the run can read the message
     */
    record Event(String type, int position, Integer attempt, String statusName, String message, boolean isOpen) {
    }

    private final Definition definition;
    final List<Row> rows;
    final List<Event> events = new ArrayList<>();
    /** DONE, FAILED or STOPPED if the run ends now. */
    Status end;
    String reason;
    boolean isReasonOpen;

    Progress(Definition definition, List<Row> rows) {
        this.definition = definition;
        this.rows = rows;
    }

    static List<Row> start(Definition definition) {
        var rows = new ArrayList<Row>();
        for (int i = 0; i < definition.steps().size(); i++) {
            rows.add(new Row(i, Status.WAITING));
        }
        return rows;
    }

    /**
     * Prepare a run that ended for a second start.
     *
     * @param from do this step and all steps after it again, also if they are complete. Null: only the steps that are not complete.
     */
    // [impl->dsn~workflow-cancel~2]
    void restart(String from) {
        var again = from == null ? Set.<Integer>of() : withAllAfter(definition.position(from));
        // The decision for one step must not depend on a row that this loop changed before.
        var open = rows.stream().filter(row -> again.contains(row.position) || row.status != Status.DONE && !(row.status == Status.FAILED && isHandled(row))).toList();
        for (var row : open) {
            // Only complete work needs a new name in the store. All other work must find the commit of an attempt before it.
            if (row.status == Status.DONE || again.contains(row.position) && row.commit != null) {
                row.round++;
            }
            row.failures = 0;
            row.interruptions = 0;
            row.waits = 0;
            row.result = null;
            row.commit = null;
            row.error = null;
            row.isOpen = true;
            row.to(Status.WAITING);
        }
    }

    private Set<Integer> withAllAfter(int position) {
        var result = new HashSet<>(Set.of(position));
        for (int before = 0; before != result.size(); ) {
            before = result.size();
            for (int i = 0; i < definition.steps().size(); i++) {
                if (definition.steps().get(i).after().stream().anyMatch(after -> result.contains(definition.position(after.step())))) {
                    result.add(i);
                }
            }
        }
        return result;
    }

    /** Test if a different step did work because of this failure. */
    private boolean isHandled(Row row) {
        var id = definition.steps().get(row.position).id();
        return rows.stream().anyMatch(other -> (other.status == Status.DONE || other.status == Status.FAILED)
                && definition.steps().get(other.position).after().stream().anyMatch(after -> after.step().equals(id) && after.permitsFailure()));
    }

    void done(Row row, JsonNode result, UUID commit) {
        row.result = result;
        row.commit = commit;
        row.error = null;
        row.isOpen = true;
        row.to(Status.DONE);
        events.add(new Event("STEP_DONE", row.position, row.attempt, definition.steps().get(row.position).nameOf(Outcome.DONE, result), null, true));
    }

    /** A result that is a failure, or the last technical failure. */
    void failed(Row row, JsonNode result, String message, boolean isOpen) {
        int attempt = row.attempt;
        row.result = result;
        row.error = message;
        row.isOpen = isOpen;
        row.to(Status.FAILED);
        events.add(new Event("STEP_FAILED", row.position, attempt, definition.steps().get(row.position).nameOf(Outcome.FAILED, null), message, isOpen));
    }

    void again(Row row, String message, boolean isOpen, long pauseMillis) {
        row.error = message;
        row.isOpen = isOpen;
        row.pauseMillis = pauseMillis;
        row.to(Status.READY);
        events.add(new Event("ATTEMPT_FAILED", row.position, row.attempt, null, message, isOpen));
    }

    /** Do all changes that follow. */
    void advance() {
        for (boolean isChanged = true; isChanged && end == null; ) {
            isChanged = false;
            for (var row : rows) {
                if (row.status == Status.WAITING) {
                    isChanged |= decide(row);
                } else if (row.status == Status.FAILED && !definition.hasWorkAfterFailure(row.position)) {
                    end(Status.FAILED, text(row), row.isOpen);
                    break;
                }
            }
        }
        if (end == null && rows.stream().allMatch(row -> row.status.isEnd())) {
            // A step can have a condition for a failure, and a second condition that does not apply.
            var failed = rows.stream().filter(row -> row.status == Status.FAILED && !isHandled(row)).findFirst();
            end(failed.isEmpty() ? Status.DONE : Status.FAILED, failed.map(this::text).orElseGet(this::remarks), failed.map(row -> row.isOpen).orElse(true));
        }
    }

    /**
     * What the user must read after a success: each failure that a different step handled, and each answer with this mark. The texts come from
     * the definition and from the engine, thus all users of the run can read them. Without a remark, this is null.
     */
    // [impl->dsn~workflow-remarks~1]
    private String remarks() {
        var texts = new ArrayList<String>();
        for (var row : rows) {
            var step = definition.steps().get(row.position);
            var answer = row.status == Status.DONE ? step.answer(row.result) : null;
            if (row.status == Status.FAILED || answer != null && answer.isRemark()) {
                var name = answer == null ? step.nameOf(Outcome.FAILED, null) : answer.title();
                texts.add(Definition.sentence(step.title(), name == null ? "failed" : name));
                // For example, the time limit ended. Then the name of the failure alone can give a wrong idea.
                if (row.status == Status.FAILED && row.isOpen && row.error != null) {
                    texts.add(row.error);
                }
            }
        }
        return texts.isEmpty() ? null : String.join(" ", texts);
    }

    private String text(Row row) {
        return Definition.label(definition.steps().get(row.position).title()) + row.error;
    }

    /** Test the conditions of a step that waits. */
    private boolean decide(Row row) {
        boolean isPermitted = true;
        for (var after : definition.steps().get(row.position).after()) {
            var before = rows.get(definition.position(after.step()));
            if (!before.status.isEnd()) {
                return false;
            }
            isPermitted &= isPermitted(after, before.status, definition.steps().get(before.position).answer(before.result));
        }
        row.to(isPermitted ? Status.READY : Status.SKIPPED);
        return true;
    }

    /** Test one condition after the end of the step before it. */
    // [impl->dsn~workflow-checks~1]
    static boolean isPermitted(Definition.After after, Status before, Definition.Answer answer) {
        return before == Status.DONE && after.permits(Outcome.DONE, answer == null ? null : answer.name()) || before == Status.FAILED && after.permits(Outcome.FAILED, null);
    }

    /** The run ends, and with it all open steps. */
    void end(Status status, String text, boolean isOpen) {
        end = status;
        reason = text;
        isReasonOpen = isOpen;
        rows.stream().filter(row -> !row.status.isEnd()).forEach(row -> row.to(Status.STOPPED));
        events.add(new Event("RUN_" + status, -1, null, nameOfEnd(status, text != null), text, isOpen));
    }

    private String nameOfEnd(Status status, boolean hasText) {
        var names = definition.end();
        return switch (status) {
            case DONE -> hasText ? names.getOrDefault(Outcome.REMARKS, names.get(Outcome.DONE)) : names.get(Outcome.DONE);
            case FAILED -> names.get(Outcome.FAILED);
            default -> null;
        };
    }
}
