package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.nmm.StoreProxy.Traffic;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The save of calculated results: the service sends the names of the new graphs, and not their statements. */
// [utest->dsn~graph-references~2]
class SaveReferencesTest extends PermissionTestBase {

    private static final String REFERENCES = "SPARQL-VC-References";
    private static final String CHANGES = "application/vnd.cimnemom.changes";
    private static ConfigurableApplicationContext own;
    private static StoreProxy proxy;

    @DynamicPropertySource
    static void store(DynamicPropertyRegistry registry) throws IOException {
        // Each test model is smaller than the graphs that usually have references. The information about a model is even smaller.
        own = startStore("--store.temporary-data.min-statements=1");
        proxy = new StoreProxy(() -> portOf(own));
        set("nmm.store-url", proxy::address);
    }

    @BeforeEach
    void listen() {
        proxy.traffic = new CopyOnWriteArrayList<>();
    }

    private String temporaryBranch(String user) throws Exception {
        return json(as(user, "POST", "/" + dataset + "/version/branches", "{\"temporary\":true}", "Content-Type", JSON)).get("name").asString();
    }

    private String result(String branch) throws Exception {
        token = BOSS;
        var response = load(zip(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "top secret", EQ)), "application/zip", "branch=" + branch);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return branch;
    }

    private void loadEquipment() throws Exception {
        token = BOSS;
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
    }

    private static List<Traffic> sent(String part) {
        return proxy.traffic.stream().filter(item -> item.request().contains(part)).toList();
    }

    private static String start(byte[] body) {
        return new String(body, 0, 4, StandardCharsets.US_ASCII);
    }

    @Test
    void theSaveOfAResultSendsNoStatements() throws Exception {
        loadEquipment();
        var branch = result(temporaryBranch(BOSS));
        proxy.traffic.clear();
        assertThat(json(merge(BOSS, branch, "main")).get("result").asString()).isEqualTo("NEW_COMMIT");
        var trial = sent("/version/merge");
        assertThat(trial).hasSize(1);
        assertThat(start(trial.getFirst().answer())).isEqualTo("CNC3");
        var commit = sent("/version/commits?branch=main");
        assertThat(commit).hasSize(1);
        assertThat(start(commit.getFirst().body())).isEqualTo("CNC3");
        // Only the information about the model has statements, because it gets a new revision.
        assertThat(proxy.traffic.stream().map(Traffic::request).filter(request -> request.contains("/data?")).toList()).noneMatch(request -> request.contains(encode(SECRET)));
        assertThat(select("SSH", mas(NORTH)).body()).contains("top secret");
        assertThat(versions(context(mas(NORTH)).get("models"))).containsExactly("EQ 1", "SSH 1");
    }

    /** A model with more statements than each small graph, whose values come from one calculation. */
    private static String large(int version, String values) {
        var objects = new StringBuilder();
        for (int i = 0; i < 700; i++) {
            objects.append("<cim:Line rdf:ID=\"_").append(new UUID(7, i)).append("\"><cim:IdentifiedObject.name>").append(values).append(' ').append(i).append("</cim:IdentifiedObject.name></cim:Line>");
        }
        return model(version == 1 ? SSH1 : SSH2, "SteadyStateHypothesis", NORTH, T1, version, values, EQ).replace("</rdf:RDF>", objects + "</rdf:RDF>");
    }

    /** The second calculation of the same time. */
    // [utest->dsn~replaced-graphs~1]
    @Test
    void theSaveOfNewResultsForSavedOnesSendsNoStatements() throws Exception {
        loadEquipment();
        token = BOSS;
        load(large(1, "first"));
        assertThat(branch(BOSS, "old").statusCode()).isEqualTo(201);
        var branch = temporaryBranch(BOSS);
        var response = load(zip(large(2, "top secret")), "application/zip", "branch=" + branch);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        var from = json(as(BOSS, "GET", "/" + dataset + "/version/branches/" + branch, null)).get("commit").asString();
        assertDenied(merge(ANNA, branch, "main"));
        proxy.traffic.clear();
        var merged = json(merge(BOSS, branch, "main"));
        assertThat(merged.get("commit").get("additions").asInt()).isGreaterThan(700);
        assertThat(sent("/version/merge").getFirst().answer()).hasSizeLessThan(3000);
        var commit = sent("/version/commits?branch=main").getFirst().body();
        assertThat(commit).hasSizeLessThan(3000);
        assertThat(start(commit)).isEqualTo("CNC3");
        assertThat(proxy.traffic.stream().map(Traffic::request).filter(request -> request.contains("/data?")).toList()).noneMatch(request -> request.contains(encode(SECRET)));
        assertThat(select("SSH", mas(NORTH)).body()).contains("top secret 699").doesNotContain("first");
        assertThat(versions(context(mas(NORTH)).get("models"))).containsExactly("EQ 1", "SSH 2");

        // A difference model between the two versions contains the real statements.
        var difference = as(BOSS, "GET", "/" + dataset + "/cimxml?graph=cgmes:model:SSH&difference=true&base=urn:uuid:" + SSH1, null);
        assertThat(difference.statusCode()).as(difference.body()).isEqualTo(200);
        assertThat(difference.body()).contains("DifferenceModel", "first 699", "top secret 699");

        // A user cannot send the same reference.
        var used = client.send(request("POST", "/" + dataset + "/version/commits?branch=old&merged=" + from, commit, "Content-Type", CHANGES, REFERENCES, "all"), HttpResponse.BodyHandlers.ofString());
        assertProblem(used, 400, "invalid");
        // The undo brings the first results back.
        json(as(BOSS, "POST", "/" + dataset + "/version/revert", "{\"commit\":\"" + merged.get("commit").get("id").asString() + "\"}", "Content-Type", JSON));
        assertThat(select("SSH", mas(NORTH)).body()).contains("first 699").doesNotContain("top secret");
        assertThat(versions(context(mas(NORTH)).get("models"))).containsExactly("EQ 1", "SSH 1");
    }

    @Test
    void aReferenceGivesNoMorePermissions() throws Exception {
        loadEquipment();
        assertThat(branch(BOSS, "work").statusCode()).isEqualTo(201);
        var branch = result(temporaryBranch(BOSS));
        assertDenied(merge(ANNA, branch, "work"));
        assertThat(as(BOSS, "GET", "/" + dataset + "/models?branch=work", null).body()).doesNotContain("SSH");
        assertThat(json(merge(BOSS, branch, "work")).get("result").asString()).isEqualTo("NEW_COMMIT");
    }

    /** The header of a user never comes to the store. Thus a user cannot select a graph with its name and its size. */
    @Test
    void aUserCannotUseReferences() throws Exception {
        loadEquipment();
        var branch = result(temporaryBranch(BOSS));
        var from = json(as(BOSS, "GET", "/" + dataset + "/version/branches/" + branch, null)).get("commit").asString();
        proxy.traffic.clear();
        json(merge(BOSS, branch, "main"));
        var body = sent("/version/commits?branch=main").getFirst().body();
        assertThat(branch(BOSS, "work").statusCode()).isEqualTo(201);
        for (var user : List.of(ANNA, BOSS)) {
            token = user;
            var response = client.send(request("POST", "/" + dataset + "/version/commits?branch=work&merged=" + from, body, "Content-Type", CHANGES, REFERENCES, "true"),
                    HttpResponse.BodyHandlers.ofString());
            assertProblem(response, 400, "invalid");
            assertThat(response.body()).contains("Only the merge of a service");
        }
        token = BOSS;
        var trial = client.send(request("POST", "/" + dataset + "/version/merge?trial=true", ("{\"into\":\"work\",\"from\":\"" + branch + "\"}").getBytes(StandardCharsets.UTF_8),
                "Content-Type", JSON, REFERENCES, "true"), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(trial.statusCode()).isEqualTo(400);
        assertThat(new String(trial.body(), StandardCharsets.UTF_8)).contains("does not support the parameter trial");
    }
}
