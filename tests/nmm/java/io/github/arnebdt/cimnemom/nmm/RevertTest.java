package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Tests how a user cancels commits and unsaved steps. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RevertTest extends GridTestBase {

    private static final String JSON = "application/json";
    private static final String GRAPH = "cgmes:model:EQ:example.org_north:20260101T003000Z";
    private static final String KEPT = "Cimnemom-Kept-Headers";
    private static final String NAME_OF = "http://iec.ch/TC57/CIM100#IdentifiedObject.name";
    private static final String SHORT_NAMES = """
            PREFIX sh: <http://www.w3.org/ns/shacl#>
            <http://example.org/Name> a sh:NodeShape ; sh:targetClass <http://iec.ch/TC57/CIM100#Breaker> ;
              sh:property [ sh:path <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ; sh:maxLength 3 ] .""";
    private static final String NOW = "\"keep\":\"NOW\"}";
    private static final String BEFORE = "\"keep\":\"BEFORE\"}";

    private static String eq(String id, int version, String name) {
        return model(id, "CoreEquipment", NORTH, T1, version, name);
    }

    private HttpResponse<String> revert(String branch, String commit, boolean isTrial, String choices, String... headers) throws Exception {
        var all = new java.util.ArrayList<>(List.of("Content-Type", JSON));
        all.addAll(List.of(headers));
        return send("POST", "/" + dataset + "/version/revert" + (isTrial ? "?trial=true" : ""),
                "{\"branch\":\"" + branch + "\",\"commit\":\"" + commit + "\"" + (choices == null ? "" : ",\"choices\":[" + choices + "]") + "}", all.toArray(String[]::new));
    }

    private static JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return JsonMapper.shared().readTree(response.body());
    }

    private String head(String branch) throws Exception {
        return json(send("GET", "/" + dataset + "/version/branches/" + branch, null)).get("commit").asString();
    }

    private HttpResponse<String> update(String branch, String update) throws Exception {
        return send("POST", "/" + dataset + "/update?branch=" + branch, "PREFIX cim: <http://iec.ch/TC57/CIM100#> " + update, "Content-Type", "application/sparql-update");
    }

    private HttpResponse<String> rename(String branch, String name) throws Exception {
        var response = update(branch, "DELETE { GRAPH <" + GRAPH + "> { ?s cim:IdentifiedObject.name ?n } } INSERT { GRAPH <" + GRAPH + "> { ?s cim:IdentifiedObject.name '" + name
                + "' } } WHERE { GRAPH <" + GRAPH + "> { ?s a cim:Breaker ; cim:IdentifiedObject.name ?n } }");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return response;
    }

    private String names(String branch) throws Exception {
        return select("EQ", "&branch=" + branch + mas(NORTH)).body().replace("\r\n", " ").strip();
    }

    private String temporaryBranch() throws Exception {
        return json(send("POST", "/" + dataset + "/version/branches", "{\"temporary\":true}", "Content-Type", JSON)).get("name").asString();
    }

    private String reverts(String branch, String since) throws Exception {
        return json(send("GET", "/" + dataset + "/version/reverts?branch=" + branch + "&since=" + since, null)).toString();
    }

    private HttpResponse<String> deleteSteps(String branch, String commit, String expected) throws Exception {
        var path = "/" + dataset + "/version/branches/" + branch + "/commits/" + commit;
        return expected == null ? send("DELETE", path, null) : send("DELETE", path, null, "If-Match", "\"" + expected + "\"");
    }

    // [utest->dsn~managed-revert~1]
    // [utest->dsn~revert-link~1]
    // [utest->dsn~commit-summary~1]
    @Test
    void aUserSeesTheRevertOfAnImportAndSavesIt() throws Exception {
        var start = id(load(eq(EQ, 1, "one")));
        var imported = json(load(eq(id('7'), 2, "two")));
        assertThat(imported.get("objects").toString()).contains("{\"graph\":\"" + GRAPH + "\",\"type\":\"http://iec.ch/TC57/CIM100#Breaker\",\"added\":0,\"changed\":1,\"deleted\":0}");
        var commit = imported.get("id").asString();
        var preview = revert("main", commit, true, null);
        assertThat(preview.statusCode()).as(preview.body()).isEqualTo(200);
        assertThat(preview.headers().firstValue("Content-Type").orElseThrow()).startsWith("text/rdf-patch");
        assertThat(preview.headers().firstValue(KEPT)).contains("0");
        assertThat(id(preview)).isEqualTo(commit).isEqualTo(head("main"));
        assertThat(preview.body()).contains("D <urn:uuid:", "\"two\"", "\"one\"");

        var saved = revert("main", commit, false, null, "If-Match", "\"" + id(preview) + "\"", "SPARQL-VC-Message", "Undo%3A%20import");
        assertThat(json(saved).get("reverts").asString()).isEqualTo(commit);
        assertThat(json(saved).get("message").asString()).isEqualTo("Undo: import");
        assertThat(saved.headers().firstValue(KEPT)).contains("0");
        assertThat(names("main")).isEqualTo("n one");
        // The earlier version of the model is there again.
        assertThat(versions(context(mas(NORTH)).get("models"))).containsExactly("EQ 1");
        assertThat(reverts("main", start)).isEqualTo("[{\"commit\":\"" + commit + "\",\"by\":\"" + id(saved) + "\"}]");

        // The branch contained the model before. To get it again, the user reverts the revert.
        assertThat(load(zip(eq(id('7'), 2, "two")), "application/zip").statusCode()).isEqualTo(204);
        assertThat(revert("main", commit, true, null).body()).doesNotContain("A <", "D <");
        assertThat(revert("main", commit, false, null).statusCode()).isEqualTo(204);
        assertThat(json(revert("main", id(saved), false, null)).get("reverts").asString()).isEqualTo(id(saved));
        assertThat(names("main")).isEqualTo("n two");
        assertThat(versions(context(mas(NORTH)).get("models"))).containsExactly("EQ 2");
    }

    // [utest->dsn~managed-revert~1]
    // [utest->dsn~revert-choices~1]
    @Test
    void aUserDecidesAboutLaterChanges() throws Exception {
        load(eq(EQ, 1, "one"));
        var second = id(rename("main", "two"));
        rename("main", "three");
        var before = head("main");
        JsonNode conflict = null;
        for (var trial : List.of(true, false)) {
            var answer = revert("main", second, trial, null);
            assertProblem(answer, 409, "merge_conflict");
            var conflicts = JsonMapper.shared().readTree(answer.body()).get("conflicts");
            assertThat(conflicts).hasSize(1);
            conflict = conflicts.get(0);
        }
        assertThat(conflict.get("graph").asString()).isEqualTo(GRAPH);
        assertThat(conflict.get("predicate").asString()).isEqualTo(NAME_OF);
        assertThat(head("main")).isEqualTo(before);
        var choice = "{\"graph\":\"" + GRAPH + "\",\"subject\":\"" + conflict.get("subject").asString() + "\",\"predicate\":\"" + NAME_OF + "\",";
        var kept = revert("main", second, true, choice + NOW);
        assertThat(kept.statusCode()).as(kept.body()).isEqualTo(200);
        assertThat(kept.body()).doesNotContain("A <", "D <");
        assertThat(revert("main", second, false, choice + NOW).statusCode()).isEqualTo(204);
        assertThat(revert("main", second, true, choice + BEFORE).body()).contains("\"one\"", "\"three\"");

        // A different user is faster than the user who saves.
        rename("main", "four");
        assertProblem(revert("main", second, false, choice + BEFORE, "If-Match", "\"" + before + "\""), 412, "precondition_failed");
        assertThat(names("main")).isEqualTo("n four");
        json(revert("main", second, false, choice + BEFORE));
        assertThat(names("main")).isEqualTo("n one");
        var information = GRAPH.replace("model:", "model-info:");
        for (var bad : List.of("{\"graph\":\"" + information + "\"," + NOW, "{\"graph\":\"urn:x:other\"," + NOW, "{" + NOW, choice + "\"keep\":\"BOTH\"}", choice + NOW + "," + choice + NOW, "null")) {
            assertProblem(revert("main", second, true, bad), 400, "invalid");
        }
        assertProblem(send("POST", "/" + dataset + "/version/revert", "{\"commit\":\"" + second + "\",\"ours\":[\"x\"]}", "Content-Type", JSON), 400, "invalid");
        assertProblem(send("POST", "/" + dataset + "/version/revert?trial=true", "{}", "Content-Type", JSON), 400, "invalid");
        // A client cannot claim that its commit is a revert.
        assertProblem(send("POST", "/" + dataset + "/version/commits?reverts=" + second, "TX .\nTC .\n", "Content-Type", "text/rdf-patch"), 400, "invalid");
    }

    // [utest->dsn~managed-revert~1]
    @Test
    void newDataWithALaterChangeIsOneQuestion() throws Exception {
        load(eq(EQ, 1, "one"));
        var ssh = id(load(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ)));
        var graph = GRAPH.replace("EQ", "SSH");
        assertThat(update("main", "INSERT DATA { GRAPH <" + graph + "> { <urn:uuid:new> cim:IdentifiedObject.name 'new' } }").statusCode()).isEqualTo(201);
        var answer = revert("main", ssh, false, null);
        assertProblem(answer, 409, "merge_conflict");
        assertThat(answer.body()).contains("\"conflicts\":[{\"graph\":\"" + graph + "\",\"subject\":null,\"predicate\":null}]");
        assertThat(revert("main", ssh, false, "{\"graph\":\"" + graph + "\"," + NOW).statusCode()).isEqualTo(204);
        json(revert("main", ssh, false, "{\"graph\":\"" + graph + "\"," + BEFORE));
        assertThat(send("GET", "/" + dataset + "/models", null).body()).contains("EQ").doesNotContain("SSH");
    }

    // [utest->dsn~managed-revert~1]
    @Test
    void theStartOfAScenarioStays() throws Exception {
        load(eq(EQ, 1, "one"));
        var name = "s" + UUID.randomUUID();
        assertThat(send("POST", "/" + dataset + "/scenarios", "{\"name\":\"" + name + "\",\"start\":\"" + T1 + "\",\"end\":\"" + T2 + "\"}", "Content-Type", JSON).statusCode()).isEqualTo(201);
        dataset = name;
        var start = head("main");
        rename("main", "two");
        var later = head("main");
        for (var trial : List.of(true, false)) {
            assertThat(revert("main", start, trial, "{\"graph\":\"" + GRAPH + "\"," + NOW).statusCode()).isEqualTo(400);
        }
        assertThat(head("main")).isEqualTo(later);
        json(revert("main", later, false, null));
        assertThat(names("main")).isEqualTo("n one");
        assertThat(revert("main", start, true, null).body()).contains("start of the scenario");
    }

    // [utest->dsn~managed-revert~1]
    @Test
    void revertsAtTheSameTimeAreNotLost() throws Exception {
        load(eq(EQ, 1, "one"));
        var commits = new java.util.ArrayList<String>();
        for (int i = 0; i < 6; i++) {
            commits.add(id(update("main", "INSERT DATA { GRAPH <" + GRAPH + "> { <urn:uuid:x" + i + "> cim:IdentifiedObject.name 'x" + i + "' } }")));
        }
        try (var threads = Executors.newFixedThreadPool(6)) {
            for (var result : threads.invokeAll(commits.stream().map(commit -> (Callable<Integer>) () -> revert("main", commit, false, null).statusCode()).toList())) {
                assertThat(result.get()).isEqualTo(201);
            }
        }
        assertThat(names("main")).isEqualTo("n one");
    }

    // [utest->dsn~delete-steps~1]
    @Test
    void anUnsavedStepDisappears() throws Exception {
        load(eq(EQ, 1, "one"));
        var start = head("main");
        var branch = temporaryBranch();
        var first = id(rename(branch, "two"));
        var ssh = model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ);
        var second = id(send("POST", "/" + dataset + "/cimxml?branch=" + branch, ssh, "Content-Type", "application/xml"));
        var third = id(rename(branch, "three"));
        assertProblem(deleteSteps(branch, second, null), 400, "invalid");
        assertProblem(deleteSteps(branch, second, second), 412, "precondition_failed");
        assertProblem(deleteSteps(branch, start, third), 400, "invalid");
        assertProblem(deleteSteps("main", start, start), 400, "invalid");
        assertProblem(deleteSteps(branch, UUID.randomUUID().toString(), third), 404, "not_found");
        assertThat(names(branch)).isEqualTo("n three");

        var deleted = deleteSteps(branch, second, third);
        assertThat(deleted.statusCode()).as(deleted.body()).isEqualTo(200);
        assertThat(id(deleted)).isEqualTo(first);
        assertThat(deleted.body()).startsWith("{\"commits\":[").contains(second, third).doesNotContain(first);
        assertThat(names(branch)).isEqualTo("n two");
        assertProblem(send("GET", "/" + dataset + "/version/commits/" + second, null), 404, "not_found");
        assertProblem(send("GET", "/" + dataset + "/data?commit=" + third + "&graph=" + encode(GRAPH), null), 404, "not_found");
        // The register does not know the model any more. Thus it can come again.
        assertThat(send("POST", "/" + dataset + "/cimxml?branch=" + branch, ssh, "Content-Type", "application/xml").statusCode()).isEqualTo(201);

        // An opposite step is a usual commit of the branch, and a save keeps its connection.
        json(revert(branch, first, false, null));
        json(send("POST", "/" + dataset + "/version/merge", "{\"into\":\"main\",\"from\":\"" + branch + "\"}", "Content-Type", JSON));
        assertThat(names("main")).isEqualTo("n one");
        assertThat(json(send("GET", "/" + dataset + "/version/reverts?branch=main&since=" + start, null))).hasSize(1)
                .allMatch(entry -> entry.get("commit").asString().equals(first));
        assertProblem(deleteSteps(branch, first, head(branch)), 400, "invalid");
    }

    // [utest->dsn~managed-revert~1]
    @Test
    void aNewVersionWithTheSameContentDoesNotStopTheRevertOfOtherModels() throws Exception {
        load(eq(EQ, 1, "one"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ));
        var second = id(load(eq(id('7'), 2, "one"), model(id('8'), "SteadyStateHypothesis", NORTH, T1, 2, "new", id('7'))));
        assertThat(update("main", "DROP GRAPH <" + GRAPH + ">").statusCode()).isBetween(200, 299);
        var preview = revert("main", second, true, null);
        assertThat(preview.statusCode()).as(preview.body()).isEqualTo(200);
        assertThat(preview.headers().firstValue(KEPT)).contains("1");
        assertThat(preview.body()).contains("\"ssh\"").doesNotContain("<" + GRAPH + "> .");
        json(revert("main", second, false, null));
        assertThat(json(send("GET", "/" + dataset + "/models", null))).hasSize(1).allMatch(entry -> entry.get("data").get("profile").asString().equals("SSH"));
    }

    // [utest->dsn~delete-steps~1]
    // [utest->dsn~temporary-branches~1]
    @Test
    void aStepDisappearsAfterTheRulesRejectedIt() throws Exception {
        assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:names"), SHORT_NAMES, "Content-Type", TURTLE).statusCode()).isBetween(200, 299);
        load(eq(EQ, 1, "one"));
        json(send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"names\",\"shapes\":[\"names\"],\"commit\":\"REQUIRED\"}]}", "Content-Type", JSON));
        var start = head("main");
        var branch = temporaryBranch();
        var good = id(rename(branch, "two"));
        var bad = id(rename(branch, "too long"));
        var rejected = send("POST", "/" + dataset + "/version/merge", "{\"into\":\"main\",\"from\":\"" + branch + "\"}", "Content-Type", JSON);
        assertProblem(rejected, 422, "rules");
        var merge = JsonMapper.shared().readTree(rejected.body()).get("commit").asString();
        // While the edit is there, the user can read the data that the rules rejected.
        assertThat(send("GET", "/" + dataset + "/version/commits/" + merge, null).statusCode()).isEqualTo(200);
        assertThat(json(deleteSteps(branch, bad, bad)).toString()).contains(bad, merge).doesNotContain(good);
        assertProblem(send("GET", "/" + dataset + "/version/commits/" + merge, null), 404, "not_found");
        var saved = json(send("POST", "/" + dataset + "/version/merge", "{\"into\":\"main\",\"from\":\"" + branch + "\"}", "Content-Type", JSON));
        assertThat(names("main")).isEqualTo("n two");
        // The history of the branch contains only one new commit.
        var history = json(send("GET", "/" + dataset + "/version/history?branch=main", null));
        assertThat(history.get(0).get("id").asString()).isEqualTo(saved.get("commit").get("id").asString());
        assertThat(history.get(1).get("id").asString()).isEqualTo(start);
    }

    // [utest->dsn~delete-steps~1]
    @Test
    void theReportOfADeletedStepDisappears() throws Exception {
        assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:names"), SHORT_NAMES, "Content-Type", TURTLE).statusCode()).isBetween(200, 299);
        json(send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"names\",\"shapes\":[\"names\"],\"edit\":\"BACKGROUND\"}]}", "Content-Type", JSON));
        load(eq(EQ, 1, "one"));
        var branch = temporaryBranch();
        var step = id(rename(branch, "too long"));
        var path = "/" + dataset + "/validations?commit=" + step;
        for (int i = 0; i < 100 && !send("GET", path, null).body().contains("VIOLATIONS"); i++) {
            Thread.sleep(50);
        }
        assertThat(send("GET", path, null).body()).contains("VIOLATIONS");
        json(deleteSteps(branch, step, step));
        assertThat(send("GET", "/" + dataset + "/validations", null).body()).doesNotContain(step);
    }
}
