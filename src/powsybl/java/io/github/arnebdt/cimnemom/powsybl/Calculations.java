package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.commons.PowsyblException;
import com.powsybl.computation.local.LocalComputationManager;
import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.ShuntCompensator;
import com.powsybl.iidm.network.TapChanger;
import com.powsybl.iidm.network.ThreeWindingsTransformer;
import com.powsybl.iidm.network.extensions.ReferenceTerminals;
import com.powsybl.iidm.network.extensions.SlackTerminal;
import com.powsybl.loadflow.LoadFlow;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.loadflow.LoadFlowParameters.VoltageInitMode;
import com.powsybl.loadflow.LoadFlowResult;
import com.powsybl.na.network.impl.Networks;
import com.powsybl.openloadflow.OpenLoadFlowParameters;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.ServiceClient;
import io.github.arnebdt.cimnemom.web.Tasks;
import java.net.http.HttpClient;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

/** Executes the calculations, and keeps their status in memory. */
// [impl->dsn~calculation-module-interface~11]
@Component
class Calculations implements DisposableBean {

    /** An older client sends no function. Then it is a power flow. */
    enum Function { POWER_FLOW, OUTAGES, CAPACITY }

    enum Status { WAITING, LOADING, CALCULATING, STORING, DONE, FAILED;
        boolean isDone() {
            return this == DONE || this == FAILED;
        }
    }

    /**
     * @param commit      the version with the inputs
     * @param branch      the branch for the result. Only a power flow has a result for the model, thus the other functions need no branch.
     * @param authority   the authority of the result, or null if the grid has only one
     * @param incomplete  true if a missing model is not an error
     * @param key         the permission for the requests of this calculation
     */
    record Request(String dataset, String commit, String branch, List<String> authorities, Instant scenarioTime, String authority, boolean incomplete, String key, String message,
                   Map<String, String> parameters, Function function) {

        private boolean isPowerFlow() {
            return function == null || function == Function.POWER_FLOW;
        }
    }

    record Value(String name, String value, String unit) {
    }

    /**
     * @param violations   the violated limits, or null without a solution
     * @param outages      the outages with a problem, or null for a different function
     * @param capacities   the free capacity of each place, or null for a different function
     * @param milliseconds the duration of each step
     */
    record Result(boolean converged, List<Value> values, List<Limits.Violation> violations, List<Outages.Outage> outages, List<Capacities.Capacity> capacities, Map<String, Long> milliseconds) {
        private int size() {
            return (violations == null ? 0 : violations.size()) + (outages == null ? 0 : outages.stream().mapToInt(item -> 1 + item.violations().size()).sum())
                    + (capacities == null ? 0 : capacities.size());
        }
    }

    /** @param message the reason for a failure, or the progress */
    record State(UUID id, Status status, String message, Result result) {
    }

    private static final String VIOLATED = "Violated limits";
    private static final String HIGHEST = "Highest loading";
    /** The other modules use the same names. */
    private static final String MISSED = "Generators that do not reach their voltage";
    private static final String START = "Start values";
    /** The message of OpenLoadFlow if a start value is absent */
    private static final Pattern UNDEFINED = Pattern.compile("Voltage (magnitude |angle )?is undefined for ");
    private static final Logger LOG = LoggerFactory.getLogger(Calculations.class);

    private final PowsyblSettings settings;
    private final WarmNetworks networks;
    private final ExecutorService threads;
    /** The calculations of many cases, for example outages. */
    private final ExecutorService reports;
    private final ExecutorService storage;
    private final SharedThreads cases;
    /** The results that wait for their storage need memory. Thus their number has a limit. */
    private final Semaphore waiting;
    /** The results that wait, for each branch. A branch without an entry has no upload. */
    private final Map<String, List<Waiting>> uploads = new ConcurrentHashMap<>();
    private final HttpClient http = new ServiceClient();
    private final Tasks<State> states;
    private final Semaphore queries;
    private final Map<UUID, Future<?>> running = new ConcurrentHashMap<>();

    Calculations(PowsyblSettings settings) {
        this.settings = settings;
        // The service gets a result immediately, thus old results are not necessary.
        this.states = new Tasks<>(state -> state.status().isDone(), state -> state.result() == null ? 0 : state.result().size(),
                new Tasks.Limits(settings.reportEntries(), settings.kept(), settings.statusWait()));
        this.queries = new Semaphore(settings.queryThreads());
        this.networks = new WarmNetworks(Math.max(settings.networks(), settings.calculations()));
        this.threads = Executors.newFixedThreadPool(settings.calculations(), Thread.ofPlatform().name("calculation-", 0).factory());
        this.reports = Executors.newFixedThreadPool(settings.reports(), Thread.ofPlatform().name("report-", 0).factory());
        this.cases = new SharedThreads(settings.reportThreads(), settings.parallelFrom());
        this.storage = Executors.newFixedThreadPool(settings.uploads(), Thread.ofPlatform().name("storage-", 0).factory());
        this.waiting = new Semaphore(settings.waitingResults());
    }

    @Override
    public void destroy() {
        threads.shutdownNow();
        reports.shutdownNow();
        storage.shutdownNow();
        cases.close();
    }

    State start(UUID id, Request request) {
        if (request.dataset() == null || request.commit() == null || request.key() == null || request.isPowerFlow() && request.branch() == null) {
            throw new VersionException(Code.INVALID, "The members dataset, commit and key are mandatory, and branch for a power flow.");
        }
        var parameters = Parameters.examine(request.parameters() == null ? Map.of() : request.parameters());
        if (request.function() == Function.CAPACITY) {
            Parameters.capacities(parameters);
        }
        var state = new State(id, Status.WAITING, null, null);
        if (!states.add(id, state)) {
            throw new VersionException(Code.EXISTS, "There is already a calculation " + id + ".");
        }
        var task = new FutureTask<Void>(() -> execute(id, request, parameters), null);
        running.put(id, task);
        // A report uses many threads. Thus usually only one report operates at a time, and the next ones have the status WAITING.
        (request.isPowerFlow() ? threads : reports).execute(task);
        return state;
    }

    private boolean isDone(UUID id) {
        var state = states.get(id);
        return state == null || state.status().isDone();
    }

    /** Wait until the calculation has a different status, but not longer than some seconds. */
    State get(UUID id, Status after) {
        var state = states.await(id, known -> known.status() == after);
        if (state == null) {
            throw new VersionException(Code.NOT_FOUND, "There is no calculation " + id + ".");
        }
        return state;
    }

    void stop(UUID id) {
        set(id, Status.FAILED, "The calculation was stopped.", null);
        var task = running.remove(id);
        if (task != null) {
            task.cancel(true);
        }
    }

    /** The end of a calculation is final. */
    private void set(UUID id, Status status, String message, Result result) {
        states.change(id, old -> old.status().isDone() ? old : new State(id, status, message, result));
    }

    /** Between two steps, the calculation can stop. */
    private void next(UUID id, Status status, Result result) {
        set(id, status, null, result);
        if (isDone(id)) {
            throw new CancellationException();
        }
    }

    private void execute(UUID id, Request request, Map<String, String> values) {
        WarmNetworks.Entry entry = null;
        try {
            next(id, Status.LOADING, null);
            var client = NmmClient.forCalculation(http, settings.nmmUrl(), request.dataset(), request.key(), settings.timeout(), queries, settings.queryThreads());
            var service = new NmmNetworks(client);
            var selection = new NmmClient.Selection(request.commit(), request.branch(), request.authorities() == null ? List.of() : request.authorities(), request.scenarioTime(),
                    request.incomplete());
            var parameters = Parameters.of(values);
            var start = System.nanoTime();
            entry = networks.take(service, request.dataset(), selection, needsVoltages(parameters));
            var authority = request.isPowerFlow() ? NmmNetworks.owner(entry.loaded(), request.authority()) : null;
            var times = new LinkedHashMap<String, Long>();
            start = measure(times, "load", start);

            next(id, Status.CALCULATING, null);
            var answer = calculate(entry, parameters, !values.containsKey(Parameters.START));
            start = measure(times, "calculate", start);
            // Without a solution, the voltages of the last step have no meaning.
            var limits = answer.result().isFullyConverged() ? Limits.of(entry.loaded().network()).first(settings.maxViolations()) : null;
            var result = new Result(answer.result().isFullyConverged(), values(answer, limits, entry.loaded().network()), limits == null ? null : limits.violations(), null, null, times);
            if (!answer.result().isFullyConverged()) {
                networks.giveBack(entry);
                entry = null;
                set(id, Status.FAILED, "The power flow has no solution. The service stored no result.", result);
                return;
            }
            if (!request.isPowerFlow()) {
                next(id, Status.CALCULATING, result);
                var report = examine(id, request.function(), entry.loaded().network(), parameters, values, result);
                measure(times, request.function() == Function.OUTAGES ? "outages" : "capacity", start);
                // The analysis changed the network for a moment. Thus the next power flow does not use the result in it.
                entry.setResult(null, null);
                networks.giveBack(entry);
                entry = null;
                set(id, Status.DONE, null, report);
                return;
            }
            // The user sees the values of the result while the service stores it.
            next(id, Status.STORING, result);
            waiting.acquire();
            var stored = false;
            try {
                var document = service.results(entry.loaded(), authority);
                // The document contains the result. Thus the next calculation can use the network.
                networks.giveBack(entry);
                entry = null;
                store(new Waiting(id, client, selection, document, request.message() == null ? "Power flow" : request.message(), result));
                stored = true;
            } finally {
                if (!stored) {
                    waiting.release();
                }
            }
        } catch (Throwable e) {
            fail(id, e);
        } finally {
            running.remove(id);
            if (entry != null) {
                networks.discard();
            }
        }
    }

    /** Calculate many cases of the grid. The result contains only a report. */
    // [impl->dsn~powsybl-outages~5]
    // [impl->dsn~powsybl-capacity~4]
    private Result examine(UUID id, Function function, Network network, LoadFlowParameters parameters, Map<String, String> values, Result base) {
        if (function == Function.OUTAGES) {
            var report = Outages.examine(network, parameters, Parameters.outages(values), new Outages.Size(settings.maxOutages(), settings.maxOutageViolations()), cases, progress(id, "outages"));
            return new Result(true, withBase(report.values(), base, " without an outage"), base.violations(), report.outages(), null, base.milliseconds());
        }
        var report = Capacities.examine(network, parameters, Parameters.capacities(values), settings.places(), cases, progress(id, "places"));
        return new Result(true, withBase(report.values(), base, " without a new connection"), base.violations(), null, report.capacities(), base.milliseconds());
    }

    private static List<Value> withBase(List<Value> values, Result base, String text) {
        var all = new ArrayList<>(values);
        base.values().stream().filter(value -> value.name().equals(START)).forEach(all::add);
        base.values().stream().filter(value -> value.name().equals(VIOLATED) || value.name().equals(HIGHEST)).map(value -> new Value(value.name() + text, value.value(), value.unit())).forEach(all::add);
        return all;
    }

    /** Tells the user how many cases are complete, and stops the calculation if the user does not need it. */
    private Outages.Progress progress(UUID id, String name) {
        var last = new AtomicLong(System.nanoTime());
        return (done, all) -> {
            if (isDone(id)) {
                throw new CancellationException();
            }
            long now = System.nanoTime();
            long before = last.get();
            // Each new message wakes the clients that wait. Thus not each outage has one.
            if (now - before > settings.progressInterval().toNanos() && last.compareAndSet(before, now)) {
                states.change(id, old -> old.status().isDone() ? old : new State(id, old.status(), done + " of " + all + " " + name, old.result()));
            }
        };
    }

    /** A result that the service must store. */
    private record Waiting(UUID id, NmmClient client, NmmClient.Selection selection, byte[] document, String message, Result result) {

        /** Two uploads into one branch at the same time disturb each other, because each one makes a commit. */
        private String place() {
            return client.dataset() + " " + selection.branch();
        }
    }

    /** While an upload operates, the next results of its branch wait. Then they go together into one commit. */
    private void store(Waiting item) {
        uploads.compute(item.place(), (place, list) -> {
            if (list == null) {
                storage.execute(() -> storeAll(place));
                return new ArrayList<>(List.of(item));
            }
            list.add(item);
            return list;
        });
    }

    private void storeAll(String place) {
        while (true) {
            var next = new ArrayList<Waiting>();
            uploads.compute(place, (name, list) -> {
                if (list == null || list.isEmpty()) {
                    return null;
                }
                next.addAll(list);
                return new ArrayList<>();
            });
            if (next.isEmpty()) {
                return;
            }
            try {
                next.removeIf(item -> isDone(item.id()) && release());
                storeTogether(next);
            } finally {
                next.forEach(item -> release());
            }
        }
    }

    private boolean release() {
        waiting.release();
        return true;
    }

    private void storeTogether(List<Waiting> items) {
        if (items.isEmpty()) {
            return;
        }
        var start = System.nanoTime();
        var first = items.getFirst();
        try {
            first.client().send(first.selection(), items.stream().map(Waiting::document).toList(), first.message());
        } catch (Throwable e) {
            var isRejected = e instanceof NmmException answer && answer.status() >= 400 && answer.status() < 500;
            if (items.size() == 1 || !isRejected) {
                items.forEach(item -> fail(item.id(), e));
            } else {
                // The problem of one result must not have an effect on the others.
                items.forEach(item -> storeTogether(List.of(item)));
            }
            return;
        }
        for (var item : items) {
            var times = new LinkedHashMap<>(item.result().milliseconds());
            measure(times, "store", start);
            set(item.id(), Status.DONE, null, new Result(true, item.result().values(), item.result().violations(), null, null, times));
        }
    }

    /** The values stay visible, but the user must see that there is no stored result. */
    private void fail(UUID id, Throwable error) {
        if (isDone(id)) {
            return;
        }
        var state = states.get(id);
        var result = state == null ? null : state.result();
        if (error instanceof NmmException) {
            set(id, Status.FAILED, error.getMessage(), result);
            return;
        }
        LOG.error("Error in the calculation {}", id, error);
        // The messages of PowSyBl name the equipment with the problem. Other messages contain only details of the program.
        set(id, Status.FAILED, error instanceof PowsyblException ? "PowSyBl has an error: " + error.getMessage() : "The module has an internal error. See its log.", result);
    }

    private static long measure(Map<String, Long> times, String step, long start) {
        var now = System.nanoTime();
        times.put(step, (now - start) / 1_000_000);
        return now;
    }

    /** @param isWithoutVoltages true if the user selected the voltages of the data as the start values, but the data does not contain them */
    record Answer(LoadFlowResult result, boolean isWithoutVoltages) {
    }

    /** Test if the voltages in the network have an effect on the result. Then they must come from the data, and not from an earlier calculation. */
    static boolean needsVoltages(LoadFlowParameters parameters) {
        return parameters.getVoltageInitMode() == VoltageInitMode.PREVIOUS_VALUES || OpenLoadFlowParameters.get(parameters).isStartWithFrozenACEmulation();
    }

    /**
     * Calculate the power flow, or use the last result if neither the data nor the parameters changed.
     *
     * <p>Each calculation starts without the last one. OpenLoadFlow 3.0.2 can continue from it with its NetworkCache, but this can give wrong results: the cache ignores some changes,
     * for example the position of a switch. Also with correct data, the last limits of the generators can lead to a different result.
     *
     * @param entry       a new network if the parameters {@linkplain #needsVoltages need the voltages} of the data
     * @param isAutomatic false if the user selected the start values. Then the module always calculates.
     */
    // [impl->dsn~powsybl-networks~3]
    static Answer calculate(WarmNetworks.Entry entry, LoadFlowParameters parameters, boolean isAutomatic) {
        var last = entry.result(parameters);
        if (isAutomatic && last.isPresent()) {
            return new Answer(last.get(), false);
        }
        var network = entry.loaded().network();
        entry.setResult(null, null);
        forgetPositions(network);
        if (!needsVoltages(parameters)) {
            forgetState(network);
        }
        var used = parameters;
        LoadFlowResult result;
        try {
            result = run(network, used);
        } catch (PowsyblException e) {
            if (parameters.getVoltageInitMode() != VoltageInitMode.PREVIOUS_VALUES || !UNDEFINED.matcher(String.valueOf(e.getMessage())).lookingAt()) {
                throw e;
            }
            used = parameters.copy().setVoltageInitMode(VoltageInitMode.DC_VALUES);
            forgetState(network);
            result = run(network, used);
        }
        forgetVoltages(network);
        entry.setResult(result.isFullyConverged() ? result : null, used);
        return new Answer(result, used != parameters);
    }

    /**
     * Remove the results of an earlier calculation, and the voltages and flows of the data. OpenLoadFlow would use the last slack node again, and the slack node has an effect on the
     * result. The export would use the last angle reference if OpenLoadFlow does not write a new one.
     */
    private static void forgetState(Network network) {
        Networks.resetState(network);
        SlackTerminal.reset(network);
        ReferenceTerminals.reset(network);
    }

    /** OpenLoadFlow writes the calculated positions only for the parts that it calculates. The other parts must not show those of an earlier result. */
    private static void forgetPositions(Network network) {
        network.getTwoWindingsTransformerStream().forEach(item -> {
            item.getOptionalRatioTapChanger().ifPresent(TapChanger::unsetSolvedTapPosition);
            item.getOptionalPhaseTapChanger().ifPresent(TapChanger::unsetSolvedTapPosition);
        });
        network.getThreeWindingsTransformerStream().flatMap(ThreeWindingsTransformer::getLegStream).forEach(leg -> {
            leg.getOptionalRatioTapChanger().ifPresent(TapChanger::unsetSolvedTapPosition);
            leg.getOptionalPhaseTapChanger().ifPresent(TapChanger::unsetSolvedTapPosition);
        });
        network.getShuntCompensatorStream().forEach(ShuntCompensator::unsetSolvedSectionCount);
    }

    /**
     * Some nodes have no connection with equipment that can supply a voltage, for example a busbar between open switches. OpenLoadFlow does not know them. They would keep the voltage
     * of the input.
     */
    private static void forgetVoltages(Network network) {
        for (var level : network.getVoltageLevels()) {
            var view = level.getBusBreakerView();
            var known = level.getBusView().getBusStream().flatMap(bus -> view.getBusStreamFromBusViewBusId(bus.getId())).map(Bus::getId).collect(Collectors.toSet());
            view.getBusStream().filter(bus -> !known.contains(bus.getId())).forEach(bus -> bus.setV(Double.NaN).setAngle(Double.NaN));
        }
    }

    private static LoadFlowResult run(Network network, LoadFlowParameters parameters) {
        try {
            return LoadFlow.find("OpenLoadFlow").run(network, network.getVariantManager().getWorkingVariantId(), LocalComputationManager.getDefault(), parameters);
        } catch (CompletionException e) {
            throw e.getCause() instanceof PowsyblException cause ? cause : e;
        }
    }

    private static List<Value> values(Answer answer, Limits.Report limits, Network network) {
        var result = answer.result();
        var values = new ArrayList<Value>();
        // A person needs these values first.
        if (limits != null) {
            values.add(new Value(VIOLATED, String.valueOf(limits.count()), null));
            if (limits.highest() != null) {
                values.add(new Value(HIGHEST, String.valueOf(limits.highest()), "%"));
            }
        }
        for (var part : result.getComponentResults()) {
            if (part.getStatus() == LoadFlowResult.ComponentResult.Status.NO_CALCULATION) {
                continue;
            }
            var name = result.getComponentResults().size() == 1 ? "" : " (part " + (part.getConnectedComponentNum() + 1) + "." + (part.getSynchronousComponentNum() + 1) + ")";
            values.add(new Value("Status" + name, part.getStatusText(), null));
            values.add(new Value("Iterations" + name, String.valueOf(part.getIterationCount()), null));
            number(values, "Distributed active power" + name, part.getDistributedActivePower());
            part.getSlackBusResults().forEach(slack -> number(values, "Imbalance at the slack node " + nameOf(network, slack.getId()) + name, slack.getActivePowerMismatch()));
        }
        long missed = limits == null ? 0 : VoltageTargets.missed(network);
        if (missed > 0) {
            values.add(new Value(MISSED, String.valueOf(missed), null));
        }
        if (answer.isWithoutVoltages()) {
            values.add(new Value(START, "The data does not contain the voltages of all nodes. The calculation started with a DC power flow.", null));
        }
        return values;
    }

    /** A person knows the names of the substation and of the voltage level, and not the identifier of PowSyBl. */
    private static String nameOf(Network network, String id) {
        var bus = network.getBusView().getBus(id);
        if (bus == null) {
            return id;
        }
        return Limits.nameOf(bus.getVoltageLevel());
    }

    private static void number(List<Value> values, String name, double value) {
        if (Double.isFinite(value)) {
            values.add(new Value(name, java.math.BigDecimal.valueOf(value).setScale(3, java.math.RoundingMode.HALF_UP).toPlainString(), "MW"));
        }
    }
}
