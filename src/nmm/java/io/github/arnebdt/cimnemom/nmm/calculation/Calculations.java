package io.github.arnebdt.cimnemom.nmm.calculation;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.CalculationKeys;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.Function;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.Result;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.State;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.Status;
import io.github.arnebdt.cimnemom.nmm.config.CalculationLimits;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Tasks;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Starts calculations in the external modules. Each calculation has a temporary branch with its results. Thus the results of two
 * modules do not replace each other, and a user can compare them. The branches and this list are only in memory.
 *
 * <p>A calculation has one run for each scenario time. The module decides how many runs operate at the same time.
 */
// [impl->dsn~calculations~10]
@Component
public class Calculations implements DisposableBean {

    /**
     * What a user asks for.
     *
     * @param authorities   the authorities of the inputs, or an empty list for all
     * @param scenarioTimes the times. One of them can be null: the grid has no time, or only one.
     * @param authority     the authority of the result, or null if the grid has only one
     * @param incomplete    true if a missing model is not an error
     * @param parameters    the parameters that are different from the usual values
     */
    public record Request(String module, Function function, List<String> authorities, List<Instant> scenarioTimes, String authority, boolean incomplete, Map<String, String> parameters) {
    }

    /**
     * The calculation of one time.
     *
     * @param id      the identifier for the module
     * @param problem the reason for a failure, or the progress
     */
    public record Run(UUID id, Instant scenarioTime, Status status, String problem, Result result) {
    }

    /**
     * @param started when the first run left the status WAITING, or null
     * @param ended   the end of the last run, or null
     * @param from    the branch or the commit that the user selected
     * @param commit  the commit with the inputs
     * @param branch  the temporary branch with the results, or null if there is no result for the model
     * @param message the description of the calculation for the history
     * @param change  the number of changes of the status. A client uses it to wait for the next one.
     * @param workflow the name of the workflow whose permissions the calculation has, or null
     */
    public record Calculation(UUID id, String dataset, Request request, String version, String author, Instant created, Instant started, Instant ended, String from, UUID commit,
                              String branch, String message, Status status, int change, List<Run> runs,
                              @JsonInclude(JsonInclude.Include.NON_NULL) String workflow) {

        /** The end of a run is final. Thus a late answer of the module does not replace the status STOPPED. */
        private Calculation with(Run next) {
            var isLate = runs.stream().anyMatch(run -> run.id().equals(next.id()) && run.status().isDone());
            return isLate ? this : with(branch, runs.stream().map(run -> run.id().equals(next.id()) ? next : run).toList());
        }

        private Calculation withoutBranch() {
            return with(null, runs);
        }

        /** Stop all open runs. A calculation that ended stays the same. */
        private Calculation stopped() {
            return status.isDone() ? this : with(null, runs.stream().map(run -> run.status().isDone() ? run : new Run(run.id(), run.scenarioTime(), Status.STOPPED, null, run.result())).toList());
        }

        private Calculation with(String nextBranch, List<Run> all) {
            var next = together(all);
            var hasStarted = all.stream().anyMatch(run -> run.status() != Status.WAITING && run.status() != Status.STOPPED);
            return new Calculation(id, dataset, request, version, author, created, started == null && hasStarted ? Instant.now() : started, ended == null && next.isDone() ? Instant.now() : ended,
                    from, commit, nextBranch, message, next, change + 1, all, workflow);
        }

        /** The reports of many times are large, and a client asks for the status frequently. */
        private Calculation withoutReports() {
            return new Calculation(id, dataset, request, version, author, created, started, ended, from, commit, branch, message, status, change,
                    runs.stream().map(run -> run.result() == null ? run : new Run(run.id(), run.scenarioTime(), run.status(), run.problem(), run.result().withoutReport())).toList(), workflow);
        }

        private int size() {
            return runs.stream().map(Run::result).filter(Objects::nonNull).mapToInt(ModuleClient.Result::size).sum();
        }

        /** One result is sufficient for a success. */
        private static Status together(List<Run> runs) {
            var all = runs.stream().map(Run::status).distinct().toList();
            return all.contains(Status.STOPPED) ? Status.STOPPED : all.size() == 1 ? all.getFirst() : all.stream().allMatch(Status::isDone) ? Status.DONE : Status.CALCULATING;
        }
    }

    /** How many scenario times have each status. */
    public record Times(int all, int waiting, int active, int done, int failed, int stopped, Instant first, Instant last) {

        private static Times of(List<Run> runs) {
            var counts = runs.stream().collect(Collectors.groupingBy(Run::status, Collectors.summingInt(run -> 1)));
            int waiting = counts.getOrDefault(Status.WAITING, 0);
            int done = counts.getOrDefault(Status.DONE, 0);
            int failed = counts.getOrDefault(Status.FAILED, 0);
            int stopped = counts.getOrDefault(Status.STOPPED, 0);
            return new Times(runs.size(), waiting, runs.size() - waiting - done - failed - stopped, done, failed, stopped, runs.getFirst().scenarioTime(), runs.getLast().scenarioTime());
        }
    }

    /**
     * One line of the overview. Its size does not depend on the number of the times.
     *
     * @param progress     the message of the module during the calculation of one time, or null
     * @param problem      the reason of the first failure, or null
     * @param milliseconds the duration from the start to the end or to this moment. Before the start, it is the time in the queue.
     */
    public record Summary(UUID id, String dataset, String module, Function function, Status status, String progress, String problem, Instant created, Instant started, Instant ended,
                          long milliseconds, List<String> authorities, String from, Times times) {

        private static Summary of(Calculation item) {
            var runs = item.runs();
            var progress = runs.size() == 1 && !item.status().isDone() ? runs.getFirst().problem() : null;
            var problem = runs.stream().filter(run -> run.status() == Status.FAILED).map(Run::problem).filter(Objects::nonNull).findFirst().orElse(null);
            var duration = Duration.between(item.started() == null ? item.created() : item.started(), item.ended() == null ? Instant.now() : item.ended());
            return new Summary(item.id(), item.dataset(), item.request().module(), item.request().function(), item.status(), progress, problem, item.created(), item.started(), item.ended(),
                    duration.toMillis(), item.request().authorities(), item.from(), Times.of(runs));
        }
    }

    /**
     * What a different process needs to end a calculation.
     *
     * @param branch the temporary branch, or null
     * @param runs   the identifiers for the module
     */
    public record Traces(UUID calculation, String module, String branch, List<UUID> runs) {
    }

    /** Keeps the identifiers before the module gets its first request. */
    public interface Keeper {
        void keep(Traces traces) throws InterruptedException;
    }

    /** What a failure tells about its cause. */
    public enum Sign {
        /** All programs operated. */
        NONE,
        /** The module, the store or this service stopped or gave an error during the calculation. A repetition can help. */
        STOP,
        /** The module does not answer. */
        SILENCE
    }

    /** The end of a calculation for a workflow. */
    public record End(Calculation calculation, Sign sign) {
    }

    private record NewBranch(String from, boolean temporary) {
    }

    /** Collects the signs of the parallel runs of one calculation. */
    private static final class Signs {
        private final Duration patience;
        private final boolean isOfWorkflow;
        private volatile Sign sign = Sign.NONE;

        /** @param patience how long a module can give no answer */
        private Signs(Duration patience, boolean isOfWorkflow) {
            this.patience = patience;
            this.isOfWorkflow = isOfWorkflow;
        }

        private boolean isTooLong(Instant first) {
            return Instant.now().isAfter(first.plus(patience));
        }
    }

    private static final Logger LOG = LoggerFactory.getLogger(Calculations.class);
    /** The time between two attempts, if a module gives no answer. */
    private static final Duration PAUSE = Duration.ofSeconds(1);

    private final ModuleClient modules;
    private final StoreClient store;
    private final SavingImports imports;
    private final Users users;
    private final CalculationKeys keys;
    private final Duration timeout;
    private final CalculationLimits limits;
    private final int maxCalculations;
    /** The entries of all reports in memory. One entry needs less than 1 kB. */
    private final int maxEntries;
    private final DatasetTypes types;
    /** The keys of the open calculations. They are not in the status, because a client gets the status. */
    private final Map<UUID, String> openKeys = new ConcurrentHashMap<>();
    /** The open calculations of workflows. The limit of the user does not apply to them. */
    private final Set<UUID> ofWorkflows = ConcurrentHashMap.newKeySet();
    private final Tasks<Calculation> all;

    Calculations(ModuleClient modules, StoreClient store, Users users, CalculationKeys keys, NmmSettings settings, SavingImports imports, DatasetTypes types) {
        this.types = types;
        this.imports = imports;
        this.modules = modules;
        this.store = store;
        this.users = users;
        this.keys = keys;
        this.timeout = settings.calculationTimeout();
        this.limits = settings.calculations();
        this.maxCalculations = settings.maxCalculations();
        this.maxEntries = settings.calculationEntries();
        this.all = new Tasks<>(calculation -> calculation.status().isDone(), Calculation::size,
                new Tasks.Limits(maxEntries, limits.kept(), limits.statusWait()));
    }

    /** Give an error for a dataset without operating data. All its times are the same, thus the error of a module would not tell the reason. */
    // [impl->dsn~master-data-reads~1]
    public void requireOperatingData(String dataset) {
        if (types.hasNoTimes(dataset)) {
            throw new VersionException(Code.INVALID, "Master data contains no operating data, for example load and generation. Make a study, and calculate there.");
        }
    }

    /** @param from the name of the branch, or null if the user selected a commit */
    public Calculation start(String dataset, String from, UUID commit, Request request) {
        if (request.function() == Function.CHECK) {
            throw new VersionException(Code.INVALID, "A check is a step of a workflow, and not a calculation.");
        }
        var module = modules.describe(request.module());
        if (!module.available()) {
            throw new VersionException(Code.NOT_LOADED, "The module " + module.name() + " does not answer.");
        }
        var calculation = prepare(dataset, from, commit, request, module, "");
        if (!add(calculation)) {
            deleteBranch(calculation);
            throw new VersionException(Code.TOO_MANY, "You have " + maxCalculations + " open calculations. Wait for the end of one, or stop one.");
        }
        try {
            send(calculation, makeKey(calculation), modules::start);
        } catch (RuntimeException e) {
            // After a stop, the user does not need this error.
            if (isOpen(calculation.id())) {
                remove(calculation);
                throw e;
            }
        }
        Thread.ofVirtual().name("calculation-" + calculation.id()).start(() -> follow(calculation, new Signs(limits.userWait(), false), () -> { }));
        var newest = all.get(calculation.id());
        return newest == null ? calculation.stopped() : newest.withoutReports();
    }

    private interface Starter {
        void start(String module, UUID id, ModuleClient.Request request);
    }

    /** Send all runs to the module. The user can stop the calculation during this. */
    private void send(Calculation calculation, String key, Starter starter) {
        var request = calculation.request();
        for (var run : calculation.runs()) {
            if (!isOpen(calculation.id())) {
                break;
            }
            try {
                starter.start(request.module(), run.id(), new ModuleClient.Request(calculation.dataset(), calculation.commit().toString(), calculation.branch(), request.authorities(),
                        run.scenarioTime(), request.authority(), request.incomplete(), key, calculation.message(), request.parameters(), request.function()));
            } finally {
                // The module possibly got the stop before the start.
                if (!isOpen(calculation.id())) {
                    modules.stop(request.module(), run.id());
                }
            }
        }
    }

    /** Make the identifiers and the branch. The module does not know the calculation now. */
    private Calculation prepare(String dataset, String from, UUID commit, Request request, ModuleClient.Module module, String note) {
        requireOperatingData(dataset);
        if (request.scenarioTimes().size() > limits.maxTimes()) {
            throw new VersionException(Code.INVALID, "A calculation can have " + limits.maxTimes() + " times at most. An administrator can increase the setting nmm.calculations.max-times.");
        }
        if (!module.functions().contains(request.function())) {
            throw new VersionException(Code.INVALID, "The module " + module.name() + " does not have the function " + request.function() + ".");
        }
        // The result tells the commit, and it can stay longer than an unsaved import.
        imports.requireSaved(commit);
        var user = users.current();
        // Outages are not a state of the grid. Thus there is nothing to store in a model.
        var branch = request.function() == Function.POWER_FLOW ? makeBranch(dataset, commit) : null;
        var runs = request.scenarioTimes().stream().map(time -> new Run(UUID.randomUUID(), time, Status.WAITING, null, null)).toList();
        var now = Instant.now();
        return new Calculation(Uuid7.create(now), dataset, request, module.version(), user.name(), now, null, null, from == null ? commit.toString() : from,
                commit, branch, message(module, commit, request, note), Status.WAITING, 0, runs, user.workflow());
    }

    private String makeKey(Calculation calculation) {
        var key = keys.create(users.current(), calculation.dataset(), calculation.commit().toString(), calculation.branch());
        openKeys.put(calculation.id(), key);
        if (!isOpen(calculation.id())) {
            // The user stopped the calculation at this moment.
            endKey(calculation.id());
        }
        return key;
    }

    // Calculations of workflows

    /**
     * Calculate for a workflow, and wait for the end. A short stop of the module is no error. The temporary branch stays if one of the
     * times has a result.
     *
     * @param note   the start of the message for the commits
     * @param keeper gets the identifiers before the module knows the calculation
     * @param complete gets the number of scenario times that ended, after each change
     */
    // [impl->dsn~calculations~10]
    // [impl->dsn~workflow-tasks~3]
    public End execute(String dataset, String from, UUID commit, Request request, String note, Keeper keeper, IntConsumer complete) throws InterruptedException {
        var module = await(request.module());
        var calculation = prepare(dataset, from, commit, request, module, note);
        var isStarted = false;
        try {
            keeper.keep(new Traces(calculation.id(), request.module(), calculation.branch(), calculation.runs().stream().map(Run::id).toList()));
            ofWorkflows.add(calculation.id());
            all.add(calculation.id(), calculation);
            var signs = new Signs(limits.workflowWait(), true);
            var key = makeKey(calculation);
            send(calculation, key, (name, id, content) -> startPatiently(name, id, content, calculation.id()));
            var before = new AtomicInteger();
            follow(calculation, signs, () -> {
                var now = all.get(calculation.id());
                int ended = now == null ? 0 : (int) now.runs().stream().filter(run -> run.status().isDone()).count();
                if (ended > before.getAndSet(ended)) {
                    complete.accept(ended);
                }
            });
            if (Thread.interrupted()) {
                throw new InterruptedException();
            }
            isStarted = true;
            var last = all.get(calculation.id());
            // Without an entry, a user deleted it.
            return new End(last == null ? calculation.stopped() : last, signs.sign);
        } finally {
            ofWorkflows.remove(calculation.id());
            if (!isStarted) {
                discard(calculation);
            }
        }
    }

    /** Stop everything, also in a thread that somebody interrupted. The HTTP client does not send a request in such a thread. */
    private void discard(Calculation calculation) {
        Thread.ofVirtual().name("discard-" + calculation.id()).start(() -> {
            if (all.get(calculation.id()) == null) {
                deleteBranch(calculation);
            } else {
                remove(calculation);
            }
        });
    }

    private ModuleClient.Module await(String name) throws InterruptedException {
        var end = Instant.now().plus(limits.workflowWait());
        while (true) {
            var module = modules.describe(name);
            if (module.available()) {
                return module;
            }
            if (Instant.now().isAfter(end)) {
                throw new VersionException(Code.NOT_LOADED, "The module " + name + " does not answer.");
            }
            Thread.sleep(PAUSE);
        }
    }

    private void startPatiently(String module, UUID run, ModuleClient.Request request, UUID calculation) {
        var end = Instant.now().plus(limits.workflowWait());
        for (boolean isRepeated = false; ; isRepeated = true) {
            try {
                modules.start(module, run, request);
                return;
            } catch (VersionException e) {
                if (isRepeated && e.code() == Code.EXISTS) {
                    // Only this service knows the identifier. Thus the module did an earlier request late, for example after an interruption.
                    return;
                }
                if (e.code() != Code.NOT_LOADED || Instant.now().isAfter(end) || !isOpen(calculation)) {
                    throw e;
                }
            }
            LockSupport.parkNanos(PAUSE.toNanos());
            if (Thread.currentThread().isInterrupted()) {
                throw new VersionException(Code.NOT_LOADED, "The calculation stopped before its start.");
            }
            if (modules.knows(module, run)) {
                // The module got the request, but its answer got lost.
                return;
            }
        }
    }

    /** Nobody needs the temporary branch now. The entry stays, because its reports are only here. */
    public void deleteBranch(UUID id) {
        var before = all.get(id);
        if (before != null) {
            all.change(id, Calculation::withoutBranch);
            deleteBranch(before);
        }
    }

    /**
     * Stop a calculation of a different process, or of an attempt that ended. It has one try, and an error has no effect.
     *
     * @param traces the identifiers from the start
     */
    // [impl->dsn~workflow-cancel~2]
    public void clean(String dataset, Traces traces) {
        endKey(traces.calculation());
        var known = all.get(traces.calculation());
        if (known != null && known.status().isDone()) {
            // The module knows no open run. The entry with the reports stays.
            deleteBranch(known.id());
            return;
        }
        if (known != null) {
            stop(known);
            return;
        }
        deleteBranch(dataset, traces.branch());
        inParallel(traces.runs().stream().map(run -> () -> modules.stop(traces.module(), run)));
    }

    /** The start of many runs needs some time. The user can stop the calculation before its end. */
    // [impl->dsn~calculations~10]
    private synchronized boolean add(Calculation calculation) {
        long open = all.list().stream().filter(item -> !item.status().isDone() && !ofWorkflows.contains(item.id()) && Objects.equals(item.author(), calculation.author())).count();
        return open < maxCalculations && all.add(calculation.id(), calculation);
    }

    /** Without the calculation, the user discarded it. */
    private boolean isOpen(UUID id) {
        var calculation = all.get(id);
        return calculation != null && !calculation.status().isDone();
    }

    private void endKey(UUID id) {
        var key = openKeys.remove(id);
        if (key != null) {
            keys.end(key);
        }
    }

    private String makeBranch(String dataset, UUID commit) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        var body = JsonMapper.shared().writeValueAsString(new NewBranch(commit.toString(), true)).getBytes(StandardCharsets.UTF_8);
        try (var answer = store.send(HttpMethod.POST, StoreClient.path(dataset, "/version/branches"), headers, body)) {
            return answer.json(StoreClient.Ref.class).name();
        }
    }

    /** If this is not possible, the store deletes the branch after some hours without use. */
    private void deleteBranch(Calculation calculation) {
        deleteBranch(calculation.dataset(), calculation.branch());
    }

    private void deleteBranch(String dataset, String branch) {
        if (branch == null) {
            return;
        }
        try {
            store.send(HttpMethod.DELETE, StoreClient.path(dataset, "/version/branches/" + StoreClient.encode(branch)), new HttpHeaders(), null).close();
        } catch (RuntimeException e) {
            LOG.info("The branch {} stays: {}", branch, e.getMessage());
        }
    }

    /** The store stopped if a temporary branch disappeared. If the store gives no answer, this is also a sign. */
    private boolean isBranchLost(Calculation calculation) {
        if (calculation.branch() == null) {
            return false;
        }
        try {
            store.head(calculation.dataset(), calculation.branch());
            return false;
        } catch (RuntimeException e) {
            return true;
        }
    }

    /**
     * All facts that a person needs to repeat the calculation. Each reader of the dataset can read this text. Thus it does not contain the
     * authorities and the parameters of a workflow, because a person possibly entered them. The run contains them.
     *
     * @param note the start of the message for a workflow, or an empty text
     */
    // [impl->dsn~workflow-details~2]
    private static String message(ModuleClient.Module module, UUID commit, Request request, String note) {
        var isOfWorkflow = !note.isEmpty();
        var text = note + request.function().title() + " with " + module.title() + " (" + module.version() + ") for the commit " + commit;
        if (!isOfWorkflow && !request.authorities().isEmpty()) {
            text += ", authorities " + String.join(", ", request.authorities());
        }
        var times = request.scenarioTimes();
        if (times.size() > 1) {
            text += ", " + times.size() + " times from " + times.getFirst() + " to " + times.getLast();
        } else if (times.getFirst() != null) {
            text += ", time " + times.getFirst();
        }
        if (!isOfWorkflow && request.authority() != null) {
            text += ", result of " + request.authority();
        }
        if (request.incomplete()) {
            text += ", without missing models";
        }
        return isOfWorkflow || request.parameters().isEmpty() ? text : text + ", parameters " + new TreeMap<>(request.parameters()).entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue()).collect(Collectors.joining(", "));
    }

    /**
     * Read the status of all runs until the end. The key of the module is then not valid.
     *
     * @param look this thread does it regularly until the end
     */
    private void follow(Calculation calculation, Signs signs, Runnable look) {
        try {
            var threads = calculation.runs().stream().map(run -> Thread.ofVirtual().name("run-" + run.id()).start(() -> follow(calculation, run, signs))).toList();
            var last = System.nanoTime();
            for (var thread : threads) {
                boolean isEnd;
                do {
                    isEnd = thread.join(PAUSE);
                    // Many runs can end one after the other in less than this time. Then no wait is complete.
                    if (System.nanoTime() - last >= PAUSE.toNanos()) {
                        look.run();
                        last = System.nanoTime();
                    }
                } while (!isEnd);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            var key = openKeys.get(calculation.id());
            if (key != null && keys.hasError(key)) {
                signs.sign = Sign.STOP;
            }
            endKey(calculation.id());
        }
        var last = all.get(calculation.id());
        if (last != null && signs.isOfWorkflow && last.runs().stream().anyMatch(run -> run.status() == Status.FAILED) && isBranchLost(last)) {
            signs.sign = Sign.STOP;
        }
        if (last != null && last.status() == Status.FAILED) {
            deleteBranch(calculation);
            all.change(calculation.id(), Calculation::withoutBranch);
        }
    }

    private void follow(Calculation calculation, Run first, Signs signs) {
        var module = calculation.request().module();
        var run = first;
        Instant end = null;
        Instant firstFailure = null;
        try {
            while (!run.status().isDone() && isOpen(calculation.id())) {
                if (end == null && run.status() != Status.WAITING) {
                    end = Instant.now().plus(timeout);
                }
                State state;
                if (end != null && Instant.now().isAfter(end)) {
                    modules.stop(module, run.id());
                    state = new State(run.id(), Status.FAILED, "The calculation needs more time than the limit of the server.", run.result());
                } else {
                    try {
                        state = modules.get(module, run.id(), run.status());
                        firstFailure = null;
                    } catch (HttpClientErrorException.NotFound e) {
                        signs.sign = Sign.STOP;
                        state = new State(run.id(), Status.FAILED, "The module " + module + " does not know this calculation. Possibly it started again.", run.result());
                    } catch (RestClientException e) {
                        LOG.warn("The module {} does not answer", module, e);
                        firstFailure = firstFailure == null ? Instant.now() : firstFailure;
                        if (!signs.isTooLong(firstFailure)) {
                            Thread.sleep(PAUSE);
                            continue;
                        }
                        signs.sign = signs.sign == Sign.NONE ? Sign.SILENCE : signs.sign;
                        state = new State(run.id(), Status.FAILED, "The module " + module + " does not answer.", run.result());
                    }
                }
                // Also the reports of one calculation with many times must fit into the memory.
                var result = state.result() == null ? null : state.result().limited(Math.max(1, maxEntries / calculation.runs().size()));
                run = new Run(run.id(), run.scenarioTime(), state.status(), state.message(), result);
                var next = run;
                all.change(calculation.id(), old -> old.with(next));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            LOG.error("Error in the calculation {}", calculation.id(), e);
            var failed = new Run(run.id(), run.scenarioTime(), Status.FAILED, "The service has an internal error. See its log.", run.result());
            all.change(calculation.id(), old -> old.with(failed));
        }
    }

    /** The calculations of the user, from new to old. They do not contain the reports. */
    public List<Calculation> list(String dataset) {
        return all.list().stream().filter(item -> isOwn(item, dataset)).map(Calculation::withoutReports).toList();
    }

    private boolean isOwn(Calculation calculation, String dataset) {
        return calculation != null && calculation.dataset().equals(dataset) && Objects.equals(calculation.author(), users.current().name()) && canRead(calculation);
    }

    /** A workflow can read data that the person who started it cannot read. */
    // [impl->dsn~workflow-details~2]
    private boolean canRead(Calculation calculation) {
        return calculation.workflow() == null || users.canReadAll(calculation.dataset());
    }

    private Calculation own(String dataset, UUID id) {
        var found = all.get(id);
        if (!isOwn(found, dataset)) {
            throw new VersionException(Code.NOT_FOUND, "There is no calculation " + id + ".");
        }
        return found;
    }

    /** @param after the last change that the client knows, or null. The answer waits some seconds for a different one. */
    public Calculation get(String dataset, UUID id, Integer after) {
        own(dataset, id);
        var found = all.await(id, status -> Objects.equals(status.change(), after));
        var newest = found == null ? own(dataset, id) : found;
        return newest.status().isDone() ? newest : newest.withoutReports();
    }

    /** The calculations of the user in all datasets, from new to old. */
    public List<Summary> overview() {
        var author = users.current().name();
        var own = all.list().stream().filter(item -> Objects.equals(item.author(), author)).toList();
        var visible = own.stream().map(Calculation::dataset).distinct().filter(users::canSee).collect(Collectors.toSet());
        return own.stream().filter(item -> visible.contains(item.dataset()) && canRead(item)).map(Summary::of).toList();
    }

    /** Stop the calculation, and keep its entry. If it ended, this has no effect. */
    public Calculation stop(String dataset, UUID id) {
        stop(own(dataset, id));
        return own(dataset, id).withoutReports();
    }

    /** The user does not wait for the module, because it possibly does not answer. */
    private void stop(Calculation calculation) {
        var last = all.change(calculation.id(), Calculation::stopped);
        if (last != null && last.status() == Status.STOPPED && !calculation.status().isDone()) {
            endKey(calculation.id());
            deleteBranch(calculation);
            inParallel(stopsOf(calculation));
        }
    }

    private Stream<Runnable> stopsOf(Calculation calculation) {
        return calculation.runs().stream().filter(run -> !run.status().isDone()).map(run -> () -> modules.stop(calculation.request().module(), run.id()));
    }

    private ExecutorService inParallel(Stream<Runnable> actions) {
        var threads = Executors.newFixedThreadPool(limits.parallelStops(), Thread.ofVirtual().factory());
        actions.forEach(threads::execute);
        threads.shutdown();
        return threads;
    }

    /** Stop the calculation, and delete its entry and its results. */
    public void delete(String dataset, UUID id) {
        remove(own(dataset, id));
    }

    private void remove(Calculation calculation) {
        stop(calculation);
        var last = all.remove(calculation.id());
        if (last != null) {
            deleteBranch(last);
        }
    }

    /** Nobody can use the calculations of a deleted dataset. */
    public void forget(String dataset) {
        all.list().stream().filter(calculation -> calculation.dataset().equalsIgnoreCase(dataset)).forEach(this::remove);
    }

    /** Without this, a module continues a long calculation that has no receiver, and other users wait for it. */
    @Override
    public void destroy() throws InterruptedException {
        // The service must end before the platform stops its process.
        var end = System.nanoTime() + limits.stopTime().toNanos();
        var open = all.list().stream().filter(calculation -> !calculation.status().isDone()).toList();
        for (var calculation : open) {
            all.change(calculation.id(), Calculation::stopped);
            endKey(calculation.id());
        }
        var stops = inParallel(open.stream().flatMap(this::stopsOf));
        // The branches need the other part of the time.
        if (!stops.awaitTermination(limits.stopTime().toNanos() / 8 * 5, TimeUnit.NANOSECONDS)) {
            LOG.warn("Not all modules answered. They possibly continue some calculations.");
        }
        inParallel(open.stream().map(calculation -> () -> deleteBranch(calculation))).awaitTermination(end - System.nanoTime(), TimeUnit.NANOSECONDS);
    }
}
