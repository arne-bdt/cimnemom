package io.github.arnebdt.cimnemom.nmm;

import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** The review of changes, with users who have different roles. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChangeSetTest extends GridTestBase {

    private static final LoginServer LOGIN = new LoginServer();
    private static final String JSON = "application/json";
    private static final String DATA = "cgmes:model:EQ:example.org_north";
    private static final String ALL = "[\"CREATE\",\"READ\",\"UPDATE\",\"DELETE\"]";
    private static final String GRANTS = ("{\"grants\":[{\"subject\":\"role:modeler\",\"mas\":\"*\",\"profile\":\"*\",\"operations\":ALL},"
            + "{\"subject\":\"role:model-manager\",\"mas\":\"*\",\"profile\":\"*\",\"operations\":ALL},"
            + "{\"subject\":\"user:boss\",\"mas\":\"*\",\"profile\":\"*\",\"operations\":ALL,\"approveOwn\":true},"
            + "{\"subject\":\"role:model-user\",\"mas\":\"*\",\"profile\":\"*\",\"operations\":[\"READ\"]}]}").replace("ALL", ALL);

    private static final String ADMIN = LOGIN.token("admin", List.of("model-administrator"));
    private static final String BOSS = LOGIN.token("boss", List.of("model-manager"));
    private static final String ANNA = LOGIN.token("anna", List.of("modeler"));
    private static final String MAX = LOGIN.token("max", List.of("model-manager"));
    private static final String READER = LOGIN.token("rita", List.of("model-user"));

    @DynamicPropertySource
    static void login(DynamicPropertyRegistry registry) {
        registry.add("nmm.login.issuer", LOGIN::issuer);
        registry.add("nmm.login.client-secret", () -> "secret");
    }

    @Override
    String type() {
        return "MASTER_DATA";
    }

    @Override
    @BeforeEach
    void createDataset() throws Exception {
        token = ADMIN;
        super.createDataset();
        var version = json(as(ADMIN, "GET", "/permissions", null)).get("number").asString();
        json(as(ADMIN, "PUT", "/permissions", GRANTS, "Content-Type", JSON, "If-Match", "\"" + version + "\""));
        token = BOSS;
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
    }

    private HttpResponse<String> as(String user, String method, String path, String body, String... headers) throws Exception {
        token = user;
        return send(method, path, body, headers);
    }

    private static JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return JsonMapper.shared().readTree(response.body());
    }

    private void branch(String user, String name) throws Exception {
        json(as(user, "POST", "/" + dataset + "/version/branches", "{\"name\":\"" + name + "\"}", "Content-Type", JSON));
    }

    private void update(String user, String branch, String object, String value) throws Exception {
        json(as(user, "POST", "/" + dataset + "/update?branch=" + branch, "INSERT DATA { GRAPH <" + DATA + "> { <urn:uuid:" + object
                + "> <http://iec.ch/TC57/CIM100#IdentifiedObject.name> \"" + value + "\" } }", "Content-Type", "application/sparql-update"));
    }

    private String head(String branch) throws Exception {
        return json(as(READER, "GET", "/" + dataset + "/version/branches/" + branch, null)).get("commit").asString();
    }

    private HttpResponse<String> propose(String user, String body) throws Exception {
        return as(user, "POST", "/" + dataset + "/change-sets", body, "Content-Type", JSON);
    }

    private HttpResponse<String> step(String user, JsonNode set, String body) throws Exception {
        return as(user, "POST", "/" + dataset + "/change-sets/" + set.get("id").asString(), body, "Content-Type", JSON);
    }

    private HttpResponse<String> approve(String user, JsonNode set, String commit) throws Exception {
        return step(user, set, "{\"status\":\"APPROVED\",\"commit\":\"" + commit + "\"}");
    }

    private HttpResponse<String> merge(String user, String from) throws Exception {
        return as(user, "POST", "/" + dataset + "/version/merge", "{\"into\":\"main\",\"from\":\"" + from + "\"}", "Content-Type", JSON);
    }

    private JsonNode get(JsonNode set) throws Exception {
        return json(as(READER, "GET", "/" + dataset + "/change-sets/" + set.get("id").asString(), null));
    }

    private JsonNode list(String parameters) throws Exception {
        return json(as(READER, "GET", "/" + dataset + "/change-sets" + parameters, null));
    }

    private boolean mainContains(String object) throws Exception {
        return as(READER, "GET", "/" + dataset + "/data?graph=" + encode(DATA), null).body().contains("urn:uuid:" + object);
    }

    private JsonNode review(String branch) throws Exception {
        branch(ANNA, branch);
        update(ANNA, branch, "1", "new");
        return json(propose(ANNA, "{\"branch\":\"" + branch + "\",\"title\":\"Add a breaker\",\"status\":\"IN_REVIEW\"}"));
    }

    // [utest->dsn~change-sets~1]
    // [utest->dsn~change-set-status~1]
    // [utest->dsn~change-set-approval~2]
    @Test
    void aProposalGoesThroughAllStatuses() throws Exception {
        branch(ANNA, "work");
        update(ANNA, "work", "1", "new");
        var set = json(propose(ANNA, "{\"branch\":\"work\",\"title\":\" Add a breaker \",\"comment\":\"First idea\"}"));
        assertThat(set.get("status").asString()).isEqualTo("DRAFT");
        assertThat(set.get("title").asString()).isEqualTo("Add a breaker");
        assertThat(set.get("into").asString()).isEqualTo("main");
        assertThat(set.get("author").asString()).isEqualTo("anna");

        var first = head("work");
        var sent = json(step(ANNA, set, "{\"status\":\"IN_REVIEW\",\"title\":\"Add breaker 1\"}"));
        assertThat(sent.get("history").get(1).get("commit").asString()).isEqualTo(first);
        assertProblem(step(MAX, set, "{\"status\":\"REJECTED\",\"comment\":\" \"}"), 400, "invalid");
        json(step(MAX, set, "{\"status\":\"REJECTED\",\"comment\":\"The name is not correct\"}"));
        // The correction starts a new review of the same change set.
        update(ANNA, "work", "2", "better");
        json(step(ANNA, set, "{\"status\":\"IN_REVIEW\"}"));
        var old = approve(MAX, set, first);
        assertProblem(old, 412, "precondition_failed");
        assertThat(old.body()).contains("has a new version");
        assertThat(mainContains("1")).isFalse();

        var approved = json(approve(MAX, set, head("work")));
        assertThat(approved.get("status").asString()).isEqualTo("APPROVED");
        assertThat(approved.get("merged").asString()).isEqualTo(head("main"));
        assertThat(approved.get("changedBy").asString()).isEqualTo("max");
        assertThat(approved.get("author").asString()).isEqualTo("anna");
        assertThat(mainContains("2")).isTrue();
        var statuses = approved.get("history").valueStream().map(entry -> entry.get("status").asString()).toList();
        assertThat(statuses).containsExactly("DRAFT", "IN_REVIEW", "REJECTED", "IN_REVIEW", "APPROVED");
        assertThat(get(set)).isEqualTo(approved);
        for (var body : List.of("{\"status\":\"DRAFT\"}", "{\"comment\":\"late\"}")) {
            assertProblem(step(MAX, set, body), 412, "precondition_failed");
        }
    }

    // [utest->dsn~change-set-status~1]
    @Test
    void theRightsDecideWhoDoesAStep() throws Exception {
        var set = review("work");
        assertProblem(step(READER, set, "{\"comment\":\"x\"}"), 403, "forbidden");
        assertProblem(propose(ADMIN, "{\"branch\":\"work\",\"title\":\"x\"}"), 403, "forbidden");
        assertProblem(step(ANNA, set, "{\"status\":\"REJECTED\",\"comment\":\"no\"}"), 403, "forbidden");
        assertProblem(approve(ANNA, set, head("work")), 403, "forbidden");
        assertThat(get(set).get("history")).hasSize(1);
        json(step(ANNA, set, "{\"comment\":\"Please read it today\"}"));
        assertThat(get(set).get("status").asString()).isEqualTo("IN_REVIEW");
        // A draft has no approval, also not from a manager.
        json(step(ANNA, set, "{\"status\":\"DRAFT\"}"));
        assertProblem(approve(MAX, set, head("work")), 412, "precondition_failed");
        assertProblem(step(MAX, set, "{\"status\":\"REJECTED\",\"comment\":\"no\"}"), 412, "precondition_failed");
    }

    // [utest->dsn~change-set-approval~2]
    // [utest->dsn~own-approval~2]
    @Test
    void aChangeSetDoesNotHideWhoMadeTheChanges() throws Exception {
        branch(MAX, "max");
        update(MAX, "max", "1", "new");
        // A different user proposes the changes, but the commits belong to the manager.
        var set = json(propose(ANNA, "{\"branch\":\"max\",\"title\":\"Changes of Max\",\"status\":\"IN_REVIEW\"}"));
        var own = approve(MAX, set, head("max"));
        assertProblem(own, 403, "forbidden");
        assertThat(own.body()).contains("A different model manager must approve it");
        assertThat(get(set).get("status").asString()).isEqualTo("IN_REVIEW");
        json(approve(BOSS, set, head("max")));
        assertThat(mainContains("1")).isTrue();
    }

    // [utest->dsn~change-set-approval~2]
    @Test
    void aMergeWithAnErrorKeepsTheStatus() throws Exception {
        var set = review("work");
        update(BOSS, "main", "1", "different");
        update(ANNA, "work", "1", "more");
        assertProblem(approve(MAX, set, head("work")), 409, "merge_conflict");
        assertThat(get(set).get("status").asString()).isEqualTo("IN_REVIEW");
        assertThat(get(set).get("history")).hasSize(1);
        assertProblem(step(MAX, set, "{\"status\":\"APPROVED\"}"), 400, "invalid");
    }

    // [utest->dsn~change-set-approval~2]
    @Test
    void aDirectMergeAgreesWithTheChangeSet() throws Exception {
        var set = review("work");
        json(step(MAX, set, "{\"status\":\"REJECTED\",\"comment\":\"no\"}"));
        assertProblem(merge(MAX, "work"), 412, "precondition_failed");
        json(step(ANNA, set, "{\"status\":\"DRAFT\"}"));
        assertProblem(merge(MAX, "work"), 412, "precondition_failed");
        json(step(ANNA, set, "{\"status\":\"IN_REVIEW\"}"));
        json(merge(MAX, "work"));
        assertThat(get(set).get("status").asString()).isEqualTo("APPROVED");
        assertThat(get(set).get("merged").asString()).isEqualTo(head("main"));
        // The branch can continue, and its next changes need a new change set.
        update(ANNA, "work", "3", "next");
        json(merge(MAX, "work"));
        assertThat(get(set).get("history")).hasSize(5);
        json(propose(ANNA, "{\"branch\":\"work\",\"title\":\"Next\"}"));
        assertThat(list("?branch=work")).hasSize(2);
        assertThat(list("?status=DRAFT").get(0).get("title").asString()).isEqualTo("Next");
        assertThat(list("?limit=1")).hasSize(1);
        assertProblem(as(READER, "GET", "/" + dataset + "/change-sets?limit=0", null), 400, "invalid");
    }

    // [utest->dsn~change-set-approval~2]
    @Test
    void anApprovalAfterAnInterruptionHasNothingToMerge() throws Exception {
        var set = review("work");
        // The data is in the target, but the change set does not know this.
        json(merge(MAX, head("work")));
        assertThat(get(set).get("status").asString()).isEqualTo("IN_REVIEW");
        assertThat(json(approve(MAX, set, head("work"))).get("merged").asString()).isEqualTo(head("main"));
    }

    // [utest->dsn~change-set-status~1]
    @Test
    void aDeletedBranchClosesItsChangeSets() throws Exception {
        var set = review("work");
        json(as(BOSS, "DELETE", "/" + dataset + "/version/branches/work?data=true", null));
        var closed = get(set);
        assertThat(closed.get("status").asString()).isEqualTo("REJECTED");
        assertThat(closed.get("closed").asBoolean()).isTrue();
        assertThat(closed.get("changedBy").asString()).isEqualTo("boss");
        // A new branch with the same name has no relation to the old change set.
        branch(ANNA, "work");
        update(ANNA, "work", "5", "new");
        assertProblem(step(ANNA, set, "{\"status\":\"IN_REVIEW\"}"), 412, "precondition_failed");
        json(merge(MAX, "work"));
        assertThat(get(set)).isEqualTo(closed);
    }

    // [utest->dsn~change-sets~1]
    @Test
    void anIncorrectProposalGetsAnError() throws Exception {
        review("work");
        assertProblem(propose(ANNA, "{\"branch\":\"work\",\"title\":\"Again\"}"), 409, "exists");
        branch(ANNA, "other");
        var temporary = json(as(ANNA, "POST", "/" + dataset + "/version/branches", "{\"temporary\":true}", "Content-Type", JSON)).get("name").asString();
        for (var body : List.of("{\"branch\":\"other\"}", "{\"title\":\"x\"}", "{\"branch\":\"other\",\"title\":\" \"}", "{\"branch\":\"main\",\"title\":\"x\"}",
                "{\"branch\":\"other\",\"title\":\"x\",\"status\":\"APPROVED\"}", "{\"branch\":\"" + temporary + "\",\"title\":\"x\"}",
                "{\"branch\":\"other\",\"title\":\"" + "x".repeat(201) + "\"}")) {
            assertProblem(propose(ANNA, body), 400, "invalid");
        }
        assertProblem(propose(ANNA, "{\"branch\":\"unknown\",\"title\":\"x\"}"), 404, "not_found");
        assertProblem(propose(ANNA, "{\"branch\":\"other\",\"into\":\"unknown\",\"title\":\"x\"}"), 404, "not_found");
        assertProblem(as(READER, "GET", "/" + dataset + "/change-sets/00000000-0000-0000-0000-000000000000", null), 404, "not_found");
        assertThat(list("")).hasSize(1);
        // An empty step changes nothing.
        assertProblem(step(ANNA, list("").get(0), "{}"), 400, "invalid");
    }

    // [utest->dsn~change-set-approval~2]
    @Test
    void aDirectMergeTakesOnlyTheReviewedCommit() throws Exception {
        var set = review("work");
        var before = head("main");
        update(ANNA, "work", "3", "nobody reviewed this");
        assertProblem(merge(MAX, "work"), 412, "precondition_failed");
        assertThat(head("main")).isEqualTo(before);
        assertThat(get(set).get("status").asString()).isEqualTo("IN_REVIEW");
        // A new request for a review names the newest commit.
        json(step(ANNA, set, "{\"status\":\"DRAFT\"}"));
        json(step(ANNA, set, "{\"status\":\"IN_REVIEW\"}"));
        json(merge(MAX, "work"));
        assertThat(get(set).get("status").asString()).isEqualTo("APPROVED");
    }
}
