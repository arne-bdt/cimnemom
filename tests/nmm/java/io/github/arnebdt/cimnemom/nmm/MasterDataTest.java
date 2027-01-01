package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.json.JsonMapper;

/** Master data without times: names, the rule for each change, the sequence of the versions, and reads. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MasterDataTest extends MasterDataTestBase {

    // [utest->dsn~master-data-names~2]
    // [utest->dsn~context-interface~7]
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

    // [utest->dsn~context-interface~7]
    @Test
    void aStudyKeepsItsTimes() throws Exception {
        make("STUDY");
        assertThat(decide("{\"EQ\":{\"appliesTo\":\"exact\"},\"EQBD\":{\"appliesTo\":\"exact\"}}").statusCode()).isEqualTo(201);
        load(eq('e', T1, 1, "eq"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ));
        assertThat(query("ASK { GRAPH <" + TIMED + "> { ?s ?p ?o } }", "")).contains("true");
        assertThat(get("/models").toString()).contains("\"scenarioTime\":\"" + T1 + "\"");
        load(CimXmlTest.dataset(id('6'), "BD", "border"));
        assertThat(get("/models").toString()).contains("\"data\":\"cgmes:boundary:EQ:example.org_border:20260101T000000Z\"", "\"period\":true");
        assertThat(answer("later=reject", eq('7', LATE, 2, "late")).has("later")).isFalse();
        assertProblem(deliver("newest=" + encode("urn:uuid:" + id('8')), eq('8', T2, 1, "x")), "invalid", "only for data without a time");
        assertThat(described("cgmes:model:EQ:example.org_north:20300101T000000Z", "").statusCode()).isEqualTo(201);
    }

    // [utest->dsn~master-data-rule~3]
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

    // [utest->dsn~master-data-rule~3]
    // [utest->dsn~profile-choices~1]
    @Test
    void masterDataContainsOnlyThePermittedProfiles() throws Exception {
        load(eq('e', T1, 1, "eq"));
        var ssh = model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ);
        assertProblem(deliver("", ssh), "wrong_profile", "The profile SSH is not in the master data", "Use a study", "ask an administrator");
        assertProblem(deliver("", model(SV, "StateVariables", NORTH, T1, 1, "sv")), "wrong_profile", "Use a study");
        assertProblem(described("cgmes:model:SSH:example.org_north", ""), "wrong_profile", "Use a study");
        // The administrator must first delete the data.
        assertProblem(keep("EQ", false, ""), "wrong_profile", "The master data contains " + GRAPH, "Delete this data first");
        // The generic change of the choices has the same rule.
        var types = send("GET", "/" + dataset + "/data?graph=" + encode("cgmes:profile-choices"), null, "Accept", TURTLE).body();
        assertProblem(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:profile-choices"), types.replaceAll("(inMasterData>\\s+\"?)true", "$1false"), "Content-Type", TURTLE), "wrong_profile", GRAPH);
        assertThat(send("DELETE", "/" + dataset + "/data?graph=" + encode("cgmes:profile-choices"), null).statusCode()).isEqualTo(400);
        assertThat(keep("SSH", true, "").statusCode()).isEqualTo(201);
        load(ssh);
    }

    /** A change of the choices on one side must not make the data of the other side incorrect. */
    // [utest->dsn~master-data-rule~3]
    @Test
    void aMergeExaminesTheChoicesOfItsResult() throws Exception {
        load(eq('e', T1, 1, "eq"));
        assertThat(post("/version/branches", "{\"name\":\"types\"}").statusCode()).isEqualTo(201);
        assertThat(keep("DL", false, "?branch=types").statusCode()).isEqualTo(201);
        load(model(TP, "DiagramLayout", NORTH, T1, 1, "dl"));
        assertProblem(post("/version/merge", "{\"into\":\"main\",\"from\":\"types\"}"), "wrong_profile", "cgmes:model:DL:example.org_north");
        // A new graph with a time in its description only.
        assertProblem(described("cgmes:model:EQ:example.org_south", "; md:Model.scenarioTime '" + T1 + "' "), "invalid", "Delete the scenario time or the period");
        assertThat(described("cgmes:model:EQ:example.org_south", "").statusCode()).isEqualTo(201);
    }

    // [utest->dsn~master-data-names~2]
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

    // [utest->dsn~master-data-rule~3]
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

    // [utest->dsn~master-data-sequence~3]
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

    // [utest->dsn~master-data-sequence~3]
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

    // [utest->dsn~master-data-sequence~3]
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

    // [utest->dsn~master-data-sequence~3]
    @Test
    void anExportIsAlsoAnExchangedVersion() throws Exception {
        load(eq('1', T1, 1, "one"));
        assertThat(sparql("DELETE { GRAPH ?g { ?s cim:IdentifiedObject.name ?n } } INSERT { GRAPH ?g { ?s cim:IdentifiedObject.name 'hand' } } WHERE { VALUES ?g { <" + GRAPH + "> } GRAPH ?g { ?s cim:IdentifiedObject.name ?n } }").statusCode()).isEqualTo(201);
        var export = send("GET", "/" + dataset + "/cimxml?" + mas(NORTH).substring(1), null);
        assertThat(export.statusCode()).isEqualTo(200);
        assertThat(get("/models").valueStream().filter(item -> item.toString().contains(GRAPH)).findFirst().orElseThrow().get("exchanged").get(0).get("type").asString()).isEqualTo("EXPORT");
        // An import overrides also changes by hand. An export changes no data, thus it does not decide.
        assertThat(answer("", eq('3', T1, 1, "three")).has("notNewest")).isFalse();
        assertThat(names("")).isEqualTo("three");
        // The exported model is a known version of the branch. A file that replaces it also replaces the version before it.
        rename("hand 2");
        var exported = get("/models").valueStream().filter(item -> item.toString().contains(GRAPH)).findFirst().orElseThrow().get("exchanged").get(0).get("model").asString();
        answer("", eq('2', LATE, 2, "two"));
        assertThat(models(answer("", eq('4', T1, 1, "four", "<md:Model.Supersedes rdf:resource=\"" + exported + "\"/>")), "notNewest")).containsExactly("4");
        assertThat(names("")).isEqualTo("two");
    }

    // [utest->dsn~master-data-later-file~4]
    // [utest->dsn~import-problems~3]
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

    // [utest->dsn~master-data-reads~2]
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

    // [utest->dsn~master-data-reads~2]
    @Test
    void aValidationHasOneResultWithoutATime() throws Exception {
        load(eq('e', T1, 1, "eq"));
        assertThat(put("cgmes:shapes:own", "@prefix sh: <http://www.w3.org/ns/shacl#> . <http://example.org/s> a sh:NodeShape ; sh:targetClass cim:Breaker ; sh:property [ sh:path cim:IdentifiedObject.name ; sh:minCount 1 ] .", "").statusCode()).isEqualTo(201);
        assertThat(send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"own\",\"shapes\":[\"own\"],\"commit\":\"BACKGROUND\"}]}", "Content-Type", JSON).statusCode()).isBetween(200, 201);
        var commit = answer("", eq('7', T2, 2, "eq2")).get("id").asString();
        var found = get("/validations?commit=" + commit);
        // The validation starts after the answer of the import.
        for (int i = 0; found.isEmpty() && i < 200; i++) {
            Thread.sleep(50);
            found = get("/validations?commit=" + commit);
        }
        assertThat(found).hasSize(1);
        assertThat(found.get(0).path("scenarioTime").asString("")).isEmpty();
    }

    // [utest->dsn~master-data-reads~2]
    @Test
    void aCalculationNeedsAStudy() throws Exception {
        load(eq('e', T1, 1, "eq"));
        assertProblem(post("/calculations?mas=" + encode(NORTH), "{\"module\":\"test\",\"parameters\":{}}"), "invalid", "A calculation needs a study");
    }

    /** All results stay the same as for one model after the other. */
    // [utest->dsn~master-data-sequence~3]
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

    /** The supplier cannot know that this server exported the data. */
    // [utest->dsn~master-data-sequence~3]
    @Test
    void theNextVersionOfTheSupplierReplacesAChangeAlsoAfterAnExport() throws Exception {
        load(eq('1', T1, 1, "one"));
        rename("hand");
        assertThat(send("GET", "/" + dataset + "/cimxml?scenarioTime=" + encode(LATE), null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/" + dataset + "/cimxml", null).statusCode()).isEqualTo(200);
        assertThat(answer("", eq('2', T1, 2, "two", supersedes('1'))).has("notNewest")).isFalse();
        assertThat(names("")).isEqualTo("two");
    }

    // [utest->dsn~master-data-rule~3]
    // [utest->dsn~master-data-wrong-files~6]
    @Test
    void aBoundaryAndCommonDataHaveTheSameRule() throws Exception {
        load(eq('e', T1, 1, "eq"));
        var ssh = model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh");
        for (var kind : List.of("boundary", "common")) {
            assertProblem(deliver("kind=" + kind, ssh), "wrong_profile", "SSH");
            assertProblem(deliver("kind=" + kind, model(SV, "StateVariables", NORTH, T1, 1, "sv")), "wrong_profile", "SV");
            var graph = "cgmes:" + kind + ":SSH:example.org_north";
            assertProblem(sparql("INSERT DATA { GRAPH <" + graph + "> { <urn:uuid:" + id('9') + "> a cim:Substation } GRAPH <" + graph.replace(kind, kind + "-info") + "> { <" + graph
                    + "> a md:FullModel ; md:Model.modelingAuthoritySet '" + NORTH + "' } }"), "wrong_profile", "Use a study");
            assertThat(models(answer("omit=only-in-studies&kind=" + kind, model(id(kind.charAt(0)), "CoreEquipment", "http://example.org/" + kind, T1, 1, "shared"), ssh), "omitted")).containsExactly("1");
        }
    }

    /** Nobody decided about this profile. The administrator can then import the same files. */
    // [utest->dsn~profile-choices~1]
    @Test
    void anAdministratorDecidesAboutEachNewProfile() throws Exception {
        // The boundaries have a profile of their own, and its choice counts.
        withoutChoices("SSH", "EQBD");
        var ssh = model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh");
        for (var parameters : List.of("", "omit=only-in-studies")) {
            var refused = deliver(parameters, eq('e', T1, 1, "eq"), ssh);
            assertProblem(refused, "wrong_profile", "Nobody decided if the master data of this dataset contains the profile SSH", "\"inMasterData\":null");
            assertThat(get("/models")).isEmpty();
        }
        assertProblem(deliver("kind=boundary", eq('e', T1, 1, "eq")), "wrong_profile", "the profile EQBD");
        assertProblem(described("cgmes:model:SSH:example.org_north", ""), "wrong_profile", "Nobody decided");
        // One half of the decision is not sufficient.
        assertProblem(keep("SSH", true, ""), "invalid", "not complete");
        assertThat(decide("{\"SSH\":{\"inMasterData\":true,\"appliesTo\":\"hourly\"}}").statusCode()).isEqualTo(201);
        load(eq('e', T1, 1, "eq"), ssh);
        // The data exists, thus the choice must stay.
        assertProblem(keep("SSH", false, ""), "wrong_profile", "cgmes:model:SSH:example.org_north");
        assertThat(sparql("DELETE WHERE { GRAPH <cgmes:profile-choices> { <cgmes:schema:SSH> ?p ?o } }").statusCode()).isEqualTo(400);
    }

    private void withoutChoices(String... profiles) throws Exception {
        for (var profile : profiles) {
            assertThat(sparql("DELETE WHERE { GRAPH <cgmes:profile-choices> { <cgmes:schema:" + profile + "> ?p ?o } }").statusCode()).isEqualTo(201);
        }
    }

    // [utest->dsn~profile-choices~1]
    @Test
    void aProfileHasOneChoice() throws Exception {
        var more = "INSERT DATA { GRAPH <cgmes:profile-choices> { <cgmes:schema:SSH> <https://arne-bdt.github.io/cimnemom/vocabulary#%s> %s } }";
        assertProblem(sparql(more.formatted("appliesTo", "'hourly'")), "invalid", "one value of appliesTo");
        assertProblem(sparql(more.formatted("appliesTo", "'weekly'")), "invalid", "weekly");
        assertProblem(sparql(more.formatted("inMasterData", "true")), "invalid", "one value of inMasterData");
        assertThat(keep("SSH", true, "").statusCode()).isEqualTo(201);
    }

    /** Each commit obeyed the rule with the choices of its time. A revert makes a new commit, and the choices can be different now. */
    // [utest->dsn~master-data-rule~3]
    @Test
    void aRevertCannotBringOtherDataBack() throws Exception {
        load(eq('e', T1, 1, "eq"));
        assertThat(keep("SSH", true, "").statusCode()).isEqualTo(201);
        load(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh"));
        assertThat(send("DELETE", "/" + dataset + "/data?graph=" + encode("cgmes:model:SSH:example.org_north"), null).statusCode()).isBetween(200, 204);
        var deletion = get("/version/branches/main").get("commit").asString();
        assertThat(keep("SSH", false, "").statusCode()).isEqualTo(201);
        assertProblem(post("/version/revert", "{\"commit\":\"" + deletion + "\"}"), "wrong_profile", "SSH");
    }

    // [utest->dsn~master-data-names~2]
    // [utest->dsn~master-data-rule~3]
    @Test
    void theDescriptionContainsNoOtherFormOfAPeriod() throws Exception {
        load(CimXmlTest.dataset(id('6'), "BD", "border").replace("</dcat:Dataset>",
                "<dcterms:temporal><dcterms:PeriodOfTime><dcat:startDate>2026-01-01T00:00:00Z</dcat:startDate></dcterms:PeriodOfTime></dcterms:temporal></dcat:Dataset>"));
        var info = "GRAPH <cgmes:boundary-info:EQ:example.org_border> { ";
        var subjects = sendToStore("/" + dataset + "/sparql?query=" + encode("SELECT ?s { " + info + "?s <http://purl.org/dc/terms/temporal> ?t } }"), "Accept", "text/csv").body();
        assertThat(subjects).contains(id('6')).doesNotContain("cgmes:boundary");
        // The received header has the only period.
        assertThat(sendToStore("/" + dataset + "/sparql?query=" + encode("SELECT (COUNT(*) AS ?n) { " + info + "?s a <http://purl.org/dc/terms/PeriodOfTime> } }"), "Accept", "text/csv").body()).contains("1");
        assertProblem(sparql("INSERT DATA { " + info + "<cgmes:boundary:EQ:example.org_border> <http://purl.org/dc/terms/temporal> [ <http://www.w3.org/ns/dcat#startDate> '2026-01-01T00:00:00Z' ] } }"),
                "invalid", "Delete the scenario time or the period");
    }

    // [utest->dsn~working-data~3]
    @Test
    void onlyAnImportTellsTheLastImportedModel() throws Exception {
        load(eq('1', T2, 2, "one"));
        var info = "GRAPH <cgmes:model-info:EQ:example.org_north> { <" + GRAPH + "> <https://arne-bdt.github.io/cimnemom/vocabulary#importedModel> ";
        assertProblem(sparql("DELETE WHERE { " + info + "?m } }"), "invalid", "Only the service can change them");
        assertProblem(sparql("DELETE { " + info + "?m } } INSERT { " + info + "<urn:uuid:" + id('9') + "> } } WHERE { " + info + "?m } }"), "invalid", "Only the service can change them");
        assertThat(sparql("INSERT DATA { GRAPH <cgmes:model-info:EQ:example.org_north> { <" + GRAPH + "> md:Model.description 'mine' } }").statusCode()).isEqualTo(201);
        assertThat(models(answer("", eq('3', T1, 1, "three")), "notNewest")).containsExactly("3");
        // A deletion of the complete data stays possible, and a client can undo it. Only an exchanged model of this data can come back.
        assertThat(sparql("DELETE WHERE { GRAPH <" + GRAPH + "> { ?s ?p ?o } } ; DELETE WHERE { GRAPH <cgmes:model-info:EQ:example.org_north> { ?s ?p ?o } }").statusCode()).isEqualTo(201);
        var undo = "INSERT DATA { GRAPH <" + GRAPH + "> { <urn:uuid:" + id('8') + "> a cim:Substation } " + info + "<urn:uuid:%s> ; <https://arne-bdt.github.io/cimnemom/vocabulary#importedVersion> '%s' ; a md:FullModel ; md:Model.modelingAuthoritySet '" + NORTH + "' } }";
        assertProblem(sparql(undo.formatted(id('9'), "2")), "invalid", "Only the service can change them");
        assertProblem(sparql(undo.formatted(id('1'), "7")), "invalid", "Only the service can change them");
        assertThat(sparql(undo.formatted(id('1'), "2")).statusCode()).isEqualTo(201);
        assertThat(models(answer("", eq('4', T1, 1, "four")), "notNewest")).containsExactly("4");
    }

    /** A rule set for studies does not stop an action in master data. */
    // [utest->dsn~rule-sets~4]
    @Test
    void aRuleSetForStudiesStopsNoCommit() throws Exception {
        load(eq('1', T1, 1, "one"));
        requireShortNames(",\"appliesTo\":\"STUDY\"");
        assertThat(answer("", eq('2', T2, 2, "two")).get("id").asString()).isNotEmpty();
        requireShortNames("");
        assertProblem(deliver("", eq('3', T3, 3, "three")), 422, "rules");
    }

    private void requireShortNames(String more) throws Exception {
        assertThat(put("cgmes:shapes:own", "@prefix sh: <http://www.w3.org/ns/shacl#> . <http://example.org/s> a sh:NodeShape ; sh:targetClass cim:Breaker ; sh:property [ sh:path cim:IdentifiedObject.name ; sh:maxLength 2 ] .", "").statusCode()).isBetween(200, 204);
        var rules = send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"own\",\"shapes\":[\"own\"],\"onlyNew\":false,\"commit\":\"REQUIRED\"" + more + "}]}", "Content-Type", JSON);
        assertThat(rules.statusCode()).as(rules.body()).isBetween(200, 201);
    }

    // [utest->dsn~model-register~4]
    @Test
    void aRejectedImportIsNotInTheRegister() throws Exception {
        load(eq('1', T1, 1, "1"));
        requireShortNames("");
        var before = get("/models").toString();
        assertProblem(deliver("", eq('3', T3, 3, "three")), 422, "rules");
        assertThat(get("/models")).hasToString(before);
        // The corrected file keeps its identifier.
        answer("", eq('3', T3, 3, "3"));
        assertThat(names("")).isEqualTo("3");
    }
}
