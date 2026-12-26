package io.github.arnebdt.cimnemom.nmm;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Calculations with a module that only waits. The tests of the PowSyBl module use a real calculation. */
class CalculationTest extends PermissionTestBase {

    private static final BlockingQueue<JsonNode> STARTED = new LinkedBlockingQueue<>();
    private static volatile String status;
    private static volatile int answer;
    private static volatile String functions;
    private static final BlockingQueue<String> STOPPED = new LinkedBlockingQueue<>();

    @DynamicPropertySource
    static void module(DynamicPropertyRegistry registry) throws IOException {
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> {
            var body = exchange.getRequestBody().readAllBytes();
            String text;
            if (exchange.getRequestURI().getPath().equals("/description")) {
                text = "{\"title\":\"Test\",\"version\":\"7\",\"functions\":[" + functions + "],\"parameters\":[{\"name\":\"limit\",\"title\":\"Limit\",\"group\":\"Control\",\"type\":\"BOOLEAN\",\"initial\":\"true\",\"advanced\":false}]}";
            } else if (exchange.getRequestMethod().equals("PUT")) {
                if (answer < 300) {
                    STARTED.add(JsonMapper.shared().readTree(body));
                }
                text = answer < 300 ? "{}" : "{\"detail\":\"There is no parameter x.\"}";
            } else if (exchange.getRequestMethod().equals("DELETE")) {
                STOPPED.add(exchange.getRequestURI().getPath().replaceFirst(".*/", ""));
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
                return;
            } else {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                text = "{\"id\":\"" + exchange.getRequestURI().getPath().replaceFirst(".*/", "") + "\",\"status\":\"" + status
                        + "\",\"result\":{\"converged\":true,\"values\":[{\"name\":\"Iterations\",\"value\":\"3\"}],\"milliseconds\":{\"load\":5}}}";
            }
            var bytes = text.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(exchange.getRequestMethod().equals("PUT") ? answer : 200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        registry.add("nmm.modules.test", () -> "http://localhost:" + server.getAddress().getPort());
        registry.add("nmm.modules.absent", () -> "http://localhost:1");
    }

    @BeforeEach
    void reset() throws Exception {
        STARTED.clear();
        STOPPED.clear();
        status = "CALCULATING";
        answer = 202;
        functions = "\"POWER_FLOW\",\"OUTAGES\"";
        loadSecret();
    }

    private JsonNode start(String user) throws Exception {
        return json(as(user, "POST", "/" + dataset + "/calculations?mas=" + encode(NORTH), "{\"module\":\"test\",\"parameters\":{\"limit\":\"false\"}}", "Content-Type", JSON));
    }

    private int withKey(String key, String method, String path, String body, String type) throws Exception {
        token = null;
        return send(method, path, body, "Cimnemom-Calculation", key, "Content-Type", type).statusCode();
    }

    private JsonNode waitFor(String user, String id, String expected) throws Exception {
        for (int i = 0; i < 100; i++) {
            var found = json(as(user, "GET", "/" + dataset + "/calculations/" + id, null));
            if (found.get("status").asString().equals(expected)) {
                return found;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("The calculation did not get the status " + expected);
    }

    // [utest->dsn~calculation-modules~1]
    @Test
    void describesTheModules() throws Exception {
        var modules = json(as(READER, "GET", "/modules", null));
        assertThat(modules.get(0).toString()).contains("\"name\":\"absent\"", "\"available\":false");
        assertThat(modules.get(1).toString()).contains("\"name\":\"test\"", "\"title\":\"Test\"", "\"initial\":\"true\"").doesNotContain("localhost");
    }

    // [utest->dsn~calculations~3]
    // [utest->dsn~calculation-interface~3]
    @Test
    void eachCalculationHasItsOwnBranch() throws Exception {
        var commit = json(as(BOSS, "GET", "/" + dataset + "/version/branches/main", null)).get("commit").asString();
        var first = start(BOSS);
        var second = start(BOSS);
        assertThat(first.get("commit").asString()).isEqualTo(commit);
        assertThat(first.get("from").asString()).isEqualTo("main");
        assertThat(first.get("branch").asString()).startsWith("temporary-").isNotEqualTo(second.get("branch").asString());
        assertThat(first.get("message").asString()).contains("Test (7)", commit, NORTH, "limit=false");
        var id = first.get("id").asString();
        waitFor(BOSS, id, "CALCULATING");
        status = "DONE";
        assertThat(json(as(BOSS, "GET", "/" + dataset + "/calculations/" + id + "?after=" + waitFor(BOSS, id, "DONE").get("change").asInt(), null)).get("status").asString()).isEqualTo("DONE");
        assertThat(waitFor(BOSS, id, "DONE").get("runs").get(0).get("result").toString()).contains("Iterations");
        assertThat(json(as(BOSS, "GET", "/" + dataset + "/calculations", null))).hasSize(2);
        // A calculation tells the names of its data. Thus only its author sees it.
        assertThat(json(as(ANNA, "GET", "/" + dataset + "/calculations", null))).isEmpty();
        assertProblem(as(ANNA, "GET", "/" + dataset + "/calculations/" + id, null), 404, "not_found");
        assertProblem(as(ANNA, "DELETE", "/" + dataset + "/calculations/" + id, null), 404, "not_found");
        // Without the calculation, there is no branch.
        assertThat(as(BOSS, "DELETE", "/" + dataset + "/calculations/" + id, null).statusCode()).isEqualTo(204);
        assertThat(json(as(BOSS, "GET", "/" + dataset + "/calculations", null))).hasSize(1);
        assertProblem(as(BOSS, "GET", "/" + dataset + "/version/branches/" + first.get("branch").asString(), null), 404, "not_found");
    }

    // [utest->dsn~calculations~3]
    @Test
    void aCalculationOfManyTimesHasOneBranch() throws Exception {
        var path = "/" + dataset + "/calculations";
        var body = "{\"module\":\"test\",\"scenarioTimes\":[\"" + T2 + "\",\"" + T1 + "\",\"" + T1 + "\"]}";
        assertProblem(as(BOSS, "POST", path + "?scenarioTime=" + encode(T1), body, "Content-Type", JSON), 400, "invalid");
        var calculation = json(as(BOSS, "POST", path + "?mas=" + encode(NORTH), body, "Content-Type", JSON));
        assertThat(calculation.get("runs").findValuesAsString("scenarioTime")).containsExactly(T1, T2);
        var requests = List.of(STARTED.poll(5, TimeUnit.SECONDS), STARTED.poll(5, TimeUnit.SECONDS));
        assertThat(requests).extracting(request -> request.get("branch").asString()).containsOnly(calculation.get("branch").asString());
        assertThat(requests).extracting(request -> request.get("commit").asString()).containsOnly(calculation.get("commit").asString());
        assertThat(requests.getFirst().get("authority").asString()).isEqualTo(NORTH);
        assertThat(requests.getFirst().get("message").asString()).contains("2 times from " + T1 + " to " + T2);
        // The user stops it. The module then gets the identifiers of the two runs.
        waitFor(BOSS, calculation.get("id").asString(), "CALCULATING");
        assertThat(as(BOSS, "DELETE", path + "/" + calculation.get("id").asString(), null).statusCode()).isEqualTo(204);
        assertThat(List.of(STOPPED.poll(5, TimeUnit.SECONDS), STOPPED.poll(5, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrderElementsOf(calculation.get("runs").findValuesAsString("id"));
    }

    // [utest->dsn~calculations~3]
    // [utest->dsn~calculation-keys~2]
    @Test
    void outagesHaveNoBranch() throws Exception {
        var body = "{\"module\":\"test\",\"function\":\"OUTAGES\"}";
        var calculation = json(as(BOSS, "POST", "/" + dataset + "/calculations", body, "Content-Type", JSON));
        assertThat(calculation.get("branch").isNull()).isTrue();
        var request = STARTED.poll(5, TimeUnit.SECONDS);
        assertThat(request.get("function").asString()).isEqualTo("OUTAGES");
        // Without a branch, the key permits no change.
        var key = request.get("key").asString();
        for (var path : new String[] {"/cimxml", "/cimxml?branch=", "/cimxml?branch=null", "/cimxml?branch=main"}) {
            assertThat(withKey(key, "POST", "/" + dataset + path, model(id('9'), "CoreEquipment", NORTH, T1, 2, "new"), "application/xml")).as(path).isEqualTo(403);
        }
        status = "FAILED";
        waitFor(BOSS, calculation.get("id").asString(), "FAILED");
        assertThat(as(BOSS, "DELETE", "/" + dataset + "/calculations/" + calculation.get("id").asString(), null).statusCode()).isEqualTo(204);
        functions = "\"POWER_FLOW\"";
        assertProblem(as(BOSS, "POST", "/" + dataset + "/calculations", body, "Content-Type", JSON), 400, "invalid");
    }

    // [utest->dsn~calculations~3]
    @Test
    void aFailureDeletesTheBranch() throws Exception {
        var calculation = start(BOSS);
        status = "FAILED";
        waitFor(BOSS, calculation.get("id").asString(), "FAILED");
        for (int i = 0; i < 100 && as(BOSS, "GET", "/" + dataset + "/version/branches/" + calculation.get("branch").asString(), null).statusCode() == 200; i++) {
            Thread.sleep(20);
        }
        assertProblem(as(BOSS, "GET", "/" + dataset + "/version/branches/" + calculation.get("branch").asString(), null), 404, "not_found");
        assertThat(waitFor(BOSS, calculation.get("id").asString(), "FAILED").get("branch").isNull()).isTrue();
    }

    // [utest->dsn~calculation-interface~3]
    @Test
    void rejectsACalculationThatCannotStart() throws Exception {
        var path = "/" + dataset + "/calculations";
        assertDenied(as(READER, "POST", path, "{\"module\":\"test\"}", "Content-Type", JSON));
        assertProblem(as(BOSS, "POST", path, "{\"module\":\"other\"}", "Content-Type", JSON), 400, "invalid");
        assertProblem(as(BOSS, "POST", path, "{\"module\":\"absent\"}", "Content-Type", JSON), 409, "not_loaded");
        assertProblem(as(BOSS, "POST", path + "?version=1", "{\"module\":\"test\"}", "Content-Type", JSON), 400, "invalid");
        answer = 400;
        var rejected = as(BOSS, "POST", path, "{\"module\":\"test\",\"parameters\":{\"x\":\"1\"}}", "Content-Type", JSON);
        assertProblem(rejected, 400, "invalid");
        assertThat(rejected.body()).contains("There is no parameter x.");
        assertThat(json(as(BOSS, "GET", path, null))).isEmpty();
    }

    // [utest->dsn~calculation-keys~2]
    @Test
    void aKeyPermitsOnlyOneCalculation() throws Exception {
        var calculation = start(ANNA);
        var request = STARTED.poll(5, TimeUnit.SECONDS);
        var key = request.get("key").asString();
        assertThat(request.toString()).doesNotContain("eyJ");
        var own = "/" + dataset;
        var branch = request.get("branch").asString();
        assertThat(calculation.toString()).contains(branch).doesNotContain(key);
        var commit = request.get("commit").asString();
        var sparql = own + "/sparql?commit=" + commit;
        // The module can only read the version with the inputs.
        for (var path : new String[] {own + "/context", own + "/context?branch=main", own + "/context?commit=" + commit + "&branch=main", own + "/context?commit=" + calculation.get("id").asString()}) {
            assertThat(withKey(key, "GET", path, null, JSON)).as(path).isEqualTo(403);
        }
        assertThat(withKey(key, "POST", own + "/sparql?commit=" + commit, "query=ASK%7B%7D&branch=main", "application/x-www-form-urlencoded")).isEqualTo(403);
        var all = "SELECT * { GRAPH ?g { ?s ?p ?o } }";
        assertThat(withKey(key, "GET", own + "/context?commit=" + commit, null, JSON)).isEqualTo(200);
        assertThat(withKey(key, "POST", sparql, all, "application/sparql-query")).isEqualTo(200);
        // The module has the permissions of the user, and not more.
        assertThat(send("POST", sparql, all, "Cimnemom-Calculation", key, "Content-Type", "application/sparql-query").body()).contains("eq").doesNotContain("top secret");
        var document = model(id('9'), "CoreEquipment", NORTH, T1, 2, "new");
        for (var path : new String[] {own + "/cimxml", own + "/cimxml?branch=main", own + "/cimxml?branch=" + branch + "&branch=main", own + "/cimxml/?branch=" + branch,
                own + "/update?branch=" + branch, own + "/version/merge", own + "/version/branches", own + "/calculations", "/" + dataset + "x/sparql", own + "/%73parql"}) {
            assertThat(withKey(key, "POST", path, document, "application/xml")).as(path).isEqualTo(403);
        }
        for (var path : new String[] {"/datasets", "/permissions", "/session", own + "/cimxml", own + "/data", own + "/calculations", "/index.html"}) {
            assertThat(withKey(key, "GET", path, null, JSON)).as(path).isEqualTo(403);
        }
        assertThat(withKey(key, "PUT", own + "/data", "", TURTLE)).isEqualTo(403);
        assertThat(withKey("0".repeat(64), "GET", own + "/context", null, JSON)).isEqualTo(401);
        assertThat(withKey(key, "POST", own + "/cimxml?branch=" + branch, document, "application/xml")).isEqualTo(201);
        assertThat(as(ANNA, "GET", own + "/version/history?branch=" + branch, null).body()).contains("\"author\":\"anna\"");

        status = "DONE";
        waitFor(ANNA, calculation.get("id").asString(), "DONE");
        Thread.sleep(100);
        assertThat(withKey(key, "GET", own + "/context?commit=" + commit, null, JSON)).isEqualTo(401);
    }
}
