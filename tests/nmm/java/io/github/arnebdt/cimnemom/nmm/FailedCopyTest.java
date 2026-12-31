package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.access.DatasetSources;
import io.github.arnebdt.cimnemom.nmm.access.DatasetType;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** All parts of the service have the same answer to the question if a dataset is a study, also if its copy failed. */
class FailedCopyTest extends PermissionTestBase {

    /** What each part of the service tells or permits. */
    private record Answers(String content, String protectedBranches, String workflows, int mark, int move, int merge) {
    }

    private static final Answers MASTER_DATA = new Answers("TEST", "[\"main\",\"release\"]", "MASTER_DATA", 204, 200, 403);
    private static final Answers STUDY = new Answers("STUDY", "[]", "STUDY", 400, 400, 200);
    private static StoreProxy proxy;
    @Autowired
    private DatasetSources sources;

    @DynamicPropertySource
    static void services(DynamicPropertyRegistry registry) throws Exception {
        proxy = new StoreProxy(ServerTestBase::storePort);
        set("nmm.store-url", proxy::address);
    }

    @AfterEach
    void repairTheStore() {
        proxy.reset();
    }

    private HttpResponse<String> copy(String source, String name) throws Exception {
        return as(BOSS, "POST", "/" + source + "/studies", "{\"name\":\"" + name + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-02T00:00:00Z\"}", "Content-Type", JSON);
    }

    private void assertSession(String user, String name, boolean isCopy, boolean isCreator) throws Exception {
        var session = json(as(user, "GET", "/session?dataset=" + name, null));
        assertThat(session.get("isCopy").asBoolean()).isEqualTo(isCopy);
        assertThat(session.get("isCreator").asBoolean()).isEqualTo(isCreator);
    }

    private Answers answers(String name) throws Exception {
        assertThat(as(ADMIN, "POST", "/" + name + "/version/branches", "{\"name\":\"work\"}", "Content-Type", JSON).statusCode()).isEqualTo(201);
        var session = json(as(ADMIN, "GET", "/session?dataset=" + name, null));
        return new Answers(session.get("content").asString(), session.get("protectedBranches").toString(),
                json(as(ADMIN, "GET", "/" + name + "/workflows", null)).get("type").asString(),
                as(ADMIN, "PUT", "/datasets/" + name + "/content", "\"TEST\"", "Content-Type", JSON).statusCode(),
                as(BOSS, "GET", "/" + name + "/moves/targets", null).statusCode(),
                // This user cannot approve. Thus the user can merge only into a branch without protection.
                as(ANNA, "POST", "/" + name + "/version/merge", "{\"into\":\"main\",\"from\":\"work\"}", "Content-Type", JSON).statusCode());
    }

    // [utest->dsn~dataset-types~3]
    // [utest->dsn~protected-branches~1]
    @Test
    void theAnswersAreEqualAfterAFailedCopy() throws Exception {
        loadSecret();
        var complete = dataset + "-complete";
        json(copy(dataset, complete));
        var failed = dataset + "-failed";
        proxy.plan(request -> request.contains("/version/copies") ? StoreProxy.Fault.AWAY : StoreProxy.Fault.NONE);
        assertThat(copy(dataset, failed).statusCode()).isEqualTo(502);
        assertThat(proxy.faults).isNotEmpty();
        proxy.reset();

        assertDenied(as(MANAGER, "DELETE", "/datasets/" + failed, null));
        var problem = as(BOSS, "GET", "/" + failed + "/study", null);
        assertProblem(problem, 404, "not_found");
        assertThat(problem.body()).contains("does not contain the period of a study").doesNotContain("is not a study");
        // [utest->dsn~session-interface~4]
        assertSession(BOSS, failed, true, true);
        assertSession(ANNA, failed, true, false);
        assertSession(BOSS, dataset, false, false);
        assertThat(answers(failed)).isEqualTo(STUDY);
        assertThat(answers(complete)).isEqualTo(STUDY);
        assertThat(answers(dataset)).isEqualTo(MASTER_DATA);

        for (var name : List.of(failed, complete)) {
            // The data does not contain the creator after a failed copy, but the service remembers it.
            assertThat(as(BOSS, "DELETE", "/datasets/" + name, null).statusCode()).isEqualTo(204);
            assertThat(as(ADMIN, "PUT", "/datasets/" + name, null).statusCode()).isEqualTo(201);
            assertThat(answers(name)).isEqualTo(MASTER_DATA);
        }
    }

    // [utest->dsn~dataset-types~3]
    @Test
    void aStudyCanHaveTheNameOfItsDeletedSource() throws Exception {
        loadSecret();
        var middle = dataset + "-middle";
        json(copy(dataset, middle));
        assertThat(as(ADMIN, "DELETE", "/datasets/" + dataset, null).statusCode()).isEqualTo(204);
        json(copy(middle, dataset));
        assertThat(answers(dataset)).isEqualTo(STUDY);
    }

    /** An import still writes times into the names of the graphs. Thus this type would be wrong after the first import. */
    // [utest->dsn~dataset-type-choice~2]
    // [utest->dsn~session-interface~4]
    @Test
    void theTypeMasterDataIsNotAvailableYet() throws Exception {
        assertThat(json(as(ADMIN, "GET", "/session", null)).get("datasetTypes").toString()).isEqualTo("[\"STUDY\"]");
        var name = "new-" + dataset;
        var wrong = as(ADMIN, "PUT", "/datasets/" + name + "?type=MASTER_DATA", null);
        assertProblem(wrong, 400, "invalid");
        assertThat(wrong.body()).contains("The type master data is not available yet. Use a dataset without a type.");
        assertProblem(as(ADMIN, "GET", "/datasets/" + name + "/type", null), 404, "not_found");
        var proposal = json(as(ADMIN, "GET", "/datasets/" + dataset + "/type", null));
        assertThat(proposal.has("proposal")).isFalse();
        assertThat(proposal.get("reason").asString()).contains("not available yet");
        assertProblem(as(ADMIN, "PUT", "/datasets/" + dataset + "/type", "\"MASTER_DATA\"", "Content-Type", JSON), 400, "invalid");

        assertThat(as(ADMIN, "PUT", "/datasets/" + name + "?type=STUDY", null).statusCode()).isEqualTo(201);
        var study = json(as(ADMIN, "GET", "/datasets/" + name + "/type", null));
        assertThat(study.get("reason").asString()).contains("delete the dataset on the page");
        assertSession(BOSS, name, false, false);
    }

    /** Only an administrator can make such a dataset, and it is not the study of the former creator. */
    // [utest->dsn~dataset-types~3]
    @Test
    void theFormerCreatorCannotDeleteOtherData() throws Exception {
        loadSecret();
        var copy = dataset + "-copy";
        json(copy(dataset, copy));
        for (var graph : List.of(OPEN, SECRET)) {
            json(as(BOSS, "DELETE", "/" + copy + "/data?graph=" + encode(graph), null));
        }
        assertProblem(as(ADMIN, "PUT", "/datasets/" + copy + "/type", "\"MASTER_DATA\"", "Content-Type", JSON), 400, "invalid");
        // An old or damaged table can still contain this combination.
        sources.setType(copy, DatasetType.MASTER_DATA);
        assertDenied(as(BOSS, "DELETE", "/datasets/" + copy, null));
        sources.setType(copy, DatasetType.STUDY);
        assertThat(as(BOSS, "DELETE", "/datasets/" + copy, null).statusCode()).isEqualTo(204);
    }

    /** A different person saves data in the empty dataset. */
    // [utest->dsn~dataset-types~3]
    @Test
    void theCreatorCannotDeleteTheDataOfADifferentPerson() throws Exception {
        loadSecret();
        var failed = dataset + "-failed";
        proxy.plan(request -> request.contains("/version/copies") ? StoreProxy.Fault.AWAY : StoreProxy.Fault.NONE);
        assertThat(copy(dataset, failed).statusCode()).isEqualTo(502);
        proxy.reset();
        json(as(ADMIN, "PUT", "/" + failed + "/data?graph=" + encode("cgmes:shapes:Names"), ValidationTestBase.NAMES, "Content-Type", TURTLE));
        assertDenied(as(BOSS, "DELETE", "/datasets/" + failed, null));
        assertThat(as(ADMIN, "DELETE", "/datasets/" + failed, null).statusCode()).isEqualTo(204);
    }
}
