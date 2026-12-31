package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.ResultModule.Behavior;
import io.github.arnebdt.cimnemom.nmm.StoreProxy.Fault;
import jakarta.servlet.Filter;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/** A run has only the permissions of its workflow, and it tells a person nothing about hidden data. */
@Import(WorkflowPermissionTest.Connections.class)
class WorkflowPermissionTest extends PermissionTestBase {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    private static final ResultModule MODULE = new ResultModule();
    private static final String BEN = LOGIN.token("ben", List.of("modeler"));
    private static StoreProxy store;
    private static final String MANAGER = "{\"subject\":\"user:boss\",\"mas\":\"*\",\"profile\":\"*\",\"operations\":[\"CREATE\",\"READ\",\"UPDATE\",\"DELETE\"],\"approveOwn\":true}";
    private static final String OTHERS = "{\"subject\":\"role:model-user\",\"mas\":\"*\",\"profile\":\"EQ\",\"operations\":[\"READ\"]},"
            + "{\"subject\":\"role:modeler\",\"mas\":\"*\",\"profile\":\"EQ\",\"operations\":[\"CREATE\",\"READ\",\"UPDATE\"]}";
    private static final String WORKFLOWS = workflow("w", "*", ALL) + "," + workflow("check", "*", "[\"READ\"]") + "," + workflow("all", "*", "[\"READ\"]");
    private static final String WORKFLOW = "{\"format\":1,\"name\":\"w\",\"title\":\"Prepare\",\"appliesTo\":\"STUDY\",\"triggers\":[{\"type\":\"NEW_STUDY\"},{\"type\":\"MANUAL\"}],"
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
        for (var name : List.of("test", "cgmes", "solution", "powsybl")) {
            set("nmm.modules." + name, MODULE::address);
        }
        set("nmm.events.heartbeat", () -> "300ms");
        set("nmm.input-profiles", () -> "EQ,SSH,OP");
    }

    /** A client with the header "X-Stops" does not read any more while this is not null. A real connection then stops each message after its buffers are full. */
    private static volatile CountDownLatch stop;
    private static volatile CountDownLatch isStopped;

    @TestConfiguration
    static class Connections {

        @Bean
        Filter stoppedClients() {
            return (request, response, chain) -> chain.doFilter(request, ((HttpServletRequest) request).getHeader("X-Stops") == null ? response : new HttpServletResponseWrapper((HttpServletResponse) response) {
                @Override
                public ServletOutputStream getOutputStream() throws IOException {
                    return new StoppedStream(super.getOutputStream());
                }
            });
        }
    }

    private static final class StoppedStream extends ServletOutputStream {
        private final ServletOutputStream out;

        private StoppedStream(ServletOutputStream out) {
            this.out = out;
        }

        @Override
        public void write(int value) throws IOException {
            write(new byte[] {(byte) value}, 0, 1);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            var latch = stop;
            if (latch != null) {
                isStopped.countDown();
                try {
                    latch.await();
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
            }
            out.write(bytes, offset, length);
        }

        @Override
        public void flush() throws IOException {
            out.flush();
        }

        @Override
        public boolean isReady() {
            return out.isReady();
        }

        @Override
        public void setWriteListener(WriteListener listener) {
            out.setWriteListener(listener);
        }
    }

    @BeforeEach
    void prepare() throws Exception {
        MODULE.reset();
        store.reset();
        MODULE.service = "http://localhost:" + port;
        grant(MANAGER, OTHERS, WORKFLOWS);
        loadSecret();
        save("w", WORKFLOW);
        approve("w");
    }

    private static String workflow(String name, String profile, String operations) {
        return entry("workflow:" + name, "*", profile, operations, false);
    }

    private void grant(String... entries) throws Exception {
        grant("{\"grants\":[" + String.join(",", entries) + "]}");
    }

    private HttpResponse<String> save(String name, String text) throws Exception {
        return as(ADMIN, "PUT", "/" + dataset + "/workflows/" + name, text, "Content-Type", JSON);
    }

    private JsonNode access(String user, String place, String name) throws Exception {
        return json(as(user, "GET", "/" + place + "/workflows", null)).get("workflows").valueStream().filter(item -> item.get("name").asString().equals(name)).findFirst().orElseThrow().get("access");
    }

    private HttpResponse<String> approve(String user, String name, String hash) throws Exception {
        return as(user, "PUT", "/" + dataset + "/workflows/" + name + "/approval", "{\"definition\":\"" + hash + "\"}", "Content-Type", JSON);
    }

    private void approve(String name) throws Exception {
        assertThat(approve(ADMIN, name, access(ADMIN, dataset, name).get("definition").asString()).statusCode()).isEqualTo(204);
        assertThat(access(ADMIN, dataset, name).get("isApproved").asBoolean()).isTrue();
    }

    private HttpResponse<String> request(String user) throws Exception {
        return as(user, "POST", "/" + dataset + "/studies",
                "{\"name\":\"s-" + UUID.randomUUID() + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-01T01:00:00Z\",\"workflow\":\"w\"}", "Content-Type", JSON);
    }

    private JsonNode start(String user, String name) throws Exception {
        return json(as(user, "POST", "/" + dataset + "/studies",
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

    // [utest->dsn~workflow-rights~3]
    // [utest->dsn~workflow-details~2]
    // [utest->dsn~workflow-step-sequence~2]
    @Test
    void aRunHasThePermissionsOfItsWorkflow() throws Exception {
        assertDenied(request(READER));
        assertDenied(as(READER, "POST", "/" + dataset + "/runs", "{\"workflow\":\"w\"}", "Content-Type", JSON));
        // A modeler can read only the equipment. The workflow can also read the load, and it can save the result.
        var name = "s-" + UUID.randomUUID();
        var id = start(ANNA, name).get("id").asString();
        var run = wait(ANNA, id, "DONE|FAILED");
        assertThat(run.get("status").asString()).as(run.toPrettyString()).isEqualTo("DONE");
        assertThat(run.get("person").asString()).isEqualTo("anna");
        assertThat(run.toString()).doesNotContain("highestLoading", "traces", "SSH");
        // The person gets no data that the person cannot read.
        assertThat(as(ANNA, "GET", "/" + name + "/models", null).body()).contains("cgmes:model:EQ").doesNotContain("cgmes:model:SSH", "cgmes:model:SV");
        assertThat(as(BOSS, "GET", "/" + name + "/models", null).body()).contains("cgmes:model:SSH", "cgmes:model:SV");
        assertThat(json(as(ANNA, "GET", "/calculations", null))).isEmpty();
        assertThat(json(as(ANNA, "GET", "/" + name + "/calculations", null))).isEmpty();
        assertThat(as(ANNA, "GET", "/" + name + "/exchanges", null).body()).doesNotContain("workflow w");
        var calculation = json(as(BOSS, "GET", "/runs/" + id, null));
        assertThat(calculation.toString()).contains("highestLoading").doesNotContain("traces");
        // The commits name the workflow and the person. The person is the author, thus the rule for own changes applies.
        for (var commit : json(as(BOSS, "GET", "/" + name + "/version/history?branch=main", null)).valueStream().limit(2).toList()) {
            assertThat(commit.get("author").asString()).isEqualTo("anna");
            assertThat(commit.get("message").asString()).contains("workflow Prepare, run " + id);
        }
        assertDenied(as(READER, "POST", "/runs/" + id + "/continue", null));
        assertDenied(as(READER, "POST", "/runs/" + id + "/stop", null));

        // A person who can read all data sees the own calculation.
        var other = start(BOSS, "s-" + UUID.randomUUID()).get("id").asString();
        assertThat(wait(BOSS, other, "DONE").toString()).contains("highestLoading", "traces");
        assertThat(json(as(BOSS, "GET", "/calculations", null)).get(0).get("status").asString()).isEqualTo("DONE");
    }

    /** The workflows can read data that a person cannot read. A subscription must not tell more than the page of the run. */
    // [utest->dsn~workflow-events~1]
    @Test
    void aSubscriptionTellsOnlyVisibleRuns() throws Exception {
        assertThat(as(null, "GET", "/runs/events", null).statusCode()).isEqualTo(401);
        // Olaf has a role, but no permission for a dataset. South can see only a different dataset.
        var stranger = LOGIN.token("olaf", List.of("model-user"));
        grant(MANAGER, entry("role:modeler", "*", "EQ", ALL, false), WORKFLOWS, entry("user:olaf", "another", "EQ", "[\"READ\"]", false));
        approve("w");
        token = ANNA;
        try (var anna = new EventStream(client, request("GET", "/runs/events", new byte[0]))) {
            token = stranger;
            try (var olaf = new EventStream(client, request("GET", "/runs/events", new byte[0]))) {
                var first = olaf.next();
                anna.next();
                var id = start(ANNA, "s-" + UUID.randomUUID()).get("id").asString();
                assertThat(as(stranger, "GET", "/runs/" + id, null).statusCode()).isEqualTo(404);
                var text = new StringBuilder();
                while (!text.toString().contains("RUN_DONE")) {
                    text.append(anna.next());
                }
                assertThat(text).contains(id, "STEP_DONE").doesNotContain("private note", "highestLoading", "SSH", "traces");
                olaf.assertSilent();
                // An old position does not help.
                token = stranger;
                try (var old = new EventStream(client, request("GET", "/runs/events?since=0", new byte[0]))) {
                    assertThat(old.next()).contains("event:start");
                    old.assertSilent();
                }
                assertThat(first).contains("event:start");
                // The permissions change during the subscription.
                grant(MANAGER, WORKFLOWS, entry("user:olaf", "*", "EQ", "[\"READ\"]", false));
                approve("w");
                start(BOSS, "s-" + UUID.randomUUID());
                assertThat(olaf.next()).contains("RUN_CREATED");
                anna.assertSilent();
            }
        }
        // The subscription ends together with the token.
        token = LOGIN.token("rita", List.of("model-user"), List.of(), LOGIN.issuer(), LoginServer.CLIENT, Instant.now().plusSeconds(2));
        try (var reader = new EventStream(client, request("GET", "/runs/events", new byte[0]))) {
            reader.next();
            assertThat(reader.next()).isEqualTo(EventStream.CLOSED);
        }
    }

    /** The end of a subscription waits for the last message to its client. Nobody else must wait. */
    // [utest->dsn~workflow-events~1]
    // [utest->dsn~context-events~3]
    @Test
    void aClientThatDoesNotReadStopsNobody() throws Exception {
        for (var path : List.of("/runs/events", "/" + dataset + "/models/events?branch=main")) {
            token = LOGIN.token("rita", List.of("model-user"), List.of(), LOGIN.issuer(), LoginServer.CLIENT, Instant.now().plusSeconds(3));
            try (var slow = new EventStream(client, request("GET", path, new byte[0], "X-Stops", "yes"))) {
                assertThat(slow.next()).contains("event:start");
                isStopped = new CountDownLatch(1);
                stop = new CountDownLatch(1);
                assertThat(isStopped.await(15, TimeUnit.SECONDS)).as(path).isTrue();
                token = BOSS;
                try (var other = new EventStream(client, request("GET", path, new byte[0]))) {
                    assertThat(other.next()).contains("event:start");
                    // Now the token of the stopped client ends.
                    Thread.sleep(4000);
                    int before = other.comments();
                    if (path.startsWith("/runs")) {
                        start(BOSS, "s-" + UUID.randomUUID());
                    } else {
                        json(update(BOSS, "main", insert(OPEN, UUID.randomUUID().toString())));
                    }
                    assertThat(other.next()).as(path).contains(path.startsWith("/runs") ? "RUN_CREATED" : "event:change");
                    for (int i = 0; other.comments() <= before; i++) {
                        assertThat(i).as(path).isLessThan(300);
                        Thread.sleep(50);
                    }
                }
            } finally {
                var latch = stop;
                stop = null;
                if (latch != null) {
                    latch.countDown();
                }
            }
        }
    }

    /** Each second has new entries, but this user can see none of them. A proxy must not close the connection. */
    // [utest->dsn~workflow-events~1]
    @Test
    void hiddenRunsDoNotStopTheSignsOfTheConnection() throws Exception {
        wait(BOSS, start(BOSS, "s-" + UUID.randomUUID()).get("id").asString(), "DONE");
        grant(MANAGER, WORKFLOWS, entry("user:olaf", "another", "EQ", "[\"READ\"]", false));
        token = LOGIN.token("olaf", List.of("model-user"));
        try (var olaf = new EventStream(client, request("GET", "/runs/events", new byte[0]));
             var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl() + "&currentSchema=nmm", POSTGRES.getUsername(), POSTGRES.getPassword()); var statement = connection.createStatement()) {
            assertThat(olaf.next()).contains("event:start");
            int before = olaf.comments();
            // Much more often than the service examines the entries
            for (int i = 0; olaf.comments() < before + 5; i++) {
                assertThat(i).as("The service sent %d signs.", olaf.comments() - before).isLessThan(1000);
                statement.execute("INSERT INTO workflow_event (run, type) SELECT max(id), 'HIDDEN' FROM workflow_run");
                Thread.sleep(10);
            }
            olaf.assertSilent();
        }
    }

    private HttpResponse<String> supplied(String user, String name) throws Exception {
        return as(user, "POST", "/" + dataset + "/studies", "{\"name\":\"" + name + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-01T01:00:00Z\",\"workflow\":\"basic-study\",\"inputs\":{\"authority\":\""
                + NORTH + "\"}}", "Content-Type", JSON);
    }

    private static JsonNode step(JsonNode run, int number) {
        return run.get("steps").get(number);
    }

    /** The files of the installation give no right. An administrator decides for each dataset. */
    // [utest->dsn~supplied-workflows~1]
    // [utest->dsn~workflow-approval~2]
    // [utest->dsn~workflow-rights~3]
    // [utest->dsn~workflow-details~2]
    // [utest->dsn~workflow-remarks~1]
    @Test
    void aSuppliedWorkflowNeedsPermissionsAndAnApproval() throws Exception {
        assertThat(access(ANNA, dataset, "basic-study").get("missing").toString()).contains("has no permissions in this dataset");
        var denied = supplied(BOSS, "s-" + UUID.randomUUID());
        assertDenied(denied);
        assertThat(denied.body()).contains("The workflow basic-study cannot start.");
        grant(MANAGER, OTHERS, WORKFLOWS, workflow("basic-study", "*", ALL));
        denied = supplied(BOSS, "s-" + UUID.randomUUID());
        assertDenied(denied);
        assertThat(denied.body()).contains("No administrator approved this version");
        approve("basic-study");

        MODULE.check = request -> request.get("scenarioTimes").isEmpty() ? "400 {}" : MODULE.checked.size() % 2 == 1 ? "200 {\"answer\":\"cgmes-3.0\",\"text\":\"private text\",\"values\":[{\"name\":\"N\",\"value\":\"77.125\"}]}"
                : "200 {\"answer\":\"missing\",\"text\":\"private text\"}";
        var name = "s-" + UUID.randomUUID();
        var id = json(supplied(ANNA, name)).get("id").asString();
        var run = wait(ANNA, id, "DONE|FAILED");
        assertThat(run.get("status").asString()).as(run.toPrettyString()).isEqualTo("DONE");
        // Anna cannot read the load. She sees the answers and the remarks, because they come from the definition.
        assertThat(run.get("reason").asString()).isEqualTo("Rules of the profiles: The data has errors, or the validation is not complete.");
        assertThat(step(run, 2).get("statusName").asString()).isEqualTo("CGMES 3.0");
        assertThat(step(run, 3).get("statusName").asString()).isEqualTo("Results are missing or old");
        assertThat(run.toString()).doesNotContain("private text", "77.125", "cgmes-3.0", "highestLoading");
        assertThat(json(as(BOSS, "GET", "/runs/" + id, null)).toString()).contains("private text", "77.125", "highestLoading");
        // The approval of the master data applies to its studies.
        assertThat(access(ADMIN, name, "basic-study").get("isApproved").asBoolean()).isTrue();

        // An own definition with the same name is a different version.
        var definition = json(as(ADMIN, "GET", "/" + dataset + "/workflows", null)).get("workflows").valueStream().filter(item -> item.path("isSupplied").asBoolean()).findFirst().orElseThrow().get("definition").toString();
        json(save("basic-study", definition));
        assertThat(access(ADMIN, dataset, "basic-study").get("isApproved").asBoolean()).isFalse();
        assertDenied(supplied(BOSS, "s-" + UUID.randomUUID()));
    }

    /** The hash of a supplied workflow is the same in each dataset. Thus a new dataset with the name of a deleted one must not get its approval. */
    // [utest->dsn~workflow-approval~2]
    @Test
    void anApprovalEndsWithItsDataset() throws Exception {
        grant(MANAGER, OTHERS, WORKFLOWS, workflow("basic-study", "*", ALL));
        approve("basic-study");
        approve("w");
        // An approval of a different dataset stays.
        var other = dataset;
        dataset = "d-" + UUID.randomUUID();
        for (int i = 0; i < 2; i++) {
            json(as(ADMIN, "PUT", "/datasets/" + dataset, null));
            loadSecret();
            assertThat(access(ADMIN, dataset, "basic-study").get("isApproved").asBoolean()).as("dataset %d", i).isFalse();
            assertDenied(supplied(BOSS, "s-" + UUID.randomUUID()));
            approve("basic-study");
            assertThat(as(ADMIN, "DELETE", "/datasets/" + dataset, null).statusCode()).isEqualTo(204);
        }
        assertThat(access(ADMIN, other, "basic-study").get("isApproved").asBoolean()).isTrue();

        // Anna deletes the study with its approval. A copy of different data with the same name has no approval.
        dataset = other;
        var name = "s-" + UUID.randomUUID();
        wait(ANNA, start(ANNA, name).get("id").asString(), "DONE");
        dataset = name;
        approve("basic-study");
        assertThat(as(ANNA, "DELETE", "/datasets/" + name, null).statusCode()).isEqualTo(204);
        dataset = "d-" + UUID.randomUUID();
        json(as(ADMIN, "PUT", "/datasets/" + dataset, null));
        loadSecret();
        save("w", WORKFLOW);
        approve("w");
        wait(ANNA, start(ANNA, name).get("id").asString(), "DONE");
        assertThat(access(ADMIN, name, "basic-study").get("isApproved").asBoolean()).isFalse();
        assertDenied(as(ANNA, "POST", "/" + name + "/runs", "{\"workflow\":\"basic-study\",\"inputs\":{\"authority\":\"" + NORTH + "\"}}", "Content-Type", JSON));
    }

    /** The check reads with the permissions of the workflow, and it stops together with them. */
    // [utest->dsn~workflow-checks~1]
    // [utest->dsn~workflow-rights~3]
    @Test
    void aRemovedPermissionStopsTheChecks() throws Exception {
        grant(MANAGER, OTHERS, WORKFLOWS, workflow("basic-study", "*", ALL));
        approve("basic-study");
        var isAsked = new CountDownLatch(1);
        var mayAnswer = new CountDownLatch(1);
        MODULE.check = request -> {
            isAsked.countDown();
            try {
                mayAnswer.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "200 {\"answer\":\"cgmes-3.0\"}";
        };
        var id = json(supplied(BOSS, "s-" + UUID.randomUUID())).get("id").asString();
        assertThat(isAsked.await(60, TimeUnit.SECONDS)).isTrue();
        grant(MANAGER, OTHERS, WORKFLOWS);
        mayAnswer.countDown();
        var run = wait(BOSS, id, "DONE|FAILED");
        assertThat(run.get("status").asString()).as(run.toPrettyString()).isEqualTo("FAILED");
        assertThat(step(run, 4).get("status").asString()).isNotEqualTo("DONE");
    }

    /** The permissions of the person who starts the workflow do not help it. */
    // [utest->dsn~workflow-rights~3]
    @Test
    void aNewWorkflowHasNoPermissions() throws Exception {
        grant(MANAGER, OTHERS);
        assertThat(access(ANNA, dataset, "w").get("missing").toString()).contains("has no permissions in this dataset");
        var denied = request(BOSS);
        assertDenied(denied);
        assertThat(denied.body()).contains("No administrator approved");
        assertProblem(approve(ADMIN, "w", access(ADMIN, dataset, "w").get("definition").asString()), 400, "invalid");

        grant(MANAGER, OTHERS, workflow("w", "EQ", "[\"READ\"]"), entry("workflow:w", "other", "*", ALL, false));
        approve("w");
        var missing = access(ANNA, dataset, "w").get("missing");
        assertThat(missing.toString()).contains("to read the profile SSH", "to read the profile OP", "saves its results in the profile SV").doesNotContain("the profile EQ");
        assertThat(missing.valueStream().map(item -> item.get("step").asString()).distinct().toList()).isEqualTo(List.of("flow"));
        denied = request(BOSS);
        assertDenied(denied);
        assertThat(denied.body()).contains("The workflow w cannot start. Step flow: The workflow has no permission to read the profile SSH.");

        // The TP is only a result for some grids. Thus the workflow can start.
        grant(MANAGER, OTHERS, workflow("w", "EQ", "[\"READ\"]"), workflow("w", "SSH", "[\"READ\"]"), workflow("w", "OP", "[\"READ\"]"), workflow("w", "SV", ALL));
        missing = access(ANNA, dataset, "w").get("missing");
        assertThat(missing).hasSize(1);
        assertThat(missing.get(0).get("text").asString()).contains("in the profile TP, if the grid has connectivity nodes");
        assertThat(missing.get(0).get("isNecessary").asBoolean()).isFalse();
        // Anna cannot read SSH. Thus she does not see that the workflow can read it.
        assertThat(access(ANNA, dataset, "w").get("permissions").toString()).contains("EQ").doesNotContain("SSH", "SV");
        assertThat(access(ANNA, dataset, "w").get("hasMore").asBoolean()).isTrue();
        assertThat(access(ADMIN, dataset, "w").get("permissions")).hasSize(4);
        assertThat(wait(ANNA, json(request(ANNA)).get("id").asString(), "DONE|FAILED").get("status").asString()).isEqualTo("DONE");
    }

    // [utest->dsn~workflow-approval~2]
    @Test
    void aChangedDefinitionNeedsANewApproval() throws Exception {
        var old = access(ADMIN, dataset, "w").get("definition").asString();
        assertDenied(approve(BOSS, "w", old));
        // The same text again is not a change.
        assertThat(save("w", WORKFLOW).statusCode()).isEqualTo(204);
        assertThat(access(ADMIN, dataset, "w").get("isApproved").asBoolean()).isTrue();

        json(save("w", WORKFLOW.replace("Prepare", "Changed")));
        assertThat(access(ANNA, dataset, "w").get("isApproved").asBoolean()).isFalse();
        var denied = request(BOSS);
        assertDenied(denied);
        assertThat(denied.body()).contains("No administrator approved this version");
        // The administrator read the version before.
        assertProblem(approve(ADMIN, "w", old), 412, "precondition_failed");
        approve("w");
        json(request(BOSS));

        // The approval of the first text ended, also if somebody writes this text and its version again with an update.
        json(save("w", WORKFLOW));
        assertThat(access(ANNA, dataset, "w").get("isApproved").asBoolean()).isFalse();
    }

    /** The name is equal, but this is a different workflow. */
    // [utest->dsn~workflow-approval~2]
    @Test
    void aWorkflowWithAnOldNameGetsNoOldPermissions() throws Exception {
        json(as(ADMIN, "DELETE", "/" + dataset + "/workflows/w", null));
        json(save("w", WORKFLOW));
        assertThat(access(ANNA, dataset, "w").get("isApproved").asBoolean()).isFalse();
        assertDenied(request(BOSS));
        // With a new name, there are no permissions.
        json(save("w2", WORKFLOW.replace("\"name\":\"w\"", "\"name\":\"w2\"")));
        assertThat(access(ADMIN, dataset, "w2").get("permissions")).isEmpty();
        assertThat(access(ADMIN, dataset, "w2").get("isApproved").asBoolean()).isFalse();
        // Without permissions, the approval ends. It does not come back together with new permissions.
        approve("w");
        grant(MANAGER, OTHERS);
        grant(MANAGER, OTHERS, WORKFLOWS);
        assertThat(access(ADMIN, dataset, "w").get("isApproved").asBoolean()).isFalse();
        // An administrator cannot approve with the request for the permissions, and "Restore" brings no approval back.
        approve("w");
        var approved = json(as(ADMIN, "GET", "/permissions", null)).get("grants");
        json(save("w", WORKFLOW.replace("Prepare", "Changed")));
        approve("w");
        grant(approved.toString());
        assertThat(access(ADMIN, dataset, "w").get("isApproved").asBoolean()).isTrue();
        json(save("w", WORKFLOW));
        assertThat(access(ADMIN, dataset, "w").get("isApproved").asBoolean()).isFalse();
    }

    /** "Undo" brings the old text back. An administrator possibly deleted or changed it because it was not safe. */
    // [utest->dsn~workflow-approval~2]
    @Test
    void undoBringsNoApprovalBack() throws Exception {
        for (var isDeleted : List.of(true, false)) {
            var response = isDeleted ? as(ADMIN, "DELETE", "/" + dataset + "/workflows/w", null) : save("w", WORKFLOW.replace("Prepare", "Changed"));
            json(as(ADMIN, "POST", "/" + dataset + "/version/revert", "{\"branch\":\"main\",\"commit\":\"" + id(response) + "\"}", "Content-Type", JSON));
            assertThat(json(as(ADMIN, "GET", "/" + dataset + "/workflows", null)).toString()).contains("Prepare").doesNotContain("Changed");
            assertThat(access(ADMIN, dataset, "w").get("isApproved").asBoolean()).isFalse();
            assertDenied(request(BOSS));
            approve("w");
        }
    }

    /** Each reader of the study can read the messages of its commits. */
    // [utest->dsn~workflow-details~2]
    // [utest->dsn~calculations~10]
    @Test
    void theCommitsDoNotContainTheInputs() throws Exception {
        json(save("w", WORKFLOW.replace("\"after\"", "\"authorities\":[\"" + NORTH + "\"],\"parameters\":{\"note\":{\"input\":\"note\"}},\"after\"")));
        approve("w");
        var name = "s-" + UUID.randomUUID();
        var id = start(BOSS, name).get("id").asString();
        assertThat(wait(BOSS, id, "DONE|FAILED").get("status").asString()).isEqualTo("DONE");
        assertThat(MODULE.started.getFirst().toString()).contains("private note");
        // The second parent of the merge is the commit with the results of the module.
        var merge = json(as(READER, "GET", "/" + name + "/version/history?branch=main", null)).get(0);
        var results = as(READER, "GET", "/" + name + "/version/history?commit=" + merge.get("parents").get(1).asString(), null);
        assertThat(json(results).get(0).get("message").asString()).contains("run " + id, "Test (1)").doesNotContain("private note", "authorities");
    }

    /** A person must not be responsible in the log for an action that only the workflow did. */
    // [utest->dsn~workflow-rights~3]
    @Test
    void theLogNamesTheWorkflow() throws Exception {
        var latch = new CountDownLatch(1);
        MODULE.behavior = request -> {
            try {
                latch.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Behavior.DONE;
        };
        var id = start(BOSS, "s-" + UUID.randomUUID()).get("id").asString();
        while (MODULE.started.isEmpty()) {
            Thread.sleep(50);
        }
        grant(MANAGER, OTHERS, workflow("w", "*", "[\"READ\"]"));
        assertThat(events(() -> {
            latch.countDown();
            wait(BOSS, id, "FAILED");
        })).anyMatch(event -> event.startsWith("access-denied failure workflow w, started by boss ")).noneMatch(event -> event.contains(" failure boss "));
    }

    /** A study has a copy of the definition. Nobody must approve each copy. */
    // [utest->dsn~workflow-approval~2]
    @Test
    void theApprovalAppliesToTheCopyInAStudy() throws Exception {
        var name = "s-" + UUID.randomUUID();
        wait(ANNA, start(ANNA, name).get("id").asString(), "DONE");
        var run = json(as(ANNA, "POST", "/" + name + "/runs", "{\"workflow\":\"w\"}", "Content-Type", JSON));
        assertThat(wait(ANNA, run.get("id").asString(), "DONE|FAILED").get("status").asString()).isEqualTo("DONE");
        // A change in the study needs its own approval, and it has no effect on the source.
        json(as(ADMIN, "PUT", "/" + name + "/workflows/w", WORKFLOW.replace("Prepare", "Changed"), "Content-Type", JSON));
        assertDenied(as(ANNA, "POST", "/" + name + "/runs", "{\"workflow\":\"w\"}", "Content-Type", JSON));
        json(request(ANNA));
    }

    /** The workflow loses a permission during a step. */
    // [utest->dsn~workflow-rights~3]
    @Test
    void aChangedPermissionAppliesToTheNextAction() throws Exception {
        MODULE.behavior = request -> Behavior.ENDLESS;
        var name = "s-" + UUID.randomUUID();
        var id = start(BOSS, name).get("id").asString();
        while (MODULE.started.isEmpty()) {
            Thread.sleep(50);
        }
        assertDenied(as(ANNA, "POST", "/runs/" + id + "/stop", null));
        assertThat(json(as(ADMIN, "POST", "/runs/" + id + "/stop", null)).get("reason").asString()).contains("admin");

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
        json(as(ANNA, "POST", "/runs/" + id + "/continue", null));
        while (MODULE.started.size() == before) {
            Thread.sleep(50);
        }
        // The person who started the run still has all permissions.
        grant(MANAGER, OTHERS, workflow("w", "*", "[\"READ\"]"));
        latch.countDown();
        var denied = wait(BOSS, id, "DONE|FAILED");
        assertThat(denied.get("status").asString()).as(denied.toPrettyString()).isEqualTo("FAILED");
        assertThat(as(BOSS, "GET", "/" + name + "/models", null).body()).doesNotContain("cgmes:model:SV");
        assertDenied(as(BOSS, "POST", "/runs/" + id + "/continue", null));
    }

    /** The service was updated during this run. The run ends with a clear message for all its users. */
    // [utest->dsn~workflow-rights~3]
    @Test
    void aRunFromBeforeTheUpdateStops() throws Exception {
        MODULE.behavior = request -> Behavior.ENDLESS;
        var id = start(ANNA, "s-" + UUID.randomUUID()).get("id").asString();
        while (MODULE.started.isEmpty()) {
            Thread.sleep(50);
        }
        change("UPDATE workflow_run SET definition_hash = NULL WHERE status = 'RUNNING'");
        change("UPDATE workflow_step SET status = 'READY', token = NULL, due = clock_timestamp() WHERE status = 'RUNNING'");
        var run = wait(ANNA, id, "DONE|FAILED");
        assertThat(run.get("status").asString()).isEqualTo("FAILED");
        assertThat(run.get("reason").asString()).contains("This run started before the workflow had its own permissions. Start a new run.");
        assertThat(run.get("steps").get(0).get("status").asString()).isEqualTo("DONE");
        assertDenied(as(ANNA, "POST", "/runs/" + id + "/continue", null));
    }

    // [utest->dsn~workflow-rights~3]
    @Test
    void theAnswerHidesData() throws Exception {
        var id = start(BOSS, "s-" + UUID.randomUUID()).get("id").asString();
        wait(BOSS, id, "DONE");
        change("UPDATE workflow_step SET error = 'Conflict in " + SECRET + "' WHERE position = 1");
        change("UPDATE workflow_event SET message = 'Conflict in " + SECRET + "' WHERE step = 'flow'");
        change("UPDATE workflow_run SET reason = 'Conflict in " + SECRET + "'");
        change("INSERT INTO workflow_event (run, type, message, reader) SELECT id, 'ATTEMPT_FAILED', 'Overload of Line Alpha', 'boss' FROM workflow_run");
        change("UPDATE workflow_step SET error_reader = '' WHERE position = 0");
        assertThat(as(BOSS, "GET", "/runs/" + id, null).body()).contains(SECRET, "private note", "highestLoading", "traces", "Line Alpha");
        for (var user : List.of(ANNA, READER, ADMIN)) {
            var body = as(user, "GET", "/runs/" + id, null).body();
            assertThat(body).contains("Prepare", "(data without permission)", "Only users who can read all data").doesNotContain(SECRET, "private note", "highestLoading", "traces", "Line Alpha");
            assertThat(as(user, "GET", "/runs?limit=500", null).body()).contains(id).doesNotContain(SECRET, "private note", "highestLoading");
        }
        // Without a permission for the source, the run does not exist.
        grant(MANAGER, entry("role:model-user", "other", "EQ", "[\"READ\"]", false));
        for (var path : List.of("", "?after=0")) {
            assertThat(as(READER, "GET", "/runs/" + id + path, null).body().replace(id, "x")).isEqualTo(as(READER, "GET", "/runs/" + UUID.randomUUID(), null).body().replaceAll("[0-9a-f-]{36}", "x"));
        }
        assertThat(as(READER, "GET", "/runs", null).body()).doesNotContain(id);
        assertProblem(as(ANNA, "POST", "/runs/" + id + "/stop", null), 404, "not_found");
        assertProblem(as(ANNA, "POST", "/runs/" + id + "/continue", null), 404, "not_found");
    }

    /** Without a login, all people have all rights. A run from this time must not keep them. */
    // [utest->dsn~workflow-rights~3]
    @Test
    void aRunWithoutALoginStops() throws Exception {
        MODULE.behavior = request -> Behavior.ENDLESS;
        var id = start(BOSS, "s-" + UUID.randomUUID()).get("id").asString();
        while (MODULE.started.isEmpty()) {
            Thread.sleep(50);
        }
        change("UPDATE workflow_run SET person = '{\"name\":null,\"displayName\":null,\"isLocal\":true}' WHERE status = 'RUNNING'");
        // The step starts again, for example after a restart of the server.
        change("UPDATE workflow_step SET status = 'READY', token = NULL, due = clock_timestamp() WHERE status = 'RUNNING'");
        var run = wait(BOSS, id, "DONE|FAILED");
        assertThat(run.get("status").asString()).isEqualTo("FAILED");
        assertThat(run.get("reason").asString()).contains("without a login");
    }

    /** The text of a module can name equipment and authorities. A text of the engine names no data. */
    // [utest->dsn~workflow-rights~3]
    @Test
    void onlyReadersOfAllDataReadTheTextOfAModule() throws Exception {
        MODULE.behavior = request -> Behavior.FAILED;
        var id = start(BOSS, "s-" + UUID.randomUUID()).get("id").asString();
        assertThat(wait(BOSS, id, "FAILED").toString()).contains("The power flow has no solution");
        for (var user : List.of(ANNA, READER, ADMIN)) {
            assertThat(as(user, "GET", "/runs/" + id, null).body()).contains("Only users who can read all data").doesNotContain("no solution");
            assertThat(as(user, "GET", "/runs?limit=500", null).body()).contains(id).doesNotContain("no solution");
        }
        MODULE.behavior = request -> Behavior.ENDLESS;
        json(as(BOSS, "POST", "/runs/" + id + "/continue", null));
        while (MODULE.started.size() < 2) {
            Thread.sleep(50);
        }
        assertThat(as(BOSS, "GET", "/runs/" + id, null).body()).contains("Calculation of 1 scenario time");
        assertThat(as(READER, "GET", "/runs/" + id, null).body()).doesNotContain("Calculation of 1");
        // A step that operates has no problem. Thus the page must not show the text about hidden data.
        assertThat(json(as(READER, "GET", "/runs/" + id, null)).get("steps").get(1).has("progress")).isFalse();
        json(as(BOSS, "POST", "/runs/" + id + "/stop", null));
        // A text of the engine is for all.
        assertThat(as(READER, "GET", "/runs/" + id, null).body()).contains("Canceled by boss");
    }

    /** A different person continues the run. This changes neither the permissions nor the author. */
    // [utest->dsn~workflow-details~2]
    // [utest->dsn~workflow-cancel~2]
    @Test
    void theRunBelongsToThePersonOfTheStart() throws Exception {
        MODULE.behavior = request -> Behavior.ENDLESS;
        var name = "s-" + UUID.randomUUID();
        // The copy does not start before the cancel.
        store.plan(request -> request.startsWith("PUT /datasets/" + name) ? Fault.AWAY : Fault.NONE);
        var id = start(BOSS, name).get("id").asString();
        json(as(ADMIN, "POST", "/runs/" + id + "/stop", null));
        store.reset();
        json(as(ANNA, "POST", "/runs/" + id + "/continue", null));
        while (MODULE.started.isEmpty()) {
            Thread.sleep(50);
        }
        var run = json(as(ANNA, "GET", "/runs/" + id, null));
        assertThat(run.get("person").asString()).isEqualTo("anna");
        assertThat(run.get("starter").asString()).isEqualTo("boss");
        assertThat(run.has("inputs") || run.has("study") || run.has("inputTitles")).as(run.toPrettyString()).isFalse();
        assertThat(json(as(BOSS, "GET", "/runs/" + id, null)).get("inputs").get("note").asString()).isEqualTo("private note");

        var commit = json(as(BOSS, "GET", "/" + name + "/version/history?branch=main", null)).get(0);
        assertThat(commit.get("author").asString()).isEqualTo("boss");
        assertThat(commit.get("message").asString()).contains("continued by anna");
        json(as(ANNA, "POST", "/runs/" + id + "/stop", null));
        assertDenied(as(ANNA, "DELETE", "/datasets/" + name, null));
        assertThat(as(BOSS, "DELETE", "/datasets/" + name, null).statusCode()).isEqualTo(204);
    }

    // [utest->dsn~workflow-cancel~2]
    @Test
    void thePersonOfTheStartCanAlwaysCancel() throws Exception {
        grant(MANAGER, MANAGER.replace("user:boss", "user:anna"), OTHERS, WORKFLOWS);
        MODULE.behavior = request -> Behavior.ENDLESS;
        var id = start(BOSS, "s-" + UUID.randomUUID()).get("id").asString();
        json(as(BOSS, "POST", "/runs/" + id + "/stop", null));
        json(as(ANNA, "POST", "/runs/" + id + "/continue", null));
        assertThat(json(as(BOSS, "GET", "/runs/" + id, null)).get("person").asString()).isEqualTo("anna");
        assertDenied(as(BEN, "POST", "/runs/" + id + "/stop", null));
        assertThat(json(as(BOSS, "POST", "/runs/" + id + "/stop", null)).get("status").asString()).isEqualTo("STOPPED");
    }

    /** The role permits changes, but no entry for the data does. */
    // [utest->dsn~workflow-rights~3]
    @Test
    void aReaderStartsNoCalculation() throws Exception {
        var id = start(BOSS, "s-" + UUID.randomUUID()).get("id").asString();
        json(as(BOSS, "POST", "/runs/" + id + "/stop", null));
        grant(MANAGER, WORKFLOWS, entry("user:ben", "*", "*", "[\"READ\"]", false));
        assertDenied(as(BEN, "POST", "/" + dataset + "/studies",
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
    // [utest->dsn~workflow-rights~3]
    // [utest->dsn~workflow-details~2]
    // [utest->dsn~workflow-tasks~3]
    @Test
    void aValidationExaminesTheDataOfTheWorkflow() throws Exception {
        token = BOSS;
        load(model(SV, "CoreEquipment", SOUTH, T1, 1, "good"));
        // The data of the north does not agree with the rules, and ben cannot read it.
        var update = "INSERT DATA { GRAPH <cgmes:model:EQ> { <urn:uuid:" + SV + "> a <http://iec.ch/TC57/CIM100#Breaker> ; <http://iec.ch/TC57/CIM100#IdentifiedObject.name> 'bad' } }";
        json(as(BOSS, "POST", "/" + dataset + "/update?branch=main" + mas(NORTH), update, "Content-Type", "application/sparql-update"));
        assertThat(as(ADMIN, "PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:Names"), ValidationTestBase.NAMES, "Content-Type", TURTLE).statusCode()).isEqualTo(201);
        json(as(ADMIN, "PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"names\",\"shapes\":[\"Names\"]}]}", "Content-Type", JSON));
        json(save("check", CHECK));
        json(save("all", CHECK.replace("\"name\":\"check\"", "\"name\":\"all\"").replace("\"authorities\":{\"input\":\"grids\"},", "").replaceFirst("\\{\"name\":\"grids\"[^}]*}", "")));
        var south = "{\"mas\":\"" + SOUTH + "\",\"profile\":\"EQ\",\"operations\":[\"READ\"],\"subject\":";
        var ben = south.replace("[", "[\"CREATE\",\"UPDATE\",") + "\"user:ben\"}";
        grant(MANAGER, ben, WORKFLOWS);
        approve("check");
        approve("all");

        var all = check(BEN, "");
        assertThat(all.get("status").asString()).as(all.toPrettyString()).isEqualTo("FAILED");
        assertThat(all.toString()).contains("Only users who can read all data").doesNotContain("limited", "violations", "example.org/north");
        // The reports contain names of the data. Ben sees only those about the data that he can read, also in the list.
        var reports = as(BEN, "GET", "/" + dataset + "/validations?branch=main", null).body();
        assertThat(reports).doesNotContain("example.org/north");
        assertThat(as(BOSS, "GET", "/" + dataset + "/validations?branch=main", null).body()).contains("example.org/north", "workflow all, started by ben");
        // The breaker of the first model, and the one of the update.
        assertThat(check(BOSS, "").toString()).contains("\"violations\":2");

        // The answer for a hidden authority is the same as for an authority that does not exist.
        var start = "{\"workflow\":\"check\",\"inputs\":{\"grids\":[\"%s\"]}}";
        var hidden = as(BEN, "POST", "/" + dataset + "/runs", start.formatted(NORTH), "Content-Type", JSON);
        var unknown = as(BEN, "POST", "/" + dataset + "/runs", start.formatted("http://example.org/unknown"), "Content-Type", JSON);
        assertProblem(hidden, 400, "invalid");
        assertThat(hidden.body().replace(NORTH, "x")).isEqualTo(unknown.body().replace("http://example.org/unknown", "x")).contains("There is no data of x that you can read.");
        assertThat(check(BEN, "\"" + SOUTH + "\"").get("status").asString()).isEqualTo("DONE");

        // The workflow has fewer permissions than the person who starts it.
        grant(MANAGER, ben, workflow("check", "EQ", "[\"READ\"]"), south + "\"workflow:all\"}");
        var limited = check(BOSS, "");
        assertThat(limited.get("status").asString()).as(limited.toPrettyString()).isEqualTo("DONE");
        assertThat(limited.get("steps").get(0).get("result").get("limited").asBoolean()).isTrue();
        assertThat(check(BEN, "").get("steps").get(0).get("result").toString()).isEqualTo("{\"limited\":true}");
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
    // [utest->dsn~workflow-interface~5]
    @Test
    void thePersonDeletesTheEmptyDataset() throws Exception {
        var name = "s-" + UUID.randomUUID();
        canceledCopy(ANNA, name, "POST /" + name + "/version/copies");
        assertDenied(as(BEN, "DELETE", "/datasets/" + name, null));
        assertThat(as(ANNA, "DELETE", "/datasets/" + name, null).statusCode()).isEqualTo(204);
        assertDenied(as(ANNA, "DELETE", "/datasets/" + dataset, null));
    }

    /** The run of anna made no dataset. Later, somebody else makes a dataset with this name. */
    // [utest->dsn~workflow-interface~5]
    @Test
    void theNameOfADatasetGivesNoRight() throws Exception {
        var name = "s-" + UUID.randomUUID();
        canceledCopy(ANNA, name, "PUT /datasets/" + name);
        json(as(ADMIN, "PUT", "/datasets/" + name, null));
        assertDenied(as(ANNA, "DELETE", "/datasets/" + name, null));
    }

    /** Somebody else saves data in the empty dataset. */
    // [utest->dsn~workflow-interface~5]
    @Test
    void aDatasetWithDataIsNotEmpty() throws Exception {
        var name = "s-" + UUID.randomUUID();
        canceledCopy(ANNA, name, "POST /" + name + "/version/copies");
        json(as(ADMIN, "PUT", "/" + name + "/data?graph=" + encode("cgmes:shapes:Names"), ValidationTestBase.NAMES, "Content-Type", TURTLE));
        assertDenied(as(ANNA, "DELETE", "/datasets/" + name, null));
        assertThat(as(ADMIN, "DELETE", "/datasets/" + name, null).statusCode()).isEqualTo(204);
    }
}
