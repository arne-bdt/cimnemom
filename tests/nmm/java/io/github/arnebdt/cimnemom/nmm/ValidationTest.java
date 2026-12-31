package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.validation.Validations;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Rule sets, validations in the background and actions that need a validation. */
class ValidationTest extends ValidationTestBase {

    @Autowired
    private Validations validations;

    // [utest->dsn~validation-queue~3]
    // [utest->dsn~validation-reports~3]
    // [utest->dsn~validation-interface~2]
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

    // [utest->dsn~validation-interface~2]
    // [utest->dsn~rule-sets~3]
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

    // [utest->dsn~open-validations~1]
    @Test
    void aUserHasALimitForOpenValidations() throws Exception {
        var statement = " . ?s%1$d ?p%1$d ?o%1$d";
        putShapes("slow", """
                @prefix sh: <http://www.w3.org/ns/shacl#> . @prefix cim: <http://iec.ch/TC57/CIM100#> . @prefix : <http://example.org/> .
                :S a sh:NodeShape ; sh:targetClass cim:Breaker ; sh:sparql [ sh:select "SELECT $this { $this a ?c%s FILTER (?o1 = $this && ?o2 = $this && ?o3 = <urn:none>) }" ] .
                """.formatted(IntStream.range(1, 12).mapToObj(statement::formatted).collect(Collectors.joining())));
        requireRules("{\"name\":\"slow\",\"shapes\":[\"slow\"]}");
        var commit = id(load(eq("good")));
        var limit = ReflectionTestUtils.getField(validations, "maxOpen");
        ReflectionTestUtils.setField(validations, "maxOpen", 2);
        try {
            var path = "/" + dataset + "/validations?rules=slow" + mas(NORTH);
            for (int i = 0; i < 2; i++) {
                assertThat(send("POST", path, "", "SPARQL-VC-Author", "one").statusCode()).isEqualTo(202);
            }
            var rejected = send("POST", path, "", "SPARQL-VC-Author", "one");
            assertProblem(rejected, 429, "too_many");
            assertThat(rejected.body()).contains("You have 2 open validations. Wait for the end of one.");
            assertThat(send("POST", path, "", "SPARQL-VC-Author", "two").statusCode()).isEqualTo(202);
            assertThat(validations(commit)).hasSize(3);
            assertThat(send("POST", path, "", "SPARQL-VC-Author", "one").statusCode()).isEqualTo(202);
        } finally {
            ReflectionTestUtils.setField(validations, "maxOpen", limit);
        }
    }

    // [utest->dsn~validation-gate~3]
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

    // [utest->dsn~validation-gate~3]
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

    // [utest->dsn~validation-gate~3]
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

    // [utest->dsn~validation-gate~3]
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

    // [utest->dsn~validation-gate~3]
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

    // [utest->dsn~rule-sets~3]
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

    // [utest->dsn~profile-interface~1]
    @Test
    void readsAnArchiveWithDescriptions() throws Exception {
        var text = "<urn:%1$s> a <http://www.w3.org/ns/dx/prof/Profile> ; <http://www.w3.org/ns/dx/prof/hasToken> \"%1$s\" .";
        var rdf = send("GET", "/" + dataset + "/profiles/SSH", null).body();
        var path = "/" + dataset + "/profiles";
        var twice = archive(Map.of("a.ttl", text.formatted("EQ"), "b.ttl", text.formatted("EQ")));
        assertProblem(post(path, twice), 400, "invalid");
        assertProblem(post(path, archive(Map.of("a.ttl", text.formatted("EQ"), "b.ttl", "<urn:a>"))), 400, "invalid");
        assertProblem(post(path, archive(Map.of("readme.txt", "x"))), 400, "invalid");
        // An archive with an error changes nothing.
        assertThat(described()).isEmpty();
        assertThat(post(path, archive(Map.of("EQ.TTL", text.formatted("EQ"), "folder/ssh.rdf", rdf, "readme.txt", "x"))).statusCode()).isEqualTo(201);
        assertThat(described()).containsExactlyInAnyOrder("EQ", "SSH");
    }

    private HttpResponse<String> post(String path, byte[] archive) throws Exception {
        return client.send(request("POST", path, archive, "Content-Type", "application/zip"), HttpResponse.BodyHandlers.ofString());
    }

    private static byte[] archive(Map<String, String> files) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            for (var file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue().getBytes(StandardCharsets.UTF_8));
            }
        }
        return out.toByteArray();
    }

    private List<String> described() throws Exception {
        return json(send("GET", "/" + dataset + "/profiles", null)).get("profiles").valueStream().filter(profile -> profile.get("isDescribed").asBoolean())
                .map(profile -> profile.get("name").asString()).toList();
    }

    /** A rule set with two sets of shapes. Somebody deletes the second one later. */
    private void requireShapesThatDisappear() throws Exception {
        putShapes("names", NAMES);
        putShapes("gone", "<urn:gone> a <http://www.w3.org/ns/shacl#NodeShape> .");
        requireRules("{\"name\":\"names\",\"shapes\":[\"names\",\"gone\"],\"commit\":\"REQUIRED\"}");
        assertThat(send("DELETE", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:gone"), null).statusCode()).isBetween(200, 204);
    }

    // [utest->dsn~validation-gate~3]
    @Test
    void anIncompleteValidationStopsTheAction() throws Exception {
        load(eq("good"));
        requireShapesThatDisappear();
        var before = head();
        var rejected = rename("main", "good 2");
        assertProblem(rejected, 422, "rules");
        assertThat(rejected.body()).contains("The rule set names gave no complete report");
        assertThat(head()).isEqualTo(before);
        var id = JsonMapper.shared().readTree(rejected.body()).get("validations").get(0).asString();
        var report = json(send("GET", "/" + dataset + "/validations/" + id, null));
        assertThat(report.get("status").asString()).isEqualTo("INCOMPLETE");
        assertThat(report.get("steps").toString()).contains("The dataset has no shapes with this name.");
    }

    /** The old results have no effect on the action. But the shapes without a report could find a new one. */
    // [utest->dsn~validation-gate~3]
    @Test
    void oldResultsDoNotHideAnIncompleteValidation() throws Exception {
        load(eq("bad"));
        requireShapesThatDisappear();
        var before = head();
        assertProblem(load(zip(ssh(SSH1, 1, "5")), "application/zip"), 422, "rules");
        assertThat(head()).isEqualTo(before);
    }

    /** Delete a complete model. The name of the graph is the one in the context of the authority. */
    private HttpResponse<String> drop(String branch, String graph, String authority) throws Exception {
        return send("POST", "/" + dataset + "/update?branch=" + encode(branch) + mas(authority), "DROP GRAPH <" + graph + ">", "Content-Type", "application/sparql-update");
    }

    /** The rules also apply to a commit that only deletes a complete model. */
    // [utest->dsn~validation-gate~3]
    @ParameterizedTest
    @ValueSource(strings = {"cgmes:boundary:EQ", "cgmes:model:SSH"})
    void validatesTheDeletionOfAModel(String graph) throws Exception {
        putShapes("names", NAMES);
        loadNorth();
        requireRules("{\"name\":\"names\",\"shapes\":[\"names\"],\"onlyNew\":false,\"commit\":\"REQUIRED\"}");
        var before = head();
        var rejected = drop("main", graph, NORTH);
        assertProblem(rejected, 422, "rules");
        assertThat(rejected.body()).contains("The rule set names has ");
        assertThat(head()).isEqualTo(before);
    }

    /** Without other data at its time, a deleted model has an effect on the newest data only. */
    // [utest->dsn~validation-queue~3]
    @Test
    void validatesTheRemainingTimesAfterADeletion() throws Exception {
        putShapes("names", NAMES);
        load(eq("good"), ssh(SSH1, 1, "5"), model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "ssh", EQ));
        requireRules("{\"name\":\"names\",\"shapes\":[\"names\"],\"commit\":\"BACKGROUND\"}");
        var time = "&scenarioTime=" + encode(T2);
        var deleted = send("POST", "/" + dataset + "/update?" + mas(NORTH).substring(1) + time, "DROP GRAPH <cgmes:model:SSH>", "Content-Type", "application/sparql-update");
        assertThat(deleted.statusCode()).as(deleted.body()).isEqualTo(201);
        var reports = validations(id(deleted));
        assertThat(reports).hasSize(1);
        assertThat(reports.get(0).get("scenarioTime").asString()).isEqualTo(T1);
        assertThat(reports.get(0).get("status").asString()).as(reports.toString()).isEqualTo("CONFORMS");
        // The equipment applied to each time. Now, only the second time has data.
        var loaded = load(zip(model(id('7'), "SteadyStateHypothesis", NORTH, T2, 2, "ssh", EQ)), "application/zip");
        assertThat(loaded.statusCode()).as(loaded.body()).isEqualTo(201);
        deleted = send("POST", "/" + dataset + "/update?" + mas(NORTH).substring(1) + time, "DROP GRAPH <cgmes:model:EQ>", "Content-Type", "application/sparql-update");
        assertThat(deleted.statusCode()).as(deleted.body()).isEqualTo(201);
        assertThat(validations(id(deleted)).valueStream().map(report -> report.get("scenarioTime").asString())).containsExactlyInAnyOrder(T1, T2);
    }

    private static List<String> statuses(JsonNode reports) {
        return reports.valueStream().map(report -> report.get("mas").get(0).asString() + " " + report.get("trigger").asString() + " " + report.get("status").asString()).sorted().toList();
    }

    /** A new step of an edit examines also the data of the steps before it. */
    // [utest->dsn~validation-queue~3]
    @Test
    void aNewStepKeepsTheWaitingValidationsOfOtherGrids() throws Exception {
        putShapes("names", NAMES);
        load(eq("good 1"), model(id('5'), "CoreEquipment", SOUTH, T1, 1, "good south"));
        requireRules("{\"name\":\"names\",\"shapes\":[\"names\"],\"edit\":\"BACKGROUND\"},{\"name\":\"own\",\"shapes\":[\"names\"]}");
        var edit = edit();
        String first;
        String second;
        var next = stopWorkers(validations);
        try {
            first = id(rename(edit, "bad"));
            assertThat(send("POST", "/" + dataset + "/validations?rules=own&branch=" + encode(edit) + mas(NORTH), "").statusCode()).isEqualTo(202);
            var south = send("POST", "/" + dataset + "/update?branch=" + encode(edit) + mas(SOUTH), rename("good 2"), "Content-Type", "application/sparql-update");
            assertThat(south.statusCode()).as(south.body()).isEqualTo(201);
            second = id(south);
        } finally {
            next.countDown();
        }
        // A user started the second validation of the first step, thus it stays.
        assertThat(statuses(validations(first))).containsExactly(NORTH + " EDIT REPLACED", NORTH + " MANUAL VIOLATIONS");
        assertThat(statuses(validations(second))).containsExactly(NORTH + " EDIT VIOLATIONS", SOUTH + " EDIT CONFORMS");
    }

    /** A later step can delete all data that a validation waits for. */
    // [utest->dsn~validation-queue~3]
    @Test
    void aNewStepExaminesNoDeletedGrid() throws Exception {
        putShapes("names", NAMES);
        load(eq("good 1"), model(id('5'), "CoreEquipment", SOUTH, T1, 1, "good south"));
        requireRules("{\"name\":\"names\",\"shapes\":[\"names\"],\"edit\":\"BACKGROUND\"}");
        var edit = edit();
        String third;
        var next = stopWorkers(validations);
        try {
            assertThat(rename(edit, "bad").statusCode()).isEqualTo(201);
            assertThat(drop(edit, "cgmes:model:EQ", NORTH).statusCode()).isEqualTo(201);
            third = id(send("POST", "/" + dataset + "/update?branch=" + encode(edit) + mas(SOUTH), rename("good 2"), "Content-Type", "application/sparql-update"));
        } finally {
            next.countDown();
        }
        assertThat(statuses(validations(third))).containsExactly(SOUTH + " EDIT CONFORMS");
    }

    /** Many deleted hours can leave the same data. One validation of this data is sufficient. */
    // [utest->dsn~validation-queue~3]
    @ParameterizedTest
    @ValueSource(strings = {"global", "daily"})
    void aRevertOfManyHoursValidatesTheSameDataOneTime(String resolution) throws Exception {
        putShapes("names", NAMES);
        assertThat(send("PUT", "/" + dataset + "/time-resolutions", "{\"profiles\":{\"EQ\":\"" + resolution + "\",\"SSH\":\"hourly\"}}", "Content-Type", "application/json").statusCode()).isEqualTo(201);
        // The next day has its own data. Thus the newest time is not in the deleted day.
        var nextDay = "2026-01-02T00:30:00Z";
        load(eq("good"), resolution.equals("daily") ? model(id('9'), "CoreEquipment", NORTH, nextDay, 1, "good") : model(id('9'), "SteadyStateHypothesis", NORTH, nextDay, 1, "ssh", EQ));
        requireRules("{\"name\":\"names\",\"shapes\":[\"names\"],\"onlyNew\":false,\"commit\":\"REQUIRED\"}");
        var hours = IntStream.range(1, 20).mapToObj(hour -> model(UUID.randomUUID().toString(), "SteadyStateHypothesis", NORTH, "2026-01-01T%02d:30:00Z".formatted(hour), 1, "ssh", EQ)).toArray(String[]::new);
        var loaded = id(load(hours));
        assertThat(validations(loaded)).hasSize(19);
        var reverted = send("POST", "/" + dataset + "/version/revert", "{\"commit\":\"" + loaded + "\"}", "Content-Type", "application/json");
        assertThat(reverted.statusCode()).as(reverted.body()).isBetween(200, 201);
        var times = validations(head()).valueStream().map(report -> report.get("scenarioTime").asString()).toList();
        // The equipment of one day is different from the newest one, but it is the same for all its hours.
        assertThat(times).containsExactly(resolution.equals("daily") ? T2 : nextDay);
    }
}
