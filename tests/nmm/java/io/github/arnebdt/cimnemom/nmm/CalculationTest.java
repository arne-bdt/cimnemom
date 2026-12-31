package io.github.arnebdt.cimnemom.nmm;

import com.sun.net.httpserver.HttpServer;
import io.github.arnebdt.cimnemom.nmm.calculation.Calculations;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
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
    /** The status of a run that is different from the others. */
    private static final Map<String, String> SINGLE = new ConcurrentHashMap<>();
    /** The next answers of the module, before all others. */
    private static final Queue<String> NEXT = new ConcurrentLinkedQueue<>();
    /** More members of each result */
    private static volatile String more;
    private static volatile Duration startTime;
    private static volatile Duration stopTime;

    @Autowired
    private Calculations calculations;

    @Override
    String type() {
        return "STUDY";
    }

    @DynamicPropertySource
    static void module(DynamicPropertyRegistry registry) throws IOException {
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> {
            var body = exchange.getRequestBody().readAllBytes();
            String text;
            if (exchange.getRequestURI().getPath().equals("/description")) {
                text = "{\"title\":\"Test\",\"version\":\"7\",\"functions\":[" + functions + "],\"parameters\":[{\"name\":\"limit\",\"title\":\"Limit\",\"group\":\"Control\",\"type\":\"BOOLEAN\",\"initial\":\"true\",\"advanced\":false}],\"limits\":[{\"setting\":\"test.max-violations\",\"value\":50},{\"setting\":\"test.status-wait\",\"value\":40,\"unit\":\"s\"}]}";
            } else if (exchange.getRequestMethod().equals("PUT")) {
                if (answer < 300) {
                    STARTED.add(JsonMapper.shared().readTree(body));
                }
                pause(startTime);
                text = answer < 300 ? "{}" : "{\"detail\":\"There is no parameter x.\"}";
            } else if (exchange.getRequestMethod().equals("DELETE")) {
                STOPPED.add(exchange.getRequestURI().getPath().replaceFirst(".*/", ""));
                pause(stopTime);
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
                return;
            } else {
                pause(Duration.ofMillis(50));
                var id = exchange.getRequestURI().getPath().replaceFirst(".*/", "");
                var next = NEXT.poll();
                text = "{\"id\":\"" + id + "\",\"status\":\"" + (next != null ? next : SINGLE.getOrDefault(id, status))
                        + "\",\"result\":{\"converged\":true,\"values\":[{\"name\":\"Iterations\",\"value\":\"3\"}]," + more + "\"milliseconds\":{\"load\":5}}}";
            }
            var bytes = text.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(exchange.getRequestMethod().equals("PUT") ? answer : text.contains("\"GONE\"") ? 404 : text.contains("\"BROKEN\"") ? 503 : 200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        registry.add("nmm.modules.test", () -> "http://localhost:" + server.getAddress().getPort());
        registry.add("nmm.calculation-entries", () -> 1000);
        registry.add("nmm.calculations.max-times", () -> 1000);
        registry.add("nmm.calculations.user-wait", () -> "2500ms");
        registry.add("nmm.modules.absent", () -> "http://localhost:1");
    }

    private static void pause(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @BeforeEach
    void reset() throws Exception {
        // The calculations of the test before must not send a stop later.
        calculations.destroy();
        SINGLE.clear();
        NEXT.clear();
        startTime = Duration.ZERO;
        stopTime = Duration.ZERO;
        STARTED.clear();
        STOPPED.clear();
        more = "";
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

    // [utest->dsn~calculation-modules~2]
    @Test
    void describesTheModules() throws Exception {
        var modules = json(as(READER, "GET", "/modules", null));
        assertThat(modules.get(0).toString()).contains("\"name\":\"absent\"", "\"available\":false");
        assertThat(modules.get(1).toString()).contains("\"name\":\"test\"", "\"title\":\"Test\"", "\"initial\":\"true\"", "{\"setting\":\"test.max-violations\",\"value\":50}").doesNotContain("localhost");
    }

    // [utest->dsn~calculations~10]
    // [utest->dsn~calculation-interface~8]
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

    // [utest->dsn~calculations~10]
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

    /** The user must see that places are absent, because they are the places with the most capacity. */
    // [utest->dsn~calculations~10]
    // [utest->dsn~calculation-interface~8]
    @Test
    void aLongReportTellsHowMuchIsAbsent() throws Exception {
        more = IntStream.range(0, 600).mapToObj(i -> "{\"object\":\"urn:" + i + "\",\"name\":\"" + i + "\",\"nominalVoltage\":380,\"capacity\":" + i + "}")
                .collect(Collectors.joining(",", "\"capacities\":[", "],"));
        status = "DONE";
        var one = start(BOSS).get("id").asString();
        var complete = waitFor(BOSS, one, "DONE").get("runs").get(0).get("result");
        assertThat(complete.get("capacities")).hasSize(600);
        assertThat(complete.has("leftOut")).isFalse();
        // The two times share the limit of 1000 entries.
        var two = startTimes(2).get("id").asString();
        waitFor(BOSS, two, "DONE").get("runs").forEach(run -> {
            assertThat(run.get("result").get("capacities")).hasSize(500);
            assertThat(run.get("result").get("capacities").get(0).get("capacity").asInt()).isZero();
            assertThat(run.get("result").get("leftOut").asInt()).isEqualTo(100);
        });
    }

    // [utest->dsn~calculations~10]
    @Test
    void tellsThatTheModuleForgotTheCalculation() throws Exception {
        var id = start(BOSS).get("id").asString();
        waitFor(BOSS, id, "CALCULATING");
        status = "GONE";
        assertThat(waitFor(BOSS, id, "FAILED").get("runs").get(0).get("problem").asString()).contains("does not know this calculation");
    }

    // [utest->dsn~calculations~10]
    @Test
    void aModuleThatDoesNotAnswerForAMomentIsNoFailure() throws Exception {
        // After 2.5 s without an answer the calculation ends, but each correct answer starts a new time.
        NEXT.addAll(List.of("BROKEN", "BROKEN", "CALCULATING", "BROKEN", "BROKEN", "DONE"));
        waitFor(BOSS, start(BOSS).get("id").asString(), "DONE");
        assertThat(NEXT).isEmpty();
        status = "BROKEN";
        var calculation = start(BOSS);
        assertThat(waitFor(BOSS, calculation.get("id").asString(), "FAILED").get("runs").get(0).get("problem").asString()).isEqualTo("The module test does not answer.");
        assertNoBranchSoon(calculation);
    }

    // [utest->dsn~calculations~10]
    @Test
    void aCalculationHasATimeLimit() throws Exception {
        var limit = ReflectionTestUtils.getField(calculations, "timeout");
        ReflectionTestUtils.setField(calculations, "timeout", Duration.ofMillis(300));
        try {
            // The time in the queue of the module does not count.
            status = "WAITING";
            var calculation = start(BOSS);
            var id = calculation.get("id").asString();
            var key = STARTED.poll(5, TimeUnit.SECONDS).get("key").asString();
            Thread.sleep(600);
            waitFor(BOSS, id, "WAITING");
            status = "CALCULATING";
            assertThat(waitFor(BOSS, id, "FAILED").get("runs").get(0).get("problem").asString()).contains("more time than the limit");
            // The module must not continue, and it cannot read data now.
            assertThat(STOPPED.poll(5, TimeUnit.SECONDS)).isEqualTo(calculation.get("runs").get(0).get("id").asString());
            assertNoBranchSoon(calculation);
            assertThat(withKey(key, "GET", "/" + dataset + "/context?commit=" + calculation.get("commit").asString(), null, JSON)).isEqualTo(401);
        } finally {
            ReflectionTestUtils.setField(calculations, "timeout", limit);
        }
    }

    // [utest->dsn~calculations~10]
    @Test
    void aCalculationHasALimitForItsTimes() throws Exception {
        var times = IntStream.range(0, 1001).mapToObj(i -> "\"" + Instant.parse(T1).plus(Duration.ofHours(i)) + "\"").collect(Collectors.joining(","));
        var rejected = as(BOSS, "POST", "/" + dataset + "/calculations?mas=" + encode(NORTH), "{\"module\":\"test\",\"scenarioTimes\":[" + times + "]}", "Content-Type", JSON);
        assertProblem(rejected, 400, "invalid");
        assertThat(rejected.body()).contains("1000 times at most", "nmm.calculations.max-times");
        assertThat(STARTED).isEmpty();
    }

    /** The service deletes the branch a moment after the end of the calculation. */
    private void assertNoBranchSoon(JsonNode calculation) throws Exception {
        for (int i = 0; i < 100 && as(BOSS, "GET", "/" + dataset + "/version/branches/" + calculation.get("branch").asString(), null).statusCode() == 200; i++) {
            Thread.sleep(20);
        }
        assertNoBranch(calculation);
    }

    private JsonNode startTimes(int number) throws Exception {
        var times = IntStream.range(0, number).mapToObj(i -> "\"" + Instant.parse(T1).plus(Duration.ofHours(i)) + "\"").collect(Collectors.joining(","));
        return json(as(BOSS, "POST", "/" + dataset + "/calculations?mas=" + encode(NORTH), "{\"module\":\"test\",\"scenarioTimes\":[" + times + "]}", "Content-Type", JSON));
    }

    private JsonNode stop(String id) throws Exception {
        return json(as(BOSS, "POST", "/" + dataset + "/calculations/" + id + "/stop", ""));
    }

    private void assertNoBranch(JsonNode calculation) throws Exception {
        assertProblem(as(BOSS, "GET", "/" + dataset + "/version/branches/" + calculation.get("branch").asString(), null), 404, "not_found");
    }

    // [utest->dsn~calculations~10]
    // [utest->dsn~calculation-interface~8]
    // [utest->dsn~calculation-keys~5]
    @Test
    void aStoppedCalculationStaysInTheList() throws Exception {
        var calculation = startTimes(2);
        var id = calculation.get("id").asString();
        var runs = calculation.get("runs").findValuesAsString("id");
        var key = STARTED.poll(5, TimeUnit.SECONDS).get("key").asString();
        SINGLE.put(runs.getFirst(), "DONE");
        waitFor(BOSS, id, "CALCULATING");
        while (json(as(BOSS, "GET", "/" + dataset + "/calculations/" + id, null)).findValuesAsString("status").stream().noneMatch("DONE"::equals)) {
            Thread.sleep(20);
        }
        assertDenied(as(READER, "POST", "/" + dataset + "/calculations/" + id + "/stop", ""));
        assertProblem(as(ANNA, "POST", "/" + dataset + "/calculations/" + id + "/stop", ""), 404, "not_found");
        // The user does not wait for a module that does not answer.
        stopTime = Duration.ofSeconds(3);
        var begin = Instant.now();
        var stopped = stop(id);
        assertThat(Duration.between(begin, Instant.now())).isLessThan(Duration.ofSeconds(2));
        assertThat(stopped.get("status").asString()).isEqualTo("STOPPED");
        assertThat(stopped.get("branch").isNull()).isTrue();
        assertThat(stopped.get("runs").findValuesAsString("status")).containsExactly("DONE", "STOPPED");
        assertThat(stopped.get("runs").get(0).get("result").toString()).contains("Iterations");
        assertNoBranch(calculation);
        assertThat(withKey(key, "GET", "/" + dataset + "/context?commit=" + calculation.get("commit").asString(), null, JSON)).isEqualTo(401);
        assertThat(STOPPED.poll(5, TimeUnit.SECONDS)).isEqualTo(runs.getLast());
        // A module tells a failure after a stop. This changes nothing.
        status = "FAILED";
        Thread.sleep(300);
        assertThat(stop(id)).isEqualTo(stopped);
        assertThat(STOPPED).isEmpty();
        assertThat(as(BOSS, "DELETE", "/" + dataset + "/calculations/" + id, null).statusCode()).isEqualTo(204);
        assertProblem(as(BOSS, "GET", "/" + dataset + "/calculations/" + id, null), 404, "not_found");
    }

    // [utest->dsn~calculations~10]
    @Test
    void aUserCanStopDuringTheStart() throws Exception {
        startTime = Duration.ofMillis(300);
        var own = "/" + dataset + "/calculations";
        // Other requests use the token of the test at the same time.
        var request = request("POST", own + "?mas=" + encode(NORTH), ("{\"module\":\"test\",\"scenarioTimes\":[\"" + T1 + "\",\"" + T2 + "\",\"2026-01-01T02:30:00Z\",\"2026-01-01T03:30:00Z\"]}").getBytes(StandardCharsets.UTF_8),
                "Content-Type", JSON);
        assertThat(token).isEqualTo(BOSS);
        var starting = CompletableFuture.supplyAsync(() -> client.sendAsync(request, java.net.http.HttpResponse.BodyHandlers.ofString()).join());
        assertThat(STARTED.poll(5, TimeUnit.SECONDS)).isNotNull();
        var found = json(as(BOSS, "GET", own, null));
        assertThat(found).hasSize(1);
        var calculation = found.get(0);
        assertThat(stop(calculation.get("id").asString()).get("status").asString()).isEqualTo("STOPPED");
        assertNoBranch(calculation);
        assertThat(json(starting.get(5, TimeUnit.SECONDS)).get("status").asString()).isEqualTo("STOPPED");
        // The module gets no more runs, and it gets one more stop for the run that started at the same time.
        assertThat(STARTED).hasSizeLessThan(2);
        assertThat(STOPPED.stream().filter(calculation.get("runs").get(0).get("id").asString()::equals)).hasSizeGreaterThan(1);
    }

    // [utest->dsn~calculations~10]
    @Test
    void theEndOfTheServiceStopsOpenCalculations() throws Exception {
        var ended = start(BOSS);
        SINGLE.put(ended.get("runs").get(0).get("id").asString(), "DONE");
        waitFor(BOSS, ended.get("id").asString(), "DONE");
        var open = startTimes(50);
        // With this delay, the module needs more time than the limit of the service.
        stopTime = Duration.ofSeconds(3);
        var begin = Instant.now();
        calculations.destroy();
        assertThat(Duration.between(begin, Instant.now())).isBetween(Duration.ofSeconds(5), Duration.ofSeconds(8));
        // The first requests did not wait for each other.
        assertThat(STOPPED).hasSizeGreaterThanOrEqualTo(20);
        assertNoBranch(open);
        assertThat(as(BOSS, "GET", "/" + dataset + "/version/branches/" + ended.get("branch").asString(), null).statusCode()).isEqualTo(200);
    }

    // [utest->dsn~calculation-interface~8]
    @Test
    void theOverviewContainsAllDatasets() throws Exception {
        var first = dataset;
        var waiting = startTimes(2).get("id").asString();
        dataset = first + "-second";
        assertThat(as(ADMIN, "PUT", "/datasets/" + dataset + "?type=STUDY", "").statusCode()).isLessThan(300);
        loadSecret();
        status = "FAILED";
        var failed = start(BOSS);
        waitFor(BOSS, failed.get("id").asString(), "FAILED");
        var all = overview(BOSS);
        assertThat(all).extracting(item -> item.get("dataset").asString()).startsWith(dataset, first);
        var newest = all.getFirst();
        assertThat(newest.toString()).contains("\"function\":\"POWER_FLOW\"", "\"status\":\"FAILED\"", "\"from\":\"main\"", NORTH).doesNotContain("runs", "Iterations");
        assertThat(newest.get("times").toString()).startsWith("{\"all\":1,\"waiting\":0,\"active\":0,\"done\":0,\"failed\":1,\"stopped\":0");
        assertThat(newest.get("ended").isNull()).isFalse();
        assertThat(all.get(1).get("id").asString()).isEqualTo(waiting);
        assertThat(all.get(1).get("times").get("last").asString()).isEqualTo(T2);
        assertThat(overview(ANNA)).noneMatch(item -> item.get("dataset").asString().startsWith(first));
        // Without a permission, the dataset does not exist for the user.
        grant(entries(entry("user:boss", dataset, "EQ", ALL, true)));
        assertThat(overview(BOSS)).extracting(item -> item.get("dataset").asString()).contains(dataset).doesNotContain(first);
        grant(GRANTS);
        assertThat(as(ADMIN, "DELETE", "/datasets/" + dataset, null).statusCode()).isEqualTo(204);
        assertThat(overview(BOSS)).extracting(item -> item.get("dataset").asString()).contains(first).doesNotContain(dataset);
        dataset = first;
    }

    private List<JsonNode> overview(String user) throws Exception {
        return json(as(user, "GET", "/calculations", null)).valueStream().toList();
    }

    // [utest->dsn~calculations~10]
    @Test
    void theDurationDoesNotIncludeTheQueue() throws Exception {
        status = "WAITING";
        var id = start(BOSS).get("id").asString();
        Thread.sleep(1000);
        assertThat(overview(BOSS).getFirst().get("started").isNull()).isTrue();
        assertThat(overview(BOSS).getFirst().get("milliseconds").asLong()).isGreaterThanOrEqualTo(1000);
        status = "DONE";
        waitFor(BOSS, id, "DONE");
        assertThat(overview(BOSS).getFirst().get("milliseconds").asLong()).isLessThan(1000);
    }

    // [utest->dsn~calculations~10]
    // [utest->dsn~calculation-keys~5]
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

    // [utest->dsn~calculations~10]
    @Test
    void aFailureDeletesTheBranch() throws Exception {
        var calculation = start(BOSS);
        status = "FAILED";
        waitFor(BOSS, calculation.get("id").asString(), "FAILED");
        assertNoBranchSoon(calculation);
        assertThat(waitFor(BOSS, calculation.get("id").asString(), "FAILED").get("branch").isNull()).isTrue();
    }

    // [utest->dsn~calculation-interface~8]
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
        answer = 500;
        assertProblem(as(BOSS, "POST", path, "{\"module\":\"test\"}", "Content-Type", JSON), 409, "not_loaded");
        assertThat(json(as(BOSS, "GET", path, null))).isEmpty();
    }

    // [utest->dsn~calculation-keys~5]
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

    // [utest->dsn~calculations~10]
    @Test
    void aUserCannotStartCalculationsWithoutEnd() throws Exception {
        var first = start(BOSS);
        for (int i = 1; i < 50; i++) {
            start(BOSS);
        }
        var body = "{\"module\":\"test\"}";
        assertProblem(as(BOSS, "POST", "/" + dataset + "/calculations?mas=" + encode(NORTH), body, "Content-Type", JSON), 429, "too_many");
        assertThat(STARTED).hasSize(50);
        // Each user has an own limit, and the end of a calculation permits the next one.
        start(ANNA);
        assertThat(as(BOSS, "DELETE", "/" + dataset + "/calculations/" + first.get("id").asString(), null).statusCode()).isEqualTo(204);
        start(BOSS);
    }
}
