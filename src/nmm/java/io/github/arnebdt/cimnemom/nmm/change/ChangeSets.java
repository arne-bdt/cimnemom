package io.github.arnebdt.cimnemom.nmm.change;

import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.change.ChangeSet.Entry;
import io.github.arnebdt.cimnemom.nmm.change.ChangeSet.Status;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges.MergeRequest;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges.Merged;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

/** The review of changes before they go into a different branch. */
@Component
public class ChangeSets {

    private static final int MAX_TITLE = 200;
    private static final int MAX_COMMENT = 10_000;
    private static final int ALL = Integer.MAX_VALUE;

    public record NewChangeSet(String branch, String into, String title, String comment, Status status) {
    }

    /** One step of a review. The approval needs the commit that the user read. */
    public record Step(String title, Status status, String comment, UUID commit) {
    }

    private final ChangeSetLog log;
    private final ModelChanges changes;
    private final StoreClient store;
    private final Users users;
    private final BranchGuard guard;
    private final SavingImports imports;

    public ChangeSets(ChangeSetLog log, ModelChanges changes, StoreClient store, Users users, BranchGuard guard, SavingImports imports) {
        this.imports = imports;
        this.guard = guard;
        this.log = log;
        this.changes = changes;
        this.store = store;
        this.users = users;
    }

    // [impl->dsn~change-sets~1]
    public ChangeSet create(String dataset, NewChangeSet request, String author) {
        var into = request.into() == null ? Selector.MAIN : request.into();
        var status = request.status() == null ? Status.DRAFT : request.status();
        var title = text(request.title(), "title", MAX_TITLE);
        if (request.branch() == null || title == null) {
            throw new VersionException(Code.INVALID, "The request needs the members branch and title.");
        }
        if (!status.isOpen()) {
            throw new VersionException(Code.INVALID, "A new change set has the status DRAFT or IN_REVIEW.");
        }
        if (request.branch().equals(into) || isTemporary(request.branch()) || isTemporary(into)) {
            throw new VersionException(Code.INVALID, "A change set needs two different branches that are not temporary.");
        }
        var commit = store.head(dataset, request.branch());
        store.head(dataset, into);
        if (status == Status.IN_REVIEW) {
            imports.requireSaved(commit);
        }
        var now = Instant.now();
        var set = ChangeSet.of(Uuid7.create(now), request.branch(), into,
                new Entry(now, author, title, status, status == Status.IN_REVIEW ? commit : null, text(request.comment(), "comment", MAX_COMMENT)));
        log.add(dataset, set);
        return set;
    }

    private static boolean isTemporary(String branch) {
        return new Selector(branch, null, null, null).isTemporary();
    }

    /** Remove spaces at the two ends. PostgreSQL cannot store the character with the code 0. */
    private static String text(String text, String name, int limit) {
        var clean = text == null ? "" : text.replace("\0", "").strip();
        if (clean.length() > limit) {
            throw new VersionException(Code.INVALID, "The member " + name + " has more than " + limit + " characters.");
        }
        return clean.isEmpty() ? null : clean;
    }

    public ChangeSet get(String dataset, UUID id) {
        return log.get(dataset, id).orElseThrow(() -> ChangeSetLog.unknown(id));
    }

    public List<ChangeSet> list(String dataset, String branch, Status status, int limit) {
        return log.list(dataset, branch, status, limit);
    }

    /**
     * Add a step to the history.
     *
     * @param headers the headers of the request, with the permissions of the user
     */
    // [impl->dsn~change-set-status~1]
    public ChangeSet change(String dataset, UUID id, Step step, HttpHeaders headers) {
        var title = text(step.title(), "title", MAX_TITLE);
        var comment = text(step.comment(), "comment", MAX_COMMENT);
        var set = get(dataset, id);
        if (title == null && comment == null && step.status() == null) {
            throw new VersionException(Code.INVALID, "The request needs the member title, status or comment.");
        }
        requireStep(set, step.status());
        UUID commit = null;
        if (step.status() == Status.APPROVED) {
            return approve(dataset, set, step.commit(), title, comment, headers);
        } else if (step.status() == Status.REJECTED) {
            if (comment == null) {
                throw new VersionException(Code.INVALID, "A rejection needs a comment that tells the reason.");
            }
            users.requireMerge(dataset, set.into());
        } else if (step.status() != null) {
            commit = store.head(dataset, set.branch());
            if (step.status() == Status.IN_REVIEW) {
                imports.requireSaved(commit);
            }
        }
        var entry = new Entry(Instant.now(), author(headers), title, step.status(), step.status() == Status.IN_REVIEW ? commit : null, comment);
        return log.update(dataset, id, current -> {
            // A different user can be faster.
            requireStep(current, step.status());
            return current.with(entry);
        });
    }

    private static void requireStep(ChangeSet set, Status next) {
        if (set.closed()) {
            throw new VersionException(Code.PRECONDITION_FAILED, "Somebody deleted the branch of this change set. Nobody can change it now.");
        }
        if (set.status() == Status.APPROVED || next != null && !set.status().canBecome(next)) {
            throw new VersionException(Code.PRECONDITION_FAILED, "The change set has the status " + set.status() + ". This step is not possible now.");
        }
    }

    private static String author(HttpHeaders headers) {
        return new Commit.Info(VersionHeaders.decode(headers.getFirst(VersionHeaders.AUTHOR)), "").author();
    }

    /** Merge exactly the commit that the user read. */
    // [impl->dsn~change-set-approval~2]
    private ChangeSet approve(String dataset, ChangeSet set, UUID commit, String title, String comment, HttpHeaders headers) {
        if (commit == null) {
            throw new VersionException(Code.INVALID, "An approval needs the member commit with the version that you read.");
        }
        users.requireMerge(dataset, set.into());
        imports.requireSaved(commit);
        if (!store.head(dataset, set.branch()).equals(commit)) {
            throw new VersionException(Code.PRECONDITION_FAILED, "The branch " + set.branch() + " has a new version. Read its changes before you approve them.");
        }
        if (new Commit.Info(null, VersionHeaders.decode(headers.getFirst(VersionHeaders.MESSAGE))).message().isEmpty()) {
            headers.set(VersionHeaders.MESSAGE, VersionHeaders.encode(title == null ? set.title() : title));
        }
        guard.beforeMerge(dataset, set.branch(), commit, set.into());
        var merged = changes.merge(dataset, new MergeRequest(set.into(), commit.toString(), null), headers);
        guard.merged(dataset, set.branch(), set.into(), merged.commit().id(), author(headers));
        return approved(dataset, set.id(), new Entry(Instant.now(), author(headers), title, Status.APPROVED, commit, comment), merged);
    }

    /** The data is in the target now. Thus the status always changes, also if a different user was faster with a different status. */
    private ChangeSet approved(String dataset, UUID id, Entry entry, Merged merged) {
        return log.update(dataset, id, current -> current.status() == Status.APPROVED ? current : current.with(entry).withMerged(merged.commit().id()));
    }

    /** Merge a version that the client names. If it is a branch with a change set, the merge is also the approval. */
    // [impl->dsn~change-set-approval~2]
    public Merged merge(String dataset, MergeRequest request, HttpHeaders headers) {
        var set = current(dataset, request.from(), request.into());
        set.filter(found -> found.status() != Status.IN_REVIEW).ifPresent(found -> {
            throw new VersionException(Code.PRECONDITION_FAILED, "The branch " + found.branch() + " has a change set with the status " + found.status()
                    + ". It must have the status IN_REVIEW before the merge.");
        });
        // A client can also name a commit or a tag. The rules for the branch then apply to it.
        // [impl->dsn~project-status~3]
        boolean isComplete = request.from() != null && request.into() != null;
        var commit = isComplete ? store.find(dataset, request.from()) : null;
        boolean isBranch = isComplete && !Selector.isId(request.from()) && (isTemporary(request.from()) || store.branches(dataset).containsKey(request.from()));
        var branches = !isComplete ? List.<String>of() : isBranch ? List.of(request.from()) : guard.branchesOf(dataset, commit, request.into());
        branches.forEach(branch -> guard.beforeMerge(dataset, branch, commit, request.into()));
        // Somebody can add a commit after the request for the review, and also during the merge.
        var reviewed = set.map(ChangeSet::reviewed).orElse(null);
        if (reviewed != null) {
            if (!store.head(dataset, request.from()).equals(reviewed)) {
                throw new VersionException(Code.PRECONDITION_FAILED, "The branch " + request.from() + " has commits that are newer than the request for the review. "
                        + "Approve the change set with the commit that you read, or set the status IN_REVIEW again.");
            }
            if (headers.getFirst(VersionHeaders.MESSAGE) == null) {
                headers.set(VersionHeaders.MESSAGE, VersionHeaders.encode("Merge " + request.from() + " into " + request.into()));
            }
        }
        var merged = changes.merge(dataset, request, reviewed, headers);
        // If the branch has later commits, its project continues.
        branches.stream().filter(branch -> isBranch || store.head(dataset, branch).equals(commit))
                .forEach(branch -> guard.merged(dataset, branch, request.into(), merged.commit().id(), author(headers)));
        set.ifPresent(found -> approved(dataset, found.id(), new Entry(Instant.now(), author(headers), null, Status.APPROVED, reviewed, null), merged));
        return merged;
    }

    /** The open change set of a branch. If there is none, the newest one, but only if it is rejected and its branch exists. */
    private Optional<ChangeSet> current(String dataset, String branch, String into) {
        if (branch == null || into == null) {
            return Optional.empty();
        }
        var sets = log.list(dataset, branch, null, ALL).stream().filter(set -> set.into().equals(into)).toList();
        return sets.stream().filter(set -> set.status().isOpen()).findFirst()
                .or(() -> sets.stream().findFirst().filter(set -> set.status() == Status.REJECTED && !set.closed()));
    }

    /** Close the change sets of a branch that somebody deleted. A new branch can have the same name. */
    // [impl->dsn~change-set-status~1]
    public void branchDeleted(String dataset, String branch, String author) {
        guard.branchDeleted(dataset, branch, author);
        for (var set : log.list(dataset, null, null, ALL)) {
            if ((set.branch().equals(branch) || set.into().equals(branch)) && set.status() != Status.APPROVED && !set.closed()) {
                log.update(dataset, set.id(), current -> current.status() == Status.APPROVED ? current
                        : current.with(new Entry(Instant.now(), author, null, current.status().isOpen() ? Status.REJECTED : null, null,
                                "The branch " + branch + " was deleted.")).withClosed());
            }
        }
    }

    public void delete(String dataset) {
        log.delete(dataset);
        guard.datasetDeleted(dataset);
    }
}
