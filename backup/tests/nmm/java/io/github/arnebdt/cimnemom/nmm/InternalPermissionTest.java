package io.github.arnebdt.cimnemom.nmm;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** An entry for all profiles permits to read internal data, but not to change it. */
class InternalPermissionTest extends PermissionTestBase {

    private static final String HEADER = "Cimnemom-Left-Out-Internal";
    private static final String OP = id('6');
    private static final String INTERNAL = "cgmes:model:OP:example.org_north";
    private static final String SPARQL = "application/sparql-query";
    private static final String ALL_DATA = "SELECT * { GRAPH ?g { ?s ?p ?o } }";
    private static final TestModule MODULE = new TestModule();
    /** Only the boss has an entry with the name of the profile. */
    private static final String ENTRIES = entries(entry("user:boss", "*", "*", ALL, true), entry("user:boss", "*", "OP", ALL, true), entry("user:anna", "*", "*", ALL, false),
            entry("user:max", "*", "*", ALL, true), entry("user:rita", "*", "EQ", "[\"READ\"]", false), entry("user:admin", "*", "*", ALL, true));

    @DynamicPropertySource
    static void internal(DynamicPropertyRegistry registry) {
        registry.add("nmm.internal-profiles", () -> "OP");
        registry.add("nmm.modules.test", MODULE::address);
    }

    @BeforeEach
    void loadInternal() throws Exception {
        grant(ENTRIES);
        token = BOSS;
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(OP, "Operation", NORTH, T1, 1, "top secret", EQ));
    }

    /** Only a study has times and calculations. */
    private void useStudy() throws Exception {
        token = ADMIN;
        make("STUDY");
        loadInternal();
    }

    // [utest->dsn~grants~6]
    @Test
    void aChangeNeedsAPermissionThatNamesTheProfile() throws Exception {
        assertThat(branch(ANNA, "work").statusCode()).isEqualTo(201);
        assertThat(as(ANNA, "POST", "/" + dataset + "/sparql", ALL_DATA, "Content-Type", SPARQL).body()).contains("top secret");
        assertThat(update(ANNA, "work", insert(OPEN, UUID.randomUUID().toString())).statusCode()).isEqualTo(201);
        var denied = update(ANNA, "work", insert(INTERNAL, UUID.randomUUID().toString()));
        assertDenied(denied);
        assertThat(denied.body()).contains("The profile OP is internal", "names this profile");
        var graph = as(ANNA, "PUT", "/" + dataset + "/data?branch=work&graph=" + encode(INTERNAL), "<urn:a> <urn:b> 1 .", "Content-Type", TURTLE);
        assertDenied(graph);
        var file = as(ANNA, "POST", "/" + dataset + "/cimxml?branch=work", model(id('7'), "Operation", NORTH, T1, 2, "new", EQ), "Content-Type", "application/xml");
        assertDenied(file);
        // The administrator gives the permission. No permission for the data is necessary for this.
        grant(ENTRIES.replace("{\"grants\":[", "{\"grants\":[" + entry("user:anna", "*", "OP", ALL, false) + ","));
        assertThat(update(ANNA, "work", insert(INTERNAL, UUID.randomUUID().toString())).statusCode()).isEqualTo(201);
        assertDenied(update(ANNA, "main", insert(INTERNAL, UUID.randomUUID().toString())));
    }

    // [utest->dsn~grants~6]
    @Test
    void aUserWithoutTheRightToReadGetsNoHint() throws Exception {
        assertThat(as(READER, "POST", "/" + dataset + "/sparql", ALL_DATA, "Content-Type", SPARQL).body()).contains("\"eq\"").doesNotContain("top secret");
        var export = export(READER, "/cimxml");
        assertThat(export.headers().firstValue(HEADER)).isEmpty();
        assertThat(textOf(export.body())).contains("eq").doesNotContain("top secret", "Operation");
        for (var path : List.of("/cimxml?internal=OP", "/context/data?format=jelly&internal=OP")) {
            assertDenied(as(READER, "GET", "/" + dataset + path, null));
        }
        // The right to read is sufficient for an export that names the profile.
        var other = export(ANNA, "/cimxml");
        assertThat(other.headers().firstValue(HEADER)).contains("OP");
        assertThat(textOf(other.body())).contains("eq").doesNotContain("top secret");
        assertThat(textOf(export(ANNA, "/cimxml?internal=OP").body())).contains("top secret");
    }

    private HttpResponse<byte[]> export(String user, String path) throws Exception {
        token = user;
        var response = client.send(request("GET", "/" + dataset + path, new byte[0]), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        return response;
    }

    // [utest->dsn~own-approval~2]
    @Test
    void theApprovalOfOwnChangesAlsoNamesTheProfile() throws Exception {
        var denied = update(MANAGER, "main", insert(INTERNAL, UUID.randomUUID().toString()));
        assertDenied(denied);
        assertThat(update(MANAGER, "main", insert(OPEN, UUID.randomUUID().toString())).statusCode()).isEqualTo(201);
        // A new protected branch contains all data.
        var release = branch(MANAGER, "release");
        assertDenied(release);
        assertThat(release.body()).contains("internal profile", "OP");
        assertThat(branch(BOSS, "release").statusCode()).isEqualTo(201);
    }

    // [utest->dsn~time-copy~3]
    @Test
    void aCopyForADifferentTimeLeavesDataWithoutPermissionOut() throws Exception {
        useStudy();
        assertThat(branch(ANNA, "future").statusCode()).isEqualTo(201);
        var path = "/" + dataset + "/context/copy?branch=future&scenarioTime=" + T1;
        var copy = as(ANNA, "POST", path, "{\"scenarioTime\":\"" + T2 + "\"}", "Content-Type", JSON);
        assertThat(copy.statusCode()).as(copy.body()).isEqualTo(201);
        assertThat(copy.headers().firstValue(HEADER)).contains("OP");
        var models = as(BOSS, "GET", "/" + dataset + "/models?branch=future", null).body();
        assertThat(models).contains("cgmes:model:EQ:example.org_north:20260101T013000Z").doesNotContain("cgmes:model:OP:example.org_north:20260101T013000Z");
        var complete = as(BOSS, "POST", path, "{\"scenarioTime\":\"2026-01-01T02:30:00Z\"}", "Content-Type", JSON);
        assertThat(complete.statusCode()).as(complete.body()).isEqualTo(201);
        assertThat(complete.headers().firstValue(HEADER)).isEmpty();
    }

    // [utest->dsn~calculation-keys~5]
    @Test
    void aModuleGetsLessThanItsUser() throws Exception {
        useStudy();
        MODULE.started.clear();
        json(as(BOSS, "POST", "/" + dataset + "/calculations?scenarioTime=" + T1, "{\"module\":\"test\"}", "Content-Type", JSON));
        var run = MODULE.started.poll(5, TimeUnit.SECONDS);
        token = null;
        var headers = new String[] {"Cimnemom-Calculation", run.get("key").asString(), "Content-Type", SPARQL};
        var commit = "?commit=" + run.get("commit").asString();
        assertThat(send("POST", "/" + dataset + "/sparql" + commit, ALL_DATA, headers).body()).contains("\"eq\"").doesNotContain("top secret");
        assertThat(send("GET", "/" + dataset + "/context" + commit, null, headers).body()).contains("cgmes:model:EQ").doesNotContain(":OP");
        // The module also cannot write internal data into its branch.
        var written = send("POST", "/" + dataset + "/cimxml?branch=" + run.get("branch").asString(), model(id('8'), "Operation", NORTH, T1, 2, "new", EQ),
                "Cimnemom-Calculation", run.get("key").asString(), "Content-Type", "application/xml");
        assertDenied(written);
    }
}
