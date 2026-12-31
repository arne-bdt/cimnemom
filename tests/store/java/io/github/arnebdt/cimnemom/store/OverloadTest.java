package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/** Sends requests that need too much time or memory to a store in its own process. The process has little memory and two processors, thus an error has no effect on the computer. */
// [utest->dsn~query-end~2]
// [utest->dsn~query-memory~2]
// [utest->dsn~request-threads~1]
@Timeout(120)
class OverloadTest {

    private static final int PROCESSORS = 2;
    private static final Duration LIMIT = Duration.ofSeconds(12);
    /** Docker waits so long for an answer about the health. */
    private static final Duration HEALTH = Duration.ofSeconds(3);
    private static final String NUMBERS = IntStream.range(0, 100).mapToObj(String::valueOf).collect(Collectors.joining(" "));
    /** A million rows, and each has its own long text. */
    private static final String ROWS = "VALUES ?a { " + NUMBERS + " } VALUES ?b { " + NUMBERS + " } VALUES ?c { " + NUMBERS + " } BIND(CONCAT(\"" + "x".repeat(4000)
            + "\", STR(?a), \"-\", STR(?b), \"-\", STR(?c)) AS ?t)";
    private static final String SHACL = "PREFIX sh: <http://www.w3.org/ns/shacl#> ";

    @TempDir
    private static Path directory;
    private static HttpClient client;
    private static int port;
    private static Process store;

    @BeforeAll
    static void start() throws Exception {
        client = HttpClient.newHttpClient();
        try (var socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        var classes = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        var arguments = directory.resolve("arguments");
        Files.writeString(arguments, "-cp \"" + classes.replace(File.separator, "/") + "\"");
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx600m", "-XX:+ExplicitGCInvokesConcurrent", "-XX:ActiveProcessorCount=" + PROCESSORS,
                "-XX:+ExitOnOutOfMemoryError"));
        // The program that measures the coverage of the tests must also see this process.
        ManagementFactory.getRuntimeMXBean().getInputArguments().stream().filter(argument -> argument.startsWith("-javaagent:") && argument.contains("jacoco")).forEach(command::add);
        command.addAll(List.of("@" + arguments, StoreApplication.class.getName(), "--server.port=" + port, "--store.database.url=memory:", "--store.query-timeout=" + LIMIT.toSeconds() + "s",
                "--store.max-queries=8", "--store.memory-check-interval=1s"));
        store = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log().toFile()).start();
        for (int i = 0; ; i++) {
            try {
                if (health().statusCode() == 200) {
                    break;
                }
            } catch (IOException e) {
                // The service does not listen now.
            }
            if (i == 600 || !store.isAlive()) {
                throw new IllegalStateException(Files.readString(log()));
            }
            Thread.sleep(100);
        }
        assertThat(send("PUT", "/datasets/d", "", "text/plain").statusCode()).isLessThan(300);
        assertThat(send("PUT", "/d/data?graph=urn:g", "<urn:a> <urn:p> \"" + "a".repeat(60) + "!\" .", "text/turtle").statusCode()).isLessThan(300);
    }

    @AfterAll
    static void stop() throws InterruptedException {
        if (store != null) {
            store.destroy();
            if (!store.waitFor(20, TimeUnit.SECONDS)) {
                store.destroyForcibly().waitFor();
            }
        }
    }

    /** The store always continues. */
    @AfterEach
    void answers() throws Exception {
        assertThat(store.isAlive()).isTrue();
        assertThat(query("ASK { GRAPH <urn:g> { <urn:a> ?p ?o } }").body()).contains("true");
    }

    private static Path log() {
        return directory.resolve("store.log");
    }

    private static HttpResponse<String> health() throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/actuator/health/readiness")).timeout(HEALTH).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpRequest request(String method, String path, String body, String type) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(LIMIT.multipliedBy(4)).header("Content-Type", type)
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private static HttpResponse<String> send(String method, String path, String body, String type) throws Exception {
        return client.send(request(method, path, body, type), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> query(String text) throws Exception {
        return send("POST", "/d/sparql", text, "application/sparql-query");
    }

    private static void assertProblem(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(JsonMapper.shared().readTree(response.body()).get("code").asString()).isEqualTo(code);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT ?t { ROWS } ORDER BY ?t",
            "SELECT (COUNT(*) AS ?n) { SELECT DISTINCT ?t { ROWS } }",
            "SELECT ?t (COUNT(*) AS ?n) { ROWS } GROUP BY ?t",
            "SELECT (COUNT(DISTINCT ?t) AS ?n) { ROWS }",
            "SELECT (COUNT(DISTINCT *) AS ?n) { ROWS }",
            "SELECT (COUNT(*) AS ?n) { SELECT ?t { ROWS } GROUP BY ?t }",
            "SELECT ?a (GROUP_CONCAT(SUBSTR(?t, 1, 400)) AS ?u) { ROWS } GROUP BY ?a",
            "SELECT (COUNT(*) AS ?n) { { SELECT ?a ?t { ROWS } } { SELECT ?a (?t AS ?u) { ROWS } } }",
            "SELECT (COUNT(*) AS ?n) { { SELECT ?a ?t { ROWS } } MINUS { SELECT ?t { ROWS } } }",
            "CONSTRUCT { <urn:a> <urn:p> ?t } { ROWS }"})
    void endsAQueryThatNeedsTheMemoryOfAll(String text) throws Exception {
        var response = query(text.replace("ROWS", ROWS));
        assertProblem(response, 503, "memory");
        assertThat(response.body()).contains("the free memory is too small for it");
    }

    /** Each text is shorter than the limit for one text, but the query needs all of them at the same time. */
    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT (STRLEN(CONCAT(LIST)) AS ?n) { TEXT } | CONCAT(?v21, 'NUMBER') | , | 300",
            "SELECT (1 AS ?n) { TEXT LIST } | BIND(CONCAT(?v21, 'NUMBER') AS ?wNUMBER) | \u0020 | 400",
            "SELECT (1 AS ?n) { TEXT LIST } | BIND(SUBSTR(?v21, 2 + NUMBER) AS ?wNUMBER) | \u0020 | 400",
            "SELECT (1 AS ?n) { TEXT LIST } | BIND(UCASE(SUBSTR(?v21, 2 + NUMBER)) AS ?wNUMBER) | \u0020 | 400",
            "SELECT (1 AS ?n) { TEXT LIST } | BIND(<http://www.w3.org/2005/xpath-functions#substring>(?v21, 2 + NUMBER) AS ?wNUMBER) | \u0020 | 400",
            "SELECT (STRLEN(CONCAT(LIST)) AS ?n) { TEXT } | SUBSTR(?v15, 1 + NUMBER) | , | 30000",
            "SELECT (COUNT(*) AS ?n) { LIST } | { SELECT ?a (CONCAT(?v21, 'NUMBER') AS ?wNUMBER) { VALUES ?a { 1 2 } TEXT } } | \u0020 | 100",
            "SELECT (COUNT(*) AS ?n) { TEXT LIST } | ?wNUMBER <http://jena.apache.org/ARQ/property#strSplit> (?v22 '') . | \u0020 | 1"})
    void endsAQueryThatNeedsManyTexts(String description) throws Exception {
        var parts = description.split(" \\| ");
        var text = new StringBuilder("VALUES ?v0 { 'ab' }");
        for (int i = 0; i < 22; i++) {
            text.append(" BIND(CONCAT(?v").append(i).append(", ?v").append(i).append(") AS ?v").append(i + 1).append(')');
        }
        var list = IntStream.range(0, Integer.parseInt(parts[3])).mapToObj(i -> parts[1].replace("NUMBER", "" + i)).collect(Collectors.joining(parts[2]));
        var response = query(parts[0].replace("LIST", list).replace("TEXT", text));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(503);
        // On a slow computer, the time can end before the query needs all the memory.
        assertThat(JsonMapper.shared().readTree(response.body()).get("code").asString()).isIn("memory", "timeout");
    }

    @Test
    void endsAnUpdateThatNeedsTheMemoryOfAll() throws Exception {
        assertProblem(send("POST", "/d/update", "INSERT { GRAPH <urn:texts> { <urn:a> <urn:p> ?t } } WHERE { " + ROWS + " }", "application/sparql-update"), 503, "memory");
        assertThat(query("ASK { GRAPH <urn:texts> { ?s ?p ?o } }").body()).contains("false");
    }

    /** The other queries sort only a few rows, but they operate for the same time. */
    @Test
    void continuesTheQueriesOfTheOthers() throws Exception {
        var small = "SELECT ?a ?b { VALUES ?a { " + NUMBERS + " } VALUES ?b { " + NUMBERS + " } } ORDER BY ?a DESC(?b)";
        var guilty = client.sendAsync(request("POST", "/d/sparql", "SELECT ?t { " + ROWS + " } ORDER BY ?t", "application/sparql-query"), HttpResponse.BodyHandlers.ofString());
        while (!guilty.isDone()) {
            assertThat(query(small).statusCode()).isEqualTo(200);
        }
        assertProblem(guilty.get(), 503, "memory");
    }

    // [utest->dsn~function-limits~2]
    @ParameterizedTest
    @ValueSource(strings = {"CONCAT(?x, ?x)", "REPLACE(?x, 'a', 'LONG')", "?y * ?y"})
    void endsAQueryWhoseValuesDouble(String expression) throws Exception {
        var text = new StringBuilder("SELECT (STRLEN(STR(?v45)) AS ?n) { VALUES ?v0 { ").append(expression.contains("y") ? "12345678901" : "'aaaaaaaaaaaaaaaaaaaa'").append(" }");
        for (int i = 0; i < 45; i++) {
            text.append(" BIND(").append(expression.replace("LONG", "a".repeat(3000)).replaceAll("\\?[xy]", "?v" + i)).append(" AS ?v").append(i + 1).append(')');
        }
        assertProblem(query(text.append(" }").toString()), 400, "invalid");
    }

    // [utest->dsn~name-growth~1]
    @Test
    void doesNotReadShortNamesWithAVeryLongPrefix() throws Exception {
        var prefix = "PREFIX a: <urn:" + "x".repeat(300_000) + "> ";
        assertProblem(query(prefix + "SELECT * { VALUES ?v { " + "a:b ".repeat(100_000) + "} }"), 400, "invalid");
        assertProblem(query("BASE <http://" + "x".repeat(300_000) + "/> SELECT * { VALUES ?v { " + "<b> ".repeat(100_000) + "} }"), 400, "invalid");
        assertProblem(send("POST", "/d/update", prefix + "INSERT DATA { " + "a:b a:b a:b . ".repeat(50_000) + "}", "application/sparql-update"), 400, "invalid");
        assertProblem(send("PUT", "/d/data?graph=urn:new", prefix + "a:b a:b a:b . ".repeat(50_000), "text/turtle"), 400, "invalid");
        assertProblem(send("POST", "/d/shacl?graph=urn:g", SHACL + "<urn:s> a sh:NodeShape ; sh:targetNode <urn:a> ; sh:sparql [ sh:prefixes <urn:q> ; sh:select \"SELECT $this { VALUES ?v { "
                + "a:b ".repeat(100_000) + "} }\" ] . <urn:q> sh:declare [ sh:prefix \"a\" ; sh:namespace \"urn:" + "x".repeat(300_000) + "\" ] .", "text/turtle"), 400, "invalid");
    }

    // [utest->dsn~shacl-time-limit~2]
    @ParameterizedTest
    @ValueSource(strings = {
            "sh:property [ sh:path <urn:p> ; sh:pattern \"^((a|a)*)*b\" ]",
            "sh:property [ sh:path <urn:p> ; sh:not [ sh:or ( [ sh:pattern \"^((a|a)*)*b\" ; sh:flags \"i\" ] [ sh:nodeKind sh:IRI ] ) ] ]",
            "sh:sparql [ sh:select \"SELECT $this { ROWS FILTER(?t = $this) }\" ]"})
    void endsSlowValidationsAndAnswersOthers(String constraint) throws Exception {
        var shapes = SHACL + "<urn:s> a sh:NodeShape ; sh:targetNode <urn:a> ; "
                + constraint.replace("ROWS", Stream.of("a", "b", "c", "d", "e").map(name -> "VALUES ?" + name + " { " + NUMBERS + " }").collect(Collectors.joining(" ")) + " BIND(STR(?a) AS ?t)") + " .";
        var slow = new ArrayList<CompletableFuture<HttpResponse<String>>>();
        for (int i = 0; i < PROCESSORS + 2; i++) {
            slow.add(client.sendAsync(request("POST", "/d/shacl?graph=urn:g", shapes, "text/turtle"), HttpResponse.BodyHandlers.ofString()));
        }
        while (!slow.stream().allMatch(CompletableFuture::isDone)) {
            assertThat(health().statusCode()).isEqualTo(200);
            Thread.sleep(100);
        }
        for (var validation : slow) {
            // The rows of the query in the last shape can fill the memory before the end of the time.
            assertThat(validation.get().statusCode()).as(validation.get().body()).isEqualTo(503);
            assertThat(JsonMapper.shared().readTree(validation.get().body()).get("code").asString()).isIn("timeout", constraint.contains("select") ? "memory" : "timeout");
        }
    }

    // [utest->dsn~log-warnings~1]
    @Test
    void writesFewLinesForManyWarnings() throws Exception {
        var before = Files.size(log());
        var names = IntStream.range(0, 20_000).mapToObj(i -> "<urn:x:%zz" + i + ">").toList();
        query("SELECT * { VALUES ?v { " + String.join(" ", names) + " } } LIMIT 1");
        send("PUT", "/d/data?graph=urn:warnings", names.stream().map(name -> name + " <urn:p> 1 .").collect(Collectors.joining("\n")), "text/turtle");
        send("POST", "/d/shacl?graph=urn:g", SHACL + names.stream().map(name -> name + " a sh:NodeShape .").collect(Collectors.joining("\n")), "text/turtle");
        assertThat(Files.size(log()) - before).isLessThan(100_000);
    }
}
