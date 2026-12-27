package io.github.arnebdt.cimnemom.nmm.calculation;

import io.github.arnebdt.cimnemom.nmm.access.CalculationKeys;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.Function;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.Result;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.State;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.Status;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Tasks;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
// [impl->dsn~calculations~6]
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
     */
    public record Calculation(UUID id, String dataset, Request request, String version, String author, Instant created, Instant started, Instant ended, String from, UUID commit,
                              String branch, String message, Status status, int change, List<Run> runs) {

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
                    from, commit, nextBranch, message, next, change + 1, all);
        }

        /** The reports of many times are large, and a client asks for the status frequently. */
        private Calculation withoutReports() {
            return new Calculation(id, dataset, request, version, author, created, started, ended, from, commit, branch, message, status, change,
                    runs.stream().map(run -> run.result() == null ? run : new Run(run.id(), run.scenarioTime(), run.status(), run.problem(), run.result().withoutReport())).toList());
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

    private record NewBranch(String from, boolean temporary) {
    }

    private static final Logger LOG = LoggerFactory.getLogger(Calculations.class);
    private static final int MAX_TIMES = 1000;
    /** The entries of all reports in memory. One entry needs less than 1 kB. */
    private static final int MAX_ENTRIES = 200_000;
    private static final int MIN_ENTRIES = 100;
    /** A module can be busy for a moment. */
    private static final int ATTEMPTS = 3;
    /** The requests that stop runs at the same time. */
    private static final int PARALLEL = 20;
    /** The service must end before the platform stops its process. */
    private static final Duration LAST_STOPS = Duration.ofSeconds(5);
    private static final Duration LAST_BRANCHES = Duration.ofSeconds(3);

    private final ModuleClient modules;
    private final StoreClient store;
    private final Users users;
    private final CalculationKeys keys;
    private final Duration timeout;
    private final int maxCalculations;
    /** The keys of the open calculations. They are not in the status, because a client gets the status. */
    private final Map<UUID, String> openKeys = new ConcurrentHashMap<>();
    private final Tasks<Calculation> all = new Tasks<>(calculation -> calculation.status().isDone(), Calculation::size, MAX_ENTRIES);

    Calculations(ModuleClient modules, StoreClient store, Users users, CalculationKeys keys, NmmSettings settings) {
        this.modules = modules;
        this.store = store;
        this.users = users;
        this.keys = keys;
        this.timeout = settings.calculationTimeout();
        this.maxCalculations = settings.maxCalculations();
    }

    /** @param from the name of the branch, or null if the user selected a commit */
    public Calculation start(String dataset, String from, UUID commit, Request request) {
        if (request.scenarioTimes().size() > MAX_TIMES) {
            throw new VersionException(Code.INVALID, "A calculation can have " + MAX_TIMES + " times at most.");
        }
        var module = modules.describe(request.module());
        if (!module.available()) {
            throw new VersionException(Code.NOT_LOADED, "The module " + module.name() + " does not answer.");
        }
        if (!module.functions().contains(request.function())) {
            throw new VersionException(Code.INVALID, "The module " + module.name() + " does not have the function " + request.function() + ".");
        }
        var user = users.current();
        // Outages are not a state of the grid. Thus there is nothing to store in a model.
        var branch = request.function() == Function.POWER_FLOW ? makeBranch(dataset, commit) : null;
        var runs = request.scenarioTimes().stream().map(time -> new Run(UUID.randomUUID(), time, Status.WAITING, null, null)).toList();
        var now = Instant.now();
        var id = Uuid7.create(now);
        var calculation = new Calculation(id, dataset, request, module.version(), user.name(), now, null, null, from == null ? commit.toString() : from,
                commit, branch, message(module, commit, request), Status.WAITING, 0, runs);
        if (!add(calculation)) {
            deleteBranch(calculation);
            throw new VersionException(Code.TOO_MANY, "You have " + maxCalculations + " open calculations. Wait for the end of one, or stop one.");
        }
        var key = keys.create(user, dataset, commit.toString(), branch);
        openKeys.put(id, key);
        if (!isOpen(id)) {
            // The user stopped the calculation at this moment.
            endKey(id);
        }
        try {
            for (var run : runs) {
                if (!isOpen(id)) {
                    break;
                }
                try {
                    modules.start(module.name(), run.id(), new ModuleClient.Request(dataset, commit.toString(), branch, request.authorities(), run.scenarioTime(), request.authority(),
                            request.incomplete(), key, calculation.message(), request.parameters(), request.function()));
                } finally {
                    // The module possibly got the stop before the start.
                    if (!isOpen(id)) {
                        modules.stop(module.name(), run.id());
                    }
                }
            }
        } catch (RuntimeException e) {
            // After a stop, the user does not need this error.
            if (isOpen(id)) {
                remove(calculation);
                throw e;
            }
        }
        Thread.ofVirtual().name("calculation-" + id).start(() -> follow(calculation));
        var newest = all.get(id);
        return newest == null ? calculation.stopped() : newest.withoutReports();
    }

    /** The start of many runs needs some time. The user can stop the calculation before its end. */
    // [impl->dsn~calculations~6]
    private synchronized boolean add(Calculation calculation) {
        long open = all.list().stream().filter(item -> !item.status().isDone() && Objects.equals(item.author(), calculation.author())).count();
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
        if (calculation.branch() == null) {
            return;
        }
        try {
            store.send(HttpMethod.DELETE, StoreClient.path(calculation.dataset(), "/version/branches/" + StoreClient.encode(calculation.branch())), new HttpHeaders(), null).close();
        } catch (RuntimeException e) {
            LOG.info("The branch {} stays: {}", calculation.branch(), e.getMessage());
        }
    }

    /** All facts that a person needs to repeat the calculation. */
    private static String message(ModuleClient.Module module, UUID commit, Request request) {
        var text = request.function().title() + " with " + module.title() + " (" + module.version() + ") for the commit " + commit;
        if (!request.authorities().isEmpty()) {
            text += ", authorities " + String.join(", ", request.authorities());
        }
        var times = request.scenarioTimes();
        if (times.size() > 1) {
            text += ", " + times.size() + " times from " + times.getFirst() + " to " + times.getLast();
        } else if (times.getFirst() != null) {
            text += ", time " + times.getFirst();
        }
        if (request.authority() != null) {
            text += ", result of " + request.authority();
        }
        if (request.incomplete()) {
            text += ", without missing models";
        }
        return request.parameters().isEmpty() ? text : text + ", parameters " + new TreeMap<>(request.parameters()).entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue()).collect(Collectors.joining(", "));
    }

    /** Read the status of all runs until the end. The key of the module is then not valid. */
    private void follow(Calculation calculation) {
        try {
            var threads = calculation.runs().stream().map(run -> Thread.ofVirtual().name("run-" + run.id()).start(() -> follow(calculation, run))).toList();
            for (var thread : threads) {
                thread.join();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            endKey(calculation.id());
        }
        var last = all.get(calculation.id());
        if (last != null && last.status() == Status.FAILED) {
            deleteBranch(calculation);
            all.change(calculation.id(), Calculation::withoutBranch);
        }
    }

    private void follow(Calculation calculation, Run first) {
        var module = calculation.request().module();
        var run = first;
        Instant end = null;
        int failures = 0;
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
                        failures = 0;
                    } catch (HttpClientErrorException.NotFound e) {
                        state = new State(run.id(), Status.FAILED, "The module " + module + " does not know this calculation. Possibly it started again.", run.result());
                    } catch (RestClientException e) {
                        LOG.warn("The module {} does not answer", module, e);
                        if (++failures < ATTEMPTS) {
                            Thread.sleep(Duration.ofSeconds(1));
                            continue;
                        }
                        state = new State(run.id(), Status.FAILED, "The module " + module + " does not answer.", run.result());
                    }
                }
                // Also the reports of one calculation with many times must fit into the memory.
                var result = state.result() == null ? null : state.result().limited(Math.max(MIN_ENTRIES, MAX_ENTRIES / calculation.runs().size()));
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
        return calculation != null && calculation.dataset().equals(dataset) && Objects.equals(calculation.author(), users.current().name());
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
        return own.stream().filter(item -> visible.contains(item.dataset())).map(Summary::of).toList();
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

    private static ExecutorService inParallel(Stream<Runnable> actions) {
        var threads = Executors.newFixedThreadPool(PARALLEL, Thread.ofVirtual().factory());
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
        var open = all.list().stream().filter(calculation -> !calculation.status().isDone()).toList();
        for (var calculation : open) {
            all.change(calculation.id(), Calculation::stopped);
            endKey(calculation.id());
        }
        var stops = inParallel(open.stream().flatMap(this::stopsOf));
        if (!stops.awaitTermination(LAST_STOPS.toMillis(), TimeUnit.MILLISECONDS)) {
            LOG.warn("Not all modules answered. They possibly continue some calculations.");
        }
        inParallel(open.stream().map(calculation -> () -> deleteBranch(calculation))).awaitTermination(LAST_BRANCHES.toMillis(), TimeUnit.MILLISECONDS);
    }
}
