package io.github.arnebdt.cimnemom.nmm.project;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A plan for a change of the grid. Its changes are in a branch.
 *
 * @param target      the date when the grid contains the change
 * @param responsible the person who answers questions about the project
 * @param type        a text that the users select, for example "Substation"
 * @param group       the name of projects that belong together, or null
 * @param parent      the branch that gets the changes. It can be the branch of a different project.
 * @param needs       the projects that must be ready before
 * @param agreed      the commit that a model manager agreed to, or null
 * @param merged      the commit of the parent that contains the changes, or null
 * @param closed      true if the branch does not exist now. Then nobody can change the project.
 * @param history     all entries from old to new
 */
// [impl->dsn~project-records~1]
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Project(UUID id, String branch, String title, String description, LocalDate target, String responsible, String type, String group,
               String parent, List<UUID> needs, Status status, UUID agreed, UUID merged, boolean closed, String author, Instant created,
               String changedBy, Instant changed, List<Entry> history) {

    public enum Status {
        PLANNED, AGREED, IN_OPERATION, CANCELLED;

        /** The service compares the project with other projects. */
        public boolean isOpen() {
            return this == PLANNED || this == AGREED;
        }

        /** Only a merge brings a project into operation. */
        // [impl->dsn~project-status~1]
        boolean canBecome(Status next) {
            return switch (this) {
                case PLANNED -> next == AGREED || next == CANCELLED;
                // A new agreement applies to a newer commit.
                case AGREED -> next != IN_OPERATION;
                case CANCELLED -> next == PLANNED;
                case IN_OPERATION -> false;
            };
        }
    }

    /**
     * One step in the history.
     *
     * @param values the new values of the changed members as text. An empty text tells that the member has no value now.
     * @param commit the commit that somebody agreed to or merged
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Entry(Instant time, String author, Map<String, String> values, Status status, UUID commit, String comment) {
    }

    /** The members that a user can change. */
    record Details(String title, String description, LocalDate target, String responsible, String type, String group, String parent, List<UUID> needs) {
    }

    Details details() {
        return new Details(title, description, target, responsible, type, group, parent, needs);
    }

    static Project of(UUID id, String branch, Details details, Entry entry) {
        return new Project(id, branch, details.title(), details.description(), details.target(), details.responsible(), details.type(), details.group(),
                details.parent(), details.needs(), Status.PLANNED, null, null, false, entry.author(), entry.time(), entry.author(), entry.time(), List.of(entry));
    }

    /** Change the details, and add no entry to the history. */
    Project with(Details next) {
        return new Project(id, branch, next.title(), next.description(), next.target(), next.responsible(), next.type(), next.group(), next.parent(),
                next.needs(), status, agreed, merged, closed, author, created, changedBy, changed, history);
    }

    @JsonIgnore
    public boolean isOpen() {
        return status.isOpen() && !closed;
    }

    private Project next(Status status, UUID agreed, UUID merged, boolean closed, Entry entry) {
        var entries = new ArrayList<>(history);
        entries.add(entry);
        return new Project(id, branch, title, description, target, responsible, type, group, parent, needs, status, agreed, merged, closed,
                author, created, entry.author(), entry.time(), List.copyOf(entries));
    }

    /** @param agreed the commit that somebody agreed to, or null */
    Project withStatus(Status status, UUID agreed, Entry entry) {
        return next(status, agreed, merged, closed, entry);
    }

    Project inOperation(UUID commit, Entry entry) {
        return next(Status.IN_OPERATION, agreed, commit, closed, entry);
    }

    Project withoutBranch(Entry entry) {
        return next(status.isOpen() ? Status.CANCELLED : status, agreed, merged, true, entry);
    }
}
