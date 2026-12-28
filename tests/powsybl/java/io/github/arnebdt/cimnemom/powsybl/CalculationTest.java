package io.github.arnebdt.cimnemom.powsybl;

import java.util.regex.Pattern;
import java.util.UUID;
import java.util.ArrayList;
import java.nio.charset.StandardCharsets;
import com.powsybl.cgmes.conformity.Cgmes3Catalog;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.within;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A power flow from the request of a user to the result in the branch. All three services operate. */
class CalculationTest {

    private static final String BALANCE = "Distributed active power";
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final TestServices SERVICES = new TestServices();
    private static String dataset;

    @BeforeAll
    static void start() throws Exception {
        SERVICES.start();
        dataset = SERVICES.datasetWith(Cgmes3Catalog.svedala().dataSource(), ".*xml", TestServices::inService);
    }

    @AfterAll
    static void stop() {
        SERVICES.close();
    }

    private static JsonNode send(String method, String path, String body, int status) throws Exception {
        var response = HTTP.send(HttpRequest.newBuilder(URI.create(SERVICES.address() + path)).header("Content-Type", "application/json").header("Accept", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        return JsonMapper.shared().readTree(response.body());
    }

    private static JsonNode calculate(String from, String members) throws Exception {
        return calculate(dataset, from, members);
    }

    private static JsonNode calculate(String dataset, String from, String members) throws Exception {
        var state = send("POST", "/" + dataset + "/calculations" + from, "{\"module\":\"powsybl\",\"incomplete\":true" + members + "}", 202);
        while (!List.of("DONE", "FAILED").contains(state.get("status").asString())) {
            state = send("GET", "/" + dataset + "/calculations/" + state.get("id").asString() + "?after=" + state.get("change").asInt(), "", 200);
        }
        return state;
    }

    private static JsonNode run(JsonNode calculation) {
        assertThat(calculation.get("runs")).hasSize(1);
        return calculation.get("runs").get(0);
    }

    private static JsonNode value(JsonNode values, String name) {
        return values.valueStream().filter(item -> item.get("name").asString().equals(name)).findFirst().orElseThrow().get("value");
    }

    // [utest->dsn~calculation-module-interface~7]
    // [utest->dsn~powsybl-networks~3]
    @Test
    void aUserGetsTheResultInANewBranch() throws Exception {
        var module = send("GET", "/modules", "", 200).get(0);
        assertThat(module.get("version").asString()).matches("PowSyBl \\d.*, OpenLoadFlow \\d.*");
        var first = calculate("", "");
        assertThat(first.get("status").asString()).as(first.toString()).isEqualTo("DONE");
        assertThat(run(first).get("result").get("converged").asBoolean()).isTrue();
        assertThat(run(first).get("result").get("milliseconds").propertyNames()).containsExactly("load", "calculate", "store");
        // The limits come from the data. The values of the overload agree with a separate calculation in SPARQL.
        assertThat(run(first).get("result").get("values").findValuesAsString("name")).contains("Violated limits", "Highest loading");
        assertThat(run(first).get("result").get("violations").findValuesAsString("kind")).contains("OVERLOAD");
        var branch = first.get("branch").asString();
        // The result belongs to the same inputs, and the main branch did not change.
        var profiles = send("GET", "/" + dataset + "/context?branch=" + branch, "", 200).get("models").findValuesAsString("profile");
        assertThat(profiles).contains("SV", "TP");
        assertThat(send("GET", "/" + dataset + "/version/branches/main", "", 200).get("commit")).isEqualTo(first.get("commit"));
        assertThat(send("GET", "/" + dataset + "/version/history?limit=1&branch=" + branch, "", 200).get(0).get("message")).isEqualTo(first.get("message"));

        // The network is still in memory. A calculation can also start from a temporary branch, for example from an edit.
        var second = calculate("?branch=" + branch, ",\"parameters\":{\"useReactiveLimits\":\"false\"}");
        assertThat(second.get("status").asString()).as(second.toString()).isEqualTo("DONE");
        assertThat(run(second).get("result").get("milliseconds").get("load").asLong()).isLessThan(run(first).get("result").get("milliseconds").get("load").asLong());

        // Without a step, there is no solution. Then there is also no result.
        var tooFew = ",\"parameters\":{\"maxNewtonRaphsonIterations\":\"1\",\"voltageInitMode\":\"UNIFORM_VALUES\"}";
        var failed = calculate("", tooFew);
        // Nothing changed, but a calculation without a solution must not become a success.
        assertThat(calculate("", tooFew).get("status").asString()).isEqualTo("FAILED");
        assertThat(failed.get("status").asString()).isEqualTo("FAILED");
        assertThat(run(failed).get("problem").asString()).contains("no solution");
        var last = calculate("", "");
        assertThat(last.get("status").asString()).isEqualTo("DONE");
        // A repetition without a change has the same values, and not zero.
        assertThat(run(calculate("", "")).get("result").get("values")).isEqualTo(run(last).get("result").get("values"));

        // If the user selects the start values, the calculation does not continue from the last result. Its balance must be the same.
        var direct = run(calculate("", ",\"parameters\":{\"voltageInitMode\":\"DC_VALUES\"}")).get("result").get("values");
        assertThat(value(direct, "Iterations").asInt()).isPositive();
        assertThat(value(direct, BALANCE).asDouble()).isCloseTo(value(run(last).get("result").get("values"), BALANCE).asDouble(), within(0.5));
        assertThat(run(calculate("", "")).get("result").get("values")).isEqualTo(direct);

        var wrong = calculate("", ",\"authority\":\"http://other.example/\"");
        assertThat(run(wrong).get("problem").asString()).contains("contains no model of http://other.example/");
        assertThat(send("POST", "/" + dataset + "/calculations", "{\"module\":\"powsybl\",\"parameters\":{\"debugDir\":\"/tmp\"}}", 400).get("detail").asString()).contains("no parameter debugDir");
    }

    // [utest->dsn~powsybl-outages~4]
    @Test
    void outagesGiveAReportAndChangeNothing() throws Exception {
        assertThat(send("GET", "/modules", "", 200).get(0).get("functions").toString()).isEqualTo("[\"POWER_FLOW\",\"OUTAGES\",\"CAPACITY\"]");
        var before = run(calculate("", "")).get("result").get("values");
        var state = calculate("", ",\"function\":\"OUTAGES\",\"parameters\":{\"outageKinds\":\"LINE,TRANSFORMER\"}");
        assertThat(state.get("status").asString()).as(state.toString()).isEqualTo("DONE");
        assertThat(state.get("branch").isNull()).isTrue();
        assertThat(state.get("message").asString()).startsWith("Outages (N-1) with PowSyBl");
        var result = run(state).get("result");
        assertThat(value(result.get("values"), "Examined outages").asInt()).isPositive();
        assertThat(result.get("outages").get(0).propertyNames()).containsExactly("object", "name", "kind", "status", "lostLoad", "lostGeneration", "count", "violations");
        assertThat(result.get("outages").findValuesAsString("kind")).doesNotContain("GENERATOR");
        assertThat(result.get("milliseconds").propertyNames()).containsExactly("load", "calculate", "outages");
        // The next power flow uses the same network. The outages must have no effect on it.
        var after = run(calculate("", "")).get("result").get("values");
        assertThat(value(after, BALANCE).asDouble()).isCloseTo(value(before, BALANCE).asDouble(), within(0.5));
        assertThat(value(after, "Highest loading").asDouble()).isCloseTo(value(before, "Highest loading").asDouble(), within(0.1));
    }

    // [utest->dsn~powsybl-capacity~2]
    @Test
    void theCapacityIsAReport() throws Exception {
        var state = calculate("", ",\"function\":\"CAPACITY\",\"parameters\":{\"capacityKind\":\"GENERATION\",\"capacityMinNominalVoltage\":\"100\"}");
        assertThat(state.get("status").asString()).as(state.toString()).isEqualTo("DONE");
        assertThat(state.get("branch").isNull()).isTrue();
        var result = run(state).get("result");
        assertThat(value(result.get("values"), "Examined places").asInt()).isEqualTo(result.get("capacities").size()).isPositive();
        assertThat(result.get("capacities").get(0).propertyNames()).containsExactly("object", "name", "nominalVoltage", "capacity", "limit", "reason");
        assertThat(run(calculate("", "")).get("status").asString()).isEqualTo("DONE");
    }

    /** Each time has other loads. The results must belong to their time, although the module calculates two times at the same time. */
    // [utest->dsn~powsybl-networks~3]
    @Test
    void calculatesManyTimesInParallel() throws Exception {
        var source = Cgmes3Catalog.svedala().dataSource();
        var several = SERVICES.datasetWith(source, ".*EQ.*xml");
        var name = source.listNames(".*SSH.*xml").iterator().next();
        String text;
        try (var in = source.newInputStream(name)) {
            text = TestServices.inService(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        var times = new ArrayList<String>();
        for (int i = 0; i < 6; i++) {
            var time = "2030-01-01T0" + i + ":30:00Z";
            times.add(time);
            double factor = 0.97 + i * 0.01;
            var changed = Pattern.compile("(<cim:EnergyConsumer\\.p>)([^<]*)").matcher(text).replaceAll(found -> found.group(1) + Double.parseDouble(found.group(2)) * factor)
                    .replaceFirst("(FullModel rdf:about=\")[^\"]*", "$1urn:uuid:" + UUID.randomUUID()).replaceFirst("(Model\\.scenarioTime>)[^<]*", "$1" + time);
            assertThat(SERVICES.send("POST", "/" + several + "/cimxml", changed.getBytes(StandardCharsets.UTF_8), "application/xml").statusCode()).isEqualTo(201);
        }
        var state = calculate(several, "", ",\"scenarioTimes\":[\"" + String.join("\",\"", times) + "\"]");
        assertThat(state.get("runs").findValuesAsString("status")).as(state.toString()).containsOnly("DONE").hasSize(6);
        var balances = new ArrayList<Double>();
        state.get("runs").forEach(run -> balances.add(value(run.get("result").get("values"), BALANCE).asDouble()));
        // More load needs more power from the generators.
        assertThat(balances).isSorted().doesNotHaveDuplicates();
        // The balance is the same as in a calculation that does not continue from a different time.
        var alone = calculate(several, "?scenarioTime=" + times.get(4), ",\"parameters\":{\"voltageInitMode\":\"DC_VALUES\"}");
        assertThat(value(run(alone).get("result").get("values"), BALANCE).asDouble()).isCloseTo(balances.get(4), within(0.5));
        for (var time : times) {
            var models = send("GET", "/" + several + "/context?branch=" + state.get("branch").asString() + "&scenarioTime=" + time, "", 200);
            assertThat(models.get("models").findValuesAsString("profile")).as(models.toString()).contains("SV", "TP", "SSH");
        }
    }

    // [utest->dsn~powsybl-parameters~4]
    @Test
    void examinesTheParameters() {
        var all = Parameters.descriptions();
        assertThat(all).hasSizeGreaterThan(60).allSatisfy(item -> {
            assertThat(item.title()).isNotBlank();
            // The usual values must be permitted.
            assertThat(Parameters.examine(Map.of(item.name(), item.initial()))).isEmpty();
        });
        assertThat(all).extracting(Parameters.Parameter::name).doesNotContain("debugDir", "networkCacheEnabled").doesNotHaveDuplicates();
        for (var bad : List.of(Map.of("distributedSlack", "yes"), Map.of("balanceType", "X"), Map.of("maxOuterLoopIterations", "1.5"), Map.of("slackBusPMaxMismatch", "NaN"),
                Map.of("slackBusCountryFilter", "BE,XX"), Map.of("debugDir", "/tmp"))) {
            assertThatThrownBy(() -> Parameters.examine(bad)).isInstanceOf(VersionException.class);
        }
        var changed = Parameters.of(Parameters.examine(Map.of("distributedSlack", "false", "maxOuterLoopIterations", "7", "slackBusCountryFilter", "BE,NL")));
        assertThat(changed.isDistributedSlack()).isFalse();
        var specific = changed.getExtension(com.powsybl.openloadflow.OpenLoadFlowParameters.class);
        assertThat(specific.getMaxOuterLoopIterations()).isEqualTo(7);
        assertThat(specific.getSlackBusCountryFilter()).hasSize(2);
        assertThat(specific.isNetworkCacheEnabled()).isFalse();
    }
}
