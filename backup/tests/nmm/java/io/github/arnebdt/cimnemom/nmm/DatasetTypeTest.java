package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.json.JsonMapper;

/** A dataset is master data or a study. The service gives a type to each profile, and an administrator can change it. */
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

    private String appliesTo(String profile) throws Exception {
        return JsonMapper.shared().readTree(get("/" + dataset + "/profile-choices")).get("profiles").get(profile).get("appliesTo").asString(null);
    }

    private String session() throws Exception {
        return get("/session?dataset=" + dataset);
    }

    // [utest->dsn~dataset-type-choice~3]
    // [utest->dsn~session-interface~5]
    @Test
    void eachDatasetHasAType() throws Exception {
        assertThat(get("/session")).contains("\"type\":null");
        make("MASTER_DATA");
        assertThat(session()).contains("\"content\":\"TEST\"", "\"type\":\"MASTER_DATA\"", "\"isCopy\":false", "\"isCreator\":false");
        make("STUDY");
        assertThat(session()).contains("\"content\":\"STUDY\"", "\"type\":\"STUDY\"");
        assertProblem(send("GET", "/" + dataset + "/study", null), 404, "not_found");
        assertProblem(send("PUT", "/datasets/" + dataset + "/content", "\"OFFICIAL\"", "Content-Type", JSON), 400, "invalid");
        for (var parameter : List.of("", "?type=", "?type=OTHER")) {
            var wrong = send("PUT", "/datasets/other-" + dataset + parameter, null);
            assertProblem(wrong, 400, "invalid");
            assertThat(wrong.body()).contains("Use MASTER_DATA or STUDY.");
        }
        assertThat(send("GET", "/other-" + dataset + "/models", null).statusCode()).isEqualTo(404);
        // The type never changes, also with a second request.
        assertThat(send("PUT", "/datasets/" + dataset + "?type=MASTER_DATA", null).statusCode()).isEqualTo(409);
        assertThat(session()).contains("\"type\":\"STUDY\"");
    }

    // [utest->dsn~project-records~2]
    @Test
    void onlyMasterDataHasProjects() throws Exception {
        var refused = send("POST", "/" + dataset + "/projects", PROJECT, "Content-Type", JSON);
        assertProblem(refused, 400, "invalid");
        assertThat(refused.body()).contains("A study cannot have projects.");
        assertThat(get("/" + dataset + "/version/refs")).doesNotContain("\"wind\"");
        make("MASTER_DATA");
        assertThat(send("POST", "/" + dataset + "/projects", PROJECT, "Content-Type", JSON).statusCode()).isEqualTo(201);
    }

    /** A new version of a schema must not remove the decision of an administrator. */
    // [utest->dsn~profile-choices~1]
    @Test
    void theSameSchemaAgainKeepsItsChoice() throws Exception {
        assertThat(applyTo("", "TP", "daily").statusCode()).isEqualTo(201);
        var schema = Files.readString(Files.walk(Path.of("tests/nmm/resources/schemas/cgmes-3.0")).filter(file -> file.toString().contains("Topology")).findFirst().orElseThrow());
        var again = send("POST", "/" + dataset + "/schemas", schema.replaceFirst("</rdf:RDF>", "<rdf:Description rdf:about=\"http://example.org/New\"><rdf:type rdf:resource=\"http://www.w3.org/2000/01/rdf-schema#Class\"/></rdf:Description></rdf:RDF>"),
                "Content-Type", "application/rdf+xml");
        assertThat(again.statusCode()).as(again.body()).isEqualTo(201);
        assertThat(appliesTo("TP")).isEqualTo("daily");
        assertThat(appliesTo("SSH")).isEqualTo("exact");
    }

    /** Without its models, a copy still has its origin. */
    // [utest->dsn~dataset-types~4]
    // [utest->dsn~session-interface~5]
    @Test
    void aCopyIsAlwaysAStudy() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var study = "week-" + dataset;
        assertThat(send("POST", "/" + dataset + "/studies", "{\"name\":\"" + study + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-02T00:00:00Z\"}", "Content-Type", JSON).statusCode()).isEqualTo(201);
        dataset = study;
        send("DELETE", "/" + dataset + "/data?graph=" + encode("cgmes:model:EQ:example.org_north:20260101T003000Z"), null);
        assertThat(get("/" + dataset + "/models")).isEqualTo("[]");
        assertThat(session()).contains("\"type\":\"STUDY\"", "\"isCopy\":true");
        assertThat(get("/" + dataset + "/study")).contains("\"source\"");
    }

    /** Data with times must not stay without a use. */
    // [utest->dsn~master-data-rule~3]
    // [utest->dsn~study-whole-period~1]
    @Test
    void aProfileWithTimesCannotApplyToTheWholeStudy() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var wrong = applyTo("", "EQ", "whole-study");
        assertProblem(wrong, 400, "wrong_profile");
        assertThat(wrong.body()).contains("The study contains data with times: cgmes:model:EQ:example.org_north:20260101T003000Z");
        assertThat(applyTo("", "SSH", "whole-study").statusCode()).isEqualTo(201);
        // Also a program cannot write a time then.
        var graph = "cgmes:model:SSH:example.org_north:20260101T003000Z";
        var refused = send("PUT", "/" + dataset + "/data?graph=" + encode(graph), "<urn:a> a <urn:B> .", "Content-Type", TURTLE);
        assertProblem(refused, 400, "invalid");
        assertThat(refused.body()).contains("applies to the whole study", "Use the name cgmes:model:SSH:example.org_north");
    }

    // [utest->dsn~profile-choices~1]
    @Test
    void anUnknownTextDoesNotStopTheBranch() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var graph = "/" + dataset + "/data?graph=" + encode("cgmes:profile-choices");
        // The service rejects the text in each change. Only a request to the store can write it.
        var wrong = get(graph).replace("\"exact\"", "\"Exact\"");
        assertProblem(send("PUT", graph, wrong, "Content-Type", TURTLE), 400, "invalid");
        storeGraph("cgmes:profile-choices", wrong);
        for (var path : List.of("/models", "/context", "/profile-choices")) {
            get("/" + dataset + path);
        }
        assertThat(appliesTo("EQ")).isNull();
        assertThat(applyTo("", "EQ", "exact").statusCode()).isEqualTo(201);
        assertThat(appliesTo("EQ")).isEqualTo("exact");
    }

    // [utest->dsn~profile-choices~1]
    // [utest->dsn~study-copy~8]
    @Test
    void aStudyGetsTheChoicesOfItsSource() throws Exception {
        make("MASTER_DATA");
        assertThat(applyTo("", "TP", "daily").statusCode()).isEqualTo(201);
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var study = "week-" + dataset;
        var made = send("POST", "/" + dataset + "/studies", "{\"name\":\"" + study + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-02T00:00:00Z\"}", "Content-Type", JSON);
        assertThat(made.statusCode()).as(made.body()).isEqualTo(201);
        dataset = study;
        assertThat(session()).contains("\"type\":\"STUDY\"");
        assertThat(appliesTo("TP")).isEqualTo("daily");
        assertThat(applyTo("", "SSH", "hourly").statusCode()).isEqualTo(201);
    }
}
