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

    private HttpResponse<String> profiles(String types) throws Exception {
        return send("PUT", "/" + dataset + "/profile-types", "{\"profiles\":" + types + "}", "Content-Type", JSON);
    }

    private String typeOf(String profile) throws Exception {
        return JsonMapper.shared().readTree(get("/" + dataset + "/profile-types")).get("profiles").get(profile).get("type").asString();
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

    /** The proposal of the service applies immediately. An administrator can select a different type. */
    // [utest->dsn~profile-types~5]
    @Test
    void eachProfileHasATypeTogetherWithItsSchema() throws Exception {
        make("MASTER_DATA");
        assertThat(get("/" + dataset + "/profile-types")).contains("\"SSH\":{\"type\":\"market-time-unit\",\"proposal\":\"market-time-unit\",\"reason\":\"Most of its objects belong to other profiles.\",\"isFixed\":false}");
        assertThat(typeOf("EQ")).isEqualTo("structural");
        assertThat(typeOf("TP")).isEqualTo("market-time-unit");
        // The same types again are not a change.
        assertThat(profiles("{}").statusCode()).isEqualTo(204);
        // An administrator can permit a topology in master data.
        var first = profiles("{\"TP\":\"structural\"}");
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(typeOf("TP")).isEqualTo("structural");
        assertThat(typeOf("SSH")).isEqualTo("market-time-unit");
        // The request replaces all types. A profile that is not in it gets its proposal again.
        assertThat(profiles("{\"SSH\":\"schedule\"}").statusCode()).isEqualTo(201);
        assertThat(typeOf("TP")).isEqualTo("market-time-unit");
        assertThat(get("/" + dataset + "/profile-types?commit=" + id(first))).contains("\"TP\":{\"type\":\"structural\"");
        assertProblem(profiles("{\"NONE\":\"structural\"}"), 409, "model_conflict");
        assertProblem(profiles("{\"EQBD\":\"schedule\"}"), 400, "invalid");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var wrong = profiles("{\"EQ\":\"schedule\"}");
        assertProblem(wrong, 400, "wrong_type");
        assertThat(wrong.body()).contains("Master data contains only structural data");
    }

    /** A new version of a schema must not remove the decision of an administrator. */
    // [utest->dsn~profile-types~5]
    @Test
    void theSameSchemaAgainKeepsItsType() throws Exception {
        assertThat(profiles("{\"TP\":\"structural\"}").statusCode()).isEqualTo(201);
        var schema = Files.readString(Files.walk(Path.of("tests/nmm/resources/schemas/cgmes-3.0")).filter(file -> file.toString().contains("Topology")).findFirst().orElseThrow());
        var again = send("POST", "/" + dataset + "/schemas", schema.replaceFirst("</rdf:RDF>", "<rdf:Description rdf:about=\"http://example.org/New\"><rdf:type rdf:resource=\"http://www.w3.org/2000/01/rdf-schema#Class\"/></rdf:Description></rdf:RDF>"),
                "Content-Type", "application/rdf+xml");
        assertThat(again.statusCode()).as(again.body()).isEqualTo(201);
        assertThat(typeOf("TP")).isEqualTo("structural");
        assertThat(typeOf("SSH")).isEqualTo("market-time-unit");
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

    /** Data can prevent a new type. */
    // [utest->dsn~profile-types~5]
    @Test
    void aTypeCannotChangeIfTheDataNeedsIt() throws Exception {
        make("MASTER_DATA");
        assertThat(profiles("{\"TP\":\"structural\"}").statusCode()).isEqualTo(201);
        load(model(TP, "Topology", NORTH, T1, 1, "tp"));
        for (var types : List.of("{\"TP\":\"market-time-unit\"}", "{\"EQ\":\"structural\"}", "{}")) {
            var wrong = profiles(types);
            assertProblem(wrong, 400, "wrong_type");
            assertThat(wrong.body()).contains("cgmes:model:TP:example.org_north");
        }
        assertThat(profiles("{\"TP\":\"structural\",\"SSH\":\"schedule\"}").statusCode()).isEqualTo(201);
    }

    // [utest->dsn~profile-types~5]
    @Test
    void operatingDataInAStudyNeedsATime() throws Exception {
        make("STUDY");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        assertThat(profiles("{\"EQ\":\"schedule\"}").statusCode()).isEqualTo(201);
        assertThat(profiles("{\"EQ\":\"structural\"}").statusCode()).isEqualTo(201);
        load(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh").replaceFirst("<md:Model.scenarioTime>[^<]*</md:Model.scenarioTime>", ""));
        assertThat(get("/" + dataset + "/models")).contains("\"cgmes:model:SSH:example.org_north\"");
        var wrong = profiles("{\"SSH\":\"schedule\"}");
        assertProblem(wrong, 400, "invalid");
        assertThat(wrong.body()).contains("without a time");
    }

    // [utest->dsn~profile-types~5]
    @Test
    void anUnknownTypeDoesNotStopTheBranch() throws Exception {
        make("STUDY");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var graph = "/" + dataset + "/data?graph=" + encode("cgmes:profile-types");
        // The service rejects the text in each change. Only a request to the store can write it.
        var wrong = get(graph).replace("\"structural\"", "\"Structural\"");
        assertProblem(send("PUT", graph, wrong, "Content-Type", TURTLE), 400, "invalid");
        assertProblem(send("POST", "/" + dataset + "/update", "DELETE { GRAPH ?g { ?s ?p ?o } } INSERT { GRAPH ?g { ?s ?p 'Structural' } } WHERE { VALUES ?g { <cgmes:profile-types> } GRAPH ?g { ?s ?p ?o } }",
                "Content-Type", "application/sparql-update"), 400, "invalid");
        storeGraph("cgmes:profile-types", wrong);
        assertThat(get(graph)).contains("\"Structural\"");
        for (var path : List.of("/models", "/context", "/time-resolutions")) {
            get("/" + dataset + path);
        }
        assertThat(get("/" + dataset + "/profile-types")).contains("\"EQ\":{\"type\":null,");
        assertThat(profiles("{\"EQ\":\"structural\"}").statusCode()).isEqualTo(201);
        assertThat(get(graph)).contains("\"structural\"").doesNotContain("\"Structural\"");
    }

    // [utest->dsn~profile-types~5]
    // [utest->dsn~study-copy~8]
    @Test
    void aStudyGetsTheTypesOfItsSource() throws Exception {
        make("MASTER_DATA");
        assertThat(profiles("{\"TP\":\"structural\"}").statusCode()).isEqualTo(201);
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var study = "week-" + dataset;
        var made = send("POST", "/" + dataset + "/studies", "{\"name\":\"" + study + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-02T00:00:00Z\"}", "Content-Type", JSON);
        assertThat(made.statusCode()).as(made.body()).isEqualTo(201);
        dataset = study;
        assertThat(session()).contains("\"type\":\"STUDY\"");
        assertThat(typeOf("TP")).isEqualTo("structural");
        assertThat(profiles("{\"SSH\":\"schedule\"}").statusCode()).isEqualTo(201);
    }
}
