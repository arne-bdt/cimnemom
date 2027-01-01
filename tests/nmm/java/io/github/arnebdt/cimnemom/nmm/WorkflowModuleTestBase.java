package io.github.arnebdt.cimnemom.nmm;

import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/** Complete runs with a real store, a real database and a small module. The two test classes can execute at the same time, each one with its own database. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm", "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0", "nmm.store-timeout=8s",
        "nmm.workflow-lease=5s", "nmm.max-workflow-runs=3"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class WorkflowModuleTestBase extends WorkflowTestBase {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    static final ResultModule MODULE = new ResultModule();
    static StoreProxy store;
    static final String COPY = "{\"id\":\"copy\",\"title\":\"Copy\",\"task\":\"service/COPY\"}";
    static final String RULES = "{\"id\":\"rules\",\"title\":\"Rules\",\"task\":\"service/VALIDATE\",\"after\":[{\"step\":\"copy\"}],\"parameters\":{\"ruleSet\":\"names\"}}";
    static final String FLOW = "{\"id\":\"flow\",\"title\":\"Power flow\",\"task\":\"test/POWER_FLOW\",\"after\":[{\"step\":\"%s\"}],\"parameters\":{\"tolerance\":{\"input\":\"tolerance\"}}%s}";
    static final String NAMES = "{\"name\":\"names\",\"shapes\":[\"Names\"]}";

    @DynamicPropertySource
    static void services(DynamicPropertyRegistry registry) throws Exception {
        gridsHaveNoTimes();
        POSTGRES.start();
        store = new StoreProxy(ServerTestBase::storePort);
        set("nmm.store-url", store::address);
        set("nmm.database.url", POSTGRES::getJdbcUrl);
        set("nmm.database.user", POSTGRES::getUsername);
        set("nmm.database.password", POSTGRES::getPassword);
        set("nmm.modules.test", MODULE::address);
    }

    /** A test that fails must not leave open runs for the others. */
    @AfterEach
    void stopAll() throws Exception {
        store.reset();
        for (var status : List.of("QUEUED", "RUNNING")) {
            for (var run : json(send("GET", "/runs?status=" + status, null))) {
                send("POST", "/runs/" + run.get("id").asString() + "/stop", null);
            }
        }
    }

    @BeforeEach
    void prepare() {
        MODULE.reset();
        MODULE.service = "http://localhost:" + port;
        store.reset();
    }

    static String workflow(String type, String triggers, String... steps) {
        return "{\"format\":1,\"name\":\"w\",\"title\":\"Prepare\",\"appliesTo\":\"" + type + "\",\"triggers\":[" + triggers + "],\"inputs\":[{\"name\":\"tolerance\",\"title\":\"Tolerance\","
                + "\"type\":\"NUMBER\",\"default\":0.001}],\"steps\":[" + String.join(",", steps) + "]}";
    }

    static String study(String... steps) {
        return workflow("STUDY", "{\"type\":\"MANUAL\"},{\"type\":\"NEW_STUDY\"}", steps);
    }

    void save(String definition) throws Exception {
        json(send("PUT", "/" + dataset + "/workflows/w", definition, "Content-Type", JSON));
    }

    void rules() throws Exception {
        assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:Names"), ValidationTestBase.NAMES, "Content-Type", TURTLE).statusCode()).isEqualTo(201);
        json(send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[" + NAMES + "]}", "Content-Type", JSON));
    }

    HttpResponse<String> create(String name, String more) throws Exception {
        return create(name, "2026-01-01T02:00:00Z", more);
    }

    HttpResponse<String> create(String name, String end, String more) throws Exception {
        return send("POST", "/" + dataset + "/studies", "{\"name\":\"" + name + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"" + end + "\",\"workflow\":\"w\"" + more + "}",
                "Content-Type", JSON);
    }

    JsonNode get(String id) throws Exception {
        return json(send("GET", "/runs/" + id, null));
    }

    /** A merge moves the branch, or it makes a commit. Before it, there is a trial. */
    static boolean isMerge(String request, String name) {
        return request.matches("POST /" + name + "/version/(merge|commits\\?branch=main).*") && !request.contains("trial=true");
    }

    JsonNode start(String name) throws Exception {
        var response = create(name, "");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        return json(response);
    }

    long count(String sql) throws Exception {
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl() + "&currentSchema=nmm", POSTGRES.getUsername(), POSTGRES.getPassword()); var rows = connection.createStatement().executeQuery(sql)) {
            rows.next();
            return rows.getLong(1);
        }
    }

    void assertClosed(String name) throws Exception {
        for (int i = 0; count("SELECT count(*) FROM workflow_step WHERE closing > 0") > 0 || sendToStore("/" + name + "/version/refs").body().contains("temporary-"); i++) {
            assertThat(i).as(sendToStore("/" + name + "/version/refs").body()).isLessThan(200);
            Thread.sleep(100);
        }
    }

    List<JsonNode> commits(String name) throws Exception {
        return json(send("GET", "/" + name + "/version/history?branch=main", null)).valueStream().toList();
    }

    static void waitUntil(java.util.concurrent.Callable<Boolean> condition) throws Exception {
        for (int i = 0; !condition.call(); i++) {
            assertThat(i).isLessThan(600);
            Thread.sleep(50);
        }
    }
}
