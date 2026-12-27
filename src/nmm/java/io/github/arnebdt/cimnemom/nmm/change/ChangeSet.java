package io.github.arnebdt.cimnemom.nmm.change;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The changes of a branch that a user proposes for a different branch.
 *
 * @param into      the target
 * @param author    the user who made the change set. The commits can have other authors.
 * @param changedBy the author of the last entry in the history
 * @param merged    the commit of the target after the approval, or null
 * @param closed    true if the branch or the target does not exist now. Then nobody can change the change set.
 * @param history   all entries from old to new
 */
// [impl->dsn~change-sets~1]
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChangeSet(UUID id, String branch, String into, String title, Status status, String author, Instant created, String changedBy, Instant changed,
                 UUID merged, boolean closed, List<Entry> history) {

    public enum Status {
        DRAFT, IN_REVIEW, APPROVED, REJECTED;

        /** The change set waits for a user. */
        boolean isOpen() {
            return this == DRAFT || this == IN_REVIEW;
        }

        /** The approval always includes a merge. */
        // [impl->dsn~change-set-status~1]
        boolean canBecome(Status next) {
            return switch (this) {
                case DRAFT -> next == IN_REVIEW;
                case IN_REVIEW -> next != IN_REVIEW;
                case REJECTED -> next.isOpen();
                case APPROVED -> false;
            };
        }
    }

    /**
     * One step in the history. A member is null if the step did not change it.
     *
     * @param commit the newest commit of the branch when the user asked for a review or approved it
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Entry(Instant time, String author, String title, Status status, UUID commit, String comment) {
    }

    public static ChangeSet of(UUID id, String branch, String into, Entry first) {
        return new ChangeSet(id, branch, into, first.title(), first.status(), first.author(), first.time(), first.author(), first.time(), null, false, List.of(first));
    }

    public ChangeSet with(Entry entry) {
        return new ChangeSet(id, branch, into, entry.title() == null ? title : entry.title(), entry.status() == null ? status : entry.status(), author, created,
                entry.author(), entry.time(), merged, closed, Stream.concat(history.stream(), Stream.of(entry)).toList());
    }

    /** The newest commit for which somebody asked for a review, or null. */
    UUID reviewed() {
        return history.reversed().stream().filter(entry -> entry.status() == Status.IN_REVIEW).map(Entry::commit).findFirst().orElse(null);
    }

    ChangeSet withMerged(UUID commit) {
        return new ChangeSet(id, branch, into, title, status, author, created, changedBy, changed, commit, closed, history);
    }

    ChangeSet withClosed() {
        return new ChangeSet(id, branch, into, title, status, author, created, changedBy, changed, merged, true, history);
    }
}
