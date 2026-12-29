package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.ResultModule.Behavior;
import io.github.arnebdt.cimnemom.nmm.StoreProxy.Fault;
import java.sql.DriverManager;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/** A run has the permissions of its person, and it tells others nothing about hidden data. */
class WorkflowPermissionTest extends PermissionTestBase {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    private static final ResultModule MODULE = new ResultModule();
    private static final String BEN = LOGIN.token("ben", List.of("modeler"));
    private static StoreProxy store;
    private static final String MANAGER = "{\"subject\":\"user:boss\",\"mas\":\"*\",\"profile\":\"*\",\"operations\":[\"CREATE\",\"READ\",\"UPDATE\",\"DELETE\"],\"approveOwn\":true}";
    private static final String OTHERS = "{\"subject\":\"role:model-user\",\"mas\":\"*\",\"profile\":\"EQ\",\"operations\":[\"READ\"]},"
            + "{\"subject\":\"role:modeler\",\"mas\":\"*\",\"profile\":\"EQ\",\"operations\":[\"CREATE\",\"READ\",\"UPDATE\"]}";
    private static final String WORKFLOW = "{\"format\":1,\"name\":\"w\",\"title\":\"Prepare\",\"appliesTo\":\"SCENARIO\",\"triggers\":[{\"type\":\"NEW_SCENARIO\"},{\"type\":\"MANUAL\"}],"
            + "\"inputs\":[{\"name\":\"note\",\"title\":\"Note\",\"type\":\"TEXT\",\"default\":\"private note\"}],\"steps\":[{\"id\":\"copy\",\"title\":\"Copy\",\"task\":\"service/COPY\"},"
            + "{\"id\":\"flow\",\"title\":\"Power flow\",\"task\":\"test/POWER_FLOW\",\"after\":[{\"step\":\"copy\"}]}]}";

    @DynamicPropertySource
    static void services(DynamicPropertyRegistry registry) throws Exception {
        POSTGRES.start();
        store = new StoreProxy(ServerTestBase::storePort);
        set("nmm.store-url", store::address);
        set("nmm.database.url", POSTGRES::getJdbcUrl);
        set("nmm.database.user", POSTGRES::getUsername);
        set("nmm.database.password", POSTGRES::getPassword);
        set("nmm.modules.test", MODULE::address);
    }

    @BeforeEach
    void prepare() throws Exception {
        MODULE.reset();
        store.reset();
        MODULE.service = "http://localhost:" + port;
        grant("{\"grants\":[" + MANAGER + "," + OTHERS + "]}");
        loadSecret();
        json(as(ADMIN, "PUT", "/" + dataset + "/workflows/w", WORKFLOW, "Content-Type", JSON));
    }

    private JsonNode start(String user, String name) throws Exception {
        return json(as(user, "POST", "/" + dataset + "/scenarios",
                "{\"name\":\"" + name + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-01T01:00:00Z\",\"workflow\":\"w\"}", "Content-Type", JSON));
    }

    private JsonNode wait(String user, String id, String condition) throws Exception {
        for (int i = 0; ; i++) {
            var run = json(as(user, "GET", "/runs/" + id, null));
            if (run.get("status").asString().matches(condition)) {
                return run;
            }
            assertThat(i).as(run.toPrettyString()).isLessThan(600);
            Thread.sleep(50);
        }
    }

    private void change(String sql) throws Exception {
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl() + "&currentSchema=nmm", POSTGRES.getUsername(), POSTGRES.getPassword()); var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    // [utest->dsn~workflow-rights~1]
    @Test
    void aRunHasThePermissionsOfItsPerson() throws Exception {
        var body = "{\"name\":\"x\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-01T01:00:00Z\",\"workflow\":\"w\"}";
        assertDenied(as(READER, "POST", "/" + dataset + "/scenarios", body, "Content-Type", JSON));
        assertDenied(as(READER, "POST", "/" + dataset + "/runs", "{\"workflow\":\"w\"}", "Content-Type", JSON));
        var name = "s-" + UUID.randomUUID();
        var id = start(BOSS, name).get("id").asString();
        var run = wait(BOSS, id, "DONE|FAILED");
        assertThat(run.get("status").asString()).as(run.toPrettyString()).isEqualTo("DONE");
        assertThat(run.get("person").asString()).isEqualTo("boss");
        var commit = json(as(BOSS, "GET", "/" + name + "/version/history?branch=main", null)).get(0);
        assertThat(commit.get("author").asString()).isEqualTo("boss");
        assertDenied(as(READER, "POST", "/runs/" + id + "/continue", null));
        assertDenied(as(READER, "POST", "/runs/" + id + "/stop", null));

        // A modeler can read only the equipment. Thus the scenario of this person has no load, and there is nothing to calculate.
        var other = wait(ANNA, start(ANNA, "s-" + UUID.randomUUID()).get("id").asString(), "DONE|FAILED");
        assertThat(other.get("status").asString()).isEqualTo("FAILED");
        assertThat(other.toString()).doesNotContain("SSH");
        assertThat(MODULE.started).hasSize(1);
    }

    /** The person loses a permission between two steps. */
    // [utest->dsn~workflow-rights~1]
    @Test
    void aChangedPermissionAppliesToTheNextAction() throws Exception {
        MODULE.behavior = request -> Behavior.ENDLESS;
        var name = "s-" + UUID.randomUUID();
        var id = start(BOSS, name).get("id").asString();
        while (MODULE.started.isEmpty()) {
            Thread.sleep(50);
        }
        // The run stops, and a different person continues it. The permissions of this person apply.
        assertDenied(as(ANNA, "POST", "/runs/" + id + "/stop", null));
        assertThat(json(as(ADMIN, "POST", "/runs/" + id + "/stop", null)).get("reason").asString()).contains("admin");
        json(as(ANNA, "POST", "/runs/" + id + "/continue", null));
        var failed = wait(BOSS, id, "DONE|FAILED");
        assertThat(failed.get("status").asString()).isEqualTo("FAILED");
        assertThat(failed.get("person").asString()).isEqualTo("anna");

        var latch = new CountDownLatch(1);
        int before = MODULE.started.size();
        MODULE.behavior = request -> {
            try {
                latch.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Behavior.DONE;
        };
        json(as(BOSS, "POST", "/runs/" + id + "/continue", null));
        while (MODULE.started.size() == before) {
            Thread.sleep(50);
        }
        grant("{\"grants\":[" + MANAGER.replace("\"CREATE\",\"READ\",\"UPDATE\",\"DELETE\"", "\"READ\"").replace("true", "false") + "," + OTHERS + "]}");
        latch.countDown();
        var denied = wait(BOSS, id, "DONE|FAILED");
        assertThat(denied.get("status").asString()).as(denied.toPrettyString()).isEqualTo("FAILED");
        assertThat(as(BOSS, "GET", "/" + name + "/models", null).body()).doesNotContain("cgmes:model:SV");
        assertDenied(as(BOSS, "POST", "/runs/" + id + "/continue", null));
    }

    // [utest->dsn~workflow-rights~1]
    @Test
    void theAnswerHidesData() throws Exception {
        var id = start(BOSS, "s-" + UUID.randomUUID()).get("id").asString();
        wait(BOSS, id, "DONE");
        change("UPDATE workflow_step SET error = 'Conflict in " + SECRET + "' WHERE position = 1");
        change("UPDATE workflow_event SET message = 'Conflict in " + SECRET + "' WHERE step = 'flow'");
        change("UPDATE workflow_run SET reason = 'Conflict in " + SECRET + "'");
        change("INSERT INTO workflow_event (run, type, message, reader) SELECT id, 'ATTEMPT_FAILED', 'Overload of Line Alpha', 'boss' FROM workflow_run");
        assertThat(as(BOSS, "GET", "/runs/" + id, null).body()).contains(SECRET, "private note", "highestLoading", "traces", "Line Alpha");
        for (var user : List.of(ANNA, READER, ADMIN)) {
            var body = as(user, "GET", "/runs/" + id, null).body();
            assertThat(body).contains("Prepare", "(data without permission)", "Only the person of the run").doesNotContain(SECRET, "private note", "highestLoading", "traces", "Line Alpha");
            assertThat(as(user, "GET", "/runs?limit=500", null).body()).contains(id).doesNotContain(SECRET, "private note", "highestLoading");
        }
        // Without a permission for the source, the run does not exist.
        grant("{\"grants\":[" + MANAGER + ",{\"subject\":\"role:model-user\",\"dataset\":\"other\",\"mas\":\"*\",\"profile\":\"EQ\",\"operations\":[\"READ\"]}]}");
        for (var path : List.of("", "?after=0")) {
            assertThat(as(READER, "GET", "/runs/" + id + path, null).body().replace(id, "x")).isEqualTo(as(READER, "GET", "/runs/" + UUID.randomUUID(), null).body().replaceAll("[0-9a-f-]{36}", "x"));
        }
        assertThat(as(READER, "GET", "/runs", null).body()).doesNotContain(id);
        assertProblem(as(ANNA, "POST", "/runs/" + id + "/stop", null), 404, "not_found");
        assertProblem(as(ANNA, "POST", "/runs/" + id + "/continue", null), 404, "not_found");
    }

    /** Without a login, all people have all rights. A run from this time must not keep them. */
    // [utest->dsn~workflow-rights~1]
    @Test
    void aRunWithoutALoginStops() throws Exception {
        MODULE.behavior = request -> Behavior.ENDLESS;
        var id = start(BOSS, "s-" + UUID.randomUUID()).get("id").asString();
        while (MODULE.started.isEmpty()) {
            Thread.sleep(50);
        }
        change("UPDATE workflow_run SET person = '{\"name\":null,\"displayName\":null,\"roles\":[],\"groups\":[],\"isLocal\":true}' WHERE status = 'RUNNING'");
        // The step starts again, for example after a restart of the server.
        change("UPDATE workflow_step SET status = 'READY', token = NULL, due = clock_timestamp() WHERE status = 'RUNNING'");
        var run = wait(BOSS, id, "DONE|FAILED");
        assertThat(run.get("status").asString()).isEqualTo("FAILED");
        assertThat(run.get("reason").asString()).contains("without a login");
    }

    /** The text of a module can name equipment and authorities. A text of the engine names no data. */
    // [utest->dsn~workflow-rights~1]
    @Test
    void onlyThePersonReadsTheTextOfAModule() throws Exception {
        MODULE.behavior = request -> Behavior.FAILED;
        var id = start(BOSS, "s-" + UUID.randomUUID()).get("id").asString();
        assertThat(wait(BOSS, id, "FAILED").toString()).contains("The power flow has no solution");
        for (var user : List.of(ANNA, READER, ADMIN)) {
            assertThat(as(user, "GET", "/runs/" + id, null).body()).contains("Only the person of the run").doesNotContain("no solution");
            assertThat(as(user, "GET", "/runs?limit=500", null).body()).contains(id).doesNotContain("no solution");
        }
        MODULE.behavior = request -> Behavior.ENDLESS;
        json(as(BOSS, "POST", "/runs/" + id + "/continue", null));
        while (MODULE.started.size() < 2) {
            Thread.sleep(50);
        }
        assertThat(as(BOSS, "GET", "/runs/" + id, null).body()).contains("Calculation of 1 scenario time");
        assertThat(as(READER, "GET", "/runs/" + id, null).body()).doesNotContain("Calculation of 1");
        json(as(BOSS, "POST", "/runs/" + id + "/stop", null));
        // A text of the engine is for all.
        assertThat(as(READER, "GET", "/runs/" + id, null).body()).contains("Canceled by boss");
    }

    /** A different person continues the run. This person gets the permissions, but not the inputs. */
    // [utest->dsn~workflow-rights~1]
    // [utest->dsn~workflow-cancel~1]
    @Test
    void theInputsBelongToThePersonOfTheStart() throws Exception {
        MODULE.behavior = request -> Behavior.ENDLESS;
        var name = "s-" + UUID.randomUUID();
        // The copy does not start before the cancel.
        store.plan(request -> request.startsWith("PUT /datasets/" + name) ? Fault.AWAY : Fault.NONE);
        var id = start(BOSS, name).get("id").asString();
        json(as(ADMIN, "POST", "/runs/" + id + "/stop", null));
        store.reset();
        json(as(ANNA, "POST", "/runs/" + id + "/continue", null));
        wait(ANNA, id, "DONE|FAILED");
        var run = json(as(ANNA, "GET", "/runs/" + id, null));
        assertThat(run.get("person").asString()).isEqualTo("anna");
        assertThat(run.get("starter").asString()).isEqualTo("boss");
        assertThat(run.has("inputs") || run.has("scenario") || run.has("inputTitles")).as(run.toPrettyString()).isFalse();
        assertThat(json(as(BOSS, "GET", "/runs/" + id, null)).get("inputs").get("note").asString()).isEqualTo("private note");

        // The permissions of anna apply. Thus the commit and the scenario have her name.
        assertThat(json(as(ANNA, "GET", "/" + name + "/version/history?branch=main", null)).get(0).get("author").asString()).isEqualTo("anna");
        assertDenied(as(BOSS, "DELETE", "/datasets/" + name, null));
        assertThat(as(ANNA, "DELETE", "/datasets/" + name, null).statusCode()).isEqualTo(204);
    }

    // [utest->dsn~workflow-cancel~1]
    @Test
    void thePersonOfTheStartCanAlwaysCancel() throws Exception {
        grant("{\"grants\":[" + MANAGER + "," + MANAGER.replace("user:boss", "user:anna") + "," + OTHERS + "]}");
        MODULE.behavior = request -> Behavior.ENDLESS;
        var id = start(BOSS, "s-" + UUID.randomUUID()).get("id").asString();
        json(as(BOSS, "POST", "/runs/" + id + "/stop", null));
        json(as(ANNA, "POST", "/runs/" + id + "/continue", null));
        assertThat(json(as(BOSS, "GET", "/runs/" + id, null)).get("person").asString()).isEqualTo("anna");
        assertDenied(as(BEN, "POST", "/runs/" + id + "/stop", null));
        assertThat(json(as(BOSS, "POST", "/runs/" + id + "/stop", null)).get("status").asString()).isEqualTo("STOPPED");
    }

    /** The role permits changes, but no entry for the data does. */
    // [utest->dsn~workflow-rights~1]
    @Test
    void aReaderStartsNoCalculation() throws Exception {
        var id = start(BOSS, "s-" + UUID.randomUUID()).get("id").asString();
        json(as(BOSS, "POST", "/runs/" + id + "/stop", null));
        grant("{\"grants\":[" + MANAGER + ",{\"subject\":\"user:ben\",\"mas\":\"*\",\"profile\":\"*\",\"operations\":[\"READ\"]}]}");
        assertDenied(as(BEN, "POST", "/" + dataset + "/scenarios",
                "{\"name\":\"x\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-01T01:00:00Z\",\"workflow\":\"w\"}", "Content-Type", JSON));
        assertDenied(as(BEN, "POST", "/runs/" + id + "/continue", null));
    }

    private static final String CHECK = "{\"format\":1,\"name\":\"check\",\"title\":\"Check\",\"appliesTo\":\"MASTER_DATA\",\"triggers\":[{\"type\":\"MANUAL\"}],"
            + "\"inputs\":[{\"name\":\"grids\",\"title\":\"Grids\",\"type\":\"AUTHORITIES\"}],"
            + "\"steps\":[{\"id\":\"rules\",\"title\":\"Rules\",\"task\":\"service/VALIDATE\",\"authorities\":{\"input\":\"grids\"},\"parameters\":{\"ruleSet\":\"names\"}}]}";

    private JsonNode check(String user, String grids) throws Exception {
        var run = json(as(user, "POST", "/" + dataset + "/runs", grids.isEmpty() ? "{\"workflow\":\"all\"}" : "{\"workflow\":\"check\",\"inputs\":{\"grids\":[" + grids + "]}}", "Content-Type", JSON));
        return wait(user, run.get("id").asString(), "DONE|FAILED");
    }

    /** The validation runs in the background, and the background can read all data. */
    // [utest->dsn~workflow-rights~1]
    // [utest->dsn~workflow-tasks~1]
    @Test
    void aValidationExaminesOnlyReadableData() throws Exception {
        token = BOSS;
        load(model(SV, "CoreEquipment", SOUTH, T1, 1, "good"));
        // The data of the north does not agree with the rules, and only boss can know it.
        var update = "INSERT DATA { GRAPH <cgmes:model:EQ> { <urn:uuid:" + SV + "> a <http://iec.ch/TC57/CIM100#Breaker> ; <http://iec.ch/TC57/CIM100#IdentifiedObject.name> 'bad' } }";
        json(as(BOSS, "POST", "/" + dataset + "/update?branch=main" + mas(NORTH), update, "Content-Type", "application/sparql-update"));
        assertThat(as(ADMIN, "PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:Names"), ValidationTestBase.NAMES, "Content-Type", TURTLE).statusCode()).isEqualTo(201);
        json(as(ADMIN, "PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"names\",\"shapes\":[\"Names\"]}]}", "Content-Type", JSON));
        json(as(ADMIN, "PUT", "/" + dataset + "/workflows/check", CHECK, "Content-Type", JSON));
        json(as(ADMIN, "PUT", "/" + dataset + "/workflows/all", CHECK.replace("\"name\":\"check\"", "\"name\":\"all\"").replace("\"authorities\":{\"input\":\"grids\"},", "")
                .replaceFirst("\\{\"name\":\"grids\"[^}]*}", ""), "Content-Type", JSON));
        grant("{\"grants\":[" + MANAGER + ",{\"subject\":\"user:ben\",\"mas\":\"" + SOUTH + "\",\"profile\":\"EQ\",\"operations\":[\"CREATE\",\"READ\",\"UPDATE\"]}]}");

        var all = check(BOSS, "");
        assertThat(all.get("status").asString()).as(all.toPrettyString()).isEqualTo("FAILED");
        assertThat(all.toString()).doesNotContain("limited");
        var own = check(BEN, "");
        assertThat(own.get("status").asString()).as(own.toPrettyString()).isEqualTo("DONE");
        // The user must know that this is not the result for all data.
        assertThat(own.get("steps").get(0).get("result").toString()).isEqualTo("{\"limited\":true}");
        assertThat(own.toString()).doesNotContain("example.org/north");

        // The answer for a hidden authority is the same as for an authority that does not exist.
        var hidden = check(BEN, "\"" + NORTH + "\"").get("reason").asString();
        var unknown = check(BEN, "\"http://example.org/unknown\"").get("reason").asString();
        assertThat(hidden.replace(NORTH, "x")).isEqualTo(unknown.replace("http://example.org/unknown", "x")).contains("There is no data of");
    }

    private String canceledCopy(String user, String name, String fault) throws Exception {
        store.plan(request -> request.startsWith(fault) ? Fault.AWAY : Fault.NONE);
        var id = start(user, name).get("id").asString();
        for (int i = 0; store.faults.isEmpty(); i++) {
            assertThat(i).isLessThan(600);
            Thread.sleep(50);
        }
        json(as(user, "POST", "/runs/" + id + "/stop", null));
        store.reset();
        return id;
    }

    /** If the copy ends before its commit, the empty dataset does not know its creator. */
    // [utest->dsn~workflow-interface~1]
    @Test
    void thePersonDeletesTheEmptyDataset() throws Exception {
        var name = "s-" + UUID.randomUUID();
        canceledCopy(ANNA, name, "POST /" + name + "/version/copies");
        assertDenied(as(BEN, "DELETE", "/datasets/" + name, null));
        assertThat(as(ANNA, "DELETE", "/datasets/" + name, null).statusCode()).isEqualTo(204);
        assertDenied(as(ANNA, "DELETE", "/datasets/" + dataset, null));
    }

    /** The run of anna made no dataset. Later, somebody else makes a dataset with this name. */
    // [utest->dsn~workflow-interface~1]
    @Test
    void theNameOfADatasetGivesNoRight() throws Exception {
        var name = "s-" + UUID.randomUUID();
        canceledCopy(ANNA, name, "PUT /datasets/" + name);
        json(as(ADMIN, "PUT", "/datasets/" + name, null));
        assertDenied(as(ANNA, "DELETE", "/datasets/" + name, null));
    }

    /** Somebody else saves data in the empty dataset. */
    // [utest->dsn~workflow-interface~1]
    @Test
    void aDatasetWithDataIsNotEmpty() throws Exception {
        var name = "s-" + UUID.randomUUID();
        canceledCopy(ANNA, name, "POST /" + name + "/version/copies");
        json(as(ADMIN, "PUT", "/" + name + "/data?graph=" + encode("cgmes:shapes:Names"), ValidationTestBase.NAMES, "Content-Type", TURTLE));
        assertDenied(as(ANNA, "DELETE", "/datasets/" + name, null));
        assertThat(as(ADMIN, "DELETE", "/datasets/" + name, null).statusCode()).isEqualTo(204);
    }
}
