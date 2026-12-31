package io.github.arnebdt.cimnemom.nmm;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Trigger;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Report;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Status;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.web.ServiceClient;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The behavior of the service if the store is slow or gives errors. A proxy between the two services makes these situations. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm", "nmm.validation-threads=1",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = StoreFailureTest.Proxy.class)
class StoreFailureTest extends GridTestBase {

    private static final String JSON = "application/json";
    private static final String SHAPES = """
            @prefix sh: <http://www.w3.org/ns/shacl#> . @prefix cim: <http://iec.ch/TC57/CIM100#> . @prefix : <http://example.org/> .
            :Breaker a sh:NodeShape ; sh:targetClass cim:Breaker ; sh:property :Name .
            :Name a sh:PropertyShape ; sh:path cim:IdentifiedObject.name ; sh:pattern "^good" ; sh:message "The name is bad." .
            """;

    /** Answers a request instead of the store. */
    private interface Failure {
        /** @return false if the store must answer */
        boolean answer(HttpExchange exchange, String path) throws Exception;
    }

    private static final Failure NONE = (exchange, path) -> false;
    private static final HttpClient HTTP = new ServiceClient();
    private static volatile Failure failure = NONE;

    @Autowired
    private ValidationLog log;
    @Autowired
    private ConfigurableApplicationContext context;

    /** This runs after the settings of the base class. Thus the address of the proxy replaces the address of the store. */
    static final class Proxy implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override
        public void initialize(ConfigurableApplicationContext context) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("proxy", Map.of("nmm.store-url", "http://localhost:" + startProxy())));
        }
    }

    private static int startProxy() {
        HttpServer server;
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> {
            try {
                if (!failure.answer(exchange, exchange.getRequestMethod() + " " + exchange.getRequestURI())) {
                    forward(exchange);
                }
                // After an exception, the server breaks the connection. Then the end of the answer is absent.
                exchange.close();
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException(e);
            }
        });
        server.start();
        return server.getAddress().getPort();
    }

    private static void forward(HttpExchange exchange) throws Exception {
        var response = pass(exchange);
        response.headers().map().forEach((name, values) -> {
            if (!List.of("content-length", "transfer-encoding", "connection", "date").contains(name)) {
                values.forEach(value -> exchange.getResponseHeaders().add(name, value));
            }
        });
        send(exchange, response.statusCode(), response.body());
    }

    /** The store gets the request, but the service does not get the answer. */
    private static HttpResponse<byte[]> pass(HttpExchange exchange) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + storePort() + exchange.getRequestURI()))
                .method(exchange.getRequestMethod(), HttpRequest.BodyPublishers.ofByteArray(exchange.getRequestBody().readAllBytes()));
        exchange.getRequestHeaders().forEach((name, values) -> {
            if (!List.of("host", "connection", "content-length", "transfer-encoding", "expect", "upgrade", "http2-settings").contains(name.toLowerCase(java.util.Locale.ROOT))) {
                values.forEach(value -> request.header(name, value));
            }
        });
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static void send(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        exchange.getResponseBody().write(body);
    }

    private static boolean send(HttpExchange exchange, int status, String type, String body) throws IOException {
        exchange.getRequestBody().readAllBytes();
        exchange.getResponseHeaders().add("Content-Type", type);
        send(exchange, status, body.getBytes(StandardCharsets.UTF_8));
        return true;
    }

    @AfterEach
    void repair() {
        failure = NONE;
    }

    private static JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return JsonMapper.shared().readTree(response.body());
    }

    private void rules(String triggers) throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
        assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:names"), SHAPES, "Content-Type", TURTLE).statusCode()).isEqualTo(201);
        json(send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"names\",\"shapes\":[\"names\"]," + triggers + "}]}", "Content-Type", JSON));
    }

    /** @return the new commit */
    private String rename(String branch, String name) throws Exception {
        var response = tryRename(branch, name);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return id(response);
    }

    private HttpResponse<String> tryRename(String branch, String name) throws Exception {
        var graph = "GRAPH <cgmes:model:EQ:example.org_north:20260101T003000Z> { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ";
        return send("POST", "/" + dataset + "/update?branch=" + branch, "DELETE { " + graph + "?n } } INSERT { " + graph + "'" + name + "' } } WHERE { " + graph + "?n } }",
                "Content-Type", "application/sparql-update");
    }

    private String head(String branch) throws Exception {
        return json(send("GET", "/" + dataset + "/version/branches/" + branch, null)).get("commit").asString();
    }

    private List<String> statuses(String commit) throws Exception {
        return json(send("GET", "/" + dataset + "/validations?commit=" + commit, null)).findValuesAsString("status");
    }

    private void waitFor(String commit, String status) throws Exception {
        for (int i = 0; !statuses(commit).equals(List.of(status)); i++) {
            assertThat(i).as(statuses(commit) + " and not " + status).isLessThan(400);
            Thread.sleep(25);
        }
    }

    /** The store breaks the connection if it ends a query after the start of the answer. The client must also see this. */
    // [utest->dsn~error-responses~1]
    @Test
    void anIncompleteAnswerOfTheStoreIsNotACompleteAnswerForTheClient() throws Exception {
        failure = (exchange, path) -> {
            if (!path.contains("/sparql")) {
                return false;
            }
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().add("Content-Type", "text/csv");
            // The answer does not tell its length.
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write(new byte[100_000]);
            exchange.getResponseBody().flush();
            throw new IOException("The store ends the query.");
        };
        assertThatThrownBy(() -> send("GET", "/" + dataset + "/sparql?query=" + encode("ASK { }"), null)).isInstanceOf(IOException.class);
    }

    // [utest->dsn~validation-queue~3]
    // [utest->dsn~delete-steps~1]
    @Test
    void onlyTheNewestChangeOfAnEditWaitsForItsValidation() throws Exception {
        rules("\"edit\":\"BACKGROUND\"");
        var edit = json(send("POST", "/" + dataset + "/version/branches", "{\"temporary\":true}", "Content-Type", JSON)).get("name").asString();
        var other = json(send("POST", "/" + dataset + "/version/branches", "{\"temporary\":true}", "Content-Type", JSON)).get("name").asString();
        var isRunning = new CountDownLatch(1);
        var end = new CountDownLatch(1);
        failure = (exchange, path) -> {
            if (path.contains("/shacl")) {
                isRunning.countDown();
                end.await(20, TimeUnit.SECONDS);
            }
            return false;
        };
        var first = rename(edit, "good 1");
        assertThat(isRunning.await(20, TimeUnit.SECONDS)).isTrue();
        var second = rename(edit, "bad 2");
        var different = rename(other, "bad");
        assertThat(statuses(second)).containsExactly("QUEUED");
        var third = rename(edit, "bad 3");
        assertThat(statuses(first)).containsExactly("RUNNING");
        assertThat(statuses(second)).containsExactly("REPLACED");
        // The user deletes the newest step. Then nobody needs its validation.
        var deleted = send("DELETE", "/" + dataset + "/version/branches/" + edit + "/commits/" + third, null, "If-Match", "\"" + third + "\"");
        assertThat(deleted.statusCode()).as(deleted.body()).isBetween(200, 204);
        end.countDown();
        waitFor(first, "CONFORMS");
        waitFor(different, "VIOLATIONS");
        assertThat(statuses(third)).isEmpty();
        assertThat(statuses(second)).containsExactly("REPLACED");
    }

    // [utest->dsn~validation-queue~3]
    @Test
    void aRestartContinuesTheOpenValidations() throws Exception {
        rules("\"commit\":\"OFF\"");
        var commit = UUID.fromString(rename("main", "bad"));
        var running = report(commit, "names", Status.RUNNING);
        var unknown = report(commit, "deleted", Status.QUEUED);
        var done = report(commit, "names", Status.CONFORMS);
        for (var report : List.of(running, unknown, done)) {
            log.put(dataset, report, null, null);
        }
        context.publishEvent(new ApplicationReadyEvent(new SpringApplication(), new String[0], context, Duration.ZERO));
        for (int i = 0; !log.get(dataset, running.id()).orElseThrow().status().isDone(); i++) {
            assertThat(i).isLessThan(400);
            Thread.sleep(25);
        }
        assertThat(log.get(dataset, running.id()).orElseThrow().status()).isEqualTo(Status.VIOLATIONS);
        // The rule set does not exist now. The report tells this, and it does not wait without end.
        var failed = log.get(dataset, unknown.id()).orElseThrow();
        assertThat(failed.status()).isEqualTo(Status.FAILED);
        assertThat(failed.message()).startsWith("The server stopped, and it cannot continue the validation");
        assertThat(log.get(dataset, done.id())).contains(done);
    }

    private static Report report(UUID commit, String rules, Status status) {
        var now = Instant.parse("2026-01-01T00:00:00Z");
        return new Report(Uuid7.create(Instant.now()), commit, "main", rules, Trigger.COMMIT, status, List.of(NORTH), Instant.parse(T1), "anna", now, null, 0, 0, 0, null, List.of(), List.of(), commit, 0, 0, null, null);
    }

    // [utest->dsn~validation-gate~3]
    @Test
    void anErrorOfTheStoreStopsAnActionThatNeedsAValidation() throws Exception {
        rules("\"commit\":\"REQUIRED\"");
        var before = head("main");
        // A proxy or a load balancer does not send the JSON document of the store.
        failure = (exchange, path) -> path.contains("/shacl") && send(exchange, 502, "text/html", "<h1>Bad Gateway</h1>");
        var rejected = tryRename("main", "good 2");
        assertProblem(rejected, 422, "rules");
        assertThat(rejected.body()).contains("gave no complete report");
        // The store can also fail before the validation starts.
        failure = (exchange, path) -> path.contains("/graphs") && send(exchange, 500, "text/plain", "x");
        assertThat(tryRename("main", "good 3").statusCode()).isGreaterThanOrEqualTo(422);
        failure = NONE;
        assertThat(head("main")).isEqualTo(before);
        rename("main", "good 4");
    }

    /** The old report has no results of one set of shapes. If the service used it, the old results of this set would look new. */
    // [utest->dsn~validation-gate~3]
    @Test
    void anIncompleteOldReportIsNotTheListOfTheKnownResults() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "bad"));
        for (var name : List.of("first", "second")) {
            var shapes = SHAPES.replace("http://example.org/", "http://example.org/" + name + "/");
            assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:" + name), shapes, "Content-Type", TURTLE).statusCode()).isEqualTo(201);
        }
        json(send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"names\",\"shapes\":[\"first\",\"second\"],\"commit\":\"REQUIRED\"}]}", "Content-Type", JSON));
        failure = (exchange, path) -> path.contains("/shacl") && path.contains("second") && send(exchange, 502, "text/html", "<h1>Bad Gateway</h1>");
        json(send("POST", "/" + dataset + "/validations?rules=names&mas=" + encode(NORTH) + "&scenarioTime=" + encode(T1), ""));
        waitFor(head("main"), "VIOLATIONS");
        failure = NONE;
        var graph = "cgmes:model:EQ:example.org_north:20260101T003000Z";
        var update = "INSERT { GRAPH <" + graph + "> { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.description> 'new' } } WHERE { GRAPH <" + graph + "> { ?s a <http://iec.ch/TC57/CIM100#Breaker> } }";
        var response = send("POST", "/" + dataset + "/update?branch=main", update, "Content-Type", "application/sparql-update");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    // [utest->dsn~managed-change~3]
    @Test
    void theServiceTriesAChangeAgainButNotWithoutEnd() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var before = head("main");
        var attempts = new AtomicInteger();
        var outdated = "{\"title\":\"Precondition Failed\",\"status\":412,\"code\":\"precondition_failed\",\"detail\":\"The branch has a new commit.\"}";
        failure = (exchange, path) -> path.startsWith("POST") && path.contains("/version/commits") && attempts.incrementAndGet() <= 3 && send(exchange, 412, "application/problem+json", outdated);
        var changed = rename("main", "new");
        assertThat(attempts).hasValue(4);
        assertThat(head("main")).isEqualTo(changed).isNotEqualTo(before);

        attempts.set(0);
        failure = (exchange, path) -> path.startsWith("POST") && path.contains("/version/commits") && attempts.incrementAndGet() > 0 && send(exchange, 412, "application/problem+json", outdated);
        var busy = tryRename("main", "newer");
        assertProblem(busy, 503, "busy");
        assertThat(busy.body()).contains("The change has no effect. Try again.");
        assertThat(attempts).hasValue(25);
        failure = NONE;
        assertThat(head("main")).isEqualTo(changed);
        // The lock of the many attempts is free again.
        rename("main", "newest");
    }

    /** Characters that a compression cannot make much smaller. */
    private static String noise(int seed) {
        var random = new Random(seed);
        return IntStream.range(0, 900_000).mapToObj(i -> String.valueOf((char) ('0' + random.nextInt(75)))).collect(Collectors.joining()).replaceAll("[<>&\\\\]", "x");
    }

    // [utest->dsn~parallel-export~1]
    @Test
    void anErrorDuringTheTransferGivesAnIncompleteArchive() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        for (int hour = 0; hour < 4; hour++) {
            load(model(UUID.randomUUID().toString(), "SteadyStateHypothesis", NORTH, "2026-01-01T0" + hour + ":30:00Z", 1, noise(hour), EQ));
        }
        json(send("PUT", "/" + dataset + "/time-resolutions", "{\"profiles\":{\"EQ\":\"global\",\"SSH\":\"hourly\"}}", "Content-Type", JSON));
        var last = new AtomicInteger();
        failure = (exchange, path) -> {
            // The check before the first byte reads the graph one time. The second request is for the file.
            if (!path.contains("/data?") || !path.contains("20260101T033000Z") || last.incrementAndGet() < 2) {
                return false;
            }
            exchange.close();
            return true;
        };
        var request = request("GET", "/" + dataset + "/cimxml?scenarioTime=" + T1 + "&until=2026-01-01T03:30:00Z" + mas(NORTH), new byte[0]);
        var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        assertThat(response.statusCode()).isEqualTo(200);
        var received = new ByteArrayOutputStream();
        try (var body = response.body()) {
            assertThatThrownBy(() -> body.transferTo(received)).isInstanceOf(IOException.class);
        }
        // The HTTP client of Java possibly sends such a request again.
        assertThat(last).hasValueGreaterThanOrEqualTo(2);
        var text = received.toString(StandardCharsets.ISO_8859_1);
        assertThat(text).startsWith("PK\3\4").hasSizeGreaterThan(1 << 20);
        // A ZIP archive without its directory is not complete. Thus no program takes it for a good one.
        assertThat(text.contains("PK\1\2") || text.contains("PK\5\6")).isFalse();
        failure = NONE;
        var newest = json(send("GET", "/" + dataset + "/cimxml/log", null)).get(0);
        assertThat(newest.get("result").asString()).isEqualTo("FAILED");
        assertThat(newest.get("type").asString()).isEqualTo("EXPORT");
    }

    private HttpResponse<String> loadLater(String... documents) throws Exception {
        return load(zip(documents), "application/zip", "save=background");
    }

    private JsonNode newestImport() throws Exception {
        for (int i = 0; ; i++) {
            var entry = json(send("GET", "/" + dataset + "/cimxml/log", null)).get(0);
            if (!entry.get("result").asString().equals("SAVING")) {
                return entry;
            }
            assertThat(i).as("The import has no result.").isLessThan(800);
            Thread.sleep(25);
        }
    }

    // [utest->dsn~import-saving~2]
    @Test
    void aLostAnswerDoesNotMakeASavedImportFail() throws Exception {
        var attempts = new AtomicInteger();
        failure = (exchange, path) -> {
            if (path.contains("save=background")) {
                pass(exchange);
                return true;
            }
            // The store does not tell the state immediately.
            return path.contains("/saving") && attempts.incrementAndGet() < 3 && send(exchange, 500, "text/plain", "x");
        };
        assertProblem(loadLater(model(EQ, "CoreEquipment", NORTH, T1, 1, "good")), 502, "store");
        var entry = newestImport();
        assertThat(entry.get("result").asString()).isEqualTo("DONE");
        assertThat(entry.get("commit").asString()).isEqualTo(head("main"));
        assertThat(attempts).hasValueGreaterThanOrEqualTo(3);
        assertThat(loadLater(model(EQ, "CoreEquipment", NORTH, T1, 1, "good")).statusCode()).isEqualTo(204);
    }

    // [utest->dsn~import-saving~2]
    @Test
    void anImportThatTheStoreNeverGotIsLost() throws Exception {
        failure = (exchange, path) -> path.contains("save=background") && send(exchange, 502, "text/plain", "The proxy found no store.");
        assertThat(loadLater(model(EQ, "CoreEquipment", NORTH, T1, 1, "good")).statusCode()).isEqualTo(502);
        var entry = newestImport();
        assertThat(entry.get("result").asString()).isEqualTo("FAILED");
        assertThat(entry.get("detail").asString()).contains("The store stopped before the end of the save", "folder/0.xml");
        assertThat(json(send("GET", "/" + dataset + "/version/commits/" + entry.get("commit").asString() + "/saving", null)).get("state").asString()).isEqualTo("FAILED");
        failure = NONE;
        // The register does not know the model any more.
        assertThat(loadLater(model(EQ, "CoreEquipment", NORTH, T1, 1, "good")).statusCode()).isEqualTo(202);
        assertThat(newestImport().get("result").asString()).isEqualTo("DONE");
    }

    // [utest->dsn~import-saving~2]
    @Test
    void anImportThatTheStoreRejectsHasOneRow() throws Exception {
        var attempts = new AtomicInteger();
        failure = (exchange, path) -> path.contains("save=background") && send(exchange, attempts.incrementAndGet() == 1 ? 412 : 409, "application/problem+json",
                "{\"status\":409,\"code\":\"model_conflict\",\"detail\":\"The store does not want it.\"}");
        assertThat(loadLater(model(EQ, "CoreEquipment", NORTH, T1, 1, "good")).statusCode()).isEqualTo(409);
        // The second attempt used a different identifier.
        assertThat(attempts).hasValue(2);
        var log = json(send("GET", "/" + dataset + "/cimxml/log", null));
        assertThat(log.findValuesAsString("result")).containsExactly("FAILED");
        assertThat(log.get(0).get("detail").asString()).contains("The store does not want it");
        failure = NONE;
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
    }

    @Autowired
    private SchemaCache schemas;
    @Autowired
    private StoreClient store;

    /** Many tasks read the schemas. A slow answer for one dataset must not stop the others. */
    // [utest->dsn~schemas~2]
    @Test
    void aSlowRequestForTheSchemasStopsNoOtherDataset() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
        var slow = dataset;
        createDataset();
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
        var states = List.of(new RemoteState(store, slow, store.head(slow, "main")), new RemoteState(store, dataset, store.head(dataset, "main")));
        // A state reads the names of its graphs one time.
        states.forEach(RemoteState::graphNames);
        var isWaiting = new CountDownLatch(1);
        var end = new CountDownLatch(1);
        failure = (exchange, path) -> {
            if (path.contains(slow)) {
                isWaiting.countDown();
                end.await(30, TimeUnit.SECONDS);
            }
            return false;
        };
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = threads.submit(() -> schemas.of(states.getFirst()));
            try {
                assertThat(isWaiting.await(20, TimeUnit.SECONDS)).isTrue();
                assertThat(threads.submit(() -> schemas.of(states.getLast())).get(10, TimeUnit.SECONDS)).isNotNull();
                assertThat(first.isDone()).isFalse();
            } finally {
                end.countDown();
            }
            assertThat(first.get(20, TimeUnit.SECONDS)).isNotNull();
        }
    }

    /** Many requests for the same schemas do the work only one time. After an error, the next request tries again. */
    // [utest->dsn~schemas~2]
    @Test
    void theServiceReadsTheSameSchemasOneTime() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
        var commit = store.head(dataset, "main");
        var states = IntStream.range(0, 9).mapToObj(i -> new RemoteState(store, dataset, commit)).toList();
        states.forEach(RemoteState::graphNames);
        // The import already read the schemas. Without them in memory, the next request must read them again.
        ((Map<?, ?>) ReflectionTestUtils.getField(schemas, "readers")).clear();
        var reads = new AtomicInteger();
        failure = (exchange, path) -> !path.contains("/version/history") && send(exchange, 500, "text/plain", "x");
        assertThatThrownBy(() -> schemas.of(states.getFirst())).isInstanceOf(StoreClient.StoreException.class);
        failure = (exchange, path) -> {
            if (!path.contains("/version/history")) {
                reads.incrementAndGet();
                Thread.sleep(20);
            }
            return false;
        };
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var found = states.stream().map(state -> threads.submit(() -> schemas.of(state))).toList();
            var first = found.getFirst().get(60, TimeUnit.SECONDS);
            for (var item : found) {
                assertThat(item.get(60, TimeUnit.SECONDS)).isSameAs(first);
            }
        }
        long graphs = states.getFirst().graphNames().stream().filter(name -> name.toString().startsWith("cgmes:schema:")).count();
        assertThat(graphs).isPositive();
        assertThat(reads.get()).isEqualTo((int) graphs);
    }
}
