package io.github.arnebdt.cimnemom.nmm.calculation;

import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

/** Sends requests to the modules for calculations. The configuration contains their names and addresses. */
// [impl->dsn~calculation-modules~1]
@Component
public class ModuleClient {

    /** The time for one answer. An answer about the status can wait for some seconds. */
    private static final Duration TIMEOUT = Duration.ofSeconds(40);
    private static final Logger LOG = LoggerFactory.getLogger(ModuleClient.class);

    /** The description of a parameter. The web interface makes a form from it. */
    public record Parameter(String name, String title, String description, String group, String type, String initial, List<String> values, boolean advanced) {
    }

    /** @param available false if the module does not answer. Then the other members are null. */
    public record Module(String name, boolean available, String title, String version, List<Parameter> parameters) {
    }

    private record Description(String title, String version, List<Parameter> parameters) {
    }

    /** The inputs of a calculation. A module gets a key and not the login of the user. */
    record Request(String dataset, String branch, List<String> authorities, Instant scenarioTime, String authority, boolean incomplete, String key, String message,
                   Map<String, String> parameters) {
    }

    public enum Status { WAITING, LOADING, CALCULATING, STORING, DONE, FAILED;
        public boolean isDone() {
            return this == DONE || this == FAILED;
        }
    }

    public record Value(String name, String value, String unit) {
    }

    public record Result(boolean converged, List<Value> values, Map<String, Long> milliseconds) {
    }

    record State(UUID id, Status status, String message, Result result) {
    }

    private final Map<String, URI> addresses;
    private final RestClient client;

    ModuleClient(NmmSettings settings, RestClient.Builder builder) {
        addresses = settings.modules();
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(3))
                .proxy(HttpClient.Builder.NO_PROXY).build());
        factory.setReadTimeout(TIMEOUT);
        client = builder.requestFactory(factory).build();
    }

    public List<Module> all() {
        return addresses.keySet().stream().sorted().parallel().map(this::describe).toList();
    }

    Module describe(String name) {
        try {
            var found = client.get().uri(address(name, "/description")).retrieve().body(Description.class);
            return new Module(name, true, found.title(), found.version(), found.parameters());
        } catch (RestClientException e) {
            LOG.warn("The module {} does not answer: {}", name, e.getMessage());
            return new Module(name, false, null, null, null);
        }
    }

    private URI address(String name, String path) {
        var address = name == null ? null : addresses.get(name);
        if (address == null) {
            throw new VersionException(Code.INVALID, "There is no module " + name + ".");
        }
        return URI.create(address.toString().replaceFirst("/$", "") + path);
    }

    void start(String name, UUID id, Request request) {
        try {
            client.put().uri(address(name, "/calculations/" + id)).body(request).retrieve().toBodilessEntity();
        } catch (RestClientResponseException e) {
            var detail = e.getResponseBodyAs(JsonNode.class);
            throw new VersionException(Code.INVALID, detail == null ? "The module rejected the calculation." : detail.path("detail").asString("The module rejected the calculation."));
        } catch (RestClientException e) {
            throw new VersionException(Code.NOT_LOADED, "The module " + name + " does not answer.");
        }
    }

    /** Wait some seconds for a new status. */
    State get(String name, UUID id, Status after) {
        return client.get().uri(address(name, "/calculations/" + id + "?after=" + after)).retrieve().body(State.class);
    }
}
