package io.github.arnebdt.cimnemom.nmm;

import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** The definitions of workflows, with a login. */
// [utest->dsn~workflow-definitions~4]
@TestPropertySource(properties = {"nmm.modules.powsybl=http://localhost:1", "nmm.engine.supplied-workflows="})
class WorkflowDefinitionTest extends PermissionTestBase {

    private HttpResponse<String> save(String user, String name, String text) throws Exception {
        return as(user, "PUT", "/" + dataset + "/workflows/" + name, text, "Content-Type", JSON);
    }

    private static String example(String name) throws Exception {
        return Files.readString(Path.of("src/ui/examples", name + ".json"));
    }

    @Test
    void anAdministratorSavesADefinition() throws Exception {
        assertThat(json(as(READER, "GET", "/" + dataset + "/workflows", null)).get("workflows")).isEmpty();
        assertDenied(save(ANNA, "check-master-data", example("check-master-data")));
        assertThat(save(ADMIN, "check-master-data", example("check-master-data")).statusCode()).isEqualTo(201);
        assertThat(save(ADMIN, "check-master-data", example("check-master-data")).statusCode()).isEqualTo(204);
        assertThat(save(ADMIN, "prepare-study", example("prepare-study")).statusCode()).isEqualTo(201);
        var found = json(as(READER, "GET", "/" + dataset + "/workflows", null));
        assertThat(found.get("type").asString()).isEqualTo("MASTER_DATA");
        assertThat(found.get("workflows")).hasSize(2);
        assertThat(found.get("workflows").get(0).get("definition")).isEqualTo(json2(example("check-master-data")));
        assertThat(found.get("workflows").get(0).has("problems")).isFalse();

        assertProblem(save(ADMIN, "other", example("check-master-data")), 400, "invalid");
        var wrong = save(ADMIN, "prepare-study", example("prepare-study").replace("\"STUDY\"", "\"MASTER_DATA\""));
        assertProblem(wrong, 400, "invalid");
        assertThat(json2(wrong.body()).get("problems").toString()).contains("\"step\":\"powerflow\"", "Make a study");
        assertProblem(as(ADMIN, "PUT", "/" + dataset + "/workflows/x?branch=work", example("check-master-data"), "Content-Type", JSON), 400, "invalid");

        assertDenied(as(ANNA, "DELETE", "/" + dataset + "/workflows/check-master-data", null));
        assertThat(as(ADMIN, "DELETE", "/" + dataset + "/workflows/check-master-data", null).statusCode()).isEqualTo(201);
        assertProblem(as(ADMIN, "DELETE", "/" + dataset + "/workflows/check-master-data", null), 404, "not_found");
    }

    /** The editor shows the problems before the save. The rules and the texts are the same, and the examination changes nothing. */
    // [utest->dsn~workflow-examination~1]
    @Test
    void anExaminationSavesNothing() throws Exception {
        var path = "/" + dataset + "/workflows/check-master-data";
        assertThat(json(as(ADMIN, "POST", path + "/examination", example("check-master-data"), "Content-Type", JSON)).toString()).isEqualTo("{\"problems\":[]}");
        for (var wrong : new String[] {example("check-master-data").replace("service/VALIDATE", "none/CHECK"), example("prepare-study"), "{\"steps\":[null]}"}) {
            var saved = as(ADMIN, "PUT", path, wrong, "Content-Type", JSON);
            assertProblem(saved, 400, "invalid");
            var found = json(as(ADMIN, "POST", path + "/examination", wrong, "Content-Type", JSON));
            assertThat(found.get("problems")).isNotEmpty().isEqualTo(json2(saved.body()).get("problems"));
        }
        var limit = json(as(ADMIN, "POST", path + "/examination", example("check-master-data").replace("\"task\"", "\"timeLimit\":\"soon\",\"task\""), "Content-Type", JSON));
        assertThat(limit.at("/problems/0/member").asString()).isEqualTo("timeLimit");
        assertProblem(as(ADMIN, "POST", path + "/examination", "[]", "Content-Type", JSON), 400, "invalid");
        assertDenied(as(ANNA, "POST", path + "/examination", example("check-master-data"), "Content-Type", JSON));
        assertThat(json(as(READER, "GET", "/" + dataset + "/workflows", null)).get("workflows")).isEmpty();
    }

    /** A change that somebody else made after the user read the definitions must not disappear. */
    // [utest->dsn~workflow-examination~1]
    @Test
    void aSaveWithAnOldCommitChangesNothing() throws Exception {
        var path = "/" + dataset + "/workflows/check-master-data";
        var old = json(as(ADMIN, "GET", "/" + dataset + "/workflows", null)).get("commit").asString();
        assertThat(save(ADMIN, "check-master-data", example("check-master-data")).statusCode()).isEqualTo(201);
        var mine = example("check-master-data").replace("Examine the master data", "Mine");
        assertProblem(as(ADMIN, "PUT", path, mine, "Content-Type", JSON, "If-Match", "\"" + old + "\""), 412, "precondition_failed");
        var now = json(as(ADMIN, "GET", "/" + dataset + "/workflows", null));
        assertThat(now.get("workflows").get(0).get("definition").get("title").asString()).isEqualTo("Examine the master data");
        assertThat(as(ADMIN, "PUT", path, mine, "Content-Type", JSON, "If-Match", "\"" + now.get("commit").asString() + "\"").statusCode()).isEqualTo(201);
    }

    private static tools.jackson.databind.JsonNode json2(String text) {
        return tools.jackson.databind.json.JsonMapper.shared().readTree(text);
    }

    /** The graph is a setting. Thus a SPARQL update cannot avoid the right. */
    // [utest->dsn~workflow-rights~3]
    @Test
    void anUpdateCannotAvoidTheRight() throws Exception {
        branch(ANNA, "work");
        var update = "INSERT DATA { GRAPH <cgmes:workflows> { <cgmes:workflow:x> <https://arne-bdt.github.io/cimnemom/vocabulary#definition> \"%s\" } }";
        assertDenied(update(ANNA, "work", update.formatted("{}")));
        // An administrator can write an incorrect text. The page must show it.
        assertThat(update(ADMIN, "main", update.formatted("{")).statusCode()).isEqualTo(201);
        var found = json(as(READER, "GET", "/" + dataset + "/workflows", null)).get("workflows").get(0);
        assertThat(found.get("definition").asString()).isEqualTo("{");
        assertThat(found.get("problems")).hasSize(1);
        assertThat(save(ADMIN, "x", example("check-master-data").replace("\"check-master-data\"", "\"x\"")).statusCode()).isEqualTo(201);

        // An error in one definition does not hide the others.
        var wrong = json2("{\"format\":1,\"name\":\"y\",\"title\":\"T\",\"appliesTo\":\"STUDY\",\"triggers\":[{\"type\":\"MANUAL\"}],\"inputs\":[{\"name\":\"mas\",\"title\":\"M\",\"type\":\"STRING\"}],"
                + "\"steps\":[{\"id\":\"a\",\"title\":\"A\",\"task\":\"service/VALIDATE\",\"parameters\":{\"ruleSet\":{\"input\":\"mas\"}}}]}").toString();
        assertProblem(save(ADMIN, "y", wrong), 400, "invalid");
        assertThat(update(ADMIN, "main", "INSERT DATA { GRAPH <cgmes:workflows> { <cgmes:workflow:y> <https://arne-bdt.github.io/cimnemom/vocabulary#definition> '" + wrong + "' } }").statusCode()).isEqualTo(201);
        var all = json(as(READER, "GET", "/" + dataset + "/workflows", null)).get("workflows");
        assertThat(all).hasSize(2);
        assertThat(all.get(1).get("problems").toString()).contains("type of the input mas");
    }

    /** An update of cimnemom does not change the stored text, thus its approval stays. */
    // [utest->dsn~study-names~1]
    // [utest->dsn~workflow-approval~2]
    @Test
    void aDefinitionWithTheOldWordsStaysTheSame() throws Exception {
        var old = json2(example("prepare-study")).toString().replace("\"STUDY\"", "\"SCENARIO\"").replace("NEW_STUDY", "NEW_SCENARIO");
        assertThat(update(ADMIN, "main", "PREFIX : <https://arne-bdt.github.io/cimnemom/vocabulary#> INSERT DATA { GRAPH <cgmes:workflows> { "
                + "<cgmes:workflow:prepare-study> a :Workflow ; :definitionVersion '1' ; :definition '" + old + "' } }").statusCode()).isEqualTo(201);
        var found = json(as(ADMIN, "GET", "/" + dataset + "/workflows", null)).get("workflows").get(0);
        assertThat(found.has("problems")).isFalse();
        assertThat(found.get("definition")).isEqualTo(json2(example("prepare-study")));
        // The old text again, or the answer of the service, is not a change.
        assertThat(save(ADMIN, "prepare-study", old).statusCode()).isEqualTo(204);
        assertThat(save(ADMIN, "prepare-study", found.get("definition").toString()).statusCode()).isEqualTo(204);
        assertThat(json(as(ADMIN, "GET", "/" + dataset + "/workflows", null)).get("workflows").get(0).get("access")).isEqualTo(found.get("access"));
        assertThat(save(ADMIN, "prepare-study", old.replace("PT3H", "PT2H")).statusCode()).isEqualTo(201);
    }

    /** A study gets the workflows of its source. */
    // [utest->dsn~study-copy~6]
    @Test
    void aStudyContainsTheWorkflows() throws Exception {
        loadSecret();
        save(ADMIN, "prepare-study", example("prepare-study"));
        var name = "study-" + UUID.randomUUID();
        json(as(BOSS, "POST", "/" + dataset + "/studies", "{\"name\":\"" + name + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-01T01:00:00Z\"}", "Content-Type", JSON));
        var found = json(as(BOSS, "GET", "/" + name + "/workflows", null));
        assertThat(found.get("type").asString()).isEqualTo("STUDY");
        assertThat(found.get("workflows").get(0).get("name").asString()).isEqualTo("prepare-study");
    }
}
