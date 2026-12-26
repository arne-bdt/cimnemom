package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.computation.local.LocalComputationManager;
import com.powsybl.iidm.network.Network;
import com.powsybl.loadflow.LoadFlow;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.loadflow.LoadFlowResult;
import com.powsybl.openloadflow.NetworkCache;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

/** Executes the calculations, and keeps their status in memory. */
// [impl->dsn~calculation-module-interface~1]
@Component
class Calculations implements DisposableBean {

    enum Status { WAITING, LOADING, CALCULATING, STORING, DONE, FAILED;
        boolean isDone() {
            return this == DONE || this == FAILED;
        }
    }

    /**
     * @param branch      the branch with the inputs. The result goes into the same branch.
     * @param authority   the authority of the result, or null if the grid has only one
     * @param incomplete  true if a missing model is not an error
     * @param key         the permission for the requests of this calculation
     */
    record Request(String dataset, String branch, List<String> authorities, Instant scenarioTime, String authority, boolean incomplete, String key, String message,
                   Map<String, String> parameters) {
    }

    record Value(String name, String value, String unit) {
    }

    /** @param milliseconds the duration of each step */
    record Result(boolean converged, List<Value> values, Map<String, Long> milliseconds) {
    }

    record State(UUID id, Status status, String message, Result result) {
    }

    private static final Logger LOG = LoggerFactory.getLogger(Calculations.class);
    private static final int KEPT = 1000;
    private static final Duration MAX_WAIT = Duration.ofSeconds(20);

    private final PowsyblSettings settings;
    private final WarmNetworks networks;
    private final ExecutorService threads;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private final Map<UUID, State> states = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, State> eldest) {
            return size() > KEPT && eldest.getValue().status().isDone();
        }
    };

    Calculations(PowsyblSettings settings) {
        this.settings = settings;
        this.networks = new WarmNetworks(settings.networks());
        this.threads = Executors.newFixedThreadPool(settings.calculations(), Thread.ofPlatform().name("calculation-", 0).factory());
    }

    @Override
    public void destroy() {
        threads.shutdownNow();
    }

    State start(UUID id, Request request) {
        if (request.dataset() == null || request.branch() == null || request.key() == null) {
            throw new VersionException(Code.INVALID, "The members dataset, branch and key are mandatory.");
        }
        var parameters = Parameters.examine(request.parameters() == null ? Map.of() : request.parameters());
        var state = new State(id, Status.WAITING, null, null);
        synchronized (states) {
            if (states.putIfAbsent(id, state) != null) {
                throw new VersionException(Code.EXISTS, "There is already a calculation " + id + ".");
            }
        }
        threads.execute(() -> execute(id, request, parameters));
        return state;
    }

    /** Wait until the calculation has a different status, but not longer than some seconds. */
    State get(UUID id, Status after) {
        var end = System.nanoTime() + MAX_WAIT.toNanos();
        synchronized (states) {
            while (true) {
                var state = states.get(id);
                if (state == null) {
                    throw new VersionException(Code.NOT_FOUND, "There is no calculation " + id + ".");
                }
                var left = (end - System.nanoTime()) / 1_000_000;
                if (state.status() != after || state.status().isDone() || left <= 0) {
                    return state;
                }
                try {
                    states.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return state;
                }
            }
        }
    }

    private void set(UUID id, Status status, String message, Result result) {
        synchronized (states) {
            states.put(id, new State(id, status, message, result));
            states.notifyAll();
        }
    }

    private void execute(UUID id, Request request, Map<String, String> values) {
        var times = new LinkedHashMap<String, Long>();
        Result result = null;
        try {
            set(id, Status.LOADING, null, null);
            var client = NmmClient.forCalculation(http, settings.nmmUrl(), request.dataset(), request.key(), settings.timeout());
            var service = new NmmNetworks(client);
            var selection = new NmmClient.Selection(request.branch(), request.authorities() == null ? List.of() : request.authorities(), request.scenarioTime(), request.incomplete());
            var parameters = Parameters.of(values);
            var start = System.nanoTime();
            var entry = networks.take(service, request.dataset(), selection, Parameters.needsLoadDetails(parameters));
            start = measure(times, "load", start);

            set(id, Status.CALCULATING, null, null);
            var answer = calculate(entry, parameters, values);
            start = measure(times, "calculate", start);
            result = new Result(answer.isFullyConverged(), values(answer, entry.loaded().network()), times);
            if (!answer.isFullyConverged()) {
                networks.giveBack(entry);
                set(id, Status.FAILED, "The power flow has no solution. The service stored no result.", result);
                return;
            }
            // The user sees the values of the result while the service stores it.
            set(id, Status.STORING, null, result);
            var loaded = entry.loaded();
            var document = service.results(loaded, request.authority());
            // The document contains the result. Thus the next calculation can use the network.
            networks.giveBack(entry);
            client.send(selection, document, request.message() == null ? "Power flow" : request.message());
            measure(times, "store", start);
            set(id, Status.DONE, null, result);
        } catch (NmmException e) {
            set(id, Status.FAILED, e.getMessage(), result);
        } catch (RuntimeException | Error e) {
            LOG.error("Error in the calculation {}", id, e);
            set(id, Status.FAILED, "PowSyBl has an error: " + e.getMessage(), result);
        }
    }

    private static long measure(Map<String, Long> times, String step, long start) {
        var now = System.nanoTime();
        times.put(step, (now - start) / 1_000_000);
        return now;
    }

    /**
     * OpenLoadFlow continues from the last result in its cache, because this is quicker. It can be too far away. Then start again without it.
     *
     * <p>After a calculation without a solution, the cache of OpenLoadFlow 3.0.2 is not correct: if nothing changes, the next answer is a success.
     * Thus the module deletes it.
     */
    // [impl->dsn~powsybl-networks~1]
    private static LoadFlowResult calculate(WarmNetworks.Entry entry, LoadFlowParameters parameters, Map<String, String> values) {
        var network = entry.loaded().network();
        var last = entry.resultWith(values);
        var result = run(network, parameters);
        if (!result.isFullyConverged()) {
            deleteCache(network);
            if (last != null) {
                result = run(network, parameters);
            }
        } else if (last != null && result.getComponentResults().stream().allMatch(part -> part.getIterationCount() == 0)) {
            // No value of the grid changed. This answer does not contain the balance.
            return last;
        }
        if (result.isFullyConverged()) {
            entry.setResult(result, values);
        } else {
            deleteCache(network);
            entry.setResult(null, null);
        }
        return result;
    }

    private static void deleteCache(Network network) {
        NetworkCache.AC_LF_INSTANCE.findEntry(network).filter(cache -> cache.getValues() != null).ifPresent(cache -> {
            cache.getValues().forEach(NetworkCache.Value::close);
            cache.setValues(null);
        });
    }

    private static LoadFlowResult run(Network network, LoadFlowParameters parameters) {
        return LoadFlow.find("OpenLoadFlow").run(network, network.getVariantManager().getWorkingVariantId(), LocalComputationManager.getDefault(), parameters);
    }

    private static List<Value> values(LoadFlowResult result, Network network) {
        var values = new ArrayList<Value>();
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
        return values;
    }

    /** A person knows the names of the substation and of the voltage level, and not the identifier of PowSyBl. */
    private static String nameOf(Network network, String id) {
        var bus = network.getBusView().getBus(id);
        if (bus == null) {
            return id;
        }
        var level = bus.getVoltageLevel();
        return level.getSubstation().map(substation -> substation.getNameOrId() + ", ").orElse("") + level.getNameOrId();
    }

    private static void number(List<Value> values, String name, double value) {
        if (Double.isFinite(value)) {
            values.add(new Value(name, java.math.BigDecimal.valueOf(value).setScale(3, java.math.RoundingMode.HALF_UP).toPlainString(), "MW"));
        }
    }
}
