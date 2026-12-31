package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/** A user selects the type of a dataset, and an administrator confirms the types of old datasets and of the profiles. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DatasetTypeTest extends GridTestBase {

    private static final String JSON = "application/json";
    private static final String PROJECT = "{\"title\":\"Wind\",\"branch\":\"wind\",\"target\":\"2030-01-01\"}";

    private String get(String path) throws Exception {
        var response = send("GET", path, null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body();
    }

    private HttpResponse<String> select(String type) throws Exception {
        return send("PUT", "/datasets/" + dataset + "/type", "\"" + type + "\"", "Content-Type", JSON);
    }

    private HttpResponse<String> profiles(String types) throws Exception {
        return send("PUT", "/" + dataset + "/profile-types", "{\"profiles\":" + types + "}", "Content-Type", JSON);
    }

    private void make(String type) throws Exception {
        dataset = "d" + UUID.randomUUID();
        assertThat(send("PUT", "/datasets/" + dataset + "?type=" + type, null).statusCode()).isEqualTo(201);
    }

    private String proposal() throws Exception {
        return get("/datasets/" + dataset + "/type");
    }

    private String session() throws Exception {
        return get("/session?dataset=" + dataset);
    }

    // [utest->dsn~dataset-type-choice~1]
    // [utest->dsn~session-interface~3]
    @Test
    void aUserSelectsTheTypeOfANewDataset() throws Exception {
        assertThat(session()).contains("\"content\":\"TEST\"", "\"type\":null");
        assertThat(get("/session")).contains("\"type\":null");
        make("MASTER_DATA");
        assertThat(session()).contains("\"content\":\"TEST\"", "\"type\":\"MASTER_DATA\"");
        assertThat(proposal()).isEqualTo("{\"type\":\"MASTER_DATA\",\"problems\":{}}");
        // Without data, the decision can change.
        assertThat(select("STUDY").statusCode()).isEqualTo(204);
        assertThat(session()).contains("\"content\":\"STUDY\"", "\"type\":\"STUDY\"");
        make("STUDY");
        assertThat(session()).contains("\"content\":\"STUDY\"", "\"type\":\"STUDY\"");
        assertProblem(send("GET", "/" + dataset + "/study", null), 404, "not_found");
        assertProblem(send("PUT", "/datasets/" + dataset + "/content", "\"OFFICIAL\"", "Content-Type", JSON), 400, "invalid");
        assertThat(send("PUT", "/datasets/other-" + dataset + "?type=OTHER", null).statusCode()).isEqualTo(400);
        assertThat(send("GET", "/other-" + dataset + "/models", null).statusCode()).isEqualTo(404);
        assertProblem(send("GET", "/datasets/other-" + dataset + "/type", null), 404, "not_found");
    }

    // [utest->dsn~dataset-type-choice~1]
    @Test
    void theServiceProposesATypeForAnOldDataset() throws Exception {
        assertThat(proposal()).contains("\"proposal\":\"MASTER_DATA\"", "no operating data and no times");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        assertThat(proposal()).doesNotContain("\"proposal\"").contains("The models of the dataset have times", "probably no study");
        assertProblem(select("MASTER_DATA"), 400, "invalid");
        load(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ));
        assertThat(proposal()).contains("\"proposal\":\"STUDY\"", "operating data and no projects").doesNotContain("SSH", "north");
        // The proposal alone changes nothing.
        assertThat(session()).contains("\"content\":\"TEST\"", "\"type\":null");
        assertThat(send("PUT", "/datasets/" + dataset + "/content", "\"OFFICIAL\"", "Content-Type", JSON).statusCode()).isEqualTo(204);
        assertThat(proposal()).doesNotContain("\"proposal\"").contains("official data");
        assertProblem(select("STUDY"), 400, "invalid");
        assertThat(send("PUT", "/datasets/" + dataset + "/content", "\"TEST\"", "Content-Type", JSON).statusCode()).isEqualTo(204);

        assertThat(select("STUDY").statusCode()).isEqualTo(204);
        assertThat(select("STUDY").statusCode()).isEqualTo(204);
        assertThat(proposal()).isEqualTo("{\"type\":\"STUDY\",\"problems\":{}}");
        var change = select("MASTER_DATA");
        assertProblem(change, 400, "invalid");
        assertThat(change.body()).contains("its type cannot change. Its type is study.");
    }

    // [utest->dsn~dataset-type-choice~1]
    @Test
    void theServiceExaminesAllBranches() throws Exception {
        assertThat(send("POST", "/" + dataset + "/version/branches", "{\"name\":\"work\"}", "Content-Type", JSON).statusCode()).isEqualTo(201);
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq").getBytes(StandardCharsets.UTF_8), "application/xml", "branch=work");
        assertThat(proposal()).contains("The models of the dataset have times");
        assertThat(send("POST", "/datasets/" + dataset + "/unload?branch=work", "").statusCode()).isEqualTo(204);
        assertThat(proposal()).contains("Load all branches first").doesNotContain("\"proposal\"");
        assertProblem(select("MASTER_DATA"), 400, "invalid");
    }

    // [utest->dsn~project-records~2]
    @Test
    void aStudyKeepsItsProjectsButGetsNoNewOnes() throws Exception {
        var made = send("POST", "/" + dataset + "/projects", PROJECT, "Content-Type", JSON);
        assertThat(made.statusCode()).as(made.body()).isEqualTo(201);
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ));
        assertThat(proposal()).doesNotContain("\"proposal\"").contains("The dataset has projects");
        assertThat(select("STUDY").statusCode()).isEqualTo(204);

        var path = made.headers().firstValue("Location").orElseThrow().replaceFirst("^https?://[^/]*", "");
        assertThat(get(path)).contains("Wind");
        assertThat(send("POST", path, "{\"title\":\"Wind park\"}", "Content-Type", JSON).statusCode()).isEqualTo(200);
        assertThat(send("POST", path + "/update", "{}", "Content-Type", JSON).statusCode()).isEqualTo(200);
        assertThat(send("POST", path, "{\"status\":\"CANCELLED\"}", "Content-Type", JSON).statusCode()).isEqualTo(200);
        var refused = send("POST", "/" + dataset + "/projects", PROJECT.replace("wind", "sun"), "Content-Type", JSON);
        assertProblem(refused, 400, "invalid");
        assertThat(refused.body()).contains("A study cannot have new projects.");
        assertThat(get("/" + dataset + "/version/refs")).doesNotContain("\"sun\"");
        make("MASTER_DATA");
        assertThat(send("POST", "/" + dataset + "/projects", PROJECT, "Content-Type", JSON).statusCode()).isEqualTo(201);
    }

    // [utest->dsn~profile-types~1]
    @Test
    void anAdministratorConfirmsTheTypesOfTheProfiles() throws Exception {
        assertThat(profiles("{\"EQ\":\"structural\"}").body()).contains("Select the type of the dataset first");
        make("MASTER_DATA");
        assertThat(get("/" + dataset + "/profile-types")).startsWith("{\"profiles\":{},\"proposals\":{")
                .contains("\"SSH\":{\"type\":\"market-time-unit\",\"reason\":\"Most of its objects belong to other profiles.\",\"isFixed\":false}", "\"SC\":{\"type\":\"structural\"");
        var first = profiles("{\"EQ\":\"structural\",\"SSH\":\"market-time-unit\"}");
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(profiles("{\"EQ\":\"structural\",\"SSH\":\"market-time-unit\"}").statusCode()).isEqualTo(204);
        // An administrator can permit a topology in master data.
        assertThat(profiles("{\"EQ\":\"structural\",\"TP\":\"structural\"}").statusCode()).isEqualTo(201);
        assertThat(get("/" + dataset + "/profile-types")).contains("\"profiles\":{\"EQ\":\"structural\",\"TP\":\"structural\"}");
        assertThat(get("/" + dataset + "/profile-types?commit=" + id(first))).contains("\"profiles\":{\"EQ\":\"structural\",\"SSH\":\"market-time-unit\"}");
        assertProblem(profiles("{\"NONE\":\"structural\"}"), 409, "model_conflict");
        assertProblem(profiles("{\"EQBD\":\"schedule\"}"), 400, "invalid");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var wrong = profiles("{\"EQ\":\"schedule\"}");
        assertProblem(wrong, 400, "invalid");
        assertThat(wrong.body()).contains("master data contains only structural data");
        assertThat(profiles("{\"EQ\":\"structural\",\"SSH\":\"schedule\"}").statusCode()).isEqualTo(201);
    }

    // [utest->dsn~profile-types~1]
    @Test
    void operatingDataDoesNotPreventTheConfirmationOfTheProposals() throws Exception {
        make("MASTER_DATA");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ));
        assertProblem(profiles("{\"EQ\":\"structural\",\"SSH\":\"schedule\"}"), 400, "invalid");
        assertThat(profiles("{\"EQ\":\"structural\",\"SSH\":\"market-time-unit\"}").statusCode()).isEqualTo(201);
    }

    // [utest->dsn~profile-types~1]
    // [utest->dsn~study-copy~6]
    @Test
    void aStudyGetsTheTypesOfItsSource() throws Exception {
        make("MASTER_DATA");
        assertThat(profiles("{\"EQ\":\"structural\",\"SSH\":\"market-time-unit\"}").statusCode()).isEqualTo(201);
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ));
        var study = "week-" + dataset;
        var made = send("POST", "/" + dataset + "/studies", "{\"name\":\"" + study + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-02T00:00:00Z\"}", "Content-Type", JSON);
        assertThat(made.statusCode()).as(made.body()).isEqualTo(201);
        dataset = study;
        assertThat(session()).contains("\"type\":\"STUDY\"");
        assertThat(get("/" + study + "/profile-types")).contains("\"profiles\":{\"EQ\":\"structural\",\"SSH\":\"market-time-unit\"}");
        assertThat(profiles("{\"EQ\":\"structural\",\"SSH\":\"schedule\"}").statusCode()).isEqualTo(201);
    }
}
