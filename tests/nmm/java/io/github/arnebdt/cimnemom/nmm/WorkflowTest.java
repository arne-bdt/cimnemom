package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.ResultModule.Behavior;
import io.github.arnebdt.cimnemom.nmm.StoreProxy.Fault;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** The workflows without a fault of a service. */
class WorkflowTest extends WorkflowModuleTestBase {

    // [utest->dsn~workflow-start~2]
    // [utest->dsn~workflow-tasks~3]
    // [utest->dsn~workflow-interface~5]
    // [utest->dsn~study-copy~7]
    // [utest->dsn~calculations~10]
    @Test
    void aNewStudyIsComplete() throws Exception {
        hours();
        rules();
        save(study(COPY, RULES, FLOW.formatted("rules", "")));
        var name = name();
        var response = create(name, ",\"key\":\"1\",\"inputs\":{\"tolerance\":0.5}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        var id = json(response).get("id").asString();
        assertThat(response.headers().firstValue("Location")).contains("/runs/" + id);
        var run = end(id);
        assertStatus(run, "DONE");
        // The request can come again, because its answer got lost.
        assertThat(json(create(name, ",\"key\":\"1\"")).get("id").asString()).isEqualTo(id);
        assertProblem(create(name, ""), 409, "exists");

        assertThat(step(run, "rules").get("result").get("validations").asInt()).isEqualTo(2);
        var result = step(run, "flow").get("result");
        assertThat(result).isEqualTo(JsonMapper.shared().readTree("{\"times\":2,\"calculated\":2,\"violatedLimits\":2,\"highestLoading\":120.5}"));
        assertThat(MODULE.started).extracting(item -> item.get("scenarioTime").asString()).containsExactly(T1, T2);
        assertThat(MODULE.started.getFirst().get("parameters").get("tolerance").asString()).isEqualTo("0.5");
        var commits = commits(name);
        assertThat(commits.getFirst().get("id")).isEqualTo(step(run, "flow").get("commit"));
        assertThat(commits.getFirst().get("message").asString()).contains("workflow Prepare", id, "step flow");
        var models = send("GET", "/" + name + "/models", null).body();
        assertThat(models).contains("cgmes:model:SV", "cgmes:model:SSH", "\"version\":\"1\"");
        assertClosed(name);
        var done = json(send("GET", "/runs?dataset=" + name + "&status=DONE", null));
        assertThat(done).hasSize(1);
        // The pages show the notice only for a study.
        assertThat(done.get(0).get("appliesTo").asString()).isEqualTo("STUDY");
        assertThat(json(send("GET", "/runs?dataset=" + name + "&status=FAILED", null))).isEmpty();
        assertProblem(send("GET", "/runs?status=x", null), 400, "invalid");

        // In the study, the copy is complete before its start.
        dataset = name;
        var again = end(json(send("POST", "/" + name + "/runs", "{\"workflow\":\"w\"}", "Content-Type", JSON)).get("id").asString());
        assertStatus(again, "DONE");
        assertThat(step(again, "copy").has("commit")).isFalse();
        // The results are not inputs. Thus they add no scenario time.
        assertThat(step(again, "flow").get("result").get("times").asInt()).isEqualTo(2);
    }

    /** The database keeps the versions that only the source has. */
    // [utest->dsn~study-future-grid~1]
    // [utest->dsn~study-operating-data~1]
    // [utest->dsn~study-known-versions~2]
    @Test
    void aRunCalculatesAProjectWithTypicalHours() throws Exception {
        make("MASTER_DATA");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
        save(study(COPY, FLOW.formatted("copy", "")));
        var master = dataset;
        var typical = name();
        json(send("POST", "/" + master + "/studies", "{\"name\":\"" + typical + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-01T02:00:00Z\"}", "Content-Type", JSON));
        dataset = typical;
        load(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "good 1", EQ), model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "good 2", EQ));
        dataset = master;
        var project = json(send("POST", "/" + master + "/projects", "{\"title\":\"wind\",\"branch\":\"wind\",\"target\":\"2031-01-01\"}", "Content-Type", JSON)).get("id").asString();
        json(send("POST", "/" + master + "/update?branch=wind", "PREFIX cim: <http://iec.ch/TC57/CIM100#> INSERT DATA { GRAPH <cgmes:model:EQ:example.org_north> { <urn:uuid:" + id('9')
                + "> a cim:Substation ; cim:IdentifiedObject.name 'Wind' } }", "Content-Type", "application/sparql-update"));

        var name = name();
        var response = create(name, ",\"grid\":{\"projects\":[\"" + project + "\"]},\"operating\":{\"study\":\"" + typical + "\"}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        var run = end(json(response).get("id").asString());
        assertStatus(run, "DONE");
        assertThat(step(run, "flow").get("result").get("calculated").asInt()).isEqualTo(2);
        dataset = name;
        var origin = json(send("GET", "/" + name + "/study", null));
        assertThat(origin.get("projects").toString()).contains(project);
        assertThat(origin.get("operating").get("study").asString()).isEqualTo(typical);
        var missing = json(send("GET", "/" + name + "/study/missing", null));
        assertThat(missing.get("isComplete").asBoolean()).as(missing.toString()).isTrue();
        assertThat(missing.get("outdated")).hasSize(1);

        // The user selects the version before the project. Its entry in the register then belongs to the study.
        for (int i = 0; i < 2; i++) {
            assertThat(load(zip(model(EQ, "CoreEquipment", NORTH, T1, 1, "good")), "application/zip", "newest=" + encode("urn:uuid:" + EQ)).statusCode()).isBetween(200, 299);
            assertThat(json(send("GET", "/" + name + "/study/missing", null)).get("outdated")).isEmpty();
            assertThat(select("EQ:example.org_north", "").body()).isEqualTo("n\r\ngood\r\n");
        }
    }

    // [utest->dsn~workflow-start~2]
    // [utest->dsn~workflow-types~3]
    @Test
    void anIncorrectStartMakesNoRun() throws Exception {
        hours();
        long before = count("SELECT count(*) FROM workflow_run");
        assertProblem(create(name(), ""), 404, "not_found");
        save(study(COPY, FLOW.formatted("copy", "")));
        assertProblem(create(dataset, ""), 409, "exists");
        assertProblem(create("a/b", ""), 400, "invalid");
        assertProblem(create("runs", ""), 400, "invalid");
        assertProblem(create(name(), "2025-01-01T00:00:00Z", ""), 400, "invalid");
        assertProblem(create(name(), ",\"inputs\":{\"other\":1}"), 400, "invalid");
        assertProblem(create(name(), ",\"inputs\":{\"tolerance\":\"x\"}"), 400, "invalid");
        assertProblem(create(name(), ",\"key\":\"\""), 400, "invalid");
        assertProblem(create(name(), ",\"mas\":[\"" + SOUTH + "\"]"), 404, "not_found");
        assertProblem(send("POST", "/" + dataset + "/studies", "{\"name\":\"x\",\"key\":\"x\"}", "Content-Type", JSON), 400, "invalid");
        // The workflow is for studies, and this is master data.
        make("MASTER_DATA");
        save(study(COPY, FLOW.formatted("copy", "")));
        var wrong = send("POST", "/" + dataset + "/runs", "{\"workflow\":\"w\"}", "Content-Type", JSON);
        assertProblem(wrong, 400, "invalid");
        assertThat(wrong.body()).contains("Make a study first");
        save(workflow("MASTER_DATA", "{\"type\":\"MANUAL\"}", RULES.replace("\"after\":[{\"step\":\"copy\"}],", "")));
        assertProblem(create(name(), ""), 400, "invalid");
        assertProblem(send("POST", "/" + dataset + "/runs", "{\"workflow\":\"w\",\"branch\":\"none\"}", "Content-Type", JSON), 404, "not_found");
        assertProblem(send("POST", "/" + dataset + "/runs", "{\"workflow\":\"w\",\"branch\":\"temporary-x\"}", "Content-Type", JSON), 400, "invalid");
        assertProblem(send("POST", "/" + dataset + "/runs", "{}", "Content-Type", JSON), 404, "not_found");
        assertProblem(send("GET", "/runs/" + UUID.randomUUID(), null), 404, "not_found");
        assertProblem(send("PUT", "/datasets/runs?type=STUDY", null), 400, "invalid");
        assertThat(count("SELECT count(*) FROM workflow_run")).isEqualTo(before);
    }

    // [utest->dsn~workflow-cancel~2]
    // [utest->dsn~workflow-step-sequence~2]
    @Test
    void aCorrectionAndContinueExamineTheNewData() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "bad"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "good", EQ));
        rules();
        save(study(COPY, RULES, FLOW.formatted("rules", "")));
        var name = name();
        var id = start(name).get("id").asString();
        var failed = end(id);
        assertStatus(failed, "FAILED");
        assertThat(failed.get("reason").asString()).isEqualTo("Rules: The data does not agree with the rule set names.");
        assertThat(step(failed, "rules").get("result").get("violations").asInt()).isPositive();
        assertThat(MODULE.started).isEmpty();
        assertClosed(name);

        var update = "PREFIX cim: <http://iec.ch/TC57/CIM100#> DELETE { GRAPH <cgmes:model:EQ> { ?s cim:IdentifiedObject.name ?n } } INSERT { GRAPH <cgmes:model:EQ> { ?s cim:IdentifiedObject.name 'good' } } "
                + "WHERE { GRAPH <cgmes:model:EQ> { ?s cim:IdentifiedObject.name ?n } }";
        var corrected = id(send("POST", "/" + name + "/update?scenarioTime=" + T1 + mas(NORTH), update, "Content-Type", "application/sparql-update"));
        assertThat(send("POST", "/runs/" + id + "/continue", null).statusCode()).isEqualTo(202);
        var run = end(id);
        assertStatus(run, "DONE");
        assertThat(step(run, "rules").get("input").asString()).isEqualTo(corrected);
        assertThat(step(run, "copy").get("attempt").asInt()).isEqualTo(1);
        assertProblem(send("POST", "/runs/" + id + "/continue", null), 409, "exists");
        // A person does one step again.
        assertThat(send("POST", "/runs/" + id + "/continue", "{\"from\":\"flow\"}", "Content-Type", JSON).statusCode()).isEqualTo(202);
        var again = end(id);
        assertStatus(again, "DONE");
        assertThat(step(again, "flow").get("commit")).isNotEqualTo(step(run, "flow").get("commit"));
        assertProblem(send("POST", "/runs/" + id + "/continue", "{\"from\":\"copy\"}", "Content-Type", JSON), 409, "exists");
        assertProblem(send("POST", "/runs/" + id + "/continue", "{\"from\":\"none\"}", "Content-Type", JSON), 400, "invalid");
    }

    /** The text for one hour, the titles of the inputs, and the run that has the branch. */
    // [utest->dsn~workflow-interface~5]
    @Test
    void theAnswerHasTheTextsForThePage() throws Exception {
        hours();
        MODULE.behavior = request -> Behavior.ENDLESS;
        save(study(COPY, FLOW.formatted("copy", "")));
        var name = name();
        var id = json(create(name, "2026-01-01T01:00:00Z", "")).get("id").asString();
        waitUntil(() -> MODULE.started.size() == 1);
        var run = get(id);
        assertThat(step(run, "flow").get("progress").asString()).isEqualTo("Calculation of 1 scenario time");
        assertThat(run.get("inputTitles").get("tolerance").asString()).isEqualTo("Tolerance");
        assertThat(run.has("waitsFor")).isFalse();
        var next = json(send("POST", "/" + name + "/runs", "{\"workflow\":\"w\"}", "Content-Type", JSON));
        assertStatus(next, "QUEUED");
        assertThat(next.get("waitsFor").get("id").asString()).isEqualTo(id);
        assertThat(next.get("waitsFor").get("title").asString()).isEqualTo("Prepare");
    }

    /** What the diagram and the table of a run need. */
    // [utest->dsn~workflow-interface~5]
    // [utest->dsn~workflow-tasks~3]
    @Test
    void aRunTellsItsConditionsAndHowMuchIsComplete() throws Exception {
        hours();
        rules();
        MODULE.behavior = request -> request.get("scenarioTime").asString().equals(T1) ? Behavior.DONE : Behavior.ENDLESS;
        save(study(COPY, RULES, FLOW.formatted("rules", "").replace("{\"step\":\"rules\"}", "{\"step\":\"rules\",\"on\":[\"failed\",\"done\"]},{\"step\":\"copy\"}")));
        var id = start(name()).get("id").asString();
        waitUntil(() -> step(get(id), "flow").path("count").path("done").asInt() == 1);
        var run = get(id);
        var flow = step(run, "flow");
        assertThat(flow.get("count").toString()).isEqualTo("{\"done\":1,\"total\":2}");
        assertThat(flow.get("progress").asString()).isEqualTo("Calculation of 2 scenario times");
        assertThat(flow.get("conditions").toString()).isEqualTo("[{\"step\":\"rules\",\"on\":[\"done\",\"failed\"],\"answers\":[]},{\"step\":\"copy\",\"on\":[\"done\"],\"answers\":[]}]");
        assertThat(flow.has("answers")).isFalse();
        // The numbers belong only to work that operates.
        assertThat(step(run, "rules").has("count")).isFalse();
        assertThat(step(json(send("POST", "/runs/" + id + "/stop", null)), "flow").has("count")).isFalse();
    }

    private EventStream events(String parameters, String... headers) throws Exception {
        return new EventStream(client, request("GET", "/runs/events" + parameters, new byte[0], headers));
    }

    /** The data of a message. */
    private static JsonNode data(String message) {
        return JsonMapper.shared().readTree(message.lines().filter(line -> line.startsWith("data:")).findFirst().orElseThrow().substring(5));
    }

    /** A different program follows all runs with one connection. */
    // [utest->dsn~workflow-events~1]
    @Test
    void aSubscriptionTellsEachStatus() throws Exception {
        hours();
        save(study(COPY, FLOW.formatted("copy", ",\"status\":{\"done\":\"Power flow calculated\"}")));
        var name = name();
        var messages = new ArrayList<JsonNode>();
        String id;
        try (var events = events("")) {
            var first = events.next();
            assertThat(first).contains("event:start", "id:" + data(first).get("position").asLong());
            id = start(name).get("id").asString();
            while (messages.isEmpty() || !messages.getLast().get("type").asString().equals("RUN_DONE")) {
                var message = events.next();
                assertThat(message).contains("event:status", "id:" + data(message).get("position").asLong());
                // Old runs of other tests can still end.
                if (data(message).get("run").asString().equals(id)) {
                    messages.add(data(message));
                }
            }
        }
        assertThat(messages).extracting(message -> message.get("type").asString() + " " + message.path("step").asString("")).containsExactly("RUN_CREATED ", "RUN_STARTED ", "STEP_STARTED copy", "STEP_DONE copy",
                "STEP_STARTED flow", "STEP_DONE flow", "RUN_DONE ");
        assertThat(messages).allSatisfy(message -> assertThat(List.of(message.get("dataset").asString(), message.get("workflow").asString(), message.get("branch").asString())).containsExactly(name, "w", "main"));
        assertThat(messages.get(5).get("statusName").asString()).isEqualTo("Power flow calculated");
        assertThat(messages.get(5).get("commit")).isEqualTo(step(get(id), "flow").get("commit"));

        // After an interruption, the client gets only the events that it does not know. A browser sends the header.
        var position = messages.get(4).get("position").asString();
        for (var events : List.of(events("?since=" + position), events("?since=0", "Last-Event-ID", position))) {
            try (events) {
                assertThat(data(events.next()).get("position").asString()).isEqualTo(position);
                assertThat(data(events.next())).isEqualTo(messages.get(5));
                assertThat(data(events.next())).isEqualTo(messages.get(6));
            }
        }
        // A position that does not exist yet comes from a database before the restore of a backup.
        try (var events = events("?since=999999999999")) {
            assertThat(data(events.next()).get("position").asLong()).isGreaterThanOrEqualTo(messages.getLast().get("position").asLong()).isLessThan(999999999999L);
        }
        assertProblem(send("GET", "/runs/events?since=x", null), 400, "invalid");
    }

    // [utest->dsn~workflow-tasks~3]
    @Test
    void aStepNeedsAllTimesOrOne() throws Exception {
        hours();
        MODULE.behavior = request -> request.get("scenarioTime").asString().equals(T1) ? Behavior.FAILED : Behavior.DONE;
        save(study(COPY, FLOW.formatted("copy", "")));
        var first = name();
        var failed = end(start(first).get("id").asString());
        assertStatus(failed, "FAILED");
        assertThat(failed.get("reason").asString()).contains("1 of 2 scenario times have no result", "The power flow has no solution.");
        assertThat(step(failed, "flow").get("interruptions").asInt()).isZero();
        assertThat(send("GET", "/" + first + "/models", null).body()).doesNotContain("cgmes:model:SV");
        assertClosed(first);

        save(study(COPY, FLOW.formatted("copy", ",\"require\":\"ONE\"")));
        var second = name();
        var run = end(start(second).get("id").asString());
        assertStatus(run, "DONE");
        assertThat(step(run, "flow").get("result").get("calculated").asInt()).isEqualTo(1);
        assertThat(send("GET", "/" + second + "/models", null).body()).contains("cgmes:model:SV");
        assertClosed(second);
    }

    // [utest->dsn~workflow-tasks~3]
    @Test
    void outagesMakeNoCommit() throws Exception {
        hours();
        MODULE.behavior = request -> Behavior.REPORT;
        save(study(COPY, FLOW.formatted("copy", "").replace("POWER_FLOW", "OUTAGES")));
        var name = name();
        var run = end(start(name).get("id").asString());
        assertStatus(run, "DONE");
        assertThat(step(run, "flow").get("result").toString()).contains("\"outagesWithProblem\":0", "\"highestLoading\":90");
        assertThat(step(run, "flow").has("commit")).isFalse();
        assertThat(commits(name).getFirst().get("id")).isEqualTo(step(run, "copy").get("commit"));
        // The complete report stays with the calculation.
        var calculation = step(run, "flow").get("work").get("traces").get("calculation").asString();
        assertThat(json(send("GET", "/" + name + "/calculations/" + calculation, null)).get("status").asString()).isEqualTo("DONE");
    }

    // [utest->dsn~workflow-cancel~2]
    @Test
    void aCancelStopsTheCalculation() throws Exception {
        hours();
        MODULE.behavior = request -> Behavior.ENDLESS;
        save(study(COPY, FLOW.formatted("copy", "")));
        var name = name();
        var id = start(name).get("id").asString();
        waitUntil(() -> MODULE.started.size() == 2);
        var stopped = json(send("POST", "/runs/" + id + "/stop", null));
        assertStatus(stopped, "STOPPED");
        assertClosed(name);
        waitUntil(() -> MODULE.stopped.size() >= 2);
        assertThat(commits(name).getFirst().get("id")).isEqualTo(step(stopped, "copy").get("commit"));
        assertThat(count("SELECT count(*) FROM workflow_step WHERE status = 'RUNNING'")).isZero();
        MODULE.behavior = request -> Behavior.DONE;
        send("POST", "/runs/" + id + "/continue", null);
        assertStatus(end(id), "DONE");
    }

    /** A user edits the study during the calculation. */
    // [utest->dsn~workflow-start~2]
    // [utest->dsn~workflow-step-sequence~2]
    @Test
    void aConflictIsAResult() throws Exception {
        hours();
        var latch = new CountDownLatch(1);
        MODULE.behavior = request -> {
            try {
                latch.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Behavior.DONE;
        };
        save(study(COPY, FLOW.formatted("copy", "")));
        var name = name();
        var id = start(name).get("id").asString();
        waitUntil(() -> MODULE.started.size() == 2);
        dataset = name;
        load(model(SV, "StateVariables", NORTH, T1, 1, "different", SSH1));
        latch.countDown();
        var run = end(id);
        assertStatus(run, "FAILED");
        assertThat(step(run, "flow").get("failures").asInt()).isZero();
        assertClosed(name);
        assertThat(json(send("GET", "/" + name + "/version/refs", null)).toString()).doesNotContain("temporary-");
    }

    // [utest->dsn~workflow-interface~5]
    // [utest->dsn~delete-data~3]
    @Test
    void theDeletionOfADatasetStopsItsRuns() throws Exception {
        hours();
        MODULE.behavior = request -> Behavior.ENDLESS;
        save(study(COPY, FLOW.formatted("copy", "")));
        var name = name();
        var id = start(name).get("id").asString();
        waitUntil(() -> !MODULE.started.isEmpty());
        assertThat(send("DELETE", "/datasets/" + name, null).statusCode()).isEqualTo(204);
        waitUntil(() -> count("SELECT count(*) FROM workflow_step WHERE status IN ('RUNNING', 'READY')") == 0);
        waitUntil(() -> count("SELECT count(*) FROM workflow_step WHERE closing > 0") == 0);
        assertThat(sendToStore("/" + name + "/version/refs").statusCode()).isEqualTo(404);
        var run = send("GET", "/runs/" + id, null);
        assertThat(run.statusCode() == 404 || run.body().contains("STOPPED")).as(run.body()).isTrue();
        // The name is free again.
        MODULE.behavior = request -> Behavior.DONE;
        assertStatus(end(start(name).get("id").asString()), "DONE");
    }

    /** A project of the master data is a branch. */
    // [utest->dsn~workflow-types~3]
    // [utest->dsn~workflow-tasks~3]
    @Test
    void examinesABranchOfTheMasterData() throws Exception {
        make("MASTER_DATA");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
        rules();
        save(workflow("MASTER_DATA", "{\"type\":\"MANUAL\"}", RULES.replace("\"after\":[{\"step\":\"copy\"}],", "")));
        send("POST", "/" + dataset + "/version/branches", "{\"name\":\"plan\"}", "Content-Type", JSON);
        var update = "INSERT DATA { GRAPH <cgmes:model:EQ> { <urn:uuid:" + SV + "> a <http://iec.ch/TC57/CIM100#Breaker> ; <http://iec.ch/TC57/CIM100#IdentifiedObject.name> 'bad' } }";
        json(send("POST", "/" + dataset + "/update?branch=plan" + mas(NORTH), update, "Content-Type", "application/sparql-update"));
        assertStatus(end(json(send("POST", "/" + dataset + "/runs", "{\"workflow\":\"w\"}", "Content-Type", JSON)).get("id").asString()), "DONE");
        var plan = end(json(send("POST", "/" + dataset + "/runs", "{\"workflow\":\"w\",\"branch\":\"plan\"}", "Content-Type", JSON)).get("id").asString());
        assertStatus(plan, "FAILED");
        assertThat(plan.get("branch").asString()).isEqualTo("plan");
        // The branch disappears, and the run has no data now.
        assertThat(send("DELETE", "/" + dataset + "/version/branches/plan?data=true", null).statusCode()).isBetween(200, 204);
        send("POST", "/runs/" + plan.get("id").asString() + "/continue", null);
        var lost = end(plan.get("id").asString());
        assertStatus(lost, "FAILED");
        assertThat(lost.get("reason").asString()).contains("plan");
        assertThat(json(send("GET", "/runs?dataset=" + dataset + "&limit=1", null))).hasSize(1);
    }

    /** A rule set without shapes for the data must not look like a success. */
    // [utest->dsn~workflow-tasks~3]
    @Test
    void aValidationNeedsDataAndShapes() throws Exception {
        make("MASTER_DATA");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
        rules();
        var shapes = Files.readString(Path.of("tests/nmm/resources/shapes/cgmes-3.0/61970-456_SteadyStateHypothesis-AP-Con-Complex-SHACL.ttl"));
        assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:SSH456"), shapes, "Content-Type", TURTLE).statusCode()).isEqualTo(201);
        var absent = "/" + dataset + "/data?graph=" + encode("cgmes:shapes:Absent");
        send("PUT", absent, ValidationTestBase.NAMES, "Content-Type", TURTLE);
        json(send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"names\",\"shapes\":[\"Names\"],\"gate\":true,\"needs\":[\"SSH\"]},{\"name\":\"empty\",\"shapes\":[\"SSH456\"]},{\"name\":\"absent\",\"shapes\":[\"Absent\"]}]}", "Content-Type", JSON));
        json(send("DELETE", absent, null));
        var rules = RULES.replace("\"after\":[{\"step\":\"copy\"}],", "");
        for (var expected : List.of("SSH of " + NORTH, "no shapes for this data", "no shapes with the name Absent", "no rule set none", "no data of " + SOUTH)) {
            var step = expected.startsWith("SSH") ? rules : expected.contains("Absent") ? rules.replace("\"names\"", "\"absent\"") : expected.contains("shapes") ? rules.replace("\"names\"", "\"empty\"") : expected.contains("none") ? rules.replace("\"names\"", "\"none\"")
                    : rules.replace("\"parameters\"", "\"authorities\":[\"" + SOUTH + "\"],\"parameters\"");
            save(workflow("MASTER_DATA", "{\"type\":\"MANUAL\"}", step));
            var run = end(json(send("POST", "/" + dataset + "/runs", "{\"workflow\":\"w\"}", "Content-Type", JSON)).get("id").asString());
            assertStatus(run, "FAILED");
            assertThat(run.get("reason").asString()).contains(expected);
        }
    }

    // [utest->dsn~workflow-interface~5]
    @Test
    void aUserHasALimitOfOpenRuns() throws Exception {
        hours();
        MODULE.behavior = request -> Behavior.ENDLESS;
        save(study(COPY, FLOW.formatted("copy", "")));
        var ids = new ArrayList<String>();
        for (int i = 0; i < 3; i++) {
            ids.add(start(name()).get("id").asString());
        }
        assertProblem(create(name(), ""), 429, "too_many");
        for (var id : ids) {
            json(send("POST", "/runs/" + id + "/stop", null));
        }
        waitUntil(() -> count("SELECT count(*) FROM workflow_step WHERE closing > 0") == 0);
    }

    private static String time(Instant start, int minutes) {
        return start.plus(Duration.ofMinutes(minutes)).toString();
    }

    /** A week with quarter hours. */
    // [utest->dsn~workflow-tasks~3]
    @Test
    void calculatesAWeekWithQuarterHours() throws Exception {
        var start = Instant.parse("2026-01-01T00:00:00Z");
        var documents = new ArrayList<String>();
        documents.add(model(EQ, "CoreEquipment", NORTH, start.toString(), 1, "good"));
        IntStream.range(0, 672).forEach(i -> documents.add(model(new UUID(7, i).toString(), "SteadyStateHypothesis", NORTH, time(start, 15 * i), 1, "good", EQ)));
        load(documents.toArray(String[]::new));
        save(study(COPY, FLOW.formatted("copy", "")));
        var name = name();
        var run = end(json(create(name, "2026-01-08T00:00:00Z", "")).get("id").asString());
        assertStatus(run, "DONE");
        assertThat(step(run, "flow").get("result").get("times").asInt()).isEqualTo(672);
        assertThat(MODULE.started).extracting(item -> item.get("scenarioTime").asString()).doesNotHaveDuplicates().hasSize(672);
    }

    /** Hourly and quarter-hourly data together, a gap, and equipment that changes. */
    // [utest->dsn~workflow-tasks~3]
    @Test
    void eachChangeOfAnInputIsOneTime() throws Exception {
        json(send("POST", "/" + dataset + "/schemas", Files.readString(Path.of("tests/nmm/resources/schemas/cgmes-3.0-dynamics/61970-600-2_Dynamics-AP-Voc-RDFS2020.rdf")), "Content-Type", "application/rdf+xml"));
        var start = Instant.parse("2026-01-01T00:00:00Z");
        var documents = new ArrayList<String>();
        documents.add(model(EQ, "CoreEquipment", NORTH, "2025-01-01T00:00:00Z", 1, "good"));
        // The files of the hours have their time in the middle of the hour. Hour 1 has no data.
        for (int hour : List.of(0, 2)) {
            documents.add(model(new UUID(8, hour).toString(), "SteadyStateHypothesis", NORTH, time(start, 60 * hour + 30), 1, "good", EQ));
        }
        for (int quarter = 8; quarter < 10; quarter++) {
            documents.add(model(new UUID(9, quarter).toString(), "Dynamics", NORTH, time(start, 15 * quarter), 1, "good", EQ).replace("Dynamics-EU/3.0", "Dynamics-EU/1.0"));
        }
        load(documents.toArray(String[]::new));
        json(send("PUT", "/" + dataset + "/time-resolutions", "{\"profiles\":{\"EQ\":\"daily\",\"SSH\":\"hourly\",\"DY\":\"quarter-hourly\"}}", "Content-Type", JSON));
        save(study(COPY, FLOW.formatted("copy", "")));
        var run = end(json(create(name(), "2026-01-01T03:00:00Z", "")).get("id").asString());
        assertStatus(run, "DONE");
        // Hour 0 has one set of inputs. Hour 2 has the quarters 0 and 1, and then only the data of the hour.
        assertThat(MODULE.started).extracting(item -> item.get("scenarioTime").asString())
                .containsExactly("2026-01-01T00:30:00Z", "2026-01-01T02:00:00Z", "2026-01-01T02:15:00Z", "2026-01-01T02:30:00Z");
    }

    private static final String CHECK = "{\"id\":\"check\",\"title\":\"Check\",\"task\":\"test/CHECK\",\"after\":[{\"step\":\"copy\"}],\"parameters\":{\"tolerance\":{\"input\":\"tolerance\"}},"
            + "\"answers\":[{\"name\":\"yes\",\"title\":\"It is so\"},{\"name\":\"no\",\"title\":\"It is not so\",\"remark\":true}]}";

    // [utest->dsn~workflow-checks~1]
    // [utest->dsn~calculation-keys~5]
    @Test
    void aCheckOnlyReadsItsCommit() throws Exception {
        hours();
        save(study(COPY, CHECK, FLOW.formatted("check", "").replace("{\"step\":\"check\"}", "{\"step\":\"check\",\"on\":[\"no\"]}")));
        var statuses = new java.util.concurrent.CopyOnWriteArrayList<Integer>();
        var key = new java.util.concurrent.atomic.AtomicReference<String>();
        MODULE.check = request -> {
            try {
                var place = "/" + request.get("dataset").asString();
                var commit = "commit=" + request.get("commit").asString();
                key.set(request.get("key").asString());
                for (var path : List.of("/sparql?", "/sparql?scenarioTime=" + T1 + "&")) {
                    statuses.add(send("POST", place + path + commit, "ASK { GRAPH ?g { ?s ?p ?o } }", "Content-Type", "application/sparql-query", "Cimnemom-Calculation", key.get()).statusCode());
                }
                statuses.add(send("POST", place + "/sparql?branch=main", "ASK { }", "Content-Type", "application/sparql-query", "Cimnemom-Calculation", key.get()).statusCode());
                statuses.add(send("POST", place + "/update", "CLEAR ALL", "Content-Type", "application/sparql-update", "Cimnemom-Calculation", key.get()).statusCode());
                statuses.add(send("POST", place + "/cimxml", "x", "Content-Type", "application/xml", "Cimnemom-Calculation", key.get()).statusCode());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            return "200 {\"answer\":\"no\",\"text\":\"T\"}";
        };
        var name = name();
        var run = end(start(name).get("id").asString());
        assertStatus(run, "DONE");
        assertThat(run.get("reason").asString()).isEqualTo("Check: It is not so.");
        assertThat(statuses).startsWith(200, 200).hasSize(5);
        assertThat(statuses.subList(2, 5)).allMatch(status -> status == 403);
        var request = MODULE.checked.getFirst();
        assertThat(request.get("dataset").asString()).isEqualTo(name);
        assertThat(request.get("commit")).isEqualTo(step(run, "copy").get("commit"));
        assertThat(request.get("scenarioTimes").valueStream().map(JsonNode::asString)).containsExactly(T1, T2);
        assertThat(request.get("parameters").get("tolerance").asString()).isEqualTo("0.001");
        assertThat(request.get("authorities")).isEmpty();
        // The key ends together with the check.
        assertThat(send("POST", "/" + name + "/sparql?commit=" + request.get("commit").asString(), "ASK { }", "Content-Type", "application/sparql-query", "Cimnemom-Calculation", key.get()).statusCode())
                .isBetween(401, 403);
        assertThat(json(send("GET", "/" + name + "/calculations", null))).hasSize(1);
        assertProblem(send("POST", "/" + name + "/calculations?scenarioTime=" + T1, "{\"module\":\"test\",\"function\":\"CHECK\"}", "Content-Type", JSON), 400, "invalid");
        assertClosed(name);
    }

    // [utest->dsn~workflow-checks~1]
    @Test
    void theReplyOfAModuleDecidesTheEndOfACheck() throws Exception {
        hours();
        save(study(COPY, CHECK));
        for (var row : List.of(List.of("200 {\"answer\":\"maybe\"}", "Check: The module test gave the answer \"maybe\". The definition of the workflow permits only yes, no."),
                List.of("200 {}", "Check: The module test sent a reply without the member answer."), List.of("400 {\"detail\":\"No data.\"}", "Check: No data."),
                List.of("503 {\"detail\":\"No memory.\"}", "Check: No memory."))) {
            MODULE.check = request -> row.getFirst();
            var run = end(start(name()).get("id").asString());
            assertStatus(run, "FAILED");
            assertThat(run.get("reason").asString()).isEqualTo(row.getLast());
        }
        // A stop of the module for a short time is no failure. The same applies to too many requests.
        for (var reply : List.of("", "429 {\"detail\":\"Too many queries.\"}")) {
            var calls = new AtomicInteger();
            MODULE.check = request -> calls.incrementAndGet() < 5 ? reply.isEmpty() ? null : reply : "200 {\"answer\":\"yes\"}";
            var run = end(start(name()).get("id").asString());
            assertStatus(run, "DONE");
            assertThat(run.has("reason")).isFalse();
            assertThat(calls).hasValue(5);
            assertThat(step(run, "check").get("attempt").asInt()).isEqualTo(1);
            assertThat(step(run, "check").get("interruptions").asInt()).isZero();
            assertThat(step(run, "check").get("statusName").asString()).isEqualTo("It is so");
        }
    }

    /** The text tells a person what to do. It contains nothing of the module, thus each person can read it. */
    // [utest->dsn~workflow-checks~1]
    @Test
    void aLargeAnswerFailsTheStep() throws Exception {
        hours();
        save(study(COPY, CHECK));
        MODULE.check = request -> "200 {\"answer\":\"yes\",\"text\":\"" + "x".repeat(21_000) + "\"}";
        var run = end(start(name()).get("id").asString());
        assertStatus(run, "FAILED");
        assertThat(run.get("reason").asString()).isEqualTo("Check: The answer of the module test is too large. An administrator can increase the setting nmm.calculations.max-check-answer.");
        assertThat(run.toString().length()).isLessThan(10_000);
    }

    /** The module gets an error of the store. This is no failure of the module or of the data. */
    // [utest->dsn~workflow-checks~1]
    @Test
    void anErrorOfTheStoreInterruptsACheck() throws Exception {
        hours();
        save(study(COPY, CHECK));
        var isBroken = new AtomicBoolean(true);
        MODULE.check = request -> {
            try {
                if (isBroken.getAndSet(false)) {
                    store.plan(address -> address.contains("/sparql") ? Fault.AWAY : Fault.NONE);
                }
                var status = send("POST", "/" + request.get("dataset").asString() + "/sparql?commit=" + request.get("commit").asString(), "ASK { }", "Content-Type", "application/sparql-query",
                        "Cimnemom-Calculation", request.get("key").asString()).statusCode();
                store.reset();
                return status == 200 ? "200 {\"answer\":\"yes\"}" : status + " {\"detail\":\"The query failed.\"}";
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        var run = end(start(name()).get("id").asString());
        assertStatus(run, "DONE");
        assertThat(step(run, "check").get("interruptions").asInt()).isEqualTo(1);
        assertThat(step(run, "check").get("failures").asInt()).isZero();
        assertThat(MODULE.checked).hasSize(2);
    }

    // [utest->dsn~workflow-checks~1]
    // [utest->dsn~workflow-cancel~2]
    @Test
    void aCancelEndsACheck() throws Exception {
        hours();
        save(study(COPY, CHECK));
        var latch = new CountDownLatch(1);
        MODULE.check = request -> {
            try {
                latch.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "200 {\"answer\":\"yes\"}";
        };
        var name = name();
        var id = start(name).get("id").asString();
        waitUntil(() -> !MODULE.checked.isEmpty());
        json(send("POST", "/runs/" + id + "/stop", null));
        var run = end(id);
        latch.countDown();
        assertStatus(run, "STOPPED");
        assertThat(step(run, "check").get("status").asString()).isEqualTo("STOPPED");
        assertClosed(name);
    }

    /** This installation has no modules with the names of the supplied workflow. */
    // [utest->dsn~supplied-workflows~1]
    @Test
    void aSuppliedWorkflowNeedsItsModules() throws Exception {
        hours();
        var found = json(send("GET", "/" + dataset + "/workflows", null)).get("workflows").get(0);
        assertThat(found.get("name").asString()).isEqualTo("basic-study");
        assertThat(found.get("problems").toString()).contains("cgmes", "solution", "powsybl", "configuration");
        var name = name();
        var wrong = send("POST", "/" + dataset + "/studies", "{\"name\":\"" + name + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-01T02:00:00Z\",\"workflow\":\"basic-study\"}", "Content-Type", JSON);
        assertProblem(wrong, 409, "exists");
        assertThat(wrong.body()).contains("present configuration of the server", "cgmes");
        assertThat(json(send("GET", "/runs?dataset=" + name, null))).isEmpty();
        assertThat(json(send("GET", "/datasets", null)).toString()).doesNotContain(name);
    }
}
