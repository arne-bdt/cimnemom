package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Master data without times: names, the rule for each change, the sequence of the versions, and reads. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0", "nmm.master-data-type=true"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MasterDataTest extends GridTestBase {

    private static final String JSON = "application/json";
    private static final String T3 = "2026-01-01T02:30:00Z";
    private static final String LATE = "2090-01-01T00:00:00Z";
    private static final String GRAPH = "cgmes:model:EQ:example.org_north";
    private static final String TIMED = GRAPH + ":20260101T003000Z";
    private static final String CORE = "http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0";
    private static final String TYPES = "{\"EQ\":\"structural\",\"DL\":\"structural\",\"TP\":\"structural\",\"SSH\":\"market-time-unit\"}";

    @BeforeEach
    void useMasterData() throws Exception {
        make("MASTER_DATA");
        confirm(TYPES);
    }

    private void make(String type) throws Exception {
        dataset = "d" + UUID.randomUUID();
        assertThat(send("PUT", "/datasets/" + dataset + (type == null ? "" : "?type=" + type), null).statusCode()).isEqualTo(201);
    }

    private void confirm(String types) throws Exception {
        assertThat(profiles(types).statusCode()).isEqualTo(201);
    }

    private HttpResponse<String> profiles(String types) throws Exception {
        return send("PUT", "/" + dataset + "/profile-types", "{\"profiles\":" + types + "}", "Content-Type", JSON);
    }

    private JsonNode get(String path) throws Exception {
        var response = send("GET", "/" + dataset + path, null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JsonMapper.shared().readTree(response.body());
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return send("POST", "/" + dataset + path, body, "Content-Type", JSON);
    }

    private JsonNode made(String path, String body) throws Exception {
        var response = post(path, body);
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return JsonMapper.shared().readTree(response.body());
    }

    private HttpResponse<String> sparql(String text) throws Exception {
        return send("POST", "/" + dataset + "/update", "PREFIX cim: <http://iec.ch/TC57/CIM100#> PREFIX md: <http://iec.ch/TC57/61970-552/ModelDescription/1#> " + text, "Content-Type", "application/sparql-update");
    }

    private HttpResponse<String> put(String graph, String turtle, String parameters) throws Exception {
        return send("PUT", "/" + dataset + "/data?graph=" + encode(graph) + parameters, "PREFIX cim: <http://iec.ch/TC57/CIM100#> PREFIX md: <http://iec.ch/TC57/61970-552/ModelDescription/1#> " + turtle, "Content-Type", TURTLE);
    }

    /** Add a new graph together with its description, as a program can do it. */
    private HttpResponse<String> described(String graph, String more) throws Exception {
        return sparql("INSERT DATA { GRAPH <" + graph + "> { <urn:uuid:" + id('9') + "> a cim:Substation } GRAPH <" + graph.replace("cgmes:model:", "cgmes:model-info:") + "> { <" + graph
                + "> a md:FullModel ; md:Model.modelingAuthoritySet '" + NORTH + "' " + more + "} }");
    }

    private static String eq(char id, String time, int version, String name, String... more) {
        return model(id(id), "CoreEquipment", NORTH, time, version, name).replace("</md:FullModel>", String.join("", more) + "</md:FullModel>");
    }

    private static String supersedes(char id) {
        return "<md:Model.Supersedes rdf:resource=\"urn:uuid:" + id(id) + "\"/>";
    }

    private static String diff(char id, char base, String time, int version, String old, String name) {
        return CimXmlTest.difference(id(id), id(base), old, name).replace("http://example.org/TestEquipment/1.0", CORE).replaceAll("(?s)\\s*<cim:Breaker rdf:ID=.*?</cim:Breaker>", "")
                .replace("<md:Model.Supersedes", (time == null ? "" : "<md:Model.scenarioTime>" + time + "</md:Model.scenarioTime>") + "<md:Model.version>" + version + "</md:Model.version><md:Model.Supersedes");
    }

    private HttpResponse<String> deliver(String parameters, String... documents) throws Exception {
        return load(zip(documents), "application/zip", parameters);
    }

    private JsonNode answer(String parameters, String... documents) throws Exception {
        var response = deliver(parameters, documents);
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return response.body().isEmpty() ? JsonMapper.shared().createObjectNode() : JsonMapper.shared().readTree(response.body());
    }

    private String names(String parameters) throws Exception {
        return query("SELECT ?n { GRAPH <" + GRAPH + "> { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?n } } ORDER BY ?n", parameters).replace("\n", " ").replaceFirst("^n ", "").trim();
    }

    private static void assertProblem(HttpResponse<String> response, String code, String... texts) {
        assertProblem(response, 400, code);
        assertThat(response.body()).contains(texts);
    }

    private static List<String> models(JsonNode answer, String list) {
        return answer.path(list).valueStream().map(item -> item.get("model").asString().replace("urn:uuid:", "").substring(0, 1)).toList();
    }

    // [utest->dsn~master-data-names~1]
    // [utest->dsn~context-interface~5]
    @Test
    void theNamesAndTheInformationContainNoTime() throws Exception {
        load(eq('e', T1, 1, "eq", "<md:Model.description>First</md:Model.description>"));
        load(diff('a', 'e', T2, 2, "eq", "eq2"));
        assertThat(names("")).isEqualTo("eq2");
        assertThat(sendToStore("/" + dataset + "/sparql?query=" + encode("SELECT DISTINCT ?g { GRAPH ?g { ?s ?p ?o } FILTER(CONTAINS(STR(?g), 'north')) } ORDER BY ?g"), "Accept", "text/csv").body().replace("\r\n", "\n"))
                .isEqualTo("g\ncgmes:model-info:EQ:example.org_north\n" + GRAPH + "\n");
        assertThat(query("SELECT * { GRAPH <cgmes:model-info:EQ:example.org_north> { <" + GRAPH + "> ?p ?o } FILTER(CONTAINS(STR(?p), 'scenarioTime')) }", "")).isEqualTo("p,o\n");
        var model = get("/models").valueStream().filter(item -> item.toString().contains(GRAPH)).findFirst().orElseThrow();
        assertThat(model.get("period").asBoolean()).isFalse();
        assertThat(model.path("scenarioTime").asString("")).isEmpty();
        // The register keeps the complete header of each version.
        assertThat(model.get("exchanged").valueStream().map(item -> item.get("scenarioTime").asString())).containsExactly(T2, T1);

        assertProblem(deliver("", eq('7', "yesterday", 3, "x")), "invalid", "yesterday");
        assertProblem(post("/context/copy?scenarioTime=" + encode(T1) + mas(NORTH), "{\"scenarioTime\":\"" + T2 + "\"}"), "invalid", "Use a project for a later date");
    }

    // [utest->dsn~context-interface~5]
    @Test
    void otherDatasetsKeepTheirTimes() throws Exception {
        for (var type : new String[] {null, "STUDY"}) {
            make(type);
            load(eq('e', T1, 1, "eq"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ));
            assertThat(query("ASK { GRAPH <" + TIMED + "> { ?s ?p ?o } }", "")).contains("true");
            assertThat(get("/models").toString()).contains("\"scenarioTime\":\"" + T1 + "\"");
            load(CimXmlTest.dataset(id('6'), "BD", "border"));
            assertThat(get("/models").toString()).contains("\"data\":\"cgmes:boundary:EQ:example.org_border:20260101T000000Z\"", "\"period\":true");
            assertThat(answer("later=reject", eq('7', LATE, 2, "late")).has("later")).isFalse();
            assertProblem(deliver("newest=" + encode("urn:uuid:" + id('8')), eq('8', T2, 1, "x")), "invalid", "only for master data");
            assertThat(described("cgmes:model:EQ:example.org_north:20300101T000000Z", "").statusCode()).isEqualTo(201);
        }
    }

    // [utest->dsn~master-data-rule~1]
    @Test
    void noChangeBringsATimeIntoMasterData() throws Exception {
        load(eq('e', T1, 1, "eq"));
        var triple = "<urn:uuid:" + id('9') + "> a cim:Substation ";
        for (var graph : List.of(TIMED, "cgmes:model-info:EQ:example.org_north:20260101T003000Z", "cgmes:boundary:EQ:example.org_border:20260101T003000Z", "cgmes:common:EQ:example.org_all:20260101T003000Z")) {
            assertProblem(sparql("INSERT DATA { GRAPH <" + graph + "> { " + triple + "} }"), "invalid", "Master data has no times", "or use a study");
            assertProblem(put(graph, triple + ".", ""), "invalid", "Master data has no times");
            assertProblem(send("POST", "/" + dataset + "/data?graph=" + encode(graph), "PREFIX cim: <http://iec.ch/TC57/CIM100#> " + triple + ".", "Content-Type", TURTLE), "invalid", "Master data has no times");
        }
        assertProblem(sparql("INSERT DATA { GRAPH <" + TIMED + "> { " + triple + "} }"), "invalid", "Use the name " + GRAPH + ",");
        assertProblem(sparql("INSERT DATA { GRAPH <cgmes:model-info:EQ:example.org_north> { <" + GRAPH + "> md:Model.scenarioTime '" + T1 + "' } }"), "invalid", "Delete the scenario time or the period");
        assertProblem(sparql("INSERT DATA { GRAPH <cgmes:model-info:EQ:example.org_north> { <" + GRAPH + "> <http://www.w3.org/ns/dcat#endDate> '" + T1 + "' } }"), "invalid", "Delete the scenario time or the period");
        // Usual changes and other graphs stay possible.
        assertThat(sparql("INSERT DATA { GRAPH <" + GRAPH + "> { " + triple + "} }").statusCode()).isEqualTo(201);
        assertThat(sparql("INSERT DATA { GRAPH <http://example.org/own:20260101T003000Z> { " + triple + "} }").statusCode()).isEqualTo(201);
    }

    // [utest->dsn~master-data-rule~1]
    // [utest->dsn~profile-types~3]
    @Test
    void onlyStructuralDataComesIntoMasterData() throws Exception {
        load(eq('e', T1, 1, "eq"));
        var ssh = model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ);
        assertProblem(deliver("", ssh), "wrong_type", "market-time-unit", "Use a study");
        assertProblem(deliver("", model(SV, "StateVariables", NORTH, T1, 1, "sv")), "wrong_type", "Nobody confirmed the type of the profile SV", "An administrator can confirm it");
        assertProblem(described("cgmes:model:SSH:example.org_north", ""), "wrong_type", "Use a study");
        assertProblem(profiles("{\"DL\":\"structural\"}"), "invalid", "The dataset contains data with the profile EQ");
        // The generic change of the types has the same rule.
        var types = send("GET", "/" + dataset + "/data?graph=" + encode("cgmes:profile-types"), null, "Accept", TURTLE).body();
        assertProblem(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:profile-types"), types.replace("\"structural\"", "\"schedule\""), "Content-Type", TURTLE), "wrong_type", "schedule");
        assertThat(send("DELETE", "/" + dataset + "/data?graph=" + encode("cgmes:profile-types"), null).statusCode()).isEqualTo(400);
        confirm("{\"EQ\":\"structural\",\"SSH\":\"structural\"}");
        load(ssh);
    }

    /** A change of the types on one side must not make the data of the other side incorrect. */
    // [utest->dsn~master-data-rule~1]
    @Test
    void aMergeExaminesTheTypesOfItsResult() throws Exception {
        load(eq('e', T1, 1, "eq"));
        assertThat(post("/version/branches", "{\"name\":\"types\"}").statusCode()).isEqualTo(201);
        assertThat(send("PUT", "/" + dataset + "/profile-types?branch=types", "{\"profiles\":{\"EQ\":\"structural\",\"TP\":\"market-time-unit\"}}", "Content-Type", JSON).statusCode()).isEqualTo(201);
        load(model(TP, "Topology", NORTH, T1, 1, "tp"));
        assertProblem(post("/version/merge", "{\"into\":\"main\",\"from\":\"types\"}"), "wrong_type", "market-time-unit");
        // A new graph with a time in its description only.
        assertProblem(described("cgmes:model:EQ:example.org_south", "; md:Model.scenarioTime '" + T1 + "' "), "invalid", "Delete the scenario time or the period");
        assertThat(described("cgmes:model:EQ:example.org_south", "").statusCode()).isEqualTo(201);
    }

    // [utest->dsn~master-data-names~1]
    @Test
    void aBoundaryWithAPeriodLosesItOnlyInTheDescription() throws Exception {
        load(CimXmlTest.dataset(id('6'), "BD", "border"));
        var info = sendToStore("/" + dataset + "/sparql?query=" + encode("SELECT ?s { GRAPH <cgmes:boundary-info:EQ:example.org_border> { ?s <http://www.w3.org/ns/dcat#startDate> ?t } }"), "Accept", "text/csv").body();
        // Only the received header still has it.
        assertThat(info).contains(id('6')).doesNotContain("cgmes:boundary");
        var boundary = get("/models").get(0);
        assertThat(boundary.get("data").get("data").asString()).isEqualTo("cgmes:boundary:EQ:example.org_border");
        assertThat(boundary.get("period").asBoolean()).isFalse();
        assertThat(boundary.get("exchanged").get(0).get("scenarioTime").asString()).isEqualTo("2026-01-01T00:00:00Z");
    }

    /** Data from before the type, or from a program that writes into the store, does not come into a branch again. */
    // [utest->dsn~master-data-rule~1]
    @Test
    void oldCommitsWithTimesStayOutsideTheBranches() throws Exception {
        make(null);
        assertThat(put("http://example.org/g", "<urn:uuid:" + id('9') + "> a cim:Substation .", "").statusCode()).isEqualTo(201);
        assertThat(post("/version/branches", "{\"name\":\"side\"}").statusCode()).isEqualTo(201);
        var timed = answer("branch=side", eq('e', T1, 1, "eq")).get("id").asString();
        assertThat(send("DELETE", "/" + dataset + "/version/branches/side", null).statusCode()).isBetween(200, 204);
        assertThat(send("PUT", "/datasets/" + dataset + "/type", "\"MASTER_DATA\"", "Content-Type", JSON).statusCode()).isEqualTo(204);
        confirm(TYPES);
        assertProblem(post("/version/branches", "{\"name\":\"old\",\"from\":\"" + timed + "\"}"), "invalid", timed, "is not correct master data", "Use the name " + GRAPH);
        assertProblem(post("/version/merge", "{\"into\":\"main\",\"from\":\"" + timed + "\"}"), "invalid", "Master data has no times");
        // The model is known, but its data has a time.
        var known = deliver("", eq('e', T1, 1, "eq"));
        assertProblem(known, 409, "model_conflict");
        assertThat(known.body()).contains("not master data");
        assertThat(answer("", eq('7', T1, 1, "eq")).has("notNewest")).isFalse();
        assertThat(post("/version/branches", "{\"name\":\"new\"}").statusCode()).isEqualTo(201);

        storeGraph(TIMED, "<urn:uuid:" + id('9') + "> a <http://iec.ch/TC57/CIM100#Substation> .");
        // A change of other data is possible, and also the deletion of the incorrect graph.
        assertThat(sparql("INSERT DATA { GRAPH <" + GRAPH + "> { <urn:uuid:" + id('8') + "> a cim:Substation } }").statusCode()).isEqualTo(201);
        assertThat(send("DELETE", "/" + dataset + "/data?graph=" + encode(TIMED), null).statusCode()).isBetween(200, 204);
    }

    // [utest->dsn~master-data-rule~1]
    @Test
    void aProjectAndARevertObeyTheRule() throws Exception {
        load(eq('e', T1, 1, "eq"));
        made("/projects", "{\"title\":\"Wind\",\"branch\":\"wind\",\"target\":\"2090-01-01\"}");
        assertProblem(put(TIMED, "<urn:uuid:" + id('9') + "> a cim:Substation .", "&branch=wind"), "invalid", "Master data has no times");
        assertThat(put(GRAPH, "<urn:uuid:" + id('9') + "> a cim:Substation ; cim:IdentifiedObject.name 'wind' .", "&branch=wind").statusCode()).isBetween(200, 201);
        assertThat(post("/version/merge", "{\"into\":\"main\",\"from\":\"wind\"}").statusCode()).isBetween(200, 201);
        assertThat(names("")).isEqualTo("wind");
        assertThat(post("/version/revert", "{\"commit\":\"" + get("/version/branches/main").get("commit").asString() + "\"}").statusCode()).isBetween(200, 201);
        assertThat(names("")).isEqualTo("eq");
    }

    // [utest->dsn~master-data-sequence~1]
    @Test
    void theLinkIsMoreImportantThanTheTimeAndTheTimeThanTheVersion() throws Exception {
        load(eq('1', T2, 5, "one"));
        // An earlier time without a link is not the newest version, also with a higher version.
        var old = answer("", eq('2', T1, 9, "two"));
        assertThat(models(old, "notNewest")).containsExactly("2");
        assertThat(old.get("notNewest").get(0).get("file").asString()).endsWith("0.xml");
        assertThat(old.get("notNewest").get(0).get("scenarioTime").asString()).isEqualTo(T1);
        assertThat(names("")).isEqualTo("one");
        // A later time replaces a higher version.
        assertThat(answer("", eq('3', T3, 1, "three")).has("notNewest")).isFalse();
        assertThat(names("")).isEqualTo("three");
        // The link is the most important rule, also through a chain.
        assertThat(models(answer("", eq('5', T1, 1, "five", supersedes('4')), eq('4', T1, 1, "four", supersedes('3'))), "notNewest")).containsExactly("4");
        assertThat(names("")).isEqualTo("five");
        // The same time: the version decides.
        assertThat(models(answer("", eq('6', T1, 0, "six")), "notNewest")).containsExactly("6");
        answer("", eq('7', T1, 2, "seven"));
        assertThat(names("")).isEqualTo("seven");
        // The same model again changes nothing.
        assertThat(deliver("", eq('7', T1, 2, "seven")).statusCode()).isEqualTo(204);
    }

    // [utest->dsn~master-data-sequence~1]
    @Test
    void anArchiveCanHaveEachSequence() throws Exception {
        var answer = answer("", eq('1', T3, 1, "three"), eq('2', T1, 9, "one"), eq('3', T2, 5, "two"));
        assertThat(models(answer, "notNewest")).containsExactly("2", "3");
        assertThat(names("")).isEqualTo("three");
        assertThat(get("/models").valueStream().filter(item -> item.toString().contains(GRAPH)).findFirst().orElseThrow().get("exchanged")).hasSize(3);
        // The older versions are commits beside the branch.
        assertThat(names("&commit=" + get("/models").valueStream().filter(item -> item.toString().contains(GRAPH)).findFirst().orElseThrow().get("exchanged").get(1).get("revision").asString())).isIn("one", "two");
        load(diff('5', '4', T3, 3, "a", "b"), eq('4', T3, 2, "a"));
        assertThat(names("")).isEqualTo("b");
        // A difference model without a time comes after its base.
        load(diff('6', '5', null, 4, "b", "c"));
        assertThat(names("")).isEqualTo("c");
    }

    // [utest->dsn~master-data-sequence~1]
    @Test
    void theUserSelectsTheNewestVersion() throws Exception {
        load(eq('1', T2, 2, "one"));
        var urn = "newest=" + encode("urn:uuid:");
        // Without a change of the branch, the answer has no commit in it.
        assertThat(models(answer("", eq('2', T1, 1, "two")), "notNewest")).containsExactly("2");
        assertThat(names("")).isEqualTo("one");
        var selected = answer(urn + id('2'), eq('2', T1, 1, "two"));
        assertThat(selected.has("notNewest")).isFalse();
        assertThat(names("")).isEqualTo("two");
        assertThat(deliver(urn + id('2'), eq('2', T1, 1, "two")).statusCode()).isEqualTo(204);
        // An unknown file, and in an archive.
        assertThat(models(answer(urn + id('3'), eq('3', T1, 0, "three"), eq('4', T3, 7, "four")), "notNewest")).containsExactly("4");
        assertThat(names("")).isEqualTo("three");
        assertProblem(deliver(urn + id('9'), eq('5', T3, 7, "five")), "invalid", "does not contain the model");
        assertProblem(deliver(urn + id('5') + "&" + urn + id('6'), eq('5', T3, 7, "five"), eq('6', T3, 8, "six")), "invalid", "Only one model");
        // Two differences of one model: without a selection, a change would be lost.
        load(eq('7', T3, 9, "base"));
        var both = new String[] {diff('8', '7', T3, 10, "base", "left"), diff('9', '7', T3, 11, "base", "right")};
        var lost = deliver("", both);
        assertThat(lost.statusCode()).as(lost.body()).isEqualTo(409);
        assertThat(lost.body()).contains("parameter newest");
        assertThat(models(answer(urn + id('8'), both), "notNewest")).containsExactly("9");
        assertThat(names("")).isEqualTo("left");
    }

    // [utest->dsn~master-data-sequence~1]
    @Test
    void anExportIsAlsoAnExchangedVersion() throws Exception {
        load(eq('1', T1, 1, "one"));
        assertThat(sparql("DELETE { GRAPH ?g { ?s cim:IdentifiedObject.name ?n } } INSERT { GRAPH ?g { ?s cim:IdentifiedObject.name 'hand' } } WHERE { VALUES ?g { <" + GRAPH + "> } GRAPH ?g { ?s cim:IdentifiedObject.name ?n } }").statusCode()).isEqualTo(201);
        var export = send("GET", "/" + dataset + "/cimxml?" + mas(NORTH).substring(1), null);
        assertThat(export.statusCode()).isEqualTo(200);
        assertThat(get("/models").valueStream().filter(item -> item.toString().contains(GRAPH)).findFirst().orElseThrow().get("exchanged").get(0).get("type").asString()).isEqualTo("EXPORT");
        // The export has the version 2, thus it is newer than this file with the time of the import.
        assertThat(models(answer("", eq('3', T1, 1, "three")), "notNewest")).containsExactly("3");
        assertThat(names("")).isEqualTo("hand");
        // An import overrides also changes by hand.
        answer("", eq('2', T2, 2, "two"));
        assertThat(names("")).isEqualTo("two");
    }

    // [utest->dsn~master-data-later-file~1]
    // [utest->dsn~import-problems~2]
    @Test
    void aFileForALaterDateGivesAWarning() throws Exception {
        load(eq('1', T1, 1, "one"));
        var late = eq('2', LATE, 2, "late");
        var refused = deliver("later=reject", late);
        assertProblem(refused, 409, "later_time");
        var problem = JsonMapper.shared().readTree(refused.body()).get("problems").get(0);
        assertThat(problem.get("scenarioTime").asString()).isEqualTo(LATE);
        assertThat(problem.get("file").asString()).endsWith("0.xml");
        assertThat(problem.get("message").asString()).contains("Import the file into a project");
        assertThat(names("")).isEqualTo("one");
        assertProblem(deliver("later=maybe", late), "invalid", "reject");
        // A project is the place for a later date.
        made("/projects", "{\"title\":\"Late\",\"branch\":\"late\",\"target\":\"2090-01-01\"}");
        assertThat(answer("later=reject&branch=late", late).has("later")).isFalse();
        assertThat(names("&branch=late")).isEqualTo("late");
        // Without the parameter, the import operates, and its answer contains the warning.
        assertThat(models(answer("", eq('3', LATE, 3, "now")), "later")).containsExactly("3");
        assertThat(names("")).isEqualTo("now");
        var inBackground = deliver("save=background", eq('4', LATE, 4, "background"), eq('5', T1, 9, "old"));
        assertThat(inBackground.statusCode()).as(inBackground.body()).isIn(201, 202);
        var answer = JsonMapper.shared().readTree(inBackground.body());
        assertThat(models(answer, "later")).containsExactly("4");
        assertThat(models(answer, "notNewest")).containsExactly("5");
        assertThat(answer.get("id").asString()).isNotEmpty();
    }

    // [utest->dsn~master-data-reads~1]
    @Test
    void dataWithoutATimeAppliesToEachTime() throws Exception {
        load(eq('e', T1, 1, "eq"), model(TP, "DiagramLayout", NORTH, T1, 1, "dl", EQ));
        load(eq('7', T2, 2, "eq2"));
        for (var time : List.of("2000-01-01T00:00:00Z", T1, T3, LATE)) {
            var parameters = "scenarioTime=" + encode(time) + mas(NORTH);
            assertThat(versions(context(parameters).get("models"))).containsExactly("DL 1", "EQ 2");
            assertThat(select("EQ", "&" + parameters).body()).contains("eq2");
        }
        assertThat(versions(context(mas(NORTH)).get("models"))).containsExactly("DL 1", "EQ 2");
    }

    // [utest->dsn~master-data-reads~1]
    @Test
    void aValidationHasOneResultWithoutATime() throws Exception {
        load(eq('e', T1, 1, "eq"));
        assertThat(put("cgmes:shapes:own", "@prefix sh: <http://www.w3.org/ns/shacl#> . <http://example.org/s> a sh:NodeShape ; sh:targetClass cim:Breaker ; sh:property [ sh:path cim:IdentifiedObject.name ; sh:minCount 1 ] .", "").statusCode()).isEqualTo(201);
        assertThat(send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"own\",\"shapes\":[\"own\"],\"disabled\":[]}]}", "Content-Type", JSON).statusCode()).isBetween(200, 201);
        var commit = answer("", eq('7', T2, 2, "eq2")).get("id").asString();
        var found = get("/validations?commit=" + commit);
        assertThat(found).hasSize(1);
        assertThat(found.get(0).path("scenarioTime").asString("")).isEmpty();
    }

    // [utest->dsn~master-data-reads~1]
    @Test
    void aCalculationNeedsAStudy() throws Exception {
        load(eq('e', T1, 1, "eq"));
        assertProblem(post("/calculations?mas=" + encode(NORTH), "{\"module\":\"test\",\"parameters\":{}}"), "invalid", "Make a study, and calculate there");
    }

    /** All results stay the same as for one model after the other. */
    // [utest->dsn~master-data-sequence~1]
    // [utest->dsn~import-differences~1]
    @Test
    void aLongArchiveGivesTheSameResultAsSingleFiles() throws Exception {
        var files = new String[12];
        for (int i = 0; i < files.length; i++) {
            files[i] = model(UUID.nameUUIDFromBytes(("m" + i).getBytes(StandardCharsets.UTF_8)).toString(), "CoreEquipment", NORTH, "2026-02-%02dT00:00:00Z".formatted(files.length - i), 1, "name" + i);
        }
        assertThat(answer("", files).get("notNewest")).hasSize(files.length - 1);
        assertThat(names("")).isEqualTo("name0");
        var exchanged = get("/models").valueStream().filter(item -> item.toString().contains(GRAPH)).findFirst().orElseThrow().get("exchanged");
        assertThat(exchanged).hasSize(files.length);
        for (var item : exchanged) {
            var day = Integer.parseInt(item.get("scenarioTime").asString().substring(8, 10));
            assertThat(names("&commit=" + item.get("revision").asString())).isEqualTo("name" + (files.length - day));
        }
    }
}
