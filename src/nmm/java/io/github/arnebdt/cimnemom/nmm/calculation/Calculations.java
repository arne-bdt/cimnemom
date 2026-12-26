package io.github.arnebdt.cimnemom.nmm.calculation;

import io.github.arnebdt.cimnemom.nmm.access.CalculationKeys;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.Result;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.Status;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Starts calculations in the external modules. Each calculation has a temporary branch with its result. Thus the results of two
 * modules do not replace each other, and a user can compare them. The branches and this list are only in memory.
 */
// [impl->dsn~calculations~1]
@Component
public class Calculations {

    /**
     * What a user asks for.
     *
     * @param authorities  the authorities of the inputs, or an empty list for all
     * @param authority    the authority of the result, or null if the grid has only one
     * @param incomplete   true if a missing model is not an error
     * @param parameters   the parameters that are different from the usual values
     */
    public record Request(String module, List<String> authorities, Instant scenarioTime, String authority, boolean incomplete, Map<String, String> parameters) {
    }

    /**
     * @param from    the branch or the commit that the user selected
     * @param commit  the commit with the inputs
     * @param branch  the temporary branch with the result
     * @param message the description of the calculation for the history
     * @param problem the reason for a failure
     */
    public record Calculation(UUID id, String dataset, Request request, String version, String author, Instant created, String from, UUID commit, String branch,
                              String message, Status status, String problem, Result result) {

        private Calculation with(Status status, String problem, Result result) {
            return new Calculation(id, dataset, request, version, author, created, from, commit, branch, message, status, problem, result);
        }
    }

    private record NewBranch(String from, boolean temporary) {
    }

    private static final Logger LOG = LoggerFactory.getLogger(Calculations.class);
    private static final int KEPT = 1000;
    private static final Duration MAX_WAIT = Duration.ofSeconds(20);

    private final ModuleClient modules;
    private final StoreClient store;
    private final Users users;
    private final CalculationKeys keys;
    private final Duration timeout;
    private final Map<UUID, Calculation> all = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Calculation> eldest) {
            return size() > KEPT && eldest.getValue().status().isDone();
        }
    };

    Calculations(ModuleClient modules, StoreClient store, Users users, CalculationKeys keys, NmmSettings settings) {
        this.modules = modules;
        this.store = store;
        this.users = users;
        this.keys = keys;
        this.timeout = settings.calculationTimeout();
    }

    /** @param from the name of the branch, or null if the user selected a commit */
    public Calculation start(String dataset, String from, UUID commit, Request request) {
        var module = modules.describe(request.module());
        if (!module.available()) {
            throw new VersionException(Code.NOT_LOADED, "The module " + module.name() + " does not answer.");
        }
        var user = users.current();
        var id = Uuid7.create(Instant.now());
        var branch = branch(dataset, commit);
        var message = message(module, commit, request);
        var calculation = new Calculation(id, dataset, request, module.version(), user.name(), Instant.now(), from == null ? commit.toString() : from, commit, branch, message,
                Status.WAITING, null, null);
        var key = keys.create(user, dataset, branch);
        try {
            modules.start(module.name(), id, new ModuleClient.Request(dataset, branch, request.authorities(), request.scenarioTime(), request.authority(), request.incomplete(), key, message,
                    request.parameters()));
        } catch (RuntimeException e) {
            keys.end(key);
            throw e;
        }
        put(calculation);
        Thread.ofVirtual().name("calculation-" + id).start(() -> follow(calculation, key));
        return calculation;
    }

    private String branch(String dataset, UUID commit) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        var body = JsonMapper.shared().writeValueAsString(new NewBranch(commit.toString(), true)).getBytes(StandardCharsets.UTF_8);
        try (var answer = store.send(HttpMethod.POST, StoreClient.path(dataset, "/version/branches"), headers, body)) {
            return answer.json(StoreClient.Ref.class).name();
        }
    }

    /** All facts that a person needs to repeat the calculation. */
    private static String message(ModuleClient.Module module, UUID commit, Request request) {
        var text = "Power flow with " + module.title() + " (" + module.version() + ") for the commit " + commit;
        if (request.scenarioTime() != null) {
            text += ", time " + request.scenarioTime();
        }
        if (!request.authorities().isEmpty()) {
            text += ", authorities " + String.join(", ", request.authorities());
        }
        return request.parameters().isEmpty() ? text : text + ", parameters " + new TreeMap<>(request.parameters()).entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue()).collect(Collectors.joining(", "));
    }

    /** Read the status until the end. The key of the module is then not valid. */
    private void follow(Calculation calculation, String key) {
        var end = calculation.created().plus(timeout);
        var last = calculation;
        try {
            while (!last.status().isDone()) {
                if (Instant.now().isAfter(end)) {
                    last = last.with(Status.FAILED, "The calculation needs more time than the limit of the server.", last.result());
                } else {
                    var state = modules.get(calculation.request().module(), calculation.id(), last.status());
                    last = last.with(state.status(), state.message(), state.result());
                }
                put(last);
            }
        } catch (RestClientException e) {
            LOG.warn("The module {} does not answer", calculation.request().module(), e);
            put(last.with(Status.FAILED, "The module " + calculation.request().module() + " does not answer.", last.result()));
        } catch (RuntimeException e) {
            LOG.error("Error in the calculation {}", calculation.id(), e);
            put(last.with(Status.FAILED, "The service has an internal error. See its log.", last.result()));
        } finally {
            keys.end(key);
        }
    }

    private void put(Calculation calculation) {
        synchronized (all) {
            all.put(calculation.id(), calculation);
            all.notifyAll();
        }
    }

    /** The calculations of the user, from new to old. */
    public List<Calculation> list(String dataset) {
        var author = users.current().name();
        synchronized (all) {
            return new ArrayList<>(all.values()).reversed().stream().filter(item -> item.dataset().equals(dataset) && Objects.equals(item.author(), author)).toList();
        }
    }

    /** @param after the status that the client knows, or null. The answer waits some seconds for a different one. */
    public Calculation get(String dataset, UUID id, Status after) {
        var author = users.current().name();
        var end = System.nanoTime() + MAX_WAIT.toNanos();
        synchronized (all) {
            while (true) {
                var found = all.get(id);
                if (found == null || !found.dataset().equals(dataset) || !Objects.equals(found.author(), author)) {
                    throw new VersionException(Code.NOT_FOUND, "There is no calculation " + id + ".");
                }
                var left = (end - System.nanoTime()) / 1_000_000;
                if (found.status() != after || found.status().isDone() || left <= 0) {
                    return found;
                }
                try {
                    all.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return found;
                }
            }
        }
    }
}
