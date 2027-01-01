package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Requests to a dataset with master data. */
abstract class MasterDataTestBase extends GridTestBase {

    static final String JSON = "application/json";
    static final String T3 = "2026-01-01T02:30:00Z";
    static final String LATE = "2090-01-01T00:00:00Z";
    static final String GRAPH = "cgmes:model:EQ:example.org_north";
    static final String TIMED = GRAPH + ":20260101T003000Z";
    static final String CORE = "http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0";

    @Override
    String type() {
        return "MASTER_DATA";
    }

    @DynamicPropertySource
    static void choices(DynamicPropertyRegistry registry) {
        gridsHaveNoTimes();
    }

    /** Decide if the master data contains a profile. */
    HttpResponse<String> keep(String profile, boolean inMasterData, String parameters) throws Exception {
        return send("PATCH", "/" + dataset + "/profile-choices" + parameters, "{\"profiles\":{\"" + profile + "\":{\"inMasterData\":" + inMasterData + "}}}", "Content-Type", JSON);
    }

    JsonNode get(String path) throws Exception {
        var response = send("GET", "/" + dataset + path, null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JsonMapper.shared().readTree(response.body());
    }

    HttpResponse<String> post(String path, String body) throws Exception {
        return send("POST", "/" + dataset + path, body, "Content-Type", JSON);
    }

    JsonNode made(String path, String body) throws Exception {
        var response = post(path, body);
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return JsonMapper.shared().readTree(response.body());
    }

    HttpResponse<String> sparql(String text) throws Exception {
        return send("POST", "/" + dataset + "/update", "PREFIX cim: <http://iec.ch/TC57/CIM100#> PREFIX md: <http://iec.ch/TC57/61970-552/ModelDescription/1#> " + text, "Content-Type", "application/sparql-update");
    }

    HttpResponse<String> put(String graph, String turtle, String parameters) throws Exception {
        return send("PUT", "/" + dataset + "/data?graph=" + encode(graph) + parameters, "PREFIX cim: <http://iec.ch/TC57/CIM100#> PREFIX md: <http://iec.ch/TC57/61970-552/ModelDescription/1#> " + turtle, "Content-Type", TURTLE);
    }

    /** Add a new graph together with its description, as a program can do it. */
    HttpResponse<String> described(String graph, String more) throws Exception {
        return sparql("INSERT DATA { GRAPH <" + graph + "> { <urn:uuid:" + id('9') + "> a cim:Substation } GRAPH <" + graph.replace("cgmes:model:", "cgmes:model-info:") + "> { <" + graph
                + "> a md:FullModel ; md:Model.modelingAuthoritySet '" + NORTH + "' " + more + "} }");
    }

    static String eq(char id, String time, int version, String name, String... more) {
        return model(id(id), "CoreEquipment", NORTH, time, version, name).replace("</md:FullModel>", String.join("", more) + "</md:FullModel>");
    }

    static String supersedes(char id) {
        return "<md:Model.Supersedes rdf:resource=\"urn:uuid:" + id(id) + "\"/>";
    }

    static String diff(char id, char base, String time, int version, String old, String name) {
        return CimXmlTest.difference(id(id), id(base), old, name).replace("http://example.org/TestEquipment/1.0", CORE).replaceAll("(?s)\\s*<cim:Breaker rdf:ID=.*?</cim:Breaker>", "")
                .replace("<md:Model.Supersedes", (time == null ? "" : "<md:Model.scenarioTime>" + time + "</md:Model.scenarioTime>") + "<md:Model.version>" + version + "</md:Model.version><md:Model.Supersedes");
    }

    HttpResponse<String> deliver(String parameters, String... documents) throws Exception {
        return load(zip(documents), "application/zip", parameters);
    }

    JsonNode answer(String parameters, String... documents) throws Exception {
        var response = deliver(parameters, documents);
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return response.body().isEmpty() ? JsonMapper.shared().createObjectNode() : JsonMapper.shared().readTree(response.body());
    }

    String names(String parameters) throws Exception {
        return query("SELECT ?n { GRAPH <" + GRAPH + "> { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?n } } ORDER BY ?n", parameters).replace("\n", " ").replaceFirst("^n ", "").trim();
    }

    static void assertProblem(HttpResponse<String> response, String code, String... texts) {
        assertProblem(response, 400, code);
        assertThat(response.body()).contains(texts);
    }

    static List<String> models(JsonNode answer, String list) {
        return answer.path(list).valueStream().map(item -> item.get("model").asString().replace("urn:uuid:", "").substring(0, 1)).toList();
    }

    /** Change the name of the only object, as a user does it. */
    void rename(String name) throws Exception {
        assertThat(sparql("DELETE { GRAPH ?g { ?s cim:IdentifiedObject.name ?n } } INSERT { GRAPH ?g { ?s cim:IdentifiedObject.name '" + name + "' } } WHERE { VALUES ?g { <" + GRAPH
                + "> } GRAPH ?g { ?s a cim:Breaker ; cim:IdentifiedObject.name ?n } }").statusCode()).isEqualTo(201);
    }
}
