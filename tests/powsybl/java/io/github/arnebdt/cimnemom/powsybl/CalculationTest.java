package io.github.arnebdt.cimnemom.powsybl;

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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A power flow from the request of a user to the result in the branch. All three services operate. */
class CalculationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final TestServices SERVICES = new TestServices();
    private static String dataset;

    @BeforeAll
    static void start() throws Exception {
        SERVICES.start();
        dataset = SERVICES.datasetWith(Cgmes3Catalog.svedala().dataSource(), ".*xml");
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
        var state = send("POST", "/" + dataset + "/calculations" + from, "{\"module\":\"powsybl\",\"incomplete\":true" + members + "}", 202);
        while (!List.of("DONE", "FAILED").contains(state.get("status").asString())) {
            state = send("GET", "/" + dataset + "/calculations/" + state.get("id").asString() + "?after=" + state.get("status").asString(), "", 200);
        }
        return state;
    }

    // [utest->dsn~calculation-module-interface~1]
    // [utest->dsn~powsybl-networks~1]
    @Test
    void aUserGetsTheResultInANewBranch() throws Exception {
        var module = send("GET", "/modules", "", 200).get(0);
        assertThat(module.get("version").asString()).matches("PowSyBl \\d.*, OpenLoadFlow \\d.*");
        var first = calculate("", "");
        assertThat(first.get("status").asString()).as(first.toString()).isEqualTo("DONE");
        assertThat(first.get("result").get("converged").asBoolean()).isTrue();
        assertThat(first.get("result").get("milliseconds").propertyNames()).containsExactly("load", "calculate", "store");
        var branch = first.get("branch").asString();
        // The result belongs to the same inputs, and the main branch did not change.
        var profiles = send("GET", "/" + dataset + "/context?branch=" + branch, "", 200).get("models").findValuesAsString("profile");
        assertThat(profiles).contains("SV", "TP");
        assertThat(send("GET", "/" + dataset + "/version/branches/main", "", 200).get("commit")).isEqualTo(first.get("commit"));
        assertThat(send("GET", "/" + dataset + "/version/history?limit=1&branch=" + branch, "", 200).get(0).get("message")).isEqualTo(first.get("message"));

        // The network is still in memory. A calculation can also start from a temporary branch, for example from an edit.
        var second = calculate("?branch=" + branch, ",\"parameters\":{\"useReactiveLimits\":\"false\"}");
        assertThat(second.get("status").asString()).as(second.toString()).isEqualTo("DONE");
        assertThat(second.get("result").get("milliseconds").get("load").asLong()).isLessThan(first.get("result").get("milliseconds").get("load").asLong());

        // Without a step, there is no solution. Then there is also no result.
        var tooFew = ",\"parameters\":{\"maxNewtonRaphsonIterations\":\"1\",\"voltageInitMode\":\"UNIFORM_VALUES\"}";
        var failed = calculate("", tooFew);
        // The cache of OpenLoadFlow would tell a success now, because nothing changed.
        assertThat(calculate("", tooFew).get("status").asString()).isEqualTo("FAILED");
        assertThat(failed.get("status").asString()).isEqualTo("FAILED");
        assertThat(failed.get("problem").asString()).contains("no solution");
        assertThat(send("GET", "/" + dataset + "/version/branches/" + failed.get("branch").asString(), "", 200).get("commit")).isEqualTo(failed.get("commit"));
        var last = calculate("", "");
        assertThat(last.get("status").asString()).isEqualTo("DONE");
        // A repetition without a change has the same values, and not zero.
        assertThat(calculate("", "").get("result").get("values")).isEqualTo(last.get("result").get("values"));

        assertThat(send("POST", "/" + dataset + "/calculations", "{\"module\":\"powsybl\",\"parameters\":{\"debugDir\":\"/tmp\"}}", 400).get("detail").asString()).contains("no parameter debugDir");
    }

    // [utest->dsn~powsybl-parameters~1]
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
        assertThat(specific.isNetworkCacheEnabled()).isTrue();
    }
}
