package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.config.EngineLimits;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.study.Datasets;
import io.github.arnebdt.cimnemom.nmm.study.StudyCopy;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationScopes;
import io.github.arnebdt.cimnemom.nmm.workflow.Definition.Trigger;
import io.github.arnebdt.cimnemom.nmm.workflow.RunLog.Run;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What the user of a request can do with runs. */
// [impl->dsn~workflow-interface~5]
// [impl->dsn~workflow-rights~3]
@Component
public class Workflows {

    private static final Set<String> STATUSES = Set.of("QUEUED", "RUNNING", "DONE", "FAILED", "STOPPED");
    private static final String PRIVATE = "Only users who can read all data can read this text.";
    private static final int MAX_KEY = 200;

    /**
     * @param branch null for "main"
     * @param key    a text of the client. The same key gives the same run. Null for no key.
     */
    public record Start(String workflow, String branch, Map<String, JsonNode> inputs, String key) {

        public Start {
            if (key != null && (key.isBlank() || key.length() > MAX_KEY || key.indexOf('\0') >= 0)) {
                throw new VersionException(Code.INVALID, "The member key contains a maximum of " + MAX_KEY + " characters.");
            }
        }
    }

    private final Runs runs;
    private final RunLog log;
    private final Definitions definitions;
    private final WorkflowRights rights;
    private final ValidationScopes scopes;
    private final Users users;
    private final StoreClient store;
    private final Datasets datasets;
    private final StudyCopy copy;
    private final int maximum;
    private final EngineLimits limits;
    private final int eventBatch;

    Workflows(Runs runs, RunLog log, Definitions definitions, WorkflowRights rights, ValidationScopes scopes, Users users, StoreClient store, Datasets datasets,
              StudyCopy copy, NmmSettings settings) {
        this.limits = settings.engine();
        this.eventBatch = settings.events().batch();
        this.rights = rights;
        this.scopes = scopes;
        this.runs = runs;
        this.log = log;
        this.definitions = definitions;
        this.users = users;
        this.store = store;
        this.datasets = datasets;
        this.copy = copy;
        this.maximum = settings.maxWorkflowRuns();
    }

    private Person person() {
        return Person.of(users.current());
    }

    // Start

    /** A request without an answer can come again. Then the server examines nothing, because for example the name of the study is in use now. */
    private Optional<Run> known(String source, String key) {
        return runs.find(source, person(), key).map(id -> get(id, null));
    }

    private Definitions.Found definition(String source, UUID commit, String name, Trigger trigger) {
        var found = definitions.get(source, commit, name);
        var definition = found.definition();
        if (!definition.triggers().contains(trigger)) {
            throw new VersionException(Code.INVALID, trigger == Trigger.MANUAL ? "The workflow " + name + " starts only together with a new study."
                    : "The workflow " + name + " does not start with a new study. It needs the trigger " + trigger + ".");
        }
        return found;
    }

    // [impl->dsn~workflow-start~2]
    public Run start(String dataset, Start request) {
        if (!runs.isAvailable()) {
            // A missing dataset gives the same error as in all other functions.
            store.head(dataset, Selector.MAIN);
        }
        runs.database();
        var known = known(dataset, request.key());
        if (known.isPresent()) {
            return known.get();
        }
        var commit = store.head(dataset, Selector.MAIN);
        var found = definition(dataset, commit, request.workflow(), Trigger.MANUAL);
        var definition = found.definition();
        var type = DatasetType.of(store, dataset);
        if (definition.appliesTo() != type) {
            throw new VersionException(Code.INVALID, "The workflow " + definition.name() + " applies to " + definition.appliesTo().text() + ", but the dataset " + dataset + " is "
                    + type.text() + "." + (type == DatasetType.MASTER_DATA ? " Make a study first." : ""));
        }
        var branch = request.branch() == null ? Selector.MAIN : request.branch();
        if (new Selector(branch, null, null, null).isTemporary()) {
            throw new VersionException(Code.INVALID, "The branch is temporary. Merge it into a different branch first.");
        }
        var head = store.head(dataset, branch);
        requireChange(dataset, definition.steps().stream().map(Definition.Step::task));
        var inputs = definition.values(request.inputs());
        requireReadable(dataset, head, definition, inputs);
        rights.require(dataset, definition, found.hash(), inputs);
        return get(runs.start(new Runs.Start(dataset, branch, dataset, definition, found.hash(), commit, request.key(), person(), inputs, null), maximum), null);
    }

    /**
     * Start a run whose first step makes a study.
     *
     * @param selector the version of the source
     * @param message  the message for the commit, or an empty text
     */
    // [impl->dsn~workflow-start~2]
    // [impl->dsn~study-copy~5]
    public Run startWithStudy(String source, Start request, StudyCopy.Request study, Selector selector, Commit.Info info) {
        runs.database();
        var known = known(source, request.key());
        if (known.isPresent()) {
            return known.get();
        }
        var main = store.head(source, Selector.MAIN);
        var found = definition(source, main, request.workflow(), Trigger.NEW_STUDY);
        var definition = found.definition();
        var inputs = definition.values(request.inputs());
        // The permissions of the study come from its source.
        requireChange(source, definition.steps().stream().map(Definition.Step::task));
        var commit = store.resolve(source, selector);
        requireReadable(source, commit, definition, inputs);
        rights.require(source, definition, found.hash(), inputs);
        // This gives all errors that the request has without a workflow.
        var prepared = copy.prepare(source, selector, commit, study, info.author());
        var name = prepared.study().name();
        datasets.requireFree(name);
        if (runs.isPlanned(name)) {
            throw new VersionException(Code.EXISTS, "A workflow makes the dataset " + name + " now.");
        }
        var values = new CopyTask.Values(study, commit, selector.asOf(), info.author(), info.message().isEmpty() ? StudyCopy.message(source, commit) : info.message());
        return get(runs.start(new Runs.Start(name, Selector.MAIN, source, definition, found.hash(), main, request.key(), person(), inputs, JsonMapper.shared().valueToTree(values)), maximum), null);
    }

    /**
     * The permission of a person to start a workflow: the right EDIT, and some permission to change data of this dataset if the workflow saves
     * results. Without the second part, a user who can only read this dataset occupies it with long calculations.
     */
    // [impl->dsn~workflow-rights~3]
    private void requireChange(String dataset, Stream<String> tasks) {
        if (tasks.anyMatch(Definition::savesData) && !users.canChangeSome(dataset)) {
            throw new VersionException(Code.FORBIDDEN, "This workflow saves results in the dataset " + dataset + ", but you have no permission to change its data.");
        }
    }

    /**
     * The end of a step can tell if there is data of an authority. Thus a person can enter only authorities whose data this person can read. The
     * answer for a hidden authority is the same as for an unknown one.
     */
    // [impl->dsn~workflow-details~2]
    private void requireReadable(String dataset, UUID commit, Definition definition, Map<String, JsonNode> inputs) {
        var entered = definition.steps().stream().flatMap(step -> Stream.of(step.authorities(), step.resultAuthority()).filter(Definition::isInput))
                .flatMap(parameter -> Definition.texts(parameter, inputs).stream()).distinct().toList();
        if (entered.isEmpty() || users.canReadAll(dataset)) {
            return;
        }
        var known = scopes.readable(dataset, commit, users.forReading(dataset)).scopes().stream().flatMap(scope -> scope.mas().stream()).collect(Collectors.toSet());
        entered.stream().filter(authority -> !known.contains(authority)).findFirst().ifPresent(authority -> {
            throw new VersionException(Code.INVALID, "There is no data of " + authority + " that you can read.");
        });
    }

    // Read

    /** The permissions of the user for the runs of one answer. */
    private final class Reader {
        private final Map<String, Boolean> visible = new HashMap<>();
        private final Map<String, Boolean> complete = new HashMap<>();
        private final Map<String, Access> access = new HashMap<>();

        /** Before the copy, only the source decides. After it, the dataset of the run exists. */
        private boolean canSee(Run run) {
            boolean hasDataset = run.dataset().equalsIgnoreCase(run.source()) || run.steps().stream().anyMatch(step -> step.commit() != null)
                    || run.appliesTo() != null && run.steps().stream().noneMatch(step -> step.task().equals(Definition.COPY));
            return canSee(run.source()) && (!hasDataset || canSee(run.dataset()));
        }

        private boolean canSee(String dataset) {
            return visible.computeIfAbsent(dataset, users::canSee);
        }

        private boolean isUser(String name) {
            return Objects.equals(name, users.current().name());
        }

        // [impl->dsn~workflow-details~2]
        private Run show(Run run) {
            boolean canReadAll = complete.computeIfAbsent(run.source(), users::canReadAll);
            var limits = access.computeIfAbsent(run.source(), users::forReading);
            boolean isLocal = users.current().isLocal();
            // The workflow can read data that the person of the run cannot read. Thus this person gets no more details than others.
            return run.with((isOpen, text) -> text == null || isLocal ? text : isOpen || canReadAll ? Users.visible(limits, text) : PRIVATE,
                    canReadAll, canReadAll || isUser(run.starter()), canReadAll && isUser(run.starter()), waitsFor(run));
        }

        private RunLog.Other waitsFor(Run run) {
            return run.history() == null || !run.status().equals("QUEUED") ? null
                    : log.active(run.dataset(), run.branch()).filter(this::canSee).map(other -> new RunLog.Other(other.id(), other.title())).orElse(null);
        }
    }

    public List<Run> list(String dataset, String branch, String status, int limit) {
        if (status != null && !STATUSES.contains(status)) {
            throw new VersionException(Code.INVALID, "This is not the status of a run: " + status + ".");
        }
        var reader = new Reader();
        return log.list(dataset, branch, status, Math.clamp(limit, 1, limits.maxRuns()), reader::canSee).stream().map(reader::show).toList();
    }

    /**
     * The events of all runs in one sequence. Many clients can need the same part of it, thus this does not know the user.
     *
     * @param after the position of the last event that the client knows
     */
    // [impl->dsn~workflow-events~1]
    public RunLog.Events events(long after) {
        return log.events(after, eventBatch);
    }

    /** The events whose runs the present user can see */
    // [impl->dsn~workflow-events~1]
    public List<RunLog.Event> visible(RunLog.Events events) {
        var reader = new Reader();
        return events.events().stream().filter(event -> events.runs().containsKey(event.run()) && reader.canSee(events.runs().get(event.run()))).toList();
    }

    /**
     * Give the new events their positions.
     *
     * @return the newest position
     */
    // [impl->dsn~workflow-events~1]
    public long arrangeEvents() {
        // The database gets many short transactions, and not a long one.
        boolean hasMore;
        do {
            hasMore = runs.arrange(eventBatch);
        } while (hasMore);
        return log.position();
    }

    /** A run that the user cannot see gives the same answer as a run that does not exist. */
    private Run visible(UUID id, long after) {
        var run = log.get(id, after);
        if (!new Reader().canSee(run)) {
            throw Runs.notFound(id);
        }
        return run;
    }

    /** @param after the last entry of the history that the client knows, or null. The answer waits some seconds for a newer one. */
    public Run get(UUID id, Long after) {
        var run = visible(id, after == null ? 0 : after);
        if (after != null && run.isOpen() && run.history().isEmpty()) {
            var end = System.nanoTime() + limits.statusWait().toNanos();
            try {
                while (System.nanoTime() < end && !log.hasNewer(id, after)) {
                    Thread.sleep(limits.requestInterval());
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            run = visible(id, after);
        }
        return new Reader().show(run);
    }

    // Change

    public Run cancel(UUID id) {
        var run = visible(id, 0);
        // The person who started the run can also cancel it after a different person continued it.
        if (!Objects.equals(run.person(), users.current().name()) && !Objects.equals(run.starter(), users.current().name())) {
            users.require(Right.CONFIGURE, "cancel the run of a different person");
        }
        runs.cancel(id, users.current().name());
        return get(id, null);
    }

    public Run resume(UUID id, String from) {
        var run = visible(id, 0);
        requireChange(run.source(), run.steps().stream().map(RunLog.Step::task));
        var content = runs.content(id);
        if (content.definition() != null) {
            rights.require(run.source(), content.definition(), content.hash(), content.inputs());
        }
        runs.resume(id, from, person(), maximum);
        return get(id, null);
    }

    // Deletion of datasets

    /** Without this, a step could make data in a dataset that a different person deletes. */
    public void cancelAll(String dataset) {
        if (runs.isAvailable()) {
            runs.cancelAll(dataset, users.current().name());
        }
    }

    public void forget(String dataset) {
        if (runs.isAvailable()) {
            runs.forget(dataset);
        }
    }

    /**
     * Test if a run of the user made this dataset, and nobody saved data in it. If the copy ends before its commit, the empty dataset does not
     * know who made it. Only the store knows if a different person deleted this dataset, and then made a new one with the same name.
     */
    // [impl->dsn~workflow-interface~5]
    public boolean madeEmpty(String dataset) {
        if (!runs.isAvailable() || runs.copies(dataset, users.current().name()).stream().noneMatch(operation -> store.isMadeBy(dataset, operation))) {
            return false;
        }
        var heads = store.branches(dataset).values().stream().map(StoreClient.Ref::commit).distinct().toList();
        return heads.size() == 1 && store.commit(dataset, heads.getFirst()).parents().isEmpty();
    }
}
