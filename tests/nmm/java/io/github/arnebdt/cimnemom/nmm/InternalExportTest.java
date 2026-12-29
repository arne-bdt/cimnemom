package io.github.arnebdt.cimnemom.nmm;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Internal data does not leave a system without a login. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm", "nmm.internal-profiles=OP, DL",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class InternalExportTest extends GridTestBase {

    private static final String JSON = "application/json";
    private static final String HEADER = "Cimnemom-Left-Out-Internal";
    private static final String OP = id('6');
    private static final String STORED = "cgmes:model:OP:example.org_north:20260101T003000Z";
    private static final String VIEW = "/context/data?format=jsonld";
    private static final TestModule MODULE = new TestModule();

    @DynamicPropertySource
    static void module(DynamicPropertyRegistry registry) {
        registry.add("nmm.modules.test", MODULE::address);
    }

    /** The EQ needs the internal data. Usually, a client does not make such a link. */
    @BeforeEach
    void loadInternal() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq", OP), model(OP, "Operation", NORTH, T1, 1, "top secret", EQ),
                model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh 1", EQ), model(SV, "StateVariables", NORTH, T1, 1, "sv", SSH1));
    }

    private record Answer(HttpResponse<byte[]> response, String text) {

        String leftOut() {
            return response.headers().firstValue(HEADER).orElse(null);
        }
    }

    /** All files of an answer as one text. */
    private Answer export(String path) throws Exception {
        var response = client.send(request("GET", "/" + dataset + path, new byte[0]), HttpResponse.BodyHandlers.ofByteArray());
        var body = response.body();
        assertThat(response.statusCode()).as(new String(body, StandardCharsets.UTF_8)).isEqualTo(200);
        return new Answer(response, textOf(body));
    }

    private static void assertWithout(Answer answer) {
        assertThat(answer.text()).contains("eq").doesNotContain("top secret", OP, "Operation-EU", "cgmes:model:OP", "cgmes:header:OP");
        assertThat(answer.leftOut()).isEqualTo("OP");
    }

    private static void assertWith(Answer answer) {
        assertThat(answer.text()).contains("eq", "top secret");
        assertThat(answer.leftOut()).isNull();
    }

    // [utest->dsn~internal-profiles~1]
    // [utest->dsn~cimxml-interface~14]
    // [utest->dsn~model-export~5]
    @Test
    void anExportLeavesInternalDataOut() throws Exception {
        for (var path : new String[] {"/cimxml", "/cimxml?scenarioTime=" + T1, "/cimxml?scenarioTime=" + T1 + "&until=" + T2, "/cimxml?difference=true&receiver=other"}) {
            assertWithout(export(path));
        }
        var answer = export("/cimxml");
        // The number of the other models does not tell about the internal data.
        assertThat(answer.response().headers().firstValue("Cimnemom-Left-Out")).contains("0");
        for (var path : new String[] {"/cimxml?internal=OP", "/cimxml?scenarioTime=" + T1 + "&until=" + T2 + "&internal=OP"}) {
            assertWith(export(path));
        }
    }

    // [utest->dsn~cimxml-interface~14]
    @Test
    void theNameOfAGraphIsASelection() throws Exception {
        var one = export("/cimxml?graph=cgmes:model:OP");
        assertThat(one.text()).contains("top secret");
        assertThat(one.leftOut()).isNull();
        var other = export("/cimxml?graph=cgmes:model:EQ");
        assertThat(other.text()).contains("eq").doesNotContain("top secret", OP);
        assertThat(other.leftOut()).isNull();
    }

    // [utest->dsn~cimxml-interface~14]
    @Test
    void theSelectionMustBeCorrect() throws Exception {
        assertProblem(send("GET", "/" + dataset + "/cimxml?internal=EQ", null), 400, "invalid");
        assertProblem(send("GET", "/" + dataset + VIEW + "&internal=none", null), 400, "invalid");
        // An internal profile without data is not an error, and the answer does not tell it.
        assertThat(export("/cimxml?internal=OP&internal=DL").leftOut()).isNull();
        dataset = "d" + UUID.randomUUID();
        send("PUT", "/datasets/" + dataset, null);
        load(model(OP, "Operation", NORTH, T1, 1, "top secret"));
        for (var path : new String[] {"/cimxml", "/cimxml?scenarioTime=" + T1 + "&until=" + T2, VIEW}) {
            var only = send("GET", "/" + dataset + path, null);
            assertProblem(only, 404, "not_found");
            assertThat(only.body()).contains("internal", "OP");
        }
    }

    // [utest->dsn~view-export~2]
    @Test
    void aViewLeavesInternalDataOut() throws Exception {
        assertWithout(export(VIEW));
        assertWith(export(VIEW + "&internal=OP"));
        assertThat(export("/context/data?format=jelly").text()).contains("eq").doesNotContain("top secret", "cgmes:model:OP", OP);
    }

    // [utest->dsn~scenario-export~3]
    @Test
    void anArchiveLeavesInternalDataOut() throws Exception {
        var name = "scenario-" + UUID.randomUUID();
        var created = send("POST", "/" + dataset + "/scenarios", "{\"name\":\"" + name + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-02T00:00:00Z\"}", "Content-Type", JSON);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        dataset = name;
        // A scenario stays in the system. Thus it contains the internal data.
        assertThat(select("OP", mas(NORTH)).body()).contains("top secret");
        assertWithout(export("/scenario/cimxml"));
        assertWithout(export("/scenario/cimxml?difference=true"));
        assertWithout(export("/scenario/cimxml?difference=true&from=first"));
        assertWith(export("/scenario/cimxml?difference=true&from=first&internal=OP"));
        assertWith(export("/scenario/cimxml?internal=OP"));
        assertProblem(send("GET", "/" + dataset + "/scenario/cimxml?internal=x", null), 400, "invalid");
    }

    private HttpResponse<String> asModule(JsonNode run, String method, String path, String body, String type) throws Exception {
        return send(method, "/" + dataset + path + "?commit=" + run.get("commit").asString(), body, "Cimnemom-Calculation", run.get("key").asString(), "Content-Type", type);
    }

    private JsonNode start() throws Exception {
        MODULE.started.clear();
        var calculation = send("POST", "/" + dataset + "/calculations?scenarioTime=" + T1, "{\"module\":\"test\"}", "Content-Type", JSON);
        assertThat(calculation.statusCode()).as(calculation.body()).isBetween(200, 299);
        return MODULE.started.poll(5, TimeUnit.SECONDS);
    }

    /** The data and the versions from which a module makes its network. */
    private static String inputs(HttpResponse<String> context) {
        assertThat(context.statusCode()).as(context.body()).isEqualTo(200);
        return JsonMapper.shared().readTree(context.body()).get("models").valueStream().map(JsonNode::toString).sorted().collect(Collectors.joining("\n"));
    }

    // [utest->dsn~calculation-keys~4]
    // [utest->dsn~exact-dependencies~2]
    @Test
    void aModuleNeverGetsInternalData() throws Exception {
        var first = start();
        var before = inputs(asModule(first, "GET", "/context", null, JSON));
        // The report also does not tell that there is more data.
        assertThat(asModule(first, "GET", "/context", null, JSON).body()).contains("cgmes:model:EQ", "\"limited\":false").doesNotContain("cgmes:model:OP", ":OP:", OP, "without permission");
        var all = "SELECT * { GRAPH ?g { ?s ?p ?o } }";
        assertThat(asModule(first, "POST", "/sparql", all, "application/sparql-query").body()).contains("\"eq\"").doesNotContain("top secret", ":OP:", OP);
        for (var graph : new String[] {"cgmes:model:OP", "cgmes:header:OP", STORED}) {
            var named = asModule(first, "POST", "/sparql", "SELECT * { GRAPH <" + graph + "> { ?s ?p ?o } }", "application/sparql-query");
            assertThat(named.body()).as(graph).doesNotContain("top secret", OP);
        }
        // The user still sees all.
        assertThat(send("POST", "/" + dataset + "/sparql", all, "Content-Type", "application/sparql-query").body()).contains("top secret");

        var changed = send("POST", "/" + dataset + "/update", "DELETE DATA { GRAPH <" + STORED + "> { <urn:x> <urn:y> 1 } } ; "
                + "INSERT DATA { GRAPH <" + STORED + "> { <urn:uuid:" + UUID.randomUUID() + "> <http://iec.ch/TC57/CIM100#IdentifiedObject.name> \"more\" } }",
                "Content-Type", "application/sparql-update");
        assertThat(changed.statusCode()).as(changed.body()).isEqualTo(201);
        var second = start();
        assertThat(second.get("commit").asString()).isNotEqualTo(first.get("commit").asString());
        assertThat(inputs(asModule(second, "GET", "/context", null, JSON))).isEqualTo(before);
        var changes = send("GET", "/" + dataset + "/version/changes?since=" + first.get("commit").asString() + "&commit=" + second.get("commit").asString(), null, "Cimnemom-Calculation", second.get("key").asString());
        assertThat(changes.statusCode()).as(changes.body()).isEqualTo(200);
        assertThat(changes.body()).doesNotContain("more", ":OP:");
        // The result did not become old.
        assertThat(send("GET", "/" + dataset + "/models", null).body()).doesNotContain("\"outdated\":true");
    }

    // [utest->dsn~calculation-keys~4]
    @Test
    void internalDataDoesNotSelectTheDataOfAModule() throws Exception {
        load(model(id('7'), "Operation", NORTH, T2, 1, "top secret later"));
        // For a user, there are two scenario times now.
        assertProblem(send("GET", "/" + dataset + "/context", null), 400, "invalid");
        MODULE.started.clear();
        var calculation = send("POST", "/" + dataset + "/calculations", "{\"module\":\"test\"}", "Content-Type", JSON);
        assertThat(calculation.statusCode()).as(calculation.body()).isBetween(200, 299);
        var run = MODULE.started.poll(5, TimeUnit.SECONDS);
        assertThat(inputs(asModule(run, "GET", "/context", null, JSON))).contains("cgmes:model:SSH").doesNotContain("cgmes:model:OP");
    }

    // [utest->dsn~session-interface~2]
    @Test
    void theSessionTellsTheInternalProfiles() throws Exception {
        assertThat(send("GET", "/session", null).body()).contains("\"internalProfiles\":[\"DL\",\"OP\"]");
    }

    // [utest->dsn~time-copy~3]
    @Test
    void withoutALoginACopyIsComplete() throws Exception {
        var copy = send("POST", "/" + dataset + "/context/copy?scenarioTime=" + T1, "{\"scenarioTime\":\"" + T2 + "\"}", "Content-Type", JSON);
        assertThat(copy.statusCode()).as(copy.body()).isEqualTo(201);
        assertThat(copy.headers().firstValue(HEADER)).isEmpty();
        assertThat(select("OP", "&scenarioTime=" + T2).body()).contains("top secret");
    }
}
