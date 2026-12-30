package io.github.arnebdt.cimnemom.nmm;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Helps to start runs of workflows without a login, and to examine their end. */
abstract class WorkflowTestBase extends GridTestBase {

    static final String JSON = "application/json";

    static JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return JsonMapper.shared().readTree(response.body());
    }

    /** Two hours of data. The equipment has no time of its own. */
    void hours() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "good 1", EQ), model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "good 2", EQ));
    }

    static String name() {
        return "s-" + UUID.randomUUID();
    }

    /** Wait as a page does it: with the last entry of the history. */
    JsonNode end(String id) throws Exception {
        var limit = Instant.now().plusSeconds(150);
        long last = 0;
        while (true) {
            var run = json(send("GET", "/runs/" + id + "?after=" + last, null));
            for (var entry : run.get("history")) {
                assertThat(entry.get("number").asLong()).isGreaterThan(last);
                last = entry.get("number").asLong();
            }
            if (!run.get("status").asString().matches("QUEUED|RUNNING")) {
                return run;
            }
            assertThat(Instant.now()).as(run.toString()).isBefore(limit);
        }
    }

    static JsonNode step(JsonNode run, String id) {
        return run.get("steps").valueStream().filter(step -> step.get("id").asString().equals(id)).findFirst().orElseThrow();
    }

    static void assertStatus(JsonNode run, String status) {
        assertThat(run.get("status").asString()).as(run.toPrettyString()).isEqualTo(status);
    }
}
