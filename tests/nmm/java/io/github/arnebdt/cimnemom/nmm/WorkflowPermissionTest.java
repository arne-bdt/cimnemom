package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.ResultModule.Behavior;
import java.sql.DriverManager;
import java.util.List;
import java.util.UUID;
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
    private static final String MANAGER = "{\"subject\":\"user:boss\",\"mas\":\"*\",\"profile\":\"*\",\"operations\":[\"CREATE\",\"READ\",\"UPDATE\",\"DELETE\"],\"approveOwn\":true}";
    private static final String OTHERS = "{\"subject\":\"role:model-user\",\"mas\":\"*\",\"profile\":\"EQ\",\"operations\":[\"READ\"]},"
            + "{\"subject\":\"role:modeler\",\"mas\":\"*\",\"profile\":\"EQ\",\"operations\":[\"CREATE\",\"READ\",\"UPDATE\"]}";
    private static final String WORKFLOW = "{\"format\":1,\"name\":\"w\",\"title\":\"Prepare\",\"appliesTo\":\"SCENARIO\",\"triggers\":[{\"type\":\"NEW_SCENARIO\"},{\"type\":\"MANUAL\"}],"
            + "\"inputs\":[{\"name\":\"note\",\"title\":\"Note\",\"type\":\"TEXT\",\"default\":\"private note\"}],\"steps\":[{\"id\":\"copy\",\"title\":\"Copy\",\"task\":\"service/COPY\"},"
            + "{\"id\":\"flow\",\"title\":\"Power flow\",\"task\":\"test/POWER_FLOW\",\"after\":[{\"step\":\"copy\"}]}]}";

    @DynamicPropertySource
    static void services(DynamicPropertyRegistry registry) {
        POSTGRES.start();
        set("nmm.database.url", POSTGRES::getJdbcUrl);
        set("nmm.database.user", POSTGRES::getUsername);
        set("nmm.database.password", POSTGRES::getPassword);
        set("nmm.modules.test", MODULE::address);
    }

    @BeforeEach
    void prepare() throws Exception {
        MODULE.reset();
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

        grant("{\"grants\":[" + MANAGER.replace("\"CREATE\",\"READ\",\"UPDATE\",\"DELETE\"", "\"READ\"").replace("true", "false") + "," + OTHERS + "]}");
        MODULE.behavior = request -> Behavior.DONE;
        json(as(BOSS, "POST", "/runs/" + id + "/continue", null));
        var denied = wait(BOSS, id, "DONE|FAILED");
        assertThat(denied.get("status").asString()).as(denied.toPrettyString()).isEqualTo("FAILED");
        assertThat(as(BOSS, "GET", "/" + name + "/models", null).body()).doesNotContain("cgmes:model:SV");
    }

    // [utest->dsn~workflow-rights~1]
    @Test
    void theAnswerHidesData() throws Exception {
        var id = start(BOSS, "s-" + UUID.randomUUID()).get("id").asString();
        wait(BOSS, id, "DONE");
        change("UPDATE workflow_step SET error = 'Conflict in " + SECRET + "' WHERE position = 1");
        change("UPDATE workflow_event SET message = 'Conflict in " + SECRET + "' WHERE step = 'flow'");
        change("UPDATE workflow_run SET reason = 'Conflict in " + SECRET + "'");
        assertThat(as(BOSS, "GET", "/runs/" + id, null).body()).contains(SECRET, "private note", "highestLoading", "traces");
        for (var user : List.of(ANNA, READER, ADMIN)) {
            var body = as(user, "GET", "/runs/" + id, null).body();
            assertThat(body).contains("Prepare", "(data without permission)").doesNotContain(SECRET, "private note", "highestLoading", "traces");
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

    /** If the copy fails before its commit, the empty dataset does not know its creator. */
    // [utest->dsn~workflow-interface~1]
    @Test
    void thePersonDeletesTheEmptyDataset() throws Exception {
        var name = "s-" + UUID.randomUUID();
        var id = start(ANNA, name).get("id").asString();
        wait(ANNA, id, "DONE|FAILED");
        change("UPDATE workflow_run SET dataset = '" + name + "-empty' WHERE public_id = '" + id + "'");
        json(as(ADMIN, "PUT", "/datasets/" + name + "-empty", null));
        assertDenied(as(LOGIN.token("ben", List.of("modeler")), "DELETE", "/datasets/" + name + "-empty", null));
        assertThat(as(ANNA, "DELETE", "/datasets/" + name + "-empty", null).statusCode()).isEqualTo(204);
        assertDenied(as(ANNA, "DELETE", "/datasets/" + dataset, null));
    }
}
