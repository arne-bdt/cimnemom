package io.github.arnebdt.cimnemom.nmm.calculation;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.ServiceClient;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Sends requests to the modules for calculations. The configuration contains their names and addresses. */
// [impl->dsn~calculation-modules~2]
@Component
public class ModuleClient {

    private static final Logger LOG = LoggerFactory.getLogger(ModuleClient.class);

    /** What a module can calculate. */
    public enum Function {
        POWER_FLOW("Power flow"), OUTAGES("Outages (N-1)"), CAPACITY("Capacity for connections"),
        /** Only a workflow uses it. It is one question, and not a calculation. */
        CHECK("Check");

        private final String title;

        Function(String title) {
            this.title = title;
        }

        String title() {
            return title;
        }
    }

    /**
     * The description of a parameter. The web interface makes a form from it.
     *
     * @param advanced true if the usual user does not need it. A module does not need to tell this.
     * @param function the only function that uses the parameter, or null for all functions
     */
    public record Parameter(String name, String title, String description, String group, String type, String initial, List<String> values, Boolean advanced, Function function) {
        public Parameter {
            advanced = advanced != null && advanced;
        }
    }

    /**
     * A limit of a module.
     *
     * @param setting the name of the setting for the administrator, for example powsybl.max-outages
     * @param unit    s for a time, or null for a number
     */
    public record Limit(String setting, long value, @JsonInclude(JsonInclude.Include.NON_NULL) String unit) {
    }

    /**
     * @param available false if the module does not answer. Then the other members are null.
     * @param limits    the limits that have an effect on the results. The list is empty if the module does not tell them.
     */
    public record Module(String name, boolean available, String title, String version, List<Function> functions, List<Parameter> parameters, List<Limit> limits) {
    }

    /** An older module does not tell its functions. Then it has only the power flow. */
    private record Description(String title, String version, List<Function> functions, List<Parameter> parameters, List<Limit> limits) {
    }

    /** The inputs of a calculation. A module gets a key and not the login of the user. */
    record Request(String dataset, String commit, String branch, List<String> authorities, Instant scenarioTime, String authority, boolean incomplete, String key, String message,
                   Map<String, String> parameters, Function function) {
    }

    /** A module does not use STOPPED. The service sets it when the user stops the calculation. */
    public enum Status { WAITING, LOADING, CALCULATING, STORING, DONE, FAILED, STOPPED;
        public boolean isDone() {
            return this == DONE || this == FAILED || this == STOPPED;
        }
    }

    public record Value(String name, String value, String unit) {
    }

    /**
     * A limit that the result violates.
     *
     * @param object           the IRI of the object
     * @param kind             OVERLOAD, HIGH_VOLTAGE or LOW_VOLTAGE. A module can have more kinds.
     * @param percent          the value relative to the limit
     * @param permittedSeconds how long the equipment permits this value, or null
     */
    public record Violation(String object, String name, String kind, double value, double limit, String unit, double percent, Integer permittedSeconds) {
    }

    /**
     * An outage with a problem.
     *
     * @param object         the IRI of the equipment that fails
     * @param kind           LINE, TRANSFORMER or GENERATOR. A module can have more kinds.
     * @param status         SOLVED or NO_SOLUTION
     * @param lostLoad       the load without a supply in MW
     * @param lostGeneration the other generation without a connection in MW
     * @param count          the number of violated limits
     * @param violations     the largest ones
     */
    public record Outage(String object, String name, String kind, String status, double lostLoad, double lostGeneration, int count, List<Violation> violations) {
    }

    /**
     * The free capacity of one place.
     *
     * @param object         the IRI of the voltage level
     * @param nominalVoltage in kV
     * @param capacity       the power of a new connection in MW
     * @param limit          the first limit that more power violates, or null
     * @param reason         why more power is not possible, for example LIMIT or NO_RESERVE
     */
    public record Capacity(String object, String name, double nominalVoltage, double capacity, Violation limit, String reason) {
    }

    /**
     * @param violations null if the module does not examine limits
     * @param outages    null for a different function
     * @param capacities null for a different function
     * @param leftOut    the number of outages or places that this service did not keep, or null if it kept all
     */
    public record Result(boolean converged, List<Value> values, List<Violation> violations, List<Outage> outages, List<Capacity> capacities, Map<String, Long> milliseconds,
                         @JsonInclude(JsonInclude.Include.NON_NULL) Integer leftOut) {

        /** The result without the lists that can be large. */
        Result withoutReport() {
            return outages == null && capacities == null ? this : new Result(converged, values, violations, null, null, milliseconds, leftOut);
        }

        /** Keep only the first entries. The module sends the most important ones first. */
        Result limited(int entries) {
            if (size() <= entries) {
                return this;
            }
            var keptOutages = firstOutages(entries);
            var keptCapacities = first(capacities, entries);
            int absent = length(outages) - length(keptOutages) + length(capacities) - length(keptCapacities);
            return new Result(converged, values, violations, keptOutages, keptCapacities, milliseconds, absent == 0 ? leftOut : Integer.valueOf(absent));
        }

        /** The first outage always stays, because it is the most important one. */
        private List<Outage> firstOutages(int entries) {
            if (outages == null) {
                return null;
            }
            int count = 0;
            for (long sum = 0; count < outages.size(); count++) {
                sum += size(outages.get(count));
                if (sum > entries && count > 0) {
                    break;
                }
            }
            return first(outages, count);
        }

        private static int size(Outage outage) {
            return 1 + outage.violations().size();
        }

        /** The number of all outages with a problem, also of the absent ones. */
        public long allOutages() {
            return all("Outages with a problem", outages);
        }

        /** The number of all places, also of the absent ones. */
        public long allPlaces() {
            return all("Examined places", capacities);
        }

        /** A module does not send each entry of a large report, but its values contain the number of all entries. */
        private long all(String name, List<?> list) {
            long kept = length(list) + (leftOut == null ? 0L : leftOut);
            return list == null ? 0 : values.stream().filter(value -> value.name().equals(name) && value.value().matches("\\d{1,9}")).mapToLong(value -> Long.parseLong(value.value()))
                    .reduce(kept, Math::max);
        }

        private static int length(List<?> list) {
            return list == null ? 0 : list.size();
        }

        private static <T> List<T> first(List<T> list, int entries) {
            return list == null ? null : list.stream().limit(entries).toList();
        }

        /** The number of entries. It tells approximately how much memory the result needs. */
        int size() {
            return length(violations) + (outages == null ? 0 : outages.stream().mapToInt(Result::size).sum())
                    + length(capacities);
        }
    }

    /** @param message the reason for a failure, or the progress */
    record State(UUID id, Status status, String message, Result result) {
    }

    /**
     * A question of a workflow about the data of one commit.
     *
     * @param authorities   the authorities of the data, or an empty list for all
     * @param scenarioTimes the times of the study. The list can be empty.
     * @param key           permits only to read this commit
     */
    // [impl->dsn~workflow-checks~1]
    public record CheckRequest(String dataset, String commit, List<String> authorities, List<Instant> scenarioTimes, Map<String, String> parameters, String key) {
    }

    /**
     * The answer of a module to a question.
     *
     * @param answer the name of one of the answers in the definition of the workflow
     * @param text   more information for persons, or null
     * @param values numbers for persons, or null
     */
    public record Answer(String answer, String text, List<Value> values) {
    }

    /**
     * How a question ended.
     *
     * @param status the status of the answer, or 0 if there is no answer
     * @param answer null without a success
     * @param detail the text of the module about its problem, or null
     */
    public record Reply(Kind kind, int status, Answer answer, String detail) {

        public enum Kind {
            ANSWER,
            /** The status is 400 to 499. */
            REJECTED,
            /** The status is 500 or higher, or nobody can read the answer. */
            ERROR,
            TOO_LATE,
            /** The answer is larger than the setting. */
            TOO_LARGE,
            /** There is no connection, or it ended before the answer. */
            SILENCE
        }

        private static Reply without(Kind kind) {
            return new Reply(kind, 0, null, null);
        }
    }

    private final Map<String, URI> addresses;
    private final Duration statusTimeout;
    private final Duration checkTimeout;
    private final int maxCheckAnswer;
    /** A module that is very slow must not stop the page with the other modules. */
    private final RestClient quick;
    /** An answer about the status can wait for some seconds. */
    private final RestClient patient;
    /** A check has one request, and its answer needs the time of its queries. */
    private final RestClient checker;

    ModuleClient(NmmSettings settings, RestClient.Builder builder) {
        addresses = settings.modules();
        statusTimeout = settings.calculations().statusTimeout();
        checkTimeout = settings.calculations().checkTimeout();
        maxCheckAnswer = Math.toIntExact(settings.calculations().maxCheckAnswer().toBytes());
        var http = new ServiceClient(HttpClient.newBuilder().connectTimeout(settings.calculations().connectTimeout()).proxy(HttpClient.Builder.NO_PROXY));
        quick = client(builder, http, settings.calculations().startTimeout());
        patient = client(builder, http, settings.calculations().statusTimeout());
        checker = client(builder, http, checkTimeout);
    }

    private static RestClient client(RestClient.Builder builder, HttpClient http, Duration timeout) {
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(timeout);
        return builder.clone().requestFactory(factory).build();
    }

    public List<Module> all() {
        // The threads wait for the modules, and thus they must not come from the common threads of Java.
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var found = addresses.keySet().stream().sorted().map(name -> CompletableFuture.supplyAsync(() -> describe(name), threads)).toList();
            return found.stream().map(CompletableFuture::join).toList();
        }
    }

    Module describe(String name) {
        try {
            // The type of the content in the header is not important. A small module often does not send it.
            var body = quick.get().uri(address(name, "/description")).retrieve().body(byte[].class);
            if (body == null) {
                throw new RestClientException("The description is empty.");
            }
            var found = JsonMapper.shared().readValue(body, Description.class);
            var limits = found.limits() == null ? List.<Limit>of() : found.limits();
            limits.stream().filter(limit -> limit.setting().endsWith(".status-wait") && limit.value() >= statusTimeout.toSeconds()).forEach(limit ->
                    LOG.warn("The setting nmm.calculations.status-timeout must be longer than {} of the module {}. Otherwise its calculations can fail.", limit.setting(), name));
            return new Module(name, true, found.title(), found.version(), found.functions() == null ? List.of(Function.POWER_FLOW) : found.functions(), found.parameters(),
                    limits);
        } catch (RestClientException | JacksonException e) {
            LOG.warn("The module {} does not answer, or its description is not correct: {}", name, e.getMessage());
            return new Module(name, false, null, null, null, null, null);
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
            quick.put().uri(address(name, "/calculations/" + id)).body(request).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException e) {
            // 409: the module already has a calculation with this identifier.
            throw new VersionException(e.getStatusCode().value() == 409 ? Code.EXISTS : Code.INVALID, detail(e, "The module rejected the calculation."));
        } catch (RestClientException e) {
            throw new VersionException(Code.NOT_LOADED, "The module " + name + " does not answer.");
        }
    }

    /** @param other the text for an answer without the member detail */
    private static String detail(RestClientResponseException error, String other) {
        return detail(error.getResponseBodyAsByteArray(), other);
    }

    private static String detail(byte[] body, String other) {
        try {
            return JsonMapper.shared().readTree(body).path("detail").asString(other);
        } catch (JacksonException e) {
            return other;
        }
    }

    /** Ask a module one question, and wait for its answer. */
    // [impl->dsn~workflow-checks~1]
    public Reply check(String name, CheckRequest request) {
        var address = address(name, "/checks");
        // Bytes have a known length. A small server, for example that of Python, cannot read a body in parts.
        var body = JsonMapper.shared().writeValueAsBytes(request);
        long start = System.nanoTime();
        try {
            return checker.post().uri(address).contentType(MediaType.APPLICATION_JSON).body(body).exchange((question, response) -> {
                // Without a limit, one module with an error can fill the memory and the database.
                var content = response.getBody().readNBytes(maxCheckAnswer + 1);
                return content.length > maxCheckAnswer ? Reply.without(Reply.Kind.TOO_LARGE) : reply(name, response.getStatusCode(), content);
            });
        } catch (RestClientException e) {
            LOG.warn("The module {} gave no answer: {}", name, e.getMessage());
            return Reply.without(System.nanoTime() - start >= checkTimeout.toNanos() || hasTimeout(e) ? Reply.Kind.TOO_LATE : Reply.Kind.SILENCE);
        }
    }

    /** If the time ends while the client reads the content, the error is only "closed". Thus this alone is not sufficient. */
    private static boolean hasTimeout(Throwable error) {
        for (var cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpTimeoutException && !(cause instanceof HttpConnectTimeoutException)) {
                return true;
            }
        }
        return false;
    }

    /** The header Content-Type is not important, because a check has only one format. */
    private static Reply reply(String name, HttpStatusCode status, byte[] content) {
        if (!status.is2xxSuccessful()) {
            return new Reply(status.is4xxClientError() ? Reply.Kind.REJECTED : Reply.Kind.ERROR, status.value(), null,
                    detail(content, "The module " + name + " answered with the status " + status.value() + "."));
        }
        try {
            var answer = JsonMapper.shared().readValue(content, Answer.class);
            return answer != null && answer.answer() != null ? new Reply(Reply.Kind.ANSWER, status.value(), answer, null)
                    : new Reply(Reply.Kind.ERROR, status.value(), null, "The module " + name + " sent a reply without the member answer.");
        } catch (JacksonException e) {
            return new Reply(Reply.Kind.ERROR, status.value(), null, "The module " + name + " sent a reply that is not correct. It must be a JSON object with the member answer.");
        }
    }

    /** Tell the module that nobody needs the result. If it does not answer, this has no effect. */
    void stop(String name, UUID id) {
        try {
            quick.delete().uri(address(name, "/calculations/" + id)).retrieve().toBodilessEntity();
        } catch (RestClientException | VersionException e) {
            LOG.warn("The module {} did not stop the calculation {}: {}", name, id, e.getMessage());
        }
    }

    /** Test if the module has a run. Without an answer, it is not known. */
    boolean knows(String name, UUID id) {
        try {
            quick.get().uri(address(name, "/calculations/" + id)).retrieve().toBodilessEntity();
            return true;
        } catch (RestClientException e) {
            return false;
        }
    }

    /** Wait some seconds for a new status. */
    State get(String name, UUID id, Status after) {
        return patient.get().uri(address(name, "/calculations/" + id + "?after=" + after)).retrieve().body(State.class);
    }
}
