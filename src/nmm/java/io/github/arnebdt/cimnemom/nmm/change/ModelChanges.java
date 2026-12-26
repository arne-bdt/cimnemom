package io.github.arnebdt.cimnemom.nmm.change;

import io.github.arnebdt.cimnemom.nmm.access.AutomaticMerges;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.context.Views;
import io.github.arnebdt.cimnemom.nmm.model.ModelHeaders;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Trigger;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets;
import io.github.arnebdt.cimnemom.nmm.store.CommitOptions;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.Answer;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.validation.Validations;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Changes the data of a dataset and keeps the headers of its models correct.
 *
 * <p>The store calculates the changes, but makes no commit. This class adds the new headers. Then the store makes one
 * commit with all changes.
 */
// [impl->dsn~managed-change~2]
@Component
public class ModelChanges {

    private static final JsonMapper JSON = JsonMapper.shared();
    private static final int ATTEMPTS_WITHOUT_LOCK = 2;
    private static final int MAX_ATTEMPTS = 25;

    /**
     * The result of a change.
     *
     * @param branch the newest commit of the branch after the change
     * @param commit the new commit, or null if there is none
     */
    public record Result(UUID branch, Commit commit) {
    }

    /** The result of a merge, in the same form as in the store. */
    public record Merged(String result, Commit commit) {
    }

    public record MergeRequest(String into, String from, List<String> ours) {
    }

    public record RevertRequest(String branch, UUID commit, List<String> ours) {
    }

    private final Users users;
    private final AutomaticMerges merges;
    private final StoreClient store;

    private final Validations validations;
    private final BranchGuard guard;

    public ModelChanges(StoreClient store, Validations validations, Users users, AutomaticMerges merges, BranchGuard guard) {
        this.guard = guard;
        this.merges = merges;
        this.users = users;
        this.store = store;
        this.validations = validations;
    }

    /** After some attempts, only one client at a time can try. Otherwise many clients stop each other. A lock exists only for a dataset with this problem. */
    private static final ConcurrentHashMap<String, ReentrantLock> LOCKS = new ConcurrentHashMap<>();

    /**
     * Do an action that ends with a commit. If a different client was faster, do it again.
     *
     * @param headers if the client told the commit that it expects, there is no second attempt
     */
    public static <T> T repeat(String dataset, HttpHeaders headers, Supplier<T> action) {
        var expected = headers.getFirst(HttpHeaders.IF_MATCH);
        return repeat(dataset, expected != null && !expected.strip().equals("*"), action);
    }

    /** @param isExpected if true, the client told the commit that it expects, and there is no second attempt */
    public static <T> T repeat(String dataset, boolean isExpected, Supplier<T> action) {
        if (isExpected) {
            return action.get();
        }
        ReentrantLock lock = null;
        try {
            for (int attempt = 1; ; attempt++) {
                try {
                    return action.get();
                } catch (StoreException e) {
                    if (!e.isOutdated()) {
                        throw e;
                    }
                    if (attempt == MAX_ATTEMPTS) {
                        throw StoreException.busy();
                    }
                }
                if (attempt >= ATTEMPTS_WITHOUT_LOCK && lock == null) {
                    lock = LOCKS.computeIfAbsent(dataset.toLowerCase(Locale.ROOT), name -> new ReentrantLock());
                    lock.lock();
                }
                LockSupport.parkNanos(ThreadLocalRandom.current().nextLong(attempt * 5_000_000L));
            }
        } finally {
            if (lock != null) {
                lock.unlock();
            }
        }
    }

    /**
     * Send a change to the store, with new revisions for the changed working data.
     *
     * @param query  the encoded parameters of the client
     * @param merged the commit that the client merged itself, or null
     * @param view   finds the context for the newest commit
     */
    public Result change(String dataset, HttpMethod method, String path, String query, String merged, HttpHeaders headers, byte[] body,
                  Supplier<Views.View> view) {
        var parameters = VersionHeaders.without(query, VersionHeaders.TRIAL);
        var address = trial(parameters.isEmpty() ? path : path + "?" + parameters);
        if (merged != null) {
            users.requireMerge(dataset, ContextRequest.parameters(query).getOrDefault("branch", List.of(Selector.MAIN)).getFirst());
        }
        return repeat(dataset, headers, () -> {
            // The names of the context are different after each commit.
            try (var trial = store.send(method, address, view.get().headersForChange(headers), body)) {
                var changes = StoreClient.changes(trial);
                var branch = trial.header(VersionHeaders.BRANCH);
                users.checkInfos(dataset, branch, changes);
                if (merged != null) {
                    users.requireOwnMerge(dataset, branch);
                }
                return complete(dataset, trial, headers, changes, Set.of(), CommitOptions.NONE.withMerged(merged),
                        users.forChange(dataset, branch));
            }
        });
    }

    private static String trial(String path) {
        return path + (path.contains("?") ? "&" : "?") + "trial=true";
    }

    /**
     * Add the new information and make the commit.
     *
     * @param unchanged working data that comes from a different commit without a change
     * @param access    the permissions for this branch
     */
    private Result complete(String dataset, Answer trial, HttpHeaders headers, Changes changes, Set<Part> unchanged, CommitOptions options,
                            Access access) {
        if (changes.isEmpty() && !options.isMerge()) {
            return new Result(trial.commit(), null);
        }
        var id = Uuid7.create(Instant.now());
        ModelHeaders.update(new RemoteState(store, dataset, trial.commit()), changes, id, unchanged);
        var info = new Commit.Info(VersionHeaders.decode(headers.getFirst(VersionHeaders.AUTHOR)),
                VersionHeaders.decode(trial.header(VersionHeaders.MESSAGE)));
        return commit(dataset, trial.header(VersionHeaders.BRANCH), trial.commit(), info, changes, options.withId(id), access);
    }

    private static List<Trigger> triggers(String branch, boolean isMerge) {
        return new Selector(branch, null, null, null).isTemporary() ? List.of(Trigger.EDIT)
                : isMerge ? List.of(Trigger.MERGE, Trigger.COMMIT) : List.of(Trigger.COMMIT);
    }

    /** Make a commit with the permissions of the user. */
    public Result commit(String dataset, String branch, UUID head, Commit.Info info, Changes changes, CommitOptions options) {
        return commit(dataset, branch, head, info, changes, options, users.forChange(dataset, branch));
    }

    /** Make a commit. If a rule set is mandatory, the branch moves only after the validation. */
    // [impl->dsn~validation-gate~1]
    private Result commit(String dataset, String branch, UUID head, Commit.Info info, Changes changes, CommitOptions options, Access access) {
        if (!options.isBeside()) {
            guard.beforeChange(dataset, branch);
        }
        var triggers = triggers(branch, options.isMerge());
        var required = options.isBeside() ? List.<RuleSets.RuleSet>of() : validations.required(dataset, head, triggers);
        Result result;
        try (var answer = store.commit(dataset, branch, head, info, changes, required.isEmpty() ? options : options.beside(), access)) {
            result = new Result(answer.commit(), answer.status() == 201 ? answer.json(Commit.class) : null);
        }
        if (result.commit() == null || options.isBeside()) {
            return result;
        }
        var id = result.commit().id();
        if (!required.isEmpty()) {
            validations.require(dataset, branch, head, id, required, triggers, info.author());
            // The store examined the permissions for this commit before.
            move(dataset, branch, head, id, info.author(), Access.ALL);
            result = new Result(id, result.commit());
        }
        validations.changed(dataset, branch, head, id, triggers, info.author());
        return result;
    }

    /** Move a branch to a later commit. If the branch has a new commit now, the store returns an error. */
    private Merged move(String dataset, String branch, UUID head, UUID commit, String author, Access access) {
        var headers = new HttpHeaders();
        StoreClient.limit(headers, access);
        headers.setIfMatch("\"" + head + "\"");
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(VersionHeaders.AUTHOR, VersionHeaders.encode(author));
        var body = JSON.writeValueAsBytes(new MergeRequest(branch, commit.toString(), null));
        try (var answer = store.send(HttpMethod.POST, StoreClient.path(dataset, "/version/merge"), headers, body)) {
            return answer.json(Merged.class);
        }
    }

    /** Merge a version into a branch. */
    Merged merge(String dataset, MergeRequest request, HttpHeaders headers) {
        if (request.ours() != null) {
            throw new VersionException(Code.INVALID, "This service sets the member ours.");
        }
        if (request.into() == null || request.from() == null) {
            throw new VersionException(Code.INVALID, "The request needs the members into and from.");
        }
        users.requireMerge(dataset, request.into());
        // Somebody approved the data of a protected branch before. Thus each user can bring it into a different branch.
        // [impl->dsn~protected-branches~1]
        var access = users.isProtected(request.from()) && !users.isProtected(request.into()) ? Access.ALL : users.forMerge(dataset, request.into());
        var path = StoreClient.path(dataset, "/version/merge");
        var body = JSON.writeValueAsBytes(new MergeRequest(request.into(), request.from(), Part.INFOS));
        return repeat(dataset, headers, () -> {
            try (var trial = store.send(HttpMethod.POST, trial(path), headers, body)) {
                var result = trial.header(VersionHeaders.RESULT);
                if (result.equals("NOTHING_TO_DO")) {
                    return new Merged(result, users.forReading(dataset).visible(store.commit(dataset, trial.commit())));
                }
                users.requireApproval(dataset, request.into(), trial.commit(), UUID.fromString(trial.header(VersionHeaders.FROM)));
                if (!result.equals("NEW_COMMIT")) {
                    // The branch only moves. Use the exact commit, because its branch can have a new commit now.
                    var from = UUID.fromString(trial.header(VersionHeaders.FROM));
                    var moved = advance(dataset, request.into(), trial.commit(), from, headers, access);
                    return new Merged(moved.result(), users.forReading(dataset).visible(moved.commit()));
                }
                var changes = StoreClient.changes(trial);
                var unchanged = mergeInfos(dataset, trial, changes);
                var merged = complete(dataset, trial, headers, changes, unchanged, CommitOptions.NONE.withMerged(trial.header(VersionHeaders.FROM)), access);
                merges.add(merged.commit().id());
                return new Merged(result, users.forReading(dataset).visible(merged.commit()));
            }
        });
    }

    /** Move a branch to a later commit after the validations that this branch needs. */
    private Merged advance(String dataset, String branch, UUID head, UUID to, HttpHeaders headers, Access access) {
        guard.beforeChange(dataset, branch);
        var author = new Commit.Info(VersionHeaders.decode(headers.getFirst(VersionHeaders.AUTHOR)), "").author();
        var triggers = triggers(branch, true);
        var required = validations.required(dataset, head, triggers);
        if (!required.isEmpty()) {
            validations.require(dataset, branch, head, to, required, triggers, author);
        }
        var moved = move(dataset, branch, head, to, author, access);
        validations.changed(dataset, branch, head, to, triggers, author);
        return moved;
    }

    /**
     * What a calculation puts on top of a commit.
     *
     * @param unchanged working data that comes from the other commit without a change
     */
    public record Content(Changes changes, Set<Part> unchanged) {
    }

    /**
     * Put the changes of a branch on top of the newest commit of a different branch, and move the first branch there. The new commit
     * contains only these changes. Thus the database does not store the data of the other branch again.
     *
     * @param head        the newest commit of the branch
     * @param base        the other branch
     * @param baseHead    the newest commit of the other branch
     * @param isAutomatic true if no person decided about a conflict
     */
    // [impl->dsn~project-update~1]
    public UUID putOnTop(String dataset, String branch, UUID head, String base, UUID baseHead, Content content, boolean isAutomatic, HttpHeaders headers) {
        var id = Uuid7.create(Instant.now());
        ModelHeaders.update(new RemoteState(store, dataset, baseHead), content.changes(), id, content.unchanged());
        var info = new Commit.Info(VersionHeaders.decode(headers.getFirst(VersionHeaders.AUTHOR)), VersionHeaders.decode(headers.getFirst(VersionHeaders.MESSAGE)));
        commit(dataset, base, baseHead, info, content.changes(), CommitOptions.NONE.withMerged(head.toString()).withId(id).beside(), users.forChange(dataset, branch));
        if (isAutomatic) {
            merges.add(id);
        }
        // The other branch can contain data that the user cannot change. Somebody else put it there.
        advance(dataset, branch, head, id, headers, Access.ALL);
        return id;
    }

    /** Move a branch without changes of its own to the newest commit of a different branch. */
    public void follow(String dataset, String branch, UUID head, UUID to, HttpHeaders headers) {
        advance(dataset, branch, head, to, headers, Access.ALL);
    }

    /** Add the changes of a different commit to a temporary branch that this service calculates. The permissions apply when a user reads it. */
    // [impl->dsn~future-grid~1]
    public UUID addCalculated(String dataset, String branch, UUID head, UUID from, Content content, String message) {
        var id = Uuid7.create(Instant.now());
        ModelHeaders.update(new RemoteState(store, dataset, head), content.changes(), id, content.unchanged());
        try (var answer = store.commit(dataset, branch, head, new Commit.Info("cimnemom", message), content.changes(),
                CommitOptions.NONE.withMerged(from.toString()).withId(id), Access.ALL)) {
            return answer.commit();
        }
    }

    /** Make a branch at the newest commit of a different branch. */
    public UUID createBranch(String dataset, String name, String from, HttpHeaders headers) {
        var author = new Commit.Info(VersionHeaders.decode(headers.getFirst(VersionHeaders.AUTHOR)), "").author();
        var body = prepareBranch(dataset, JSON.writeValueAsBytes(new NewBranch(name, from, false)), author);
        var send = new HttpHeaders();
        send.setContentType(MediaType.APPLICATION_JSON);
        send.set(VersionHeaders.AUTHOR, VersionHeaders.encode(author));
        try (var answer = store.send(HttpMethod.POST, StoreClient.path(dataset, "/version/branches"), send, body)) {
            var commit = answer.json(StoreClient.Ref.class).commit();
            validations.branched(dataset, name, commit, author);
            return commit;
        }
    }

    private record NewBranch(String name, String from, Boolean temporary) {
    }

    /** Validate the start of a new branch, if a rule set needs this. The result is the exact start. */
    // [impl->dsn~validation-gate~1]
    public byte[] prepareBranch(String dataset, byte[] body, String author) {
        NewBranch branch;
        try {
            branch = JSON.readValue(body, NewBranch.class);
        } catch (JacksonException e) {
            // The store could read a request that this service cannot read. Then no rule applies to it.
            throw new VersionException(Code.INVALID, "The request is not correct JSON with the members name, from and temporary.");
        }
        if (branch == null) {
            throw new VersionException(Code.INVALID, "The request needs the member name or temporary.");
        }
        if (Boolean.TRUE.equals(branch.temporary()) || branch.name() == null) {
            return JSON.writeValueAsBytes(branch);
        }
        if (users.isProtected(branch.name())) {
            users.requireNewProtected(dataset, branch.name());
        }
        var from = store.find(dataset, branch.from());
        var triggers = List.of(Trigger.BRANCH);
        var required = validations.required(dataset, from, triggers);
        if (!required.isEmpty()) {
            validations.require(dataset, branch.name(), null, from, required, triggers, author);
        }
        // The start can have a new commit after the validation.
        return JSON.writeValueAsBytes(new NewBranch(branch.name(), from.toString(), false));
    }

    public Result revert(String dataset, RevertRequest request, HttpHeaders headers) {
        if (request.ours() != null) {
            throw new VersionException(Code.INVALID, "This service sets the member ours.");
        }
        var body = JSON.writeValueAsBytes(new RevertRequest(request.branch(), request.commit(), Part.INFOS));
        return repeat(dataset, headers, () -> {
            try (var trial = store.send(HttpMethod.POST, trial(StoreClient.path(dataset, "/version/revert")), headers, body)) {
                var changes = StoreClient.changes(trial);
                return complete(dataset, trial, headers, changes, mergeInfos(dataset, trial, changes), CommitOptions.NONE, users.forChange(dataset, trial.header(VersionHeaders.BRANCH)));
            }
        });
    }

    private Set<Part> mergeInfos(String dataset, Answer trial, Changes changes) {
        var bases = Stream.of(trial.header(VersionHeaders.BASES).split(","))
                .map(id -> new RemoteState(store, dataset, UUID.fromString(id))).toList();
        var theirs = new RemoteState(store, dataset, UUID.fromString(trial.header(VersionHeaders.FROM)));
        return ModelHeaders.merge(bases, new RemoteState(store, dataset, trial.commit()), theirs, changes);
    }
}
