package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Master data without times: exports, files with the wrong type, and projects. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MasterDataExchangeTest extends MasterDataTestBase {

    /** The long form of the test for the merge has large files. */
    @DynamicPropertySource
    static void limits(DynamicPropertyRegistry registry) {
        set("nmm.max-import-size", () -> "200MB");
    }

    private static final String PLANNED = "2031-01-01T00:00:00Z";
    private static final String NEXT = "2028-01-01T00:00:00Z";
    private static final String WIND = "<urn:uuid:aaaaaaaa-0000-4000-8000-000000000001>";

    /** One exported file. */
    private record File(String name, String text) {

        String value(String property) {
            var found = Pattern.compile("<(?:md:Model\\.|dcat:|dcterms:|prov:)" + property + "(?: rdf:resource=\"([^\"]*)\"/>|[^>]*>([^<]*)<)").matcher(text);
            return !found.find() ? null : found.group(1) != null ? found.group(1) : found.group(2);
        }

        String model() {
            return text.replaceAll("(?s)^.*?(?:Model|Dataset) rdf:about=\"([^\"]*).*$", "$1");
        }
    }

    private List<File> export(String parameters) throws Exception {
        var response = client.send(request("GET", "/" + dataset + "/cimxml?" + parameters, new byte[0]), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).as(new String(response.body(), StandardCharsets.UTF_8)).isEqualTo(200);
        var files = new ArrayList<File>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(response.body()))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                files.add(new File(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8)));
            }
        }
        return files;
    }

    private File exportOne(String parameters) throws Exception {
        var files = export(parameters);
        assertThat(files).hasSize(1);
        return files.getFirst();
    }

    private HttpResponse<String> insert(String branch, String statements) throws Exception {
        return send("POST", "/" + dataset + "/update?branch=" + branch, "PREFIX cim: <http://iec.ch/TC57/CIM100#> INSERT DATA { GRAPH <" + GRAPH + "> { " + statements + " } }",
                "Content-Type", "application/sparql-update");
    }

    private HttpResponse<String> change(String branch, String object, String property, String value) throws Exception {
        return send("POST", "/" + dataset + "/update?branch=" + branch, "PREFIX cim: <http://iec.ch/TC57/CIM100#> DELETE { GRAPH <" + GRAPH + "> { " + object + " cim:" + property + " ?o } } INSERT { GRAPH <"
                + GRAPH + "> { " + object + " cim:" + property + " " + value + " } } WHERE { GRAPH <" + GRAPH + "> { " + object + " cim:" + property + " ?o } }", "Content-Type", "application/sparql-update");
    }

    private JsonNode project(String name) throws Exception {
        return made("/projects", "{\"title\":\"" + name + "\",\"branch\":\"" + name + "\",\"target\":\"2031-01-01\"}");
    }

    private String head(String branch) throws Exception {
        return get("/version/branches/" + branch).get("commit").asString();
    }

    private void agree(JsonNode project, String branch) throws Exception {
        made("/projects/" + project.get("id").asString(), "{\"status\":\"AGREED\",\"commit\":\"" + head(branch) + "\"}");
    }

    private HttpResponse<String> merge(String from) throws Exception {
        return post("/version/merge", "{\"into\":\"main\",\"from\":\"" + from + "\"}");
    }

    private void merged(String from) throws Exception {
        var response = merge(from);
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 201);
    }

    private String values(String property, String branch) throws Exception {
        return query("SELECT ?v { GRAPH <" + GRAPH + "> { ?s <http://iec.ch/TC57/CIM100#" + property + "> ?v } } ORDER BY ?v", "&branch=" + branch).replace("\n", " ").replaceFirst("^v ", "").trim();
    }

    private String imported() throws Exception {
        return sendToStore("/" + dataset + "/sparql?query=" + encode("SELECT ?m { GRAPH <cgmes:model-info:EQ:example.org_north> { <" + GRAPH + "> ?p ?m FILTER(STRENDS(STR(?p), 'importedModel')) } }"),
                "Accept", "text/csv").body();
    }

    /** From the first delivery until a different system has the result. */
    // [utest->dsn~master-data-export~3]
    // [utest->dsn~master-data-projects~3]
    // [utest->dsn~master-data-sequence~3]
    @Test
    void theCompleteWayOfMasterData() throws Exception {
        load(eq('1', T1, 1, "one"));
        rename("hand");
        // A new delivery replaces also the change by hand.
        load(eq('2', T2, 2, "two"));
        assertThat(names("")).isEqualTo("two");

        // A planning tool sends a complete model for the year of the project.
        var wind = project("wind");
        answer("branch=wind", eq('3', PLANNED, 3, "two").replace("</rdf:RDF>", "<cim:Substation rdf:ID=\"_aaaaaaaa-0000-4000-8000-000000000001\">"
                + "<cim:IdentifiedObject.name>Wind</cim:IdentifiedObject.name></cim:Substation></rdf:RDF>"));
        assertThat(names("&branch=wind")).isEqualTo("Wind two");
        rename("two b");
        agree(wind, "wind");
        var grid = made("/projects/grid", "{\"date\":\"2031-06-01\"}").get("branch").asString();
        assertThat(names("&branch=" + grid)).isEqualTo("Wind two b");
        assertThat(names("")).isEqualTo("two b");
        merged("wind");
        assertThat(names("")).isEqualTo("Wind two b");

        var file = exportOne("");
        assertThat(file.value("Supersedes")).isEqualTo("urn:uuid:" + id('2'));
        // The version 3 belongs to the planned model.
        assertThat(file.value("version")).isEqualTo("4");
        assertThat(Instant.parse(file.value("scenarioTime"))).isBetween(Instant.parse("2026-06-01T00:00:00Z"), Instant.now());
        assertThat(exportOne("")).isEqualTo(file);

        // The next delivery comes after the export, and long before the year of the project.
        assertThat(answer("", eq('5', NEXT, 1, "next")).has("notNewest")).isFalse();
        assertThat(names("")).isEqualTo("next");

        make("MASTER_DATA");
        load(file.text());
        assertThat(names("")).isEqualTo("Wind two b");
        assertThat(exportOne("")).isEqualTo(file);
    }

    // [utest->dsn~master-data-export~3]
    // [utest->dsn~export-file-names~2]
    @Test
    void theTimeOfAUserDoesNotChangeTheUsualHeader() throws Exception {
        load(eq('1', LATE, 1, "one"));
        // The received header.
        var received = exportOne("");
        assertThat(received.model()).isEqualTo("urn:uuid:" + id('1'));
        assertThat(received.name()).isEqualTo("20900101T000000Z_example.org_north_EQ_001.xml");
        rename("hand");
        var first = exportOne("");
        // The time is not before the time of the previous version. Otherwise, a receiver would not use it.
        assertThat(first.value("scenarioTime")).isEqualTo(LATE);
        assertThat(first.value("Supersedes")).isEqualTo(received.model());
        var wanted = exportOne("scenarioTime=" + encode(T2));
        assertThat(wanted.value("scenarioTime")).isEqualTo(T2);
        assertThat(wanted.name()).startsWith("20260101T013000Z_");
        assertThat(wanted.model()).isNotEqualTo(first.model());
        assertThat(exportOne("scenarioTime=" + encode(T2))).isEqualTo(wanted);
        assertThat(exportOne("")).isEqualTo(first);
        assertThat(Instant.parse(first.value("created"))).isAfter(Instant.now().minusSeconds(600));
        assertProblem(send("GET", "/" + dataset + "/cimxml?scenarioTime=" + encode(T1) + "&until=" + encode(T2), null), "invalid", "export a period from a study");
    }

    // [utest->dsn~master-data-export~3]
    @Test
    void aChainOfDifferenceModelsGoesIntoADifferentSystem() throws Exception {
        load(eq('1', T1, 1, "one"));
        var full = exportOne("");
        rename("two");
        var second = exportOne("difference=true");
        rename("three");
        var third = exportOne("difference=true");
        assertThat(List.of(second.text(), third.text())).allMatch(text -> text.contains("dm:DifferenceModel"));
        assertThat(second.value("scenarioTime")).isNotNull();
        assertThat(third.value("Supersedes")).isEqualTo(second.model().replace("Difference", ""));
        make("MASTER_DATA");
        load(full.text());
        // The sequence of the files is not important.
        load(third.text(), second.text());
        assertThat(names("")).isEqualTo("three");
    }

    // [utest->dsn~master-data-export~3]
    @Test
    void aBoundaryKeepsItsHeader() throws Exception {
        load(CimXmlTest.dataset(id('6'), "BD", "border"), eq('1', T1, 1, "one"));
        var files = export("scenarioTime=" + encode(T2));
        var border = files.stream().filter(file -> file.name().contains("boundary")).findFirst().orElseThrow();
        assertThat(border.model()).isEqualTo("urn:uuid:" + id('6'));
        assertThat(border.name()).startsWith("20260101T000000Z_");
        assertThat(files.stream().filter(file -> file != border).findFirst().orElseThrow().value("scenarioTime")).isEqualTo(T2);
    }

    // [utest->dsn~master-data-wrong-files~5]
    // [utest->dsn~import-problems~3]
    @Test
    void operatingDataIsAnErrorOrItIsOmitted() throws Exception {
        var ssh = model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ);
        var tp = model(TP, "Topology", NORTH, T1, 1, "tp", SSH1);
        var before = head("main");
        var refused = deliver("", eq('e', T1, 1, "eq"), ssh, tp);
        assertProblem(refused, "wrong_type", "2 of 3 models have a problem", "Use a study");
        var error = JsonMapper.shared().readTree(refused.body());
        assertThat(error.get("problems").valueStream().map(item -> item.get("file").asString())).containsExactly("folder/1.xml", "folder/2.xml");
        assertThat(error.get("profiles").toString()).isEqualTo("[" + profile("EQ", "structural", 1, T1, T1) + "," + profile("SSH", "market-time-unit", 1, T1, T1) + "," + profile("TP", "market-time-unit", 1, T1, T1) + "]");
        // The times of all files are necessary for the period of a study.
        var hours = deliver("", model(SSH1, "SteadyStateHypothesis", NORTH, T2, 1, "b", EQ), model(id('8'), "SteadyStateHypothesis", NORTH, T1, 1, "a", EQ));
        assertThat(JsonMapper.shared().readTree(hours.body()).get("profiles").toString()).isEqualTo("[" + profile("SSH", "market-time-unit", 2, T1, T2) + "]");
        assertThat(head("main")).isEqualTo(before);
        // A client can send each file in its own request. Then a request without a structural file changes nothing, and the next file can follow.
        var only = deliver("omit=operating", ssh, tp);
        assertThat(only.statusCode()).as(only.body()).isEqualTo(200);
        assertThat(models(JsonMapper.shared().readTree(only.body()), "omitted")).hasSize(2);
        assertThat(head("main")).isEqualTo(before);
        assertThat(get("/cimxml/log").get(0).get("result").asString()).isEqualTo("NO_CHANGE");
        assertProblem(deliver("omit=all", ssh), "invalid", "operating");

        var answer = answer("omit=operating", eq('e', T1, 1, "eq"), ssh, tp);
        assertThat(answer.get("omitted").toString()).isEqualTo("[{\"file\":\"folder/1.xml\",\"model\":\"urn:uuid:" + SSH1 + "\",\"profile\":\"SSH\",\"type\":\"market-time-unit\",\"scenarioTime\":\"" + T1 + "\"},"
                + "{\"file\":\"folder/2.xml\",\"model\":\"urn:uuid:" + TP + "\",\"profile\":\"TP\",\"type\":\"market-time-unit\",\"scenarioTime\":\"" + T1 + "\"}]");
        assertThat(names("")).isEqualTo("eq");
        var entry = get("/cimxml/log").get(0);
        assertThat(entry.get("detail").asString()).contains("folder/1.xml (SSH), folder/2.xml (TP)");
        assertThat(entry.get("models").toString()).contains(EQ).doesNotContain(SSH1, TP);
        // Also without a change, the user must know that a file is not in the dataset.
        var again = deliver("omit=operating", eq('e', T1, 1, "eq"), ssh);
        assertThat(again.statusCode()).isEqualTo(200);
        assertThat(again.body()).contains("omitted").doesNotContain("parents");
        // Only structural data is the usual case.
        assertThat(answer("omit=operating", eq('7', T2, 2, "eq 2")).has("omitted")).isFalse();
    }

    private static String profile(String name, String type, int files, String first, String last) {
        return "{\"profile\":\"%s\",\"type\":\"%s\",\"files\":%d,\"firstTime\":\"%s\",\"lastTime\":\"%s\"}".formatted(name, type, files, first, last);
    }

    // [utest->dsn~master-data-wrong-files~5]
    @Test
    void aDifferenceModelHasTheTypeOfItsBase() throws Exception {
        load(eq('1', T1, 1, "one"));
        var withoutProfile = diff('2', '1', T2, 2, "one", "two").replaceAll("<md:Model.profile>.*?</md:Model.profile>", "");
        // Nobody knows the model before this SSH. The server does not need it, because the file has the wrong type.
        var ssh = diff('5', '4', T2, 2, "a", "b").replace("CoreEquipment", "SteadyStateHypothesis");
        assertProblem(deliver("", withoutProfile, ssh), "wrong_type", "SSH");
        assertThat(models(answer("omit=operating", withoutProfile, ssh), "omitted")).containsExactly("5");
        assertThat(names("")).isEqualTo("two");
        // An SSH difference without a profile changes an SSH of the same request.
        var last = diff('8', '7', T2, 3, "ssh", "x").replaceAll("<md:Model.profile>.*?</md:Model.profile>", "");
        assertThat(models(answer("omit=operating", eq('6', T2, 3, "three"), model(id('7'), "SteadyStateHypothesis", NORTH, T1, 1, "ssh"), last), "omitted")).containsExactly("7", "8");
        // A structural file with an unknown base stays an error.
        var unknown = deliver("", diff('a', 'b', T2, 9, "x", "y"));
        assertProblem(unknown, 409, "model_conflict");
    }

    // [utest->dsn~master-data-wrong-files~5]
    // [utest->dsn~import-saving~3]
    @Test
    void anImportInTheBackgroundKeepsTheNamesOfTheOmittedFiles() throws Exception {
        var response = deliver("save=background&omit=operating", eq('e', T1, 1, "eq"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ));
        assertThat(response.statusCode()).as(response.body()).isIn(201, 202);
        assertThat(models(JsonMapper.shared().readTree(response.body()), "omitted")).containsExactly("1");
        for (int i = 0; !get("/cimxml/log").get(0).get("result").asString().equals("DONE"); i++) {
            assertThat(i).isLessThan(200);
            Thread.sleep(50);
        }
        assertThat(get("/cimxml/log").get(0).get("detail").asString()).contains("folder/1.xml (SSH)");
    }

    /** The two sides change the grid, and the parent gets a new delivery. */
    // [utest->dsn~master-data-projects~3]
    // [utest->dsn~project-transfer~5]
    @Test
    void aMergeCombinesTheChangesOfTheTwoSides() throws Exception {
        load(eq('1', T1, 1, "one"));
        assertThat(insert("main", WIND + " a cim:Substation ; cim:IdentifiedObject.name 'Station' ; cim:length 10 ; cim:Part [ a cim:Curve ; cim:value 1 ]").statusCode()).isEqualTo(201);
        project("wind");
        // A planning tool writes the same numbers in a different form.
        assertThat(change("wind", WIND, "length", "10.0").statusCode()).isEqualTo(201);
        assertThat(change("wind", WIND, "IdentifiedObject.name", "'Station with wind'").statusCode()).isEqualTo(201);
        assertThat(change("main", WIND, "length", "11.5").statusCode()).isEqualTo(201);
        rename("main");
        var before = imported();
        merged("wind");
        assertThat(names("")).isEqualTo("Station with wind main");
        assertThat(values("length", "main")).isEqualTo("11.5");
        assertThat(imported()).isEqualTo(before);
        var commit = get("/version/history?limit=1").get(0);
        assertThat(commit.get("parents")).hasSize(2);

        // The same value on the two sides with different contents is a conflict, and the parent does not change.
        project("sun");
        assertThat(change("sun", WIND, "length", "12").statusCode()).isEqualTo(201);
        assertThat(change("main", WIND, "length", "13").statusCode()).isEqualTo(201);
        var conflict = merge("sun");
        assertProblem(conflict, 409, "merge_conflict");
        assertThat(conflict.body()).contains("length", "newest data of the parent");
        assertThat(values("length", "main")).isEqualTo("13");
    }

    /** Each import gives new names to the blank nodes. */
    // [utest->dsn~master-data-projects~3]
    @Test
    void equalBlankNodesAreNoChange() throws Exception {
        load(eq('1', T1, 1, "one"));
        var curve = WIND + " a cim:Substation ; cim:IdentifiedObject.name 'Station' ; cim:Part [ a cim:Curve ; cim:value %s ; cim:Part [ cim:value 2 ] ]";
        assertThat(insert("main", curve.formatted("1")).statusCode()).isEqualTo(201);
        project("wind");
        var clear = "DELETE WHERE { GRAPH <" + GRAPH + "> { " + WIND + " ?p ?o . ?o ?q ?r . ?r ?t ?u } } ; DELETE WHERE { GRAPH <" + GRAPH + "> { " + WIND + " ?p ?o } }";
        assertThat(send("POST", "/" + dataset + "/update?branch=wind", clear, "Content-Type", "application/sparql-update").statusCode()).isEqualTo(201);
        assertThat(insert("wind", curve.formatted("1.0").replace("Station'", "Wind'")).statusCode()).isEqualTo(201);
        // The parent changes the content of the blank node. The project did not change it, thus there is no conflict.
        assertThat(send("POST", "/" + dataset + "/update", "PREFIX cim: <http://iec.ch/TC57/CIM100#> DELETE { GRAPH ?g { ?c cim:value ?v } } INSERT { GRAPH ?g { ?c cim:value 5 } } WHERE { VALUES ?g { <" + GRAPH
                + "> } GRAPH ?g { ?c a cim:Curve ; cim:value ?v } }", "Content-Type", "application/sparql-update").statusCode()).isEqualTo(201);
        merged("wind");
        assertThat(names("")).isEqualTo("Wind one");
        assertThat(values("value", "main")).isEqualTo("2 5");
        // A real change of a blank node goes into the parent together with its content.
        project("sun");
        assertThat(send("POST", "/" + dataset + "/update?branch=sun", "PREFIX cim: <http://iec.ch/TC57/CIM100#> DELETE { GRAPH ?g { ?c cim:value ?v } } INSERT { GRAPH ?g { ?c cim:value 7 } } WHERE { VALUES ?g { <" + GRAPH
                + "> } GRAPH ?g { ?c a cim:Curve ; cim:value ?v } }", "Content-Type", "application/sparql-update").statusCode()).isEqualTo(201);
        rename("main");
        merged("sun");
        assertThat(names("")).isEqualTo("Wind main");
        assertThat(values("value", "main")).isEqualTo("2 7");
    }

    /** Two agreed projects, one of them with a complete model, and a new EQ in the parent. */
    // [utest->dsn~master-data-projects~3]
    // [utest->dsn~future-grid~3]
    @Test
    void theFutureGridContainsTheNewDeliveryAndTheProjects() throws Exception {
        load(eq('1', T1, 1, "one"));
        assertThat(insert("main", WIND + " a cim:Substation ; cim:IdentifiedObject.name 'Station'").statusCode()).isEqualTo(201);
        var station = "</cim:IdentifiedObject.name></cim:Substation></rdf:RDF>";
        var start = "<cim:Substation rdf:ID=\"_aaaaaaaa-0000-4000-8000-000000000001\"><cim:IdentifiedObject.name>";
        var wind = project("wind");
        answer("branch=wind", eq('3', PLANNED, 3, "one").replace("</rdf:RDF>", start + "Station with wind" + station));
        agree(wind, "wind");
        var sun = project("sun");
        assertThat(insert("sun", "<urn:uuid:aaaaaaaa-0000-4000-8000-000000000002> a cim:Substation ; cim:IdentifiedObject.name 'Sun'").statusCode()).isEqualTo(201);
        agree(sun, "sun");
        load(eq('2', T2, 2, "two").replace("</rdf:RDF>", start + "Station" + station));
        var grid = made("/projects/grid", "{\"date\":\"2031-06-01\"}").get("branch").asString();
        assertThat(names("&branch=" + grid)).isEqualTo("Station with wind Sun two");
        merged("wind");
        merged("sun");
        assertThat(names("")).isEqualTo("Station with wind Sun two");
    }

    // [utest->dsn~master-data-export~3]
    // [utest->dsn~master-data-sequence~3]
    @Test
    void anExportWithATimeOfAUserChangesNoOtherExport() throws Exception {
        load(eq('1', T1, 1, "one"));
        rename("hand");
        var wanted = exportOne("scenarioTime=" + encode(PLANNED));
        assertThat(wanted.value("scenarioTime")).isEqualTo(PLANNED);
        var usual = exportOne("");
        assertThat(usual.model()).isNotEqualTo(wanted.model());
        assertThat(Instant.parse(usual.value("scenarioTime"))).isBefore(Instant.now());
        // The later time of the user has no effect after the next change.
        rename("hand 2");
        assertThat(exportOne("scenarioTime=" + encode(PLANNED)).value("scenarioTime")).isEqualTo(PLANNED);
        rename("hand 3");
        var next = exportOne("");
        assertThat(Instant.parse(next.value("scenarioTime"))).isBefore(Instant.now());
        assertThat(answer("", eq('2', NEXT, 1, "two")).has("notNewest")).isFalse();
        assertThat(names("")).isEqualTo("two");
    }

    /** A new version of a boundary does not change the models that use it. */
    // [utest->dsn~model-export~8]
    @Test
    void aChangeOfSharedDataMakesNoNewModelOfAGrid() throws Exception {
        load(CimXmlTest.dataset(id('6'), "BD", "border"), CimXmlTest.dataset(id('7'), "CD", "common").replace("example.org/border", "example.org/shared"), model(id('1'), "CoreEquipment", NORTH, T1, 1, "one", id('6'), id('7')));
        assertThat(export("").stream().map(File::model)).contains("urn:uuid:" + id('1'));
        var names = query("SELECT DISTINCT ?g { GRAPH ?g { ?s ?p ?o } }", "");
        assertThat(names).contains("cgmes:boundary:EQ", "cgmes:common:EQ");
        for (var kind : List.of("boundary", "common")) {
            var graph = sendToStore("/" + dataset + "/sparql?query=" + encode("SELECT DISTINCT ?g { GRAPH ?g { ?s ?p ?o } FILTER(STRSTARTS(STR(?g), 'cgmes:" + kind + ":')) }"), "Accept", "text/csv").body().strip().replaceFirst("(?s).*\n", "");
            assertThat(sparql("INSERT DATA { GRAPH <" + graph + "> { <urn:uuid:" + id(kind.charAt(0)) + "> a cim:Substation } }").statusCode()).isEqualTo(201);
            var first = export("");
            assertThat(first.stream().map(File::model)).contains("urn:uuid:" + id('1'));
            assertThat(export("")).isEqualTo(first);
        }
    }

    /** A person takes an export of a project into the parent. The receivers of the parent then have this model. */
    // [utest->dsn~model-import~6]
    // [utest->dsn~master-data-export~3]
    @Test
    void anImportedExportIsTheStartOfTheNextDifference() throws Exception {
        load(eq('1', T1, 1, "one"));
        project("wind");
        assertThat(change("wind", "?x", "IdentifiedObject.name", "'two'").statusCode()).isEqualTo(201);
        var file = exportOne("branch=wind");
        load(file.text());
        assertThat(exportOne("")).isEqualTo(file);
        assertThat(imported()).contains(file.model());
        rename("three");
        var next = exportOne("difference=true");
        assertThat(next.value("Supersedes")).isEqualTo(file.model());
        make("MASTER_DATA");
        load(file.text());
        load(next.text());
        assertThat(names("")).isEqualTo("three");
    }

    private static String south(char id, String time, String name) {
        return model(id(id), "CoreEquipment", SOUTH, time, 1, name);
    }

    // [utest->dsn~master-data-projects~3]
    @Test
    void aNewAuthorityKeepsItsModelAfterTheMerge() throws Exception {
        load(eq('1', T1, 1, "one"));
        project("south");
        answer("branch=south", south('5', T1, "south"));
        merged("south");
        assertThat(export("mas=" + encode(SOUTH)).getFirst().model()).isEqualTo("urn:uuid:" + id('5'));

        // A planned model is only for a later time. Otherwise, the next delivery would be older.
        make("MASTER_DATA");
        load(eq('1', T1, 1, "one"));
        project("south");
        answer("branch=south", south('6', PLANNED, "planned"));
        merged("south");
        assertThat(answer("", south('7', NEXT, "delivery")).has("notNewest")).isFalse();
        assertThat(query("SELECT ?n { GRAPH <cgmes:model:EQ:example.org_south> { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?n } }", "")).contains("delivery");
    }

    /** The planned model comes into the parent through a different branch, or after the deletion of the project. */
    // [utest->dsn~master-data-projects~3]
    @Test
    void aPlannedModelNeverStopsTheNextDelivery() throws Exception {
        for (var way : List.of("branch from the project", "merge into a branch", "without the project")) {
            make("MASTER_DATA");
            load(eq('1', T1, 1, "one"));
            var project = project("wind");
            assertThat(post("/version/branches", "{\"name\":\"b\",\"from\":\"main\"}").statusCode()).isEqualTo(201);
            answer("branch=wind", eq('3', PLANNED, 3, "planned"));
            var before = imported();
            var from = "b";
            if (way.startsWith("branch")) {
                assertThat(post("/version/branches", "{\"name\":\"c\",\"from\":\"wind\"}").statusCode()).isEqualTo(201);
                from = "c";
            } else if (way.startsWith("merge")) {
                assertThat(post("/version/merge", "{\"into\":\"b\",\"from\":\"wind\"}").statusCode()).isBetween(200, 201);
            } else {
                assertThat(send("DELETE", "/" + dataset + "/projects/" + project.get("id").asString(), null).statusCode()).isEqualTo(204);
                from = "wind";
            }
            if (!from.equals("wind")) {
                assertThat(insert(from, WIND + " a cim:Substation ; cim:IdentifiedObject.name 'Wind'").statusCode()).isEqualTo(201);
            }
            merged(from);
            assertThat(names("")).as(way).contains("planned");
            assertThat(imported()).as(way).isEqualTo(before);
            // The second branch got its data with the transfer already, thus it has no planned model.
            assertThat(get("/version/history?limit=1").get(0).get("parents")).as(way).hasSize(way.startsWith("merge") ? 1 : 2);
            assertThat(answer("", eq('5', NEXT, 1, "next")).has("notNewest")).as(way).isFalse();
            assertThat(names("")).as(way).isEqualTo("next");
        }
    }

    /** The receivers of the parent do not have the export of a project. */
    // [utest->dsn~master-data-export~3]
    @Test
    void anExportOfAProjectIsNotThePreviousVersionOfTheParent() throws Exception {
        load(eq('1', T1, 1, "one"));
        project("wind");
        assertThat(insert("wind", WIND + " a cim:Substation ; cim:IdentifiedObject.name 'Wind'").statusCode()).isEqualTo(201);
        var planned = exportOne("branch=wind&scenarioTime=" + encode(PLANNED));
        rename("hand");
        merged("wind");
        var file = exportOne("");
        assertThat(file.value("Supersedes")).isEqualTo("urn:uuid:" + id('1'));
        assertThat(file.model()).isNotEqualTo(planned.model());
        assertThat(answer("", eq('5', NEXT, 1, "next")).has("notNewest")).isFalse();
    }

    /** Two projects are correct alone, but not together. */
    // [utest->dsn~master-data-rule~2]
    // [utest->dsn~future-grid~3]
    @Test
    void theFutureGridObeysTheRule() throws Exception {
        load(eq('1', T1, 1, "one"));
        var types = project("types");
        assertThat(send("PUT", "/" + dataset + "/profile-types?branch=types", "{\"profiles\":{\"DL\":\"market-time-unit\"}}", "Content-Type", JSON).statusCode()).isEqualTo(201);
        var diagram = project("diagram");
        answer("branch=diagram", model(TP, "DiagramLayout", NORTH, T1, 1, "dl"));
        agree(types, "types");
        agree(diagram, "diagram");
        assertProblem(post("/projects/grid", "{\"date\":\"2031-06-01\"}"), "wrong_type", "operating data");
    }

    /** One request to the store contains only a part of these objects. The long form also measures the time. */
    // [utest->dsn~master-data-projects~3]
    @Test
    @Tag("long")
    void aMergeOfManyObjectsIsComplete() throws Exception {
        int count = Integer.getInteger("objects", 2500);
        var objects = new StringBuilder();
        for (int i = 0; i < count; i++) {
            objects.append("<cim:Substation rdf:ID=\"_aaaaaaaa-0000-4000-8000-%012d\"><cim:IdentifiedObject.name>s%d</cim:IdentifiedObject.name><cim:length>1</cim:length></cim:Substation>".formatted(i, i));
        }
        load(eq('1', T1, 1, "one").replace("</rdf:RDF>", objects + "</rdf:RDF>"));
        project("wind");
        answer("branch=wind", eq('3', PLANNED, 3, "one").replace("</rdf:RDF>", objects.toString().replace("name>s", "name>w") + "</rdf:RDF>"));
        var start = System.nanoTime();
        answer("", eq('2', T2, 2, "two").replace("</rdf:RDF>", objects.toString().replace("length>1<", "length>2<") + "</rdf:RDF>"));
        var end = System.nanoTime();
        merged("wind");
        var merge = (System.nanoTime() - end) / 1_000_000;
        var delivery = (end - start) / 1_000_000;
        System.out.printf("%d changed objects: import %d ms, merge %d ms%n", count, delivery, merge);
        if (count > 50_000) {
            // The comparison with the import does not depend on the computer.
            assertThat(merge).isLessThan(3 * delivery);
        }
        assertThat(query("SELECT (COUNT(*) AS ?n) { GRAPH <" + GRAPH + "> { ?s a <http://iec.ch/TC57/CIM100#Substation> ; <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?a ; <http://iec.ch/TC57/CIM100#length> ?b FILTER(STRSTARTS(?a, 'w') && STR(?b) = '2') } }", "")).contains(Integer.toString(count));
        // Each object has a conflict.
        project("sun");
        assertThat(change("sun", "?x", "length", "3").statusCode()).isEqualTo(201);
        assertThat(change("main", "?x", "length", "4").statusCode()).isEqualTo(201);
        assertThat(JsonMapper.shared().readTree(merge("sun").body()).get("conflicts")).hasSize(count);
    }
}
