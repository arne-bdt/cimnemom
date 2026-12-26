package io.github.arnebdt.cimnemom.nmm;

import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Rule sets, validations in the background and actions that need a validation. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ValidationTest extends GridTestBase {

    private static final String LOAD = "<cim:EnergyConsumer rdf:about=\"#_%s\"><cim:EnergyConsumer.p>%s</cim:EnergyConsumer.p><cim:EnergyConsumer.q>1</cim:EnergyConsumer.q></cim:EnergyConsumer></rdf:RDF>";
    /** The target is a class without own objects. Only the schema tells that a breaker is a switch. */
    private static final String NAMES = """
            @prefix sh: <http://www.w3.org/ns/shacl#> . @prefix cim: <http://iec.ch/TC57/CIM100#> . @prefix : <http://example.org/> .
            :Switch a sh:NodeShape ; sh:targetClass cim:Switch ; sh:property :Name .
            :Name a sh:PropertyShape ; sh:path cim:IdentifiedObject.name ; sh:pattern "^good" ; sh:message "The name is bad." .
            """;

    private static String ssh(String id, int version, String... values) {
        var document = model(id, "SteadyStateHypothesis", NORTH, T1, version, "ssh", EQ);
        for (int i = 0; i < values.length; i++) {
            document = document.replace("</rdf:RDF>", LOAD.formatted(id((char) ('a' + i)), values[i]));
        }
        return document;
    }

    private static String eq(String name) {
        return model(EQ, "CoreEquipment", NORTH, T1, 1, name);
    }

    private void putShapes(String name, String turtle) throws Exception {
        assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:" + name), turtle, "Content-Type", TURTLE).statusCode()).isEqualTo(201);
    }

    private void putSshShapes() throws Exception {
        putShapes("SSH456", Files.readString(Path.of("tests/nmm/resources/shapes/cgmes-3.0/61970-456_SteadyStateHypothesis-AP-Con-Complex-SHACL.ttl")));
    }

    private HttpResponse<String> setRules(String rule) throws Exception {
        return send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[" + rule + "]}", "Content-Type", "application/json");
    }

    private void requireRules(String rule) throws Exception {
        var response = setRules(rule);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    private JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return JsonMapper.shared().readTree(response.body());
    }

    /** Wait for the end of all validations of a commit. */
    private JsonNode validations(String commit) throws Exception {
        for (int i = 0; ; i++) {
            var found = json(send("GET", "/" + dataset + "/validations?commit=" + commit, null));
            boolean isDone = !found.isEmpty();
            for (var item : found) {
                isDone &= !item.get("status").asString().matches("QUEUED|RUNNING");
            }
            if (isDone) {
                return found;
            }
            assertThat(i).as(found.toString()).isLessThan(200);
            Thread.sleep(50);
        }
    }

    private String rename(String name) {
        return "PREFIX cim: <http://iec.ch/TC57/CIM100#> DELETE { GRAPH <cgmes:model:EQ> { ?s cim:IdentifiedObject.name ?n } } INSERT { GRAPH <cgmes:model:EQ> { ?s cim:IdentifiedObject.name \""
                + name + "\" } } WHERE { GRAPH <cgmes:model:EQ> { ?s cim:IdentifiedObject.name ?n } }";
    }

    private HttpResponse<String> rename(String branch, String name) throws Exception {
        return send("POST", "/" + dataset + "/update?branch=" + encode(branch) + mas(NORTH), rename(name), "Content-Type", "application/sparql-update");
    }

    private String head() throws Exception {
        return json(send("GET", "/" + dataset + "/version/branches/main", null)).get("commit").asString();
    }

    private String edit() throws Exception {
        return json(send("POST", "/" + dataset + "/version/branches", "{\"temporary\":true}", "Content-Type", "application/json")).get("name").asString();
    }

    private HttpResponse<String> save(String branch) throws Exception {
        return send("POST", "/" + dataset + "/version/merge", "{\"into\":\"main\",\"from\":\"" + branch + "\"}", "Content-Type", "application/json");
    }

    // [utest->dsn~validation-queue~1]
    // [utest->dsn~validation-reports~1]
    // [utest->dsn~validation-interface~1]
    @Test
    void validatesEachCommitInTheBackground() throws Exception {
        putSshShapes();
        putShapes("names", NAMES);
        var commit = id(load(eq("bad"), ssh(SSH1, 1, "-5", "7")));
        var reports = validations(commit);
        assertThat(reports).hasSize(1);
        var report = reports.get(0);
        assertThat(report.get("ruleSet").asString()).isEqualTo("profiles");
        assertThat(report.get("trigger").asString()).isEqualTo("COMMIT");
        assertThat(report.get("mas").toString()).isEqualTo("[\"" + NORTH + "\"]");
        assertThat(report.get("status").asString()).as(report.toString()).isEqualTo("VIOLATIONS");
        // One negative load, and one breaker that has its class only through the schema.
        assertThat(report.get("violations").asInt()).as(report.toString()).isEqualTo(2);
        var path = "/" + dataset + "/validations/" + report.get("id").asString();
        assertThat(send("GET", path, null).body()).contains(commit);
        assertThat(send("GET", path + "/report", null).body()).contains("The value is negative.", "The name is bad.", "cgmes:shapes:SSH456");
        assertProblem(send("GET", "/" + dataset + "/validations/" + UUID.randomUUID(), null), 404, "not_found");
        assertProblem(send("GET", "/" + dataset + "/validations?limit=0", null), 400, "invalid");
    }

    // [utest->dsn~validation-interface~1]
    // [utest->dsn~rule-sets~1]
    @Test
    void validatesForOneTask() throws Exception {
        putSshShapes();
        putShapes("names", NAMES);
        requireRules("{\"name\":\"calculation\",\"shapes\":[\"SSH456\"],\"disabled\":[]},{\"name\":\"old\",\"shapes\":[\"names\"],\"disabled\":[\"http://example.org/Name\"]}");
        var commit = id(load(eq("bad"), ssh(SSH1, 1, "-5")));
        assertThat(json(send("GET", "/" + dataset + "/validations?commit=" + commit, null))).isEmpty();
        for (var name : new String[] {"calculation", "old"}) {
            assertThat(send("POST", "/" + dataset + "/validations?rules=" + name + mas(NORTH), "").statusCode()).isEqualTo(202);
        }
        var reports = validations(commit);
        assertThat(reports).hasSize(2);
        // The order is from new to old.
        assertThat(reports.get(0).get("status").asString()).as(reports.toString()).isEqualTo("CONFORMS");
        assertThat(reports.get(1).get("violations").asInt()).isEqualTo(1);
        assertProblem(send("POST", "/" + dataset + "/validations?rules=none" + mas(NORTH), ""), 404, "not_found");
    }

    // [utest->dsn~validation-gate~1]
    @Test
    void savesAnEditOnlyIfTheRulesPermitIt() throws Exception {
        putShapes("names", NAMES);
        load(eq("good 1"));
        requireRules("{\"name\":\"names\",\"shapes\":[\"names\"],\"merge\":\"REQUIRED\"}");
        var before = head();
        var edit = edit();
        // The edit itself does not wait for a validation.
        assertThat(rename(edit, "bad").statusCode()).isEqualTo(201);
        var rejected = save(edit);
        assertProblem(rejected, 422, "rules");
        assertThat(head()).isEqualTo(before);
        var id = JsonMapper.shared().readTree(rejected.body()).get("validations").get(0).asString();
        assertThat(send("GET", "/" + dataset + "/validations/" + id + "/report", null).body()).contains("The name is bad.");
        assertThat(rename(edit, "good 2").statusCode()).isEqualTo(201);
        assertThat(save(edit).statusCode()).isEqualTo(200);
        assertThat(select("EQ", mas(NORTH)).body()).contains("good 2");
    }

    // [utest->dsn~validation-gate~1]
    @Test
    void validatesAMergeOfTwoChanges() throws Exception {
        putShapes("names", NAMES);
        load(eq("good 1"));
        requireRules("{\"name\":\"names\",\"shapes\":[\"names\"],\"merge\":\"REQUIRED\"}");
        var edit = edit();
        assertThat(rename(edit, "bad").statusCode()).isEqualTo(201);
        assertThat(put(":a :b 1 .").statusCode()).isEqualTo(201);
        var before = head();
        assertProblem(save(edit), 422, "rules");
        assertThat(head()).isEqualTo(before);
        assertThat(rename(edit, "good 2").statusCode()).isEqualTo(201);
        var saved = save(edit);
        assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
        assertThat(saved.body()).contains("NEW_COMMIT");
        assertThat(select("EQ", mas(NORTH)).body()).contains("good 2");
        assertThat(query("SELECT ?o { GRAPH :g { ?s ?p ?o } }", "")).contains("1");
    }

    // [utest->dsn~validation-gate~1]
    @Test
    void validatesACommitBeforeTheBranchMoves() throws Exception {
        putShapes("names", NAMES);
        load(eq("good 1"));
        requireRules("{\"name\":\"names\",\"shapes\":[\"names\"],\"commit\":\"REQUIRED\"}");
        var before = head();
        assertProblem(rename("main", "bad"), 422, "rules");
        assertThat(head()).isEqualTo(before);
        var accepted = rename("main", "good 2");
        assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(201);
        assertThat(head()).isEqualTo(id(accepted)).isNotEqualTo(before);
        assertThat(validations(head()).get(0).get("status").asString()).isEqualTo("CONFORMS");
    }

    // [utest->dsn~validation-gate~1]
    @Test
    void ignoresOldResults() throws Exception {
        putShapes("names", NAMES);
        putSshShapes();
        load(eq("bad"), ssh(SSH1, 1, "5"));
        requireRules("{\"name\":\"all\",\"profiles\":true,\"commit\":\"REQUIRED\"}");
        // The bad name is old. The negative load is new.
        assertThat(load(zip(ssh(SSH2, 2, "6")), "application/zip").statusCode()).isEqualTo(201);
        assertProblem(load(zip(ssh(id('6'), 3, "-6")), "application/zip"), 422, "rules");
        requireRules("{\"name\":\"all\",\"profiles\":true,\"onlyNew\":false,\"commit\":\"REQUIRED\"}");
        assertProblem(load(zip(ssh(id('7'), 3, "8")), "application/zip"), 422, "rules");
    }

    // [utest->dsn~validation-gate~1]
    @Test
    void validatesTheStartOfABranch() throws Exception {
        putShapes("names", NAMES);
        load(eq("bad"));
        requireRules("{\"name\":\"names\",\"shapes\":[\"names\"],\"branch\":\"REQUIRED\"}");
        var body = "{\"name\":\"study\"}";
        assertProblem(send("POST", "/" + dataset + "/version/branches", body, "Content-Type", "application/json"), 422, "rules");
        assertThat(rename("main", "good").statusCode()).isEqualTo(201);
        assertThat(send("POST", "/" + dataset + "/version/branches", body, "Content-Type", "application/json").statusCode()).isEqualTo(201);
        assertThat(edit()).isNotEmpty();
    }

    // [utest->dsn~rule-sets~1]
    @Test
    void keepsTheRuleSetsWithTheVersions() throws Exception {
        assertThat(send("GET", "/" + dataset + "/rule-sets", null).body()).contains("\"name\":\"profiles\"", "\"commit\":\"BACKGROUND\"");
        requireRules("{\"name\":\"a\",\"title\":\"First\",\"profiles\":true,\"edit\":\"BACKGROUND\",\"severity\":\"WARNING\",\"onlyNew\":false}");
        assertThat(send("GET", "/" + dataset + "/rule-sets", null).body()).contains("\"title\":\"First\"", "\"edit\":\"BACKGROUND\"", "\"severity\":\"WARNING\"", "\"onlyNew\":false",
                "\"commit\":\"OFF\"");
        assertProblem(setRules("{\"name\":\"a b\"}"), 400, "invalid");
        assertProblem(setRules("{\"name\":\"a\"},{\"name\":\"a\"}"), 400, "invalid");
        assertProblem(setRules("{\"name\":\"a\",\"shapes\":[\"none\"]}"), 400, "invalid");
        assertProblem(setRules("{\"name\":\"a\",\"disabled\":[\"no iri\"]}"), 400, "invalid");
    }

    // [utest->dsn~profile-interface~1]
    @Test
    void makesAndKeepsDescriptions() throws Exception {
        putSshShapes();
        var overview = json(send("GET", "/" + dataset + "/profiles", null));
        assertThat(overview.get("shapes").get(0).get("profiles").toString()).isEqualTo("[\"SSH\"]");
        var generated = send("GET", "/" + dataset + "/profiles/SSH", null);
        assertThat(generated.body()).contains("http://www.w3.org/ns/dx/prof/");
        assertThat(send("POST", "/" + dataset + "/profiles", generated.body(), "Content-Type", "application/rdf+xml").statusCode()).isEqualTo(201);
        var profiles = json(send("GET", "/" + dataset + "/profiles", null)).get("profiles");
        for (var profile : profiles) {
            assertThat(profile.get("isDescribed").asBoolean()).isEqualTo(profile.get("name").asString().equals("SSH"));
        }
        assertProblem(send("GET", "/" + dataset + "/profiles/NONE", null), 409, "model_conflict");
        assertProblem(send("POST", "/" + dataset + "/profiles", "<a/>", "Content-Type", "application/rdf+xml"), 400, "invalid");
    }
}
