package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.ResultModule.Behavior;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/** The supplied workflow "basic-study" with its two real modules for the checks. A small module replaces PowSyBl. */
// [utest->dsn~basic-study~1]
// [utest->dsn~example-modules~1]
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm", "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0", "nmm.calculations.workflow-wait=2s",
        "nmm.engine.max-workflows=1"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SuppliedWorkflowTest extends WorkflowTestBase {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    private static final ResultModule POWER_FLOW = new ResultModule();
    private static final CheckModule CGMES = new CheckModule("cgmes.py", "python3", "python");
    private static final CheckModule SOLUTION = new CheckModule("solution.mjs", "node");
    private static final String RULES_REMARK = "Rules of the profiles: The data has errors, or the validation is not complete.";
    private static final String OTHER_REMARK = "Version of CGMES: Something else. The workflow calculates no power flow.";

    /** One file of the folder src/checks in a process of its own. */
    private static final class CheckModule {
        private final String file;
        private final List<String> programs;
        private final int port;
        private Process process;

        CheckModule(String file, String... programs) {
            this.file = file;
            this.programs = List.of(programs);
            try (var socket = new ServerSocket(0)) {
                port = socket.getLocalPort();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        String address() {
            return "http://127.0.0.1:" + port;
        }

        void start(int service) {
            if (process != null && process.isAlive()) {
                return;
            }
            IOException problem = null;
            for (var program : programs) {
                var builder = new ProcessBuilder(program, Path.of("src/checks", file).toString()).inheritIO();
                // The modules need no proxy, and Python writes no other files.
                builder.environment().keySet().removeIf(name -> name.toLowerCase(java.util.Locale.ROOT).endsWith("_proxy"));
                builder.environment().put("PYTHONDONTWRITEBYTECODE", "1");
                builder.environment().put("NMM_URL", "http://127.0.0.1:" + service);
                builder.environment().put("PORT", String.valueOf(port));
                try {
                    process = builder.start();
                    return;
                } catch (IOException e) {
                    problem = e;
                }
            }
            throw new IllegalStateException("This test needs the program " + programs.getFirst() + ".", problem);
        }

        void stop() {
            if (process != null) {
                process.destroy();
            }
        }
    }

    @DynamicPropertySource
    static void services(DynamicPropertyRegistry registry) {
        POSTGRES.start();
        set("nmm.database.url", POSTGRES::getJdbcUrl);
        set("nmm.database.user", POSTGRES::getUsername);
        set("nmm.database.password", POSTGRES::getPassword);
        set("nmm.modules.powsybl", POWER_FLOW::address);
        set("nmm.modules.other", POWER_FLOW::address);
        set("nmm.modules.cgmes", CGMES::address);
        set("nmm.modules.solution", SOLUTION::address);
    }

    @BeforeEach
    void prepare() throws Exception {
        POWER_FLOW.reset();
        POWER_FLOW.service = "http://localhost:" + port;
        POWER_FLOW.uses = request -> new String[]{request.get("scenarioTime").asString().equals(T1) ? SSH1 : SSH2};
        POWER_FLOW.edit = SuppliedWorkflowTest::solved;
        CGMES.start(port);
        SOLUTION.start(port);
        for (int i = 0; !json(send("GET", "/modules", null)).valueStream().allMatch(module -> module.get("available").asBoolean()); i++) {
            assertThat(i).isLessThan(200);
            Thread.sleep(100);
        }
    }

    @AfterAll
    static void stop() {
        CGMES.stop();
        SOLUTION.stop();
    }

    /** A result of a power flow has voltages. */
    private static String solved(String model) {
        return model.replace("</rdf:RDF>", "<cim:SvVoltage rdf:ID=\"_dddddddd-dddd-4ddd-8ddd-dddddddddddd\"><cim:SvVoltage.v>400</cim:SvVoltage.v></cim:SvVoltage></rdf:RDF>");
    }

    private void shapes() throws Exception {
        assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:EQ600"), ValidationTestBase.NAMES, "Content-Type", TURTLE).statusCode()).isEqualTo(201);
    }

    private HttpResponse<String> create(String name) throws Exception {
        return send("POST", "/" + dataset + "/studies", "{\"name\":\"" + name + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-01T02:00:00Z\",\"workflow\":\"basic-study\",\"inputs\":{\"authority\":\""
                + NORTH + "\"}}", "Content-Type", JSON);
    }

    private JsonNode newStudy(String name) throws Exception {
        return end(json(create(name)).get("id").asString());
    }

    /** Start the workflow in a study that exists. */
    private JsonNode again(String study) throws Exception {
        return end(json(send("POST", "/" + study + "/runs", "{\"workflow\":\"basic-study\",\"inputs\":{\"authority\":\"" + NORTH + "\"}}", "Content-Type", JSON)).get("id").asString());
    }

    /** The status of each step, or the answer of a check. */
    private static String steps(JsonNode run) {
        return String.join(" ", run.get("steps").valueStream().map(step -> step.path("result").path("answer").asString(step.get("status").asString())).toList());
    }

    private static void assertEnd(JsonNode run, String steps, String status, String reason) {
        assertStatus(run, status);
        assertThat(steps(run)).as(run.toPrettyString()).isEqualTo(steps);
        assertThat(run.path("reason").asString(null)).isEqualTo(reason);
    }

    private static String text(JsonNode run, String step) {
        return step(run, step).get("result").get("text").asString();
    }

    // [utest->dsn~workflow-checks~1]
    // [utest->dsn~workflow-interface~5]
    @Test
    void aStudyWithoutResultsGetsThem() throws Exception {
        hours();
        shapes();
        var name = name();
        var run = newStudy(name);
        assertEnd(run, "DONE DONE cgmes-3.0 missing DONE", "DONE", null);
        assertThat(step(run, "copy").get("statusName").asString()).isEqualTo("The study has its data");
        assertThat(step(run, "copy").has("result")).isFalse();
        assertThat(step(run, "cgmes").get("statusName").asString()).isEqualTo("CGMES 3.0");
        assertThat(step(run, "solution").get("statusName").asString()).isEqualTo("Results are missing or old");
        assertThat(text(run, "solution")).isEqualTo("0 of 2 scenario times have a result that agrees with the present data.");
        assertThat(run.get("history").valueStream().toList().getLast().get("statusName").asString()).isEqualTo("Study complete");
        assertThat(POWER_FLOW.started).hasSize(2).allMatch(request -> request.get("authority").asString().equals(NORTH));

        // All times have a result now. Thus the second run calculates nothing.
        run = again(name);
        assertEnd(run, "DONE DONE cgmes-3.0 complete SKIPPED", "DONE", null);
        assertThat(text(run, "copy")).isEqualTo("The study exists. Thus this step copied nothing.");
        assertThat(text(run, "solution")).isEqualTo("2 of 2 scenario times have a result that agrees with the present data.");
        assertThat(step(run, "powerflow").get("skipped").asString()).isEqualTo("Is there a power flow result? Each scenario time has a result.");
        assertThat(step(run, "cgmes").has("commit")).isFalse();
        assertThat(POWER_FLOW.started).hasSize(2);

        // A new SSH of one time makes its result old. The workflow then calculates all times.
        dataset = name;
        var ssh = UUID.randomUUID().toString();
        load(model(ssh, "SteadyStateHypothesis", NORTH, T2, 2, "good 3", EQ));
        POWER_FLOW.uses = request -> new String[]{request.get("scenarioTime").asString().equals(T1) ? SSH1 : ssh};
        run = again(name);
        assertEnd(run, "DONE DONE cgmes-3.0 missing DONE", "DONE", null);
        assertThat(text(run, "solution")).startsWith("1 of 2 ");
        assertThat(POWER_FLOW.started).hasSize(4);
        assertThat(steps(again(name))).endsWith("complete SKIPPED");
    }

    /** The master data contains the result of one time, and the study copies it. */
    @Test
    void oneOfTwoTimesHasAResult() throws Exception {
        hours();
        load(solved(model(SV, "StateVariables", NORTH, T1, 1, "good", SSH1)));
        var run = newStudy(name());
        assertEnd(run, "DONE FAILED cgmes-3.0 missing DONE", "DONE", RULES_REMARK);
        assertThat(text(run, "solution")).startsWith("1 of 2 ");
        assertThat(run.get("history").valueStream().toList().getLast().get("statusName").asString()).isEqualTo("Study complete, with remarks");
        assertThat(POWER_FLOW.started).hasSize(2);
        assertThat(json(send("GET", "/runs?dataset=" + run.get("dataset").asString(), null)).get(0).get("reason").asString()).isEqualTo(RULES_REMARK);
    }

    /** Other data than the load can have a scenario time. The first version of the query found no SSH there, and thus no problem. */
    @Test
    void aTimeWithoutLoadDataHasNoResult() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "good", EQ), solved(model(SV, "StateVariables", NORTH, T1, 1, "good", SSH1)),
                model(id('5'), "Operation", NORTH, T2, 1, "good", EQ));
        assertThat(send("PUT", "/" + dataset + "/profile-types", "{\"profiles\":{\"OP\":\"market-time-unit\"}}", "Content-Type", JSON).statusCode()).isEqualTo(201);
        POWER_FLOW.behavior = request -> request.get("scenarioTime").asString().equals(T2) ? Behavior.FAILED : Behavior.DONE;
        var run = newStudy(name());
        assertEnd(run, "DONE FAILED cgmes-3.0 missing FAILED", "FAILED", "Power flow: 1 of 2 scenario times have no result. The first reason: The power flow has no solution.");
        assertThat(text(run, "solution")).startsWith("1 of 2 ");
        // This is also true if there is an SV.
        load(solved(model(id('6'), "StateVariables", NORTH, T2, 1, "good", EQ)));
        assertThat(text(newStudy(name()), "solution")).startsWith("1 of 2 ").doesNotContain("SSH");
    }

    /** The limit of the time is short in this test. The step must not fail with a text about programs that stopped. */
    // [utest->dsn~workflow-checks~1]
    @Test
    void tooManyRequestsHaveAClearText() throws Exception {
        hours();
        var definition = "{\"format\":1,\"name\":\"basic-study\",\"title\":\"T\",\"appliesTo\":\"STUDY\",\"triggers\":[{\"type\":\"NEW_STUDY\"}],\"inputs\":[{\"name\":\"authority\",\"title\":\"A\",\"type\":\"TEXT\"}],"
                + "\"steps\":[{\"id\":\"copy\",\"title\":\"Copy\",\"task\":\"service/COPY\"},{\"id\":\"check\",\"title\":\"Check\",\"task\":\"other/CHECK\",\"after\":[{\"step\":\"copy\"}],\"answers\":[{\"name\":\"yes\",\"title\":\"Yes\"}]}]}";
        json(send("PUT", "/" + dataset + "/workflows/basic-study", definition, "Content-Type", JSON));
        POWER_FLOW.check = request -> "429 {\"detail\":\"Too many queries.\"}";
        var run = newStudy(name());
        assertStatus(run, "FAILED");
        assertThat(run.get("reason").asString()).isEqualTo("Check: The module other cannot answer, because there are too many requests.");
        assertThat(step(run, "check").get("failures").asInt()).isEqualTo(1);
        assertThat(POWER_FLOW.checked).hasSizeGreaterThan(1);
    }

    /** Some programs do not write the SSH into the header of the SV. The workflow keeps such a result, and it tells this. */
    @Test
    void aResultWithoutTheNameOfItsLoadDataStays() throws Exception {
        for (var needs : List.of(new String[] {EQ}, new String[0])) {
            dataset = "d-" + UUID.randomUUID();
            json(send("PUT", "/datasets/" + dataset + "?type=STUDY", null));
            load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "good", EQ),
                    solved(model(SV, "StateVariables", NORTH, T1, 1, "delivered", needs)));
            var name = name();
            var run = newStudy(name);
            assertEnd(run, "DONE FAILED cgmes-3.0 unknown SKIPPED", "DONE", RULES_REMARK
                    + " Is there a power flow result? A result does not name its SSH, thus nobody can tell if it agrees. The workflow keeps it.");
            assertThat(text(run, "solution")).startsWith("0 of 1 scenario times have a result that agrees with the present data. Scenario times with a result that does not name its SSH: 1.");
            assertThat(POWER_FLOW.started).isEmpty();
        }
    }

    /** The SV of the south says nothing about the north. */
    @Test
    void aResultOfADifferentGridIsNoResult() throws Exception {
        var south = id('5');
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "good", EQ), model(south, "CoreEquipment", SOUTH, T1, 1, "good"),
                model(id('6'), "SteadyStateHypothesis", SOUTH, T1, 1, "good", south), solved(model(SV, "StateVariables", SOUTH, T1, 1, "good", south)));
        assertThat(text(newStudy(name()), "solution")).isEqualTo("0 of 1 scenario times have a result that agrees with the present data.");
    }

    @Test
    void aResultWithoutVoltagesIsNoResult() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "good", EQ), model(SV, "StateVariables", NORTH, T1, 1, "empty", SSH1));
        var name = name();
        assertEnd(newStudy(name), "DONE FAILED cgmes-3.0 missing DONE", "DONE", RULES_REMARK);
        assertEnd(again(name), "DONE FAILED cgmes-3.0 complete SKIPPED", "DONE", RULES_REMARK);
    }

    /** A query about one scenario time gives no exchanged header for changed data. */
    @Test
    void changedDataKeepsItsVersion() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "good", EQ));
        var name = name();
        assertThat(steps(newStudy(name))).isEqualTo("DONE FAILED cgmes-3.0 missing DONE");
        for (var profile : List.of("EQ", "SSH")) {
            json(send("POST", "/" + name + "/update", "INSERT DATA { GRAPH <cgmes:model:" + profile + "> { <urn:uuid:" + SV + "> <http://iec.ch/TC57/CIM100#IdentifiedObject.name> 'good' } }",
                    "Content-Type", "application/sparql-update"));
        }
        assertThat(steps(again(name))).startsWith("DONE FAILED cgmes-3.0 missing ");
    }

    @Test
    void errorsInTheDataAreARemark() throws Exception {
        shapes();
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "bad"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "good", EQ));
        var run = newStudy(name());
        assertEnd(run, "DONE FAILED cgmes-3.0 missing DONE", "DONE", RULES_REMARK);
        assertThat(step(run, "rules").get("error").asString()).contains("does not agree with the rule set profiles");
    }

    private static String old(String text) {
        return text.replace("http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0", "http://entsoe.eu/CIM/EquipmentCore/3/1")
                .replace("http://iec.ch/TC57/ns/CIM/SteadyStateHypothesis-EU/3.0", "http://entsoe.eu/CIM/SteadyStateHypothesis/1/1").replace("http://iec.ch/TC57/ns/CIM/StateVariables-EU/3.0", "http://entsoe.eu/CIM/StateVariables/4/1");
    }

    /** The names in the schemas of the two versions are equal. Thus these tests only change the addresses of the profiles. */
    private void oldSchemas(String... profiles) throws Exception {
        for (var profile : profiles) {
            var schema = Files.readString(Path.of("tests/nmm/resources/schemas/cgmes-3.0/61970-600-2_" + profile + "-AP-Voc-RDFS2020.rdf"));
            json(send("POST", "/" + dataset + "/schemas", old(schema), "Content-Type", "application/rdf+xml"));
        }
    }

    @Test
    void theOlderVersionGetsAPowerFlow() throws Exception {
        oldSchemas("Equipment", "SteadyStateHypothesis", "StateVariables");
        load(old(model(EQ, "CoreEquipment", NORTH, T1, 1, "good")), old(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "good", EQ)));
        POWER_FLOW.edit = model -> old(solved(model));
        var name = name();
        assertEnd(newStudy(name), "DONE FAILED cgmes-2.4.15 missing DONE", "DONE", RULES_REMARK);
        assertEnd(again(name), "DONE FAILED cgmes-2.4.15 complete SKIPPED", "DONE", RULES_REMARK);
    }

    @Test
    void otherProfilesGetNoPowerFlow() throws Exception {
        var schema = Files.readString(Path.of("tests/nmm/resources/schemas/small/test-equipment.rdf"));
        json(send("POST", "/" + dataset + "/schemas", schema, "Content-Type", "application/rdf+xml"));
        load(CimXmlTest.full(EQ, "x", false).replace("</md:FullModel>", "<md:Model.scenarioTime>" + T1 + "</md:Model.scenarioTime></md:FullModel>"));
        var run = newStudy(name());
        assertEnd(run, "DONE FAILED other SKIPPED SKIPPED", "DONE", RULES_REMARK + " " + OTHER_REMARK);
        assertThat(text(run, "cgmes")).isEqualTo("The study contains no model of CGMES 3.0 or 2.4.15.");
        assertThat(step(run, "solution").get("skipped").asString()).isEqualTo(OTHER_REMARK);
        assertThat(step(run, "powerflow").get("skipped").asString()).isEqualTo("Is there a power flow result? not necessary.");
        assertThat(POWER_FLOW.started).isEmpty();
    }

    /** The common data and the boundaries of CGMES can be a part of each study. They are no grid. */
    @Test
    void theBoundariesDoNotDecideTheVersion() throws Exception {
        json(send("POST", "/" + dataset + "/schemas", Files.readString(Path.of("tests/nmm/resources/schemas/small/test-equipment.rdf")), "Content-Type", "application/rdf+xml"));
        var grid = CimXmlTest.full(EQ, "x", false).replace("</md:FullModel>", "<md:Model.scenarioTime>" + T1 + "</md:Model.scenarioTime></md:FullModel>");
        load(grid, model(id('b'), "EquipmentBoundary", "http://example.org/border", T1, 1, "border"));
        var run = newStudy(name());
        assertThat(steps(run)).isEqualTo("DONE FAILED other SKIPPED SKIPPED");
        assertThat(text(run, "cgmes")).isEqualTo("The study contains no model of CGMES 3.0 or 2.4.15.");
    }

    /** The tutorial shows these two changes. Nobody writes a program for them. */
    // [utest->dsn~basic-study~1]
    @Test
    void aPersonChangesTheSteps() throws Exception {
        hours();
        var definition = (tools.jackson.databind.node.ObjectNode) workflows(dataset).get(0).get("definition");
        var steps = (tools.jackson.databind.node.ArrayNode) definition.get("steps");
        steps.remove(1);
        ((tools.jackson.databind.node.ObjectNode) steps.get(1)).set("after", tools.jackson.databind.json.JsonMapper.shared().readTree("[{\"step\":\"copy\"}]"));
        ((tools.jackson.databind.node.ObjectNode) steps.get(3)).put("task", "other/POWER_FLOW");
        var place = "/" + dataset + "/workflows/basic-study";
        json(send("PUT", place, definition.toString(), "Content-Type", JSON));
        assertThat(workflows(dataset).get(0).has("problems")).isFalse();
        assertEnd(newStudy(name()), "DONE cgmes-3.0 missing DONE", "DONE", null);
        assertThat(POWER_FLOW.started).hasSize(2);
        json(send("DELETE", place, null));
    }

    /** A dataset has only one schema for each profile. Thus the two versions are possible only in different profiles. */
    @Test
    void twoVersionsGetNoPowerFlow() throws Exception {
        hours();
        oldSchemas("StateVariables");
        load(solved(old(model(SV, "StateVariables", NORTH, T1, 1, "old", SSH1))));
        var run = newStudy(name());
        assertEnd(run, "DONE FAILED other SKIPPED SKIPPED", "DONE", RULES_REMARK + " " + OTHER_REMARK);
        assertThat(text(run, "cgmes")).isEqualTo("The study contains models of CGMES 3.0 and of CGMES 2.4.15.");
    }

    @Test
    void aStudyNeedsData() throws Exception {
        // A new study without data makes no run.
        assertProblem(create(name()), 404, "not_found");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
        var name = name();
        var run = newStudy(name);
        assertEnd(run, "DONE FAILED cgmes-3.0 missing FAILED", "FAILED", "Power flow: The study has no data of the operation, for example load and generation, for this period.");
        assertThat(text(run, "solution")).startsWith("0 of 0 ");

        // A study without a grid: somebody deleted it.
        dataset = name;
        json(send("POST", "/" + name + "/update", "DROP GRAPH <cgmes:model:EQ>", "Content-Type", "application/sparql-update"));
        assertEnd(again(name), "DONE FAILED other SKIPPED SKIPPED", "DONE", RULES_REMARK + " " + OTHER_REMARK);
    }

    @Test
    void aModuleForAPowerFlowThatFails() throws Exception {
        hours();
        shapes();
        POWER_FLOW.behavior = request -> Behavior.FAILED;
        // A power flow without a solution is a result. Thus the workflow does not try again.
        var failed = newStudy(name());
        assertEnd(failed, "DONE DONE cgmes-3.0 missing FAILED", "FAILED", "Power flow: 2 of 2 scenario times have no result. The first reason: The power flow has no solution.");
        assertThat(step(failed, "powerflow").get("failures").asInt()).isZero();

        POWER_FLOW.isAway = true;
        var name = name();
        var id = json(create(name)).get("id").asString();
        for (int i = 0; json(send("GET", "/runs/" + id, null)).get("steps").get(4).get("failures").asInt() == 0; i++) {
            assertThat(i).isLessThan(600);
            Thread.sleep(50);
        }
        // The second attempt starts after one minute. A person does not wait for it.
        json(send("POST", "/runs/" + id + "/stop", null));
        assertStatus(end(id), "STOPPED");
        POWER_FLOW.isAway = false;
        POWER_FLOW.behavior = request -> Behavior.DONE;
        assertThat(send("POST", "/runs/" + id + "/continue", null).statusCode()).isEqualTo(202);
        var run = end(id);
        assertEnd(run, "DONE DONE cgmes-3.0 missing DONE", "DONE", null);
        assertThat(step(run, "cgmes").get("attempt").asInt()).isEqualTo(1);

        // With a result for each time, nobody needs this module.
        POWER_FLOW.isAway = true;
        assertEnd(again(name), "DONE DONE cgmes-3.0 complete SKIPPED", "DONE", null);
    }

    /** A module that does not answer fails only the run. After its start, "Continue" does the open steps. */
    // [utest->dsn~workflow-checks~1]
    @Test
    void aStoppedCheckModuleFailsTheRun() throws Exception {
        hours();
        SOLUTION.stop();
        var run = newStudy(name());
        assertEnd(run, "DONE FAILED cgmes-3.0 FAILED STOPPED", "FAILED", "Is there a power flow result? The module solution does not answer.");
        SOLUTION.start(port);
        prepare();
        assertThat(send("POST", "/runs/" + run.get("id").asString() + "/continue", null).statusCode()).isEqualTo(202);
        assertEnd(end(run.get("id").asString()), "DONE FAILED cgmes-3.0 missing DONE", "DONE", RULES_REMARK);
    }

    private JsonNode workflows(String place) throws Exception {
        return json(send("GET", "/" + place + "/workflows", null)).get("workflows");
    }

    // [utest->dsn~supplied-workflows~1]
    // [utest->dsn~workflow-interface~5]
    @Test
    void eachDatasetShowsTheSuppliedWorkflow() throws Exception {
        var found = workflows(dataset);
        assertThat(found).hasSize(1);
        assertThat(found.get(0).get("name").asString()).isEqualTo("basic-study");
        assertThat(found.get(0).get("isSupplied").asBoolean()).isTrue();
        assertThat(found.get(0).has("problems")).as(found.toString()).isFalse();
        // The function writes nothing into the dataset.
        assertThat(json(send("GET", "/" + dataset + "/version/history?branch=main", null)).toString()).doesNotContain("orkflow");
        var place = "/" + dataset + "/workflows/basic-study";
        var denied = send("DELETE", place, null);
        assertProblem(denied, 409, "exists");
        assertThat(denied.body()).contains("nmm.engine.supplied-workflows");

        // The limit is one workflow, and it counts only the own ones.
        var own = found.get(0).get("definition").toString().replace("Basic steps for a study", "My steps");
        json(send("PUT", place, own, "Content-Type", JSON));
        found = workflows(dataset);
        assertThat(found).hasSize(1);
        assertThat(found.get(0).get("isSupplied").asBoolean()).isFalse();
        assertThat(found.get(0).get("definition").get("title").asString()).isEqualTo("My steps");
        // The own version does not hide the answers of the supplied checks from the editor.
        // [utest->dsn~workflow-examination~1]
        assertThat(json(send("GET", "/" + dataset + "/workflows/options", null)).get("answers").get("cgmes/CHECK")).extracting(answer -> answer.get("name").asString())
                .containsExactly("cgmes-3.0", "cgmes-2.4.15", "other");
        assertProblem(send("PUT", place.replace("basic-study", "x"), own.replace("\"basic-study\"", "\"x\""), "Content-Type", JSON), 400, "invalid");
        hours();
        var name = name();
        var run = newStudy(name);
        assertThat(run.get("title").asString()).isEqualTo("My steps");
        assertThat(workflows(name).get(0).get("isSupplied").asBoolean()).isFalse();

        json(send("DELETE", place, null));
        assertThat(workflows(dataset).get(0).get("isSupplied").asBoolean()).isTrue();
        assertProblem(send("DELETE", place, null), 409, "exists");
    }
}
