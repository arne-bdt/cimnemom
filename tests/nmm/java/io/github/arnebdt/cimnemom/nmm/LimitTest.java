package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.web.ServiceKey;
import io.github.arnebdt.cimnemom.web.Slots;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.URI;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

/** The limits for the size of a request. */
@SpringBootTest(classes = NmmApplication.class, properties = "spring.config.name=nmm", webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LimitTest extends ServerTestBase {

    @Autowired
    @Qualifier("storeController")
    private Object controller;

    private static final String JSON = "application/json";
    private static final String QUERY = "application/sparql-query";
    private static final String FORM = "application/x-www-form-urlencoded";
    private static final String LARGE = "#" + "x".repeat(1_500_000) + "\n";

    /** Without the length, the server knows the size only after it read the body. */
    private HttpResponse<String> stream(URI address, String type, String body) throws Exception {
        return client.send(HttpRequest.newBuilder(address).header("Content-Type", type)
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)))).build(), HttpResponse.BodyHandlers.ofString());
    }

    // [utest->dsn~request-limits~4]
    @Test
    void aSmallRequestCannotHaveALargeBody() throws Exception {
        var json = "{\"name\":\"" + "x".repeat(1_500_000) + "\"}";
        for (var service : List.of("http://localhost:" + port, "http://localhost:" + storePort())) {
            var base = service + "/" + dataset;
            for (var request : List.of(List.of("/sparql", QUERY, LARGE + "ASK {}"), List.of("/sparql", FORM, "query=ASK%7B%7D%23" + "x".repeat(1_500_000)),
                    List.of("/shacl", TURTLE, LARGE), List.of("/version/branches", JSON, json), List.of("/version/tags", JSON, json), List.of("/version/merge", JSON, json))) {
                var response = client.send(HttpRequest.newBuilder(URI.create(base + request.get(0))).header("Content-Type", request.get(1))
                        .POST(HttpRequest.BodyPublishers.ofString(request.get(2))).build(), HttpResponse.BodyHandlers.ofString());
                assertThat(response.statusCode()).as(service + " " + request.subList(0, 2) + " " + response.body()).isEqualTo(413);
                assertThat(response.body()).contains("\"code\":\"too_large\"");
                if (!request.get(1).equals(FORM)) {
                    assertProblem(stream(URI.create(base + request.get(0)), request.get(1), request.get(2)), 413, "too_large");
                }
            }
        }
        for (var path : List.of("/change-sets", "/projects", "/projects/grid", "/studies", "/calculations", "/context/copy")) {
            assertProblem(stream(URI.create("http://localhost:" + port + "/" + dataset + path), JSON, json), 413, "too_large");
        }
        assertProblem(send("PUT", "/settings/theme", json, "Content-Type", JSON), 413, "too_large");
        assertProblem(stream(URI.create("http://localhost:" + port + "/" + dataset + "/vocabulary-check"), QUERY, LARGE + "ASK {}"), 413, "too_large");
    }

    // [utest->dsn~request-limits~4]
    @Test
    void aLargeUpdateStaysPossible() throws Exception {
        assertThat(update(LARGE + "INSERT DATA { :a :p 1 }").statusCode()).isEqualTo(201);
        assertThat(send("POST", "/" + dataset + "/update", "update=" + encode(LARGE + "INSERT DATA { <urn:a> <urn:p> 2 }"), "Content-Type", FORM).statusCode()).isEqualTo(201);
        assertThat(put("# " + LARGE + " :a :p 3").statusCode()).isEqualTo(201);
        assertThat(send("POST", "/" + dataset + "/sparql", LARGE.substring(0, 900_000) + "\nASK {}", "Content-Type", QUERY).statusCode()).isEqualTo(200);
    }

    // [utest->dsn~request-limits~4]
    @Test
    void aGraphGoesToTheStoreAsAStream() throws Exception {
        var head = id(put(":a :p 1"));
        // The limit of an import applies also without a length, and the branch does not change.
        assertProblem(put("# " + "x".repeat(5_000_000), "If-Match", "\"" + head + "\""), 413, "too_large");
        assertProblem(stream(URI.create("http://localhost:" + port + "/" + dataset + G + "&trial=true"), TURTLE, "#" + "x".repeat(5_000_000)), 413, "too_large");
        assertProblem(put(":a :p 2", "If-Match", "\"" + dataset.substring(1) + "\""), 412, "precondition_failed");
        assertThat(query("SELECT ?x { GRAPH :g { :a :p ?x } }", "")).isEqualTo("x\n1\n");
        assertThat(put("# " + LARGE + " :a :p 2", "If-Match", "\"" + head + "\"").statusCode()).isEqualTo(201);
        assertThat(query("SELECT ?x { GRAPH :g { :a :p ?x } }", "")).isEqualTo("x\n2\n");
    }

    // [utest->dsn~concurrent-queries~2]
    @Test
    void theStoreDoesNotCalculateAllQueriesAtTheSameTime() throws Exception {
        try (var own = startStore("--store.query-timeout=4s", "--store.max-queries=1")) {
            var base = "http://localhost:" + portOf(own) + "/";
            client.send(HttpRequest.newBuilder(URI.create(base + "datasets/d")).PUT(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
            var values = java.util.stream.IntStream.range(0, 300).mapToObj(String::valueOf).collect(java.util.stream.Collectors.joining(" "));
            var slow = java.util.stream.Stream.of("a", "b", "c", "d", "e").map(name -> "VALUES ?" + name + " { " + values + " }").collect(java.util.stream.Collectors.joining(" "));
            var first = client.sendAsync(ask(base, "SELECT (COUNT(*) AS ?n) { " + slow + " }"), HttpResponse.BodyHandlers.ofString());
            while (own.getBean(Slots.class).size() == 0) {
                assertThat(first).as("the first query is open").isNotDone();
                Thread.sleep(5);
            }
            var start = System.nanoTime();
            // The second query also waits 4 seconds at most. Thus it must start later than the first one.
            Thread.sleep(2500);
            var second = client.send(ask(base, "ASK {}"), HttpResponse.BodyHandlers.ofString());
            assertThat(second.statusCode()).as(second.body()).isEqualTo(200);
            // The second query waited for the end of the first one.
            assertThat(System.nanoTime() - start).isGreaterThan(3_500_000_000L);
            assertProblem(first.get(), 503, "timeout");
        }
    }

    // [utest->dsn~vocabulary-check~2]
    @Test
    void theVocabularyCheckHasItsOwnLimit() throws Exception {
        var rejected = send("POST", "/" + dataset + "/vocabulary-check", "#" + "x".repeat(110_000) + "\nASK {}", "Content-Type", QUERY);
        assertProblem(rejected, 413, "too_large");
        assertThat(rejected.body()).contains("102400 characters", "nmm.max-check-size");
    }

    // [utest->dsn~name-growth~3]
    @Test
    void doesNotReadShortNamesWithAVeryLongPrefix() throws Exception {
        var prefix = "PREFIX a: <urn:" + "x".repeat(50_000) + "> ";
        for (var path : List.of("/sparql", "/vocabulary-check")) {
            var rejected = send("POST", "/" + dataset + path, prefix + "SELECT * { VALUES ?v { " + "a:b ".repeat(1000) + "} }", "Content-Type", QUERY);
            assertProblem(rejected, 400, "invalid");
            assertThat(rejected.body()).contains("access.max-name-growth");
        }
        assertProblem(update(prefix + "INSERT DATA { " + "a:b a:b a:b . ".repeat(500) + "}"), 400, "invalid");
        assertProblem(put(prefix + "a:b a:b a:b . ".repeat(500)), 400, "invalid");
        var patch = "PA \"a\" <urn:" + "x".repeat(50_000) + "> .\n" + "A a:b a:b a:b <urn:g> .\n".repeat(500);
        // Jelly divides each name into a prefix and a short part.
        var changes = new Changes();
        var name = "urn:" + "x".repeat(50_000) + "#";
        IntStream.range(0, 1000).forEach(i -> changes.in(NodeFactory.createURI("urn:g")).add(Triple.create(NodeFactory.createURI(name + i), RDF.Nodes.type, NodeFactory.createURI(name + "b"))));
        var binary = new ByteArrayOutputStream();
        Blobs.writeChanges(changes, binary);
        for (var parameter : List.of("", "?trial=true")) {
            for (var rejected : List.of(send("POST", "/" + dataset + "/version/commits" + parameter, patch, "Content-Type", VersionHeaders.PATCH),
                    client.send(request("POST", "/" + dataset + "/version/commits" + parameter, binary.toByteArray(), "Content-Type", VersionHeaders.CHANGES),
                            HttpResponse.BodyHandlers.ofString()))) {
                assertProblem(rejected, 400, "invalid");
                assertThat(rejected.body()).contains("access.max-name-growth");
            }
        }
    }

    // [utest->dsn~concurrent-queries~2]
    @Test
    void anUpdateUsesTheLimitForTheQueriesOfAUser() throws Exception {
        var slots = ReflectionTestUtils.getField(controller, "slots");
        ReflectionTestUtils.setField(controller, "slots", new Slots(1, Duration.ofMillis(1)));
        try {
            put(IntStream.range(0, 400).mapToObj(String::valueOf).collect(Collectors.joining(", ", ":a :p ", "")));
            var slow = "SELECT (COUNT(*) AS ?n) { GRAPH :g { ?a ?b ?c . ?d ?e ?f . ?g ?h ?i . ?j ?k ?l } FILTER (?c + ?f + ?i + ?l = -1) }";
            for (var first : List.of("INSERT { :x :y ?n } WHERE { " + slow + " }", "INSERT { :x :z ?n } WHERE { " + slow + " }")) {
                var running = CompletableFuture.supplyAsync(() -> {
                    try {
                        return update(first);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });
                Thread.sleep(400);
                assertProblem(update("INSERT DATA { :a :p 1 }"), 503, "busy");
                assertProblem(send("POST", "/" + dataset + "/update?trial=true", "INSERT DATA { <urn:a> <urn:p> 1 }", "Content-Type", "application/sparql-update"), 503, "busy");
                assertProblem(send("POST", "/" + dataset + "/sparql", "ASK {}", "Content-Type", QUERY), 503, "busy");
                // The store does no query for this.
                assertThat(sendToGraph().statusCode()).isEqualTo(201);
                assertProblem(running.get(), 503, "timeout");
            }
            assertThat(update("INSERT DATA { :a :p 1 }").statusCode()).isEqualTo(201);
        } finally {
            ReflectionTestUtils.setField(controller, "slots", slots);
        }
    }

    private HttpResponse<String> sendToGraph() throws Exception {
        return send("PUT", "/" + dataset + "/data?graph=urn:other", "<urn:a> <urn:p> " + System.nanoTime() + " .", "Content-Type", TURTLE);
    }

    private static HttpRequest ask(String base, String query) {
        return HttpRequest.newBuilder(URI.create(base + "d/sparql")).header("Content-Type", QUERY).header("Accept", "application/sparql-results+json")
                .POST(HttpRequest.BodyPublishers.ofString(query)).build();
    }

    // [utest->dsn~store-key~1]
    @Test
    void aStoreWithASecretAcceptsOnlyItsClient() throws Exception {
        try (var own = startStore("--store.client-secret=the password")) {
            var address = "http://localhost:" + portOf(own);
            for (var header : List.of("", "Bearer the password", "Bearer " + ServiceKey.of("different"), ServiceKey.of("the password"))) {
                var request = HttpRequest.newBuilder(URI.create(address + "/datasets"));
                if (!header.isEmpty()) {
                    request.header("Authorization", header);
                }
                assertProblem(client.send(request.build(), HttpResponse.BodyHandlers.ofString()), 401, "key");
                // The header for the permissions is not a replacement for the key.
                assertProblem(client.send(request.header("SPARQL-VC-Access", "x").DELETE().uri(URI.create(address + "/datasets/a")).build(), HttpResponse.BodyHandlers.ofString()), 401, "key");
            }
            assertThat(client.send(HttpRequest.newBuilder(URI.create(address + "/actuator/health/readiness")).build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
            assertThat(names(address, "the password\n")).isEqualTo("[]");
            assertThatThrownBy(() -> names(address, null)).hasMessageContaining("502").hasMessageContaining("same secret");
        }
    }

    // [utest->dsn~request-limits~4]
    @Test
    void aRequestWithoutABodyAlwaysGetsTheAnswerOfTheStore() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            var body = exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(200, 0);
            try (var out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            var settings = new org.springframework.boot.context.properties.bind.Binder(new org.springframework.boot.context.properties.source.MapConfigurationPropertySource(
                    java.util.Map.of("nmm.store-url", "http://127.0.0.1:" + server.getAddress().getPort()))).bind("nmm", NmmSettings.class).get();
            var store = new StoreClient(settings, RestClient.builder());
            // The incorrect order of two threads is rare, thus the test sends many requests.
            for (int i = 0; i < 3000; i++) {
                var text = i % 100 == 0 ? "text " + i : "";
                try (var answer = store.stream(i % 2 == 0 ? HttpMethod.PUT : HttpMethod.DELETE, "/data", new HttpHeaders(), new java.io.ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)))) {
                    assertThat(new String(answer.body().readAllBytes(), StandardCharsets.UTF_8)).isEqualTo(text);
                }
            }
        } finally {
            server.stop(0);
        }
    }

    private static String names(String address, String secret) throws Exception {
        var settings = new org.springframework.boot.context.properties.bind.Binder(new org.springframework.boot.context.properties.source.MapConfigurationPropertySource(
                secret == null ? java.util.Map.of("nmm.store-url", address) : java.util.Map.of("nmm.store-url", address, "nmm.store-secret", secret))).bind("nmm", NmmSettings.class).get();
        try (var answer = new StoreClient(settings, RestClient.builder()).send(HttpMethod.GET, "/datasets", new HttpHeaders(), null)) {
            return new String(answer.body().readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** This class starts the service without a directory for the schemas. */
    // [utest->dsn~error-responses~1]
    @Test
    void aDatasetWithoutSchemasTellsWhatIsMissing() throws Exception {
        var check = send("POST", "/" + dataset + "/vocabulary-check", "ASK {}", "Content-Type", "application/sparql-query");
        assertProblem(check, 409, "model_conflict");
        assertThat(check.body()).contains("Send the RDFS files to the path schemas first");
        var supply = send("POST", "/" + dataset + "/supplied-profiles/TimeSeriesMapping", null);
        assertProblem(supply, 400, "invalid");
        assertThat(supply.body()).contains("Add the schemas of the grid first");
        var load = load(CimXmlTest.full(java.util.UUID.randomUUID().toString(), "a", false).getBytes(StandardCharsets.UTF_8), "application/xml");
        assertThat(load.statusCode()).as(load.body()).isEqualTo(409);
        assertThat(send("GET", "/" + dataset + "/models", null).body()).isEqualTo("[]");
    }
}
