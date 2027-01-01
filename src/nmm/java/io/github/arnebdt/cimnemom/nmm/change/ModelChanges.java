package io.github.arnebdt.cimnemom.nmm.change;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.access.AutomaticMerges;
import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.context.Views;
import io.github.arnebdt.cimnemom.nmm.model.ModelHeaders;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.ProfileTypes;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Trigger;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets;
import io.github.arnebdt.cimnemom.nmm.model.WorkflowTexts;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.CommitOptions;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.Answer;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.SavingState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.nmm.validation.Validations;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.RevertChoice;
import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.NodeFactory;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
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
// [impl->dsn~managed-change~3]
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
     * @param isSaved false if the database does not contain the commit now
     */
    public record Result(UUID branch, Commit commit, boolean isSaved) {

        public Result(UUID branch, Commit commit) {
            this(branch, commit, true);
        }
    }

    /** The result of a merge, in the same form as in the store. */
    public record Merged(String result, Commit commit) {
    }

    public record MergeRequest(String into, String from, List<String> ours) {
    }

    public record RevertRequest(String branch, UUID commit, List<String> ours, List<RevertChoice> choices) {
    }

    /** @param keptHeaders the number of models whose header keeps a later change */
    public record Reverted(Result result, int keptHeaders) {
    }

    /**
     * What a revert would do.
     *
     * @param head    the newest commit of the branch
     * @param changes the changes of the data, and also of the information about it
     */
    public record RevertPreview(UUID head, Changes changes, int keptHeaders) {
    }

    private final Users users;
    private final AutomaticMerges merges;
    private final StoreClient store;

    private final Validations validations;
    private final BranchGuard guard;
    private final SchemaCache schemas;
    private final SavingImports imports;
    private final MasterDataRule masterData;
    private final Register register;

    public ModelChanges(StoreClient store, Validations validations, Users users, AutomaticMerges merges, BranchGuard guard, SchemaCache schemas, SavingImports imports,
                        MasterDataRule masterData, Register register) {
        this.register = register;
        this.masterData = masterData;
        this.imports = imports;
        this.schemas = schemas;
        this.guard = guard;
        this.merges = merges;
        this.users = users;
        this.store = store;
        this.validations = validations;
    }

    /** One branch of a dataset. */
    private record Target(String dataset, String branch) {
        private static Target of(String dataset, String branch) {
            return new Target(dataset.toLowerCase(Locale.ROOT), branch == null ? Selector.MAIN : branch);
        }
    }

    /** The changes of a branch that go one after the other. The first one that waits comes first, thus many imports cannot stop a user. */
    private static final class Queue {
        private final ReentrantLock lock = new ReentrantLock(true);
        private int clients;
    }

    /** Only the branches with a client in the queue are here. */
    private static final ConcurrentHashMap<Target, Queue> QUEUES = new ConcurrentHashMap<>();

    /** Do an action when all earlier clients in the queue of the branch are complete. */
    private static <T> T inQueue(Target target, Supplier<T> action) {
        var queue = QUEUES.compute(target, (key, present) -> {
            var result = present == null ? new Queue() : present;
            result.clients++;
            return result;
        });
        queue.lock.lock();
        try {
            return action.get();
        } finally {
            queue.lock.unlock();
            QUEUES.compute(target, (key, present) -> --queue.clients == 0 ? null : queue);
        }
    }

    /** Do an import. Its calculation is long, thus only one import of a branch at a time calculates. */
    // [impl->dsn~import-sequence~1]
    public static <T> T oneAtATime(String dataset, String branch, boolean isExpected, Supplier<T> action) {
        return inQueue(Target.of(dataset, branch), () -> repeat(dataset, branch, isExpected, action));
    }

    /**
     * Do an action that ends with a commit. If a different client was faster, do it again.
     *
     * @param headers if the client told the commit that it expects, there is no second attempt
     */
    public static <T> T repeat(String dataset, String branch, HttpHeaders headers, Supplier<T> action) {
        var expected = headers.getFirst(HttpHeaders.IF_MATCH);
        return repeat(dataset, branch, expected != null && !expected.strip().equals("*"), action);
    }

    /** @param isExpected if true, the client told the commit that it expects, and there is no second attempt */
    public static <T> T repeat(String dataset, String branch, boolean isExpected, Supplier<T> action) {
        if (isExpected) {
            return action.get();
        }
        return attempt(action, 1, ATTEMPTS_WITHOUT_LOCK, () -> inQueue(Target.of(dataset, branch), () -> attempt(action, ATTEMPTS_WITHOUT_LOCK + 1, MAX_ATTEMPTS, () -> {
            throw StoreException.busy();
        })));
    }

    /** @param otherwise what to do if a different client was faster in each attempt */
    private static <T> T attempt(Supplier<T> action, int first, int last, Supplier<T> otherwise) {
        for (int attempt = first; attempt <= last; attempt++) {
            try {
                return action.get();
            } catch (StoreException e) {
                if (!e.isOutdated()) {
                    throw e;
                }
            }
            LockSupport.parkNanos(ThreadLocalRandom.current().nextLong(attempt * 5_000_000L));
        }
        return otherwise.get();
    }

    /**
     * Send a change to the store, with new revisions for the changed working data.
     *
     * @param body   opens the body. If the headers contain the expected commit, this occurs only one time.
     * @param query  the encoded parameters of the client
     * @param merged the commit that the client merged itself, or null
     * @param view   finds the context for the newest commit
     */
    public Result change(String dataset, HttpMethod method, String path, String query, String merged, HttpHeaders headers, Supplier<InputStream> body,
                  Supplier<Views.View> view) {
        var parameters = VersionHeaders.without(query, VersionHeaders.TRIAL);
        var address = trial(parameters.isEmpty() ? path : path + "?" + parameters);
        var target = ContextRequest.parameters(query).getOrDefault("branch", List.of(Selector.MAIN)).getFirst();
        if (merged != null) {
            users.requireMerge(dataset, target);
        }
        return repeat(dataset, target, headers, () -> {
            // The names of the context are different after each commit.
            try (var trial = store.stream(method, address, view.get().headersForChange(headers), body.get())) {
                var changes = StoreClient.changes(trial);
                var branch = trial.header(VersionHeaders.BRANCH);
                users.checkInfos(dataset, branch, changes);
                ModelHeaders.requireSameImport(() -> new RemoteState(store, dataset, trial.commit()), changes, model -> Optional.ofNullable(register.models(dataset, List.of(model)).get(model))
                        .map(entry -> new ModelHeaders.Exchanged(entry.graph(), entry.version())).orElse(null));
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
        return complete(new RemoteState(store, dataset, trial.commit()), trial, headers, changes, unchanged, options, access);
    }

    /** @param state the newest state of the branch */
    private Result complete(RemoteState state, Answer trial, HttpHeaders headers, Changes changes, Set<Part> unchanged, CommitOptions options, Access access) {
        if (changes.isEmpty() && !options.isMerge()) {
            return new Result(trial.commit(), null);
        }
        var id = Uuid7.create(Instant.now());
        // A name with a time usually has no description. The error must name the first cause.
        masterData.requireNames(state, changes, () -> users.forReading(state.dataset()));
        ModelHeaders.update(state, changes, id, unchanged);
        var info = new Commit.Info(VersionHeaders.decode(headers.getFirst(VersionHeaders.AUTHOR)),
                VersionHeaders.decode(trial.header(VersionHeaders.MESSAGE)));
        return commit(state.dataset(), trial.header(VersionHeaders.BRANCH), trial.commit(), info, changes, options.withId(id), access);
    }

    private static List<Trigger> triggers(String branch, boolean isMerge) {
        return new Selector(branch, null, null, null).isTemporary() ? List.of(Trigger.EDIT)
                : isMerge ? List.of(Trigger.MERGE, Trigger.COMMIT) : List.of(Trigger.COMMIT);
    }

    /**
     * Change settings of a dataset, for example its schemas or its rules. If nothing is different, there is no commit.
     *
     * @param message the message of the commit, if the client sent none
     * @param content calculates the changes from the newest state. It can occur many times.
     */
    public Result edit(String dataset, Version version, String message, Function<RemoteState, Changes> content) {
        return repeat(dataset, version.branch(), version.expected() != null, () -> {
            var state = version.start(store, dataset);
            var result = content.apply(state);
            return result.isEmpty() ? new Result(state.commit(), null) : commit(dataset, version.branch(), state.commit(), version.info(message), result, CommitOptions.NONE);
        });
    }

    /** Make a commit with the permissions of the user. */
    public Result commit(String dataset, String branch, UUID head, Commit.Info info, Changes changes, CommitOptions options) {
        return commit(dataset, branch, head, info, changes, options, users.forChange(dataset, branch));
    }

    /**
     * Make commits beside a branch. Each one starts from the newest commit of the branch, thus nobody waits for the commit before it.
     *
     * @param changes the changes, by the identifiers of the new commits
     * @return the last commit
     */
    // [impl->dsn~master-data-sequence~3]
    public Commit commitBeside(String dataset, String branch, UUID head, Commit.Info info, SequencedMap<UUID, Changes> changes) {
        // The other threads do not know the user.
        var access = users.forChange(dataset, branch);
        var reading = users.forReading(dataset);
        var made = new ConcurrentHashMap<UUID, Commit>();
        GraphTasks.forEach(changes.keySet(), id -> {
            examine(dataset, head, changes.get(id), () -> reading);
            try (var answer = store.commit(dataset, branch, head, info, changes.get(id), CommitOptions.NONE.withId(id).beside(), access)) {
                return Optional.ofNullable(answer.status() == HttpStatus.CREATED.value() ? answer.json(Commit.class) : null);
            }
        }, (id, commit) -> commit.ifPresent(value -> made.put(id, value)));
        return made.get(changes.lastEntry().getKey());
    }

    /**
     * Make a commit that the store saves in the background. If a rule set is mandatory for the branch, the result comes after the save.
     *
     * @param before the last step before the request to the store. It does not occur if a rule set is mandatory. After it, the caller must follow the save.
     */
    // [impl->dsn~import-saving~3]
    public Result commitLater(String dataset, String branch, UUID head, Commit.Info info, Changes changes, CommitOptions options, Runnable before) {
        return commit(dataset, branch, head, info, changes, options, users.forChange(dataset, branch), before);
    }

    private Result commit(String dataset, String branch, UUID head, Commit.Info info, Changes changes, CommitOptions options, Access access) {
        return commit(dataset, branch, head, info, changes, options, access, null);
    }

    /** An import in the background is permanent now. */
    // [impl->dsn~import-saving~3]
    @EventListener
    void saved(SavingImports.Changed event) {
        if (event.state() == SavingState.SAVED && !event.isDeleted()) {
            var saving = event.saving();
            validations.changed(saving.dataset(), saving.branch(), saving.before(), saving.commit(), triggers(saving.branch(), false), saving.author());
        }
    }

    /** Make a commit. If a rule set is mandatory, the branch moves only after the validation. */
    // [impl->dsn~validation-gate~3]
    private Result commit(String dataset, String branch, UUID head, Commit.Info info, Changes changes, CommitOptions options, Access access, Runnable before) {
        examine(dataset, head, changes, () -> users.forReading(dataset));
        if (!options.isBeside()) {
            guard.beforeChange(dataset, branch);
        }
        var triggers = triggers(branch, options.isMerge());
        var required = options.isBeside() ? List.<RuleSets.RuleSet>of() : validations.required(dataset, head, changes, triggers);
        if (before != null && required.isEmpty()) {
            before.run();
            try (var answer = store.commit(dataset, branch, head, info, changes, options.later(), access)) {
                return new Result(answer.commit(), answer.json(Commit.class), answer.status() != HttpStatus.ACCEPTED.value());
            }
        }
        Result result;
        try (var answer = store.commit(dataset, branch, head, info, changes, required.isEmpty() ? options : options.beside(), access)) {
            result = new Result(answer.commit(), answer.status() == 201 ? answer.json(Commit.class) : null);
        }
        if (result.commit() == null || options.isBeside()) {
            return result;
        }
        var id = result.commit().id();
        if (!required.isEmpty()) {
            validations.require(dataset, branch, head, id, required, triggers, users.ownerOf(info.author()));
            // The store examined the permissions for this commit before.
            move(dataset, branch, head, id, info.author(), Access.ALL, options.operation());
            result = new Result(id, result.commit());
        }
        validations.changed(dataset, branch, head, id, triggers, users.ownerOf(info.author()));
        return result;
    }

    /** All changes of data by a user or a file come through this class, thus this is the only place that examines them. */
    // [impl->dsn~independent-profiles~1]
    // [impl->dsn~master-data-rule~2]
    private void examine(String dataset, UUID head, Changes changes, Supplier<Access> access) {
        boolean hasInfos = changes.graphs().keySet().stream().anyMatch(graph -> Part.INFOS.stream().anyMatch(graph.toString()::startsWith));
        if (!hasInfos && changes.graphs().keySet().stream().noneMatch(graph -> graph.equals(ProfileTypes.GRAPH) || Part.of(graph).isPresent())) {
            return;
        }
        var state = new RemoteState(store, dataset, head);
        if (changes.graphs().containsKey(ProfileTypes.GRAPH)) {
            ProfileTypes.after(state, changes);
        }
        if (hasInfos) {
            ModelHeaders.requireIndependent(state, changes, schemas.of(state).schemas());
        }
        masterData.requireStructure(state, changes, access);
    }

    /** Tell if the branch contains the changes of a project. */
    // [impl->dsn~master-data-later-file~3]
    public boolean hasProject(String dataset, String branch) {
        return guard.hasProject(dataset, branch);
    }

    /** Move a branch to a later commit. If the branch has a new commit now, the store returns an error. */
    private Merged move(String dataset, String branch, UUID head, UUID commit, String author, Access access, Operation operation) {
        var headers = new HttpHeaders();
        StoreClient.name(headers, operation);
        StoreClient.limit(headers, access);
        headers.setIfMatch("\"" + head + "\"");
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(VersionHeaders.AUTHOR, VersionHeaders.encode(author));
        var body = JSON.writeValueAsBytes(new MergeRequest(branch, commit.toString(), null));
        try (var answer = store.send(HttpMethod.POST, StoreClient.path(dataset, "/version/merge"), headers, body)) {
            return answer.json(Merged.class);
        }
    }

    Merged merge(String dataset, MergeRequest request, HttpHeaders headers) {
        return merge(dataset, request, null, headers);
    }

    Merged merge(String dataset, MergeRequest request, UUID commit, HttpHeaders headers) {
        return merge(dataset, request, commit, headers, null);
    }

    /**
     * Merge a version into a branch.
     *
     * @param commit    the only commit of the version that the merge can use, or null for the newest one
     * @param operation the name of this change, if the store must save it only one time, or null
     */
    public Merged merge(String dataset, MergeRequest request, UUID commit, HttpHeaders headers, Operation operation) {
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
        var body = JSON.writeValueAsBytes(new MergeRequest(request.into(), commit == null ? request.from() : commit.toString(), Part.INFOS));
        return repeat(dataset, request.into(), headers, () -> {
            var from = commit == null ? store.find(dataset, request.from()) : commit;
            if (guard.keepsExchangedModels(dataset, request.from(), from, request.into())) {
                return mergeProject(dataset, request, from, headers, operation, access);
            }
            try (var trial = store.tryMerge(trial(path), headers, body)) {
                var result = trial.header(VersionHeaders.RESULT);
                if (result.equals("NOTHING_TO_DO")) {
                    return new Merged(result, users.forReading(dataset).visible(store.commit(dataset, trial.commit())));
                }
                users.requireApproval(dataset, request.into(), trial.commit(), UUID.fromString(trial.header(VersionHeaders.FROM)));
                if (!result.equals("NEW_COMMIT")) {
                    // The branch only moves. Use the exact commit, because its branch can have a new commit now.
                    var to = UUID.fromString(trial.header(VersionHeaders.FROM));
                    var moved = advance(dataset, request.into(), trial.commit(), to, headers, access, operation);
                    return new Merged(moved.result(), users.forReading(dataset).visible(moved.commit()));
                }
                var changes = store.mergeChanges(dataset, trial);
                var unchanged = mergeInfos(dataset, trial, changes);
                var merged = complete(dataset, trial, headers, changes, unchanged, CommitOptions.NONE.withMerged(trial.header(VersionHeaders.FROM)).withOperation(operation), access);
                merges.add(merged.commit().id());
                return new Merged(result, users.forReading(dataset).visible(merged.commit()));
            }
        });
    }

    /** The target keeps its last exchanged models. Thus it always gets a new commit, and it does not only move. */
    // [impl->dsn~master-data-projects~3]
    private Merged mergeProject(String dataset, MergeRequest request, UUID from, HttpHeaders headers, Operation operation, Access access) {
        var reader = users.forReading(dataset);
        var head = store.head(dataset, request.into());
        var expected = headers.getFirst(HttpHeaders.IF_MATCH);
        if (expected != null && !expected.strip().equals("*") && !head.equals(Selector.parseId(expected.replace("\"", "").strip()))) {
            throw new VersionException(Code.PRECONDITION_FAILED, "The newest commit of the branch is " + head + ", and not " + expected);
        }
        if (store.contains(dataset, head, from)) {
            return new Merged("NOTHING_TO_DO", reader.visible(store.commit(dataset, head)));
        }
        users.requireApproval(dataset, request.into(), head, from);
        Content content;
        try {
            content = guard.changesOfProject(dataset, from, head);
        } catch (VersionException e) {
            throw reader.visible(e);
        }
        var id = Uuid7.create(Instant.now());
        ModelHeaders.update(new RemoteState(store, dataset, head), content.changes(), id, content.unchanged());
        var message = VersionHeaders.decode(headers.getFirst(VersionHeaders.MESSAGE));
        var info = new Commit.Info(VersionHeaders.decode(headers.getFirst(VersionHeaders.AUTHOR)), message == null || message.isBlank() ? "Merge " + request.from() + " into " + request.into() : message);
        var merged = commit(dataset, request.into(), head, info, content.changes(), CommitOptions.NONE.withMerged(from.toString()).withOperation(operation).withId(id), access);
        merges.add(merged.commit().id());
        return new Merged("NEW_COMMIT", reader.visible(merged.commit()));
    }

    /** Move a branch to a later commit after the validations that this branch needs. */
    private Merged advance(String dataset, String branch, UUID head, UUID to, HttpHeaders headers, Access access, Operation operation) {
        guard.beforeChange(dataset, branch);
        // The validations refer to these commits.
        imports.requireSaved(head);
        imports.requireSaved(to);
        var author = new Commit.Info(VersionHeaders.decode(headers.getFirst(VersionHeaders.AUTHOR)), "").author();
        var triggers = triggers(branch, true);
        var required = validations.required(dataset, head, to, triggers);
        if (!required.isEmpty()) {
            validations.require(dataset, branch, head, to, required, triggers, users.ownerOf(author));
        }
        var moved = move(dataset, branch, head, to, author, access, operation);
        validations.changed(dataset, branch, head, to, triggers, users.ownerOf(author));
        return moved;
    }

    /**
     * Do all actions that follow a merge into the store. The caller finds a commit, but it does not know if an earlier attempt came to
     * its end. Each action can occur two times.
     *
     * @param before the commit of the branch before the merge
     */
    // [impl->dsn~workflow-step-sequence~2]
    public void completeMerge(String dataset, String branch, UUID before, UUID commit, String author) {
        var parents = store.commit(dataset, commit).parents();
        if (parents.size() > 1) {
            merges.add(commit);
        }
        validations.changed(dataset, branch, parents.size() > 1 ? parents.getFirst() : before, commit, triggers(branch, true), users.ownerOf(author));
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
    // [impl->dsn~project-update~3]
    public UUID putOnTop(String dataset, String branch, UUID head, String base, UUID baseHead, Content content, boolean isAutomatic, HttpHeaders headers) {
        var id = Uuid7.create(Instant.now());
        ModelHeaders.update(new RemoteState(store, dataset, baseHead), content.changes(), id, content.unchanged());
        var info = new Commit.Info(VersionHeaders.decode(headers.getFirst(VersionHeaders.AUTHOR)), VersionHeaders.decode(headers.getFirst(VersionHeaders.MESSAGE)));
        commit(dataset, base, baseHead, info, content.changes(), CommitOptions.NONE.withMerged(head.toString()).withId(id).beside(), users.forChange(dataset, branch));
        if (isAutomatic) {
            merges.add(id);
        }
        // The other branch can contain data that the user cannot change. Somebody else put it there.
        advance(dataset, branch, head, id, headers, Access.ALL, null);
        return id;
    }

    /** Move a branch without changes of its own to the newest commit of a different branch. */
    public void follow(String dataset, String branch, UUID head, UUID to, HttpHeaders headers) {
        advance(dataset, branch, head, to, headers, Access.ALL, null);
    }

    /** Add the changes of a different commit to a temporary branch that this service calculates. The permissions apply when a user reads it. */
    // [impl->dsn~future-grid~3]
    public UUID addCalculated(String dataset, String branch, UUID head, UUID from, Content content, String message) {
        var id = Uuid7.create(Instant.now());
        ModelHeaders.update(new RemoteState(store, dataset, head), content.changes(), id, content.unchanged());
        // The result can contain data that this user cannot read.
        examine(dataset, head, content.changes(), () -> Access.NONE);
        try (var answer = store.commit(dataset, branch, head, new Commit.Info("cimnemom", message), content.changes(),
                CommitOptions.NONE.withMerged(from.toString()).withId(id), Access.ALL)) {
            return answer.commit();
        }
    }

    /** Make a branch at the newest commit of a different branch. */
    public UUID createBranch(String dataset, String name, String from, HttpHeaders headers) {
        var author = new Commit.Info(VersionHeaders.decode(headers.getFirst(VersionHeaders.AUTHOR)), "").author();
        var body = prepareBranch(dataset, JSON.writeValueAsBytes(new NewBranch(name, from, false, null)), author);
        var send = new HttpHeaders();
        send.setContentType(MediaType.APPLICATION_JSON);
        send.set(VersionHeaders.AUTHOR, VersionHeaders.encode(author));
        try (var answer = store.send(HttpMethod.POST, StoreClient.path(dataset, "/version/branches"), send, body)) {
            var commit = answer.json(StoreClient.Ref.class).commit();
            validations.branched(dataset, name, commit, author);
            return commit;
        }
    }

    private record NewBranch(String name, String from, Boolean temporary, @JsonInclude(JsonInclude.Include.NON_NULL) String into) {
    }

    /** Validate the start of a new branch, if a rule set needs this. The result is the exact start. */
    // [impl->dsn~validation-gate~3]
    public byte[] prepareBranch(String dataset, byte[] body, String author) {
        NewBranch branch;
        try {
            branch = JSON.readValue(body, NewBranch.class);
        } catch (JacksonException e) {
            // The store could read a request that this service cannot read. Then no rule applies to it.
            throw new VersionException(Code.INVALID, "The request is not correct JSON with the members name, from, temporary and into.");
        }
        if (branch == null) {
            throw new VersionException(Code.INVALID, "The request needs the member name or temporary.");
        }
        if (Boolean.TRUE.equals(branch.temporary()) || branch.name() == null) {
            return JSON.writeValueAsBytes(branch);
        }
        var from = store.find(dataset, branch.from());
        if (users.isProtected(branch.name())) {
            users.requireNewProtected(dataset, branch.name(), from);
        }
        var triggers = List.of(Trigger.BRANCH);
        var required = validations.required(dataset, from, triggers);
        if (!required.isEmpty()) {
            imports.requireSaved(from);
            validations.require(dataset, branch.name(), null, from, required, triggers, author);
        }
        // The start can have a new commit after the validation.
        return JSON.writeValueAsBytes(new NewBranch(branch.name(), from.toString(), false, branch.into()));
    }

    /** The calculation of a revert, before the new revisions. */
    private record Calculated(RemoteState head, Changes changes, ModelHeaders.Reverted infos) {
    }

    /** Cancel the changes of one commit with a new commit. */
    // [impl->dsn~managed-revert~1]
    // [impl->dsn~revert-link~1]
    public Reverted revert(String dataset, RevertRequest request, HttpHeaders headers) {
        var graphs = revertedGraphs(dataset, request);
        return repeat(dataset, request.branch(), headers, () -> {
            try (var trial = sendRevert(dataset, request, headers)) {
                var access = users.forChange(dataset, trial.header(VersionHeaders.BRANCH));
                var calculated = calculate(dataset, request, graphs, trial, access);
                var result = complete(calculated.head(), trial, headers, calculated.changes(), calculated.infos().unchanged(),
                        CommitOptions.NONE.withReverts(request.commit()), access);
                return new Reverted(result, calculated.infos().kept());
            }
        });
    }

    /** Calculate a revert, but make no commit. The user can put a revert of a protected branch into a different branch later. */
    // [impl->dsn~managed-revert~1]
    public RevertPreview previewRevert(String dataset, RevertRequest request, HttpHeaders headers) {
        var graphs = revertedGraphs(dataset, request);
        try (var trial = sendRevert(dataset, request, headers)) {
            var access = users.forPreview(dataset);
            var calculated = calculate(dataset, request, graphs, trial, access);
            if (!calculated.changes().isEmpty()) {
                // The new commit gets a different identifier later.
                ModelHeaders.update(calculated.head(), calculated.changes(), Uuid7.create(Instant.now()), calculated.infos().unchanged());
                access.check(calculated.head(), calculated.changes());
            }
            return new RevertPreview(trial.commit(), calculated.changes(), calculated.infos().kept());
        }
    }

    private Answer sendRevert(String dataset, RevertRequest request, HttpHeaders headers) {
        var body = JSON.writeValueAsBytes(new RevertRequest(request.branch(), request.commit(), Part.INFOS, request.choices()));
        return store.send(HttpMethod.POST, trial(StoreClient.path(dataset, "/version/revert")), headers, body);
    }

    /** Examine the request, and find the graphs that the commit changed. */
    private List<String> revertedGraphs(String dataset, RevertRequest request) {
        if (request.ours() != null) {
            throw new VersionException(Code.INVALID, "This service sets the member ours.");
        }
        if (request.commit() == null) {
            throw new VersionException(Code.INVALID, "The request needs the member commit.");
        }
        for (var choice : RevertChoice.of(request.choices())) {
            if (Part.INFOS.stream().anyMatch(choice.graph()::startsWith)) {
                throw new VersionException(Code.INVALID, "A choice for the data also applies to the information about it. Use the name of the data, and not " + choice.graph());
            }
        }
        var commit = store.commit(dataset, request.commit());
        if (!commit.graphs().stream().allMatch(users.forReading(dataset)::canRead)) {
            // A partial revert would look like a complete one.
            throw new VersionException(Code.FORBIDDEN, "The commit contains data that you do not have the permission for.");
        }
        checkCompleteRevert(dataset, commit);
        return commit.graphs();
    }

    /** The user must have the permission for all opposite changes, also if a later commit or a choice makes a part of them unnecessary. */
    private void checkCompleteRevert(String dataset, Commit commit) {
        var access = users.forPreview(dataset);
        if (access.isAll() || commit.parents().isEmpty()) {
            return;
        }
        var opposite = new Changes();
        store.changesSince(dataset, commit.id(), commit.parents().getFirst()).changes().graphs().forEach((name, change) -> {
            var data = Part.of(name).map(Part::model).orElse(name);
            if (data.equals(name)) {
                opposite.graphs().put(name, new GraphChange(change.deletions(), change.additions()));
            } else if (!commit.graphs().contains(data.toString()) && access.operations(data.toString()).size() < Access.Operation.values().length) {
                // The service writes the information after a change of the data. Without such a change, a person wrote it.
                throw Access.denied(name);
            }
        });
        access.check(new RemoteState(store, dataset, commit.id()), opposite);
    }

    private Calculated calculate(String dataset, RevertRequest request, List<String> graphs, Answer trial, Access access) {
        var changes = StoreClient.changes(trial);
        var head = new RemoteState(store, dataset, trial.commit());
        var infos = ModelHeaders.revert(graphs, new RemoteState(store, dataset, request.commit()), head,
                new RemoteState(store, dataset, UUID.fromString(trial.header(VersionHeaders.FROM))), changes, RevertChoice.of(request.choices()));
        changes.graphs().computeIfPresent(WorkflowTexts.GRAPH, (name, change) -> WorkflowTexts.withNewVersions(change));
        if (DatasetTypes.deletesOrigin(head, changes)) {
            throw new VersionException(Code.INVALID, "This commit is the start of the study. You cannot revert it, but you can delete the study.");
        }
        // The service writes the revisions, but a person wrote the header.
        infos.headers().stream().filter(part -> access.operations(part.model().getURI()).size() < Access.Operation.values().length).findFirst().ifPresent(part -> {
            throw Access.denied(part.info());
        });
        return new Calculated(head, changes, infos);
    }

    private Set<Part> mergeInfos(String dataset, Answer trial, Changes changes) {
        var bases = Stream.of(trial.header(VersionHeaders.BASES).split(","))
                .map(id -> new RemoteState(store, dataset, UUID.fromString(id))).toList();
        var theirs = new RemoteState(store, dataset, UUID.fromString(trial.header(VersionHeaders.FROM)));
        var names = trial.header(VersionHeaders.KEPT);
        var kept = names == null ? null : Stream.of(names.split(",")).filter(name -> !name.isEmpty()).map(name -> NodeFactory.createURI(VersionHeaders.decode(name)))
                .collect(Collectors.toSet());
        return ModelHeaders.merge(bases, new RemoteState(store, dataset, trial.commit()), theirs, changes, kept);
    }
}
