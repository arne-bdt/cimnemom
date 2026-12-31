package io.github.arnebdt.cimnemom.nmm;

import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Imports that the store saves in the background, and the requests of other users before the end of the save. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = HeldStore.class)
class BackgroundImportTest extends GridTestBase {

    private static final String LATER = "save=background";
    private static final String JSON = "application/json";
    private static final String SHAPES = """
            @prefix sh: <http://www.w3.org/ns/shacl#> . @prefix cim: <http://iec.ch/TC57/CIM100#> . @prefix : <http://example.org/> .
            :Breaker a sh:NodeShape ; sh:targetClass cim:Breaker ; sh:property [ sh:path cim:IdentifiedObject.name ; sh:pattern "^good" ] .
            """;
    private static final TestModule MODULE = new TestModule();

    private final ExecutorService clients = Executors.newVirtualThreadPerTaskExecutor();
    @Autowired
    private SavingImports imports;

    @DynamicPropertySource
    static void module(DynamicPropertyRegistry registry) {
        registry.add("nmm.modules.test", MODULE::address);
    }

    @AfterEach
    void end() {
        HeldStore.open(dataset);
        clients.shutdownNow();
    }

    /** @return the identifier of the commit */
    private String loadLater(String parameters, String... documents) throws Exception {
        var response = load(zip(documents), "application/zip", LATER + parameters);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        var commit = id(response);
        assertThat(response.headers().firstValue("Location")).contains("/" + dataset + "/version/commits/" + commit + "/saving");
        assertThat(response.body()).contains(commit);
        return commit;
    }

    private String loadEq() throws Exception {
        return loadLater("", model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
    }

    private JsonNode json(String path) throws Exception {
        return json(send("GET", "/" + dataset + path, null));
    }

    private static JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return JsonMapper.shared().readTree(response.body());
    }

    private JsonNode saving(String commit, int wait) throws Exception {
        return json("/version/commits/" + commit + "/saving?wait=" + wait);
    }

    private void assertState(String commit, String state) throws Exception {
        assertThat(saving(commit, state.equals("SAVING") ? 0 : 20).get("state").asString()).isEqualTo(state);
    }

    private String head(String branch) throws Exception {
        return json("/version/branches/" + branch).get("commit").asString();
    }

    private List<String> results() throws Exception {
        return json("/cimxml/log").findValuesAsString("result");
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return send("POST", "/" + dataset + path, body.replace('\'', '"'), "Content-Type", JSON);
    }

    private void createBranch(String name) throws Exception {
        json(post("/version/branches", "{'name':'" + name + "'}"));
    }

    /** Send a request that must wait for the save. */
    private Future<HttpResponse<String>> waiting(Callable<HttpResponse<String>> request) {
        var future = clients.submit(request);
        assertThatThrownBy(() -> {
            var response = future.get(400, TimeUnit.MILLISECONDS);
            throw new AssertionError("The request did not wait: " + response.statusCode() + " " + response.body());
        }).isInstanceOf(TimeoutException.class);
        return future;
    }

    // [utest->dsn~import-saving~2]
    // [utest->dsn~saving-state~1]
    // [utest->dsn~exchange-log~4]
    @Test
    void theDataIsReadableBeforeTheSave() throws Exception {
        HeldStore.hold(dataset);
        var commit = loadEq();
        assertThat(select("EQ", "").body()).contains("good");
        assertThat(head("main")).isEqualTo(commit);
        assertState(commit, "SAVING");
        assertThat(results()).containsExactly("SAVING");
        assertThat(json("/cimxml/log").get(0).get("commit").asString()).isEqualTo(commit);
        // Nobody can use it as the base of an export.
        assertProblem(send("GET", "/" + dataset + "/cimxml?difference=true&exchange=" + json("/cimxml/log").get(0).get("id").asString(), null), 404, "not_found");
        // A second import starts from the first one.
        var second = loadLater("", model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh 1", EQ));
        assertThat(select("SSH", "").body()).contains("ssh 1");
        HeldStore.open(dataset);
        assertState(second, "SAVED");
        assertState(commit, "SAVED");
        assertThat(results()).containsExactly("DONE", "DONE");
        assertThat(versions(json("/context?" + mas(NORTH)).get("models"))).containsExactly("EQ 1", "SSH 1");
        // The same files change nothing.
        assertThat(load(zip(model(EQ, "CoreEquipment", NORTH, T1, 1, "good")), "application/zip", LATER).statusCode()).isEqualTo(204);
        assertProblem(send("GET", "/" + dataset + "/version/commits/" + id('a') + "/saving", null), 404, "not_found");
        assertProblem(send("GET", "/" + dataset + "/version/commits/" + commit + "/saving?wait=61", null), 400, "invalid");
    }

    // [utest->dsn~import-saving~2]
    // [utest->dsn~cimxml-interface~16]
    @Test
    void someImportsAlwaysWaitForTheDatabase() throws Exception {
        var eq = zip(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
        assertProblem(load(eq, "application/zip", "save=now"), 400, "invalid");
        HeldStore.hold(dataset);
        // Without the parameter, the client gets the answer after the save.
        var usual = waiting(() -> load(eq, "application/zip"));
        HeldStore.open(dataset);
        assertThat(usual.get().statusCode()).isEqualTo(201);
        assertState(id(usual.get()), "SAVED");
        var temporary = json(post("/version/branches", "{'temporary':true}")).get("name").asString();
        assertThat(load(zip(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ)), "application/zip", LATER + "&branch=" + temporary).statusCode()).isEqualTo(201);
        // An older version goes beside the branch.
        load(model(id('8'), "CoreEquipment", NORTH, T1, 4, "good 4"));
        var older = load(zip(model(id('7'), "CoreEquipment", NORTH, T1, 3, "good 3"), model(id('6'), "CoreEquipment", NORTH, T1, 5, "good 5")), "application/zip", LATER);
        assertThat(older.statusCode()).as(older.body()).isEqualTo(201);
        // The rule set must accept the data before others see it.
        assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:names"), SHAPES, "Content-Type", TURTLE).statusCode()).isEqualTo(201);
        json(send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"names\",\"shapes\":[\"names\"],\"commit\":\"REQUIRED\"}]}", "Content-Type", JSON));
        assertProblem(load(zip(model(id('5'), "CoreEquipment", NORTH, T2, 1, "bad")), "application/zip", LATER), 422, "rules");
        assertThat(load(zip(model(id('4'), "CoreEquipment", NORTH, T2, 1, "good")), "application/zip", LATER).statusCode()).isEqualTo(201);
        assertThat(results()).doesNotContain("SAVING");
    }

    /** The validation needs a request to the store, also if the files change nothing. Then there is no commit to wait for. */
    // [utest->dsn~import-saving~2]
    @Test
    void aValidationOfTheSameFilesMakesNoCommit() throws Exception {
        assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:names"), SHAPES, "Content-Type", TURTLE).statusCode()).isEqualTo(201);
        assertState(loadLater("&shapes=" + encode("cgmes:shapes:names"), model(EQ, "CoreEquipment", NORTH, T1, 1, "good")), "SAVED");
        var before = head("main");
        var again = load(zip(model(EQ, "CoreEquipment", NORTH, T1, 1, "good")), "application/zip", LATER + "&shapes=" + encode("cgmes:shapes:names"));
        assertThat(again.statusCode()).as(again.body()).isEqualTo(204);
        assertThat(head("main")).isEqualTo(before);
        assertThat(results()).containsExactly("NO_CHANGE", "DONE");
        assertThat(imports.of(dataset)).isEmpty();
    }

    // [utest->dsn~import-saving~2]
    @Test
    void aFailedSaveLeavesNothing() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
        var before = head("main");
        HeldStore.hold(dataset);
        var first = loadLater("", model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh 1", EQ), model(TP, "Topology", NORTH, T1, 1, "tp", SSH1));
        var second = loadLater("", model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "ssh 2", EQ));
        HeldStore.fail(dataset);
        assertState(first, "FAILED");
        assertState(second, "FAILED");
        assertThat(saving(first, 0).get("problem").asString()).contains("Send the files again", "Number of models: 2", NORTH, "SSH, TP", "2026-01-01T00:30:00Z", "folder/0.xml, folder/1.xml",
                "The second reading found a different content");
        assertThat(head("main")).isEqualTo(before);
        assertThat(results()).containsExactly("FAILED", "FAILED", "DONE");
        assertThat(select("SSH", "").body()).doesNotContain("ssh");
        assertProblem(send("GET", "/" + dataset + "/cimxml?difference=true&base=urn:uuid:" + SSH1, null), 404, "not_found");
        HeldStore.open(dataset);
        // The files are new again.
        var again = loadLater("", model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh 1", EQ), model(TP, "Topology", NORTH, T1, 1, "tp", SSH1));
        assertState(again, "SAVED");
        assertThat(select("SSH", "").body()).contains("ssh 1");
        assertThat(json("/context?" + mas(NORTH)).toString()).doesNotContain(first, second);
    }

    /** The save would discard the correct import of the other user together with the incorrect one. */
    // [utest->dsn~import-saving~2]
    // [utest->dsn~background-saving~2]
    @Test
    void anIncorrectValueIsAnErrorBeforeTheSave() throws Exception {
        HeldStore.hold(dataset);
        var xml = model(id('1'), "CoreEquipment", NORTH, T1, 1, "good").replace("<cim:IdentifiedObject.name>", "<cim:IdentifiedObject.name xml:lang=\"not a language\">");
        assertProblem(load(zip(xml), "application/zip", LATER), 400, "invalid");
        var graph = GraphFactory.createDefaultGraph();
        RDFParser.fromString("""
                PREFIX cim: <http://iec.ch/TC57/CIM100#> PREFIX md: <http://iec.ch/TC57/61970-552/ModelDescription/1#>
                <urn:uuid:%1$s> a md:FullModel ; md:Model.profile "http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0" ; md:Model.modelingAuthoritySet "%2$s" ; md:Model.scenarioTime "%3$s" .
                <urn:uuid:%1$s> md:Model.version "1" . <urn:uuid:%4$s> a cim:Breaker ; cim:IdentifiedObject.name "good" .""".formatted(id('1'), NORTH, T1, id('2')), Lang.TURTLE).parse(graph);
        graph.add(NodeFactory.createURI("urn:uuid:" + id('2')), NodeFactory.createURI("http://iec.ch/TC57/CIM100#IdentifiedObject.description"), NodeFactory.createURI("http://example.org/a b"));
        var jelly = new ByteArrayOutputStream();
        RDFWriter.source(graph).lang(JellyLanguage.JELLY).output(jelly);
        assertProblem(load(jelly.toByteArray(), JellyLanguage.JELLY.getHeaderString(), LATER), 400, "invalid");
        assertThat(results()).containsExactly("FAILED", "FAILED");
        assertThat(imports.of(dataset)).isEmpty();
        var other = loadLater("", model(id('3'), "CoreEquipment", SOUTH, T1, 1, "good"));
        HeldStore.open(dataset);
        assertState(other, "SAVED");
    }

    // [utest->dsn~import-saving~2]
    @Test
    void aDeletedBranchDoesNotLoseItsImports() throws Exception {
        createBranch("work");
        HeldStore.hold(dataset);
        for (int i = 0; i < 6; i++) {
            loadLater("&branch=work", model(id((char) ('1' + i)), "CoreEquipment", "http://example.org/grid" + i, T1, 1, "good " + i));
        }
        var deletion = waiting(() -> send("DELETE", "/" + dataset + "/version/branches/work?data=true", null));
        HeldStore.open(dataset);
        assertThat(json(deletion.get()).get("commits")).hasSize(6);
        for (int i = 0; !imports.of(dataset).isEmpty(); i++) {
            assertThat(i).as("The imports have no end.").isLessThan(400);
            Thread.sleep(25);
        }
        assertThat(results()).hasSize(6).containsOnly("DONE");
        // The files are new again.
        assertState(loadLater("", model(id('1'), "CoreEquipment", "http://example.org/grid0", T1, 1, "good 0")), "SAVED");
    }

    /** Both imports can read the register before one of them writes into it. */
    // [utest->dsn~import-saving~2]
    @Test
    void theSameFileAtTheSameTimeInTwoBranchesStaysKnown() throws Exception {
        for (int i = 0; i < 6; i++) {
            var name = "both" + i;
            createBranch(name);
            var body = zip(model(id((char) ('1' + i)), "CoreEquipment", "http://example.org/grid" + i, T1, 1, "good"));
            // Also the usual import must not depend on the entry of an unsaved one.
            var requests = List.of(clients.submit(() -> load(body, "application/zip", LATER)),
                    clients.submit(() -> load(body, "application/zip", (name.endsWith("5") ? "" : LATER + "&") + "branch=" + name)));
            for (var request : requests) {
                assertThat(request.get().statusCode()).as(request.get().body()).isBetween(201, 202);
                assertState(id(request.get()), "SAVED");
            }
            for (var branch : List.of("main", name)) {
                assertThat(send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:EQ" + mas("http://example.org/grid" + i) + "&branch=" + branch, null).statusCode()).isEqualTo(200);
            }
        }
    }

    /** Without the wait, the saved data of the other branch would have a link to a commit that does not exist. */
    // [utest->dsn~import-saving~2]
    @Test
    void anImportIntoADifferentBranchWaits() throws Exception {
        createBranch("same");
        createBranch("dependent");
        HeldStore.hold(dataset);
        var lost = loadEq();
        var same = waiting(() -> load(zip(model(EQ, "CoreEquipment", NORTH, T1, 1, "good")), "application/zip", LATER + "&branch=same"));
        var dependent = waiting(() -> load(zip(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ)), "application/zip", LATER + "&branch=dependent"));
        HeldStore.fail(dataset);
        assertState(lost, "FAILED");
        HeldStore.open(dataset);
        // The store can also reject these imports, if they came before the storage accepted commits again. Then the client sends them again.
        for (var answer : List.of(same, dependent)) {
            assertThat(answer.get().statusCode()).as(answer.get().body()).isEqualTo(202);
            saving(id(answer.get()), 20);
        }
        load(zip(model(EQ, "CoreEquipment", NORTH, T1, 1, "good")), "application/zip", "branch=same");
        load(zip(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ)), "application/zip", "branch=dependent");
        assertThat(select("EQ", "&branch=same").body()).contains("good");
        assertThat(select("SSH", "&branch=dependent").body()).contains("ssh");
        for (var branch : List.of("same", "dependent")) {
            var links = "SELECT ?g ?o { GRAPH ?g { ?s ?p ?o } FILTER(CONTAINS(STR(?o), '" + lost + "')) }";
            assertThat(query(links, "&branch=" + branch).lines()).hasSize(1);
        }
    }

    // [utest->dsn~import-saving~2]
    @Test
    void anImportIntoADifferentBranchUsesTheSavedCommit() throws Exception {
        createBranch("same");
        HeldStore.hold(dataset);
        var commit = loadEq();
        var same = waiting(() -> load(zip(model(EQ, "CoreEquipment", NORTH, T1, 1, "good")), "application/zip", LATER + "&branch=same"));
        HeldStore.open(dataset);
        assertThat(same.get().statusCode()).isEqualTo(202);
        assertState(id(same.get()), "SAVED");
        assertThat(json("/context?branch=same" + mas(NORTH)).toString()).contains(commit);
    }

    /** A receiver must not get a header that supersedes a model that nobody can find later. */
    // [utest->dsn~import-saving~2]
    @Test
    void anExportOfADifferentBranchIgnoresTheUnsavedModel() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
        createBranch("work");
        var name = "<http://iec.ch/TC57/CIM100#IdentifiedObject.name>";
        var graph = "GRAPH <cgmes:model:EQ:example.org_north:20260101T003000Z>";
        assertThat(send("POST", "/" + dataset + "/update?branch=work", "DELETE { %1$s { ?s %2$s ?n } } INSERT { %1$s { ?s %2$s 'edit' } } WHERE { %1$s { ?s %2$s ?n } }".formatted(graph, name),
                "Content-Type", "application/sparql-update").statusCode()).isEqualTo(201);
        HeldStore.hold(dataset);
        var unsaved = loadLater("", model(id('9'), "CoreEquipment", NORTH, T1, 2, "good 2"));
        var export = send("GET", "/" + dataset + "/cimxml?branch=work&graph=cgmes:model:EQ", null);
        assertThat(export.body()).contains(">edit<", "Supersedes rdf:resource=\"urn:uuid:" + EQ).doesNotContain(id('9'));
        assertState(unsaved, "SAVING");
    }

    // [utest->dsn~import-saving~2]
    // [utest->dsn~background-saving~2]
    @Test
    void functionsThatWriteTheCommitWaitForTheSave() throws Exception {
        load(model(id('9'), "CoreEquipment", NORTH, T2, 1, "good"));
        createBranch("work");
        assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:names"), SHAPES, "Content-Type", TURTLE).statusCode()).isEqualTo(201);
        json(send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"names\",\"shapes\":[\"names\"]}]}", "Content-Type", JSON));
        HeldStore.hold(dataset);
        var main = loadEq();
        var work = loadLater("&branch=work", model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh 1"));
        var requests = new LinkedHashMap<String, Future<HttpResponse<String>>>();
        requests.put("export", waiting(() -> send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:EQ&scenarioTime=" + T1, null)));
        requests.put("period", waiting(() -> send("GET", "/" + dataset + "/cimxml?scenarioTime=" + T1 + "&until=" + T2, null)));
        requests.put("view", waiting(() -> send("GET", "/" + dataset + "/context/data?format=jsonld&scenarioTime=" + T1, null)));
        requests.put("copy", waiting(() -> post("/studies", "{'name':'copy-" + dataset + "','start':'" + T1 + "','end':'" + T2 + "'}")));
        requests.put("validation", waiting(() -> post("/validations?rules=names&scenarioTime=" + T1, "")));
        requests.put("calculation", waiting(() -> post("/calculations?scenarioTime=" + T1 + mas(NORTH), "{'module':'test','parameters':{}}")));
        requests.put("review", waiting(() -> post("/change-sets", "{'branch':'work','title':'x','status':'IN_REVIEW'}")));
        requests.put("edit", waiting(() -> update("INSERT DATA { GRAPH <http://example.org/g> { :a :b 'edited' } }")));
        requests.put("tag", waiting(() -> post("/version/tags", "{'name':'final','from':'" + main + "'}")));
        requests.put("branch", waiting(() -> post("/version/branches", "{'name':'later','from':'" + main + "'}")));
        assertState(main, "SAVING");
        // A query and an edit in a temporary branch of a saved commit do not wait.
        assertThat(select("EQ", "&scenarioTime=" + T1).body()).contains("good");
        HeldStore.open(dataset);
        assertState(work, "SAVED");
        for (var request : requests.entrySet()) {
            var response = request.getValue().get(30, TimeUnit.SECONDS);
            assertThat(response.statusCode()).as(request.getKey() + response.body()).isBetween(200, 204);
        }
        var merged = json(post("/version/merge", "{'into':'main','from':'work'}"));
        assertThat(merged.get("result").asString()).isEqualTo("NEW_COMMIT");
        send("DELETE", "/datasets/copy-" + dataset, null);
    }

    // [utest->dsn~background-saving~2]
    @Test
    void theAgreementToAProjectWaitsForTheSave() throws Exception {
        make("MASTER_DATA");
        json(post("/projects", "{'title':'line','branch':'line','target':'2030-01-01'}"));
        HeldStore.hold(dataset);
        var line = loadLater("&branch=line", model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
        var project = json("/projects").get(0).get("project").get("id").asString();
        var agreement = waiting(() -> post("/projects/" + project, "{'status':'AGREED','commit':'" + line + "'}"));
        assertState(line, "SAVING");
        HeldStore.open(dataset);
        json(agreement.get(30, TimeUnit.SECONDS));
    }

    // [utest->dsn~import-saving~2]
    // [utest->dsn~background-saving~2]
    @Test
    void afterAFailedSaveTheWaitingFunctionsFail() throws Exception {
        createBranch("work");
        HeldStore.hold(dataset);
        var lost = loadLater("&branch=work", model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
        var export = waiting(() -> send("GET", "/" + dataset + "/cimxml?branch=work&graph=cgmes:model:EQ", null));
        var review = waiting(() -> post("/change-sets", "{'branch':'work','title':'x','status':'IN_REVIEW'}"));
        var merge = waiting(() -> post("/version/merge", "{'into':'main','from':'work'}"));
        HeldStore.fail(dataset);
        assertProblem(export.get(), 404, "not_found");
        assertProblem(review.get(), 404, "not_found");
        assertThat(merge.get().statusCode()).as(merge.get().body()).isBetween(400, 499);
        assertThat(json("/change-sets")).isEmpty();
        assertState(lost, "FAILED");
    }

    // [utest->dsn~import-saving~2]
    @Test
    void theDeletionOfTheDatasetEndsTheSave() throws Exception {
        HeldStore.hold(dataset);
        var lost = loadEq();
        assertThat(send("DELETE", "/datasets/" + dataset, null).statusCode()).isEqualTo(204);
        HeldStore.open(dataset);
        assertThat(send("PUT", "/datasets/" + dataset + "?type=STUDY", null).statusCode()).isEqualTo(201);
        // The new dataset with the same name knows nothing about the old import.
        assertThat(send("GET", "/" + dataset + "/version/commits/" + lost + "/saving?wait=20", null).statusCode()).isEqualTo(404);
        assertThat(json("/cimxml/log")).isEmpty();
        assertState(loadEq(), "SAVED");
        assertThat(results()).containsExactly("DONE");
        assertThat(imports.of(dataset)).isEmpty();
    }

    // [utest->dsn~import-saving~2]
    @Test
    void theAutomaticValidationComesAfterTheSave() throws Exception {
        assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:names"), SHAPES, "Content-Type", TURTLE).statusCode()).isEqualTo(201);
        json(send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[{\"name\":\"names\",\"shapes\":[\"names\"],\"commit\":\"BACKGROUND\"}]}", "Content-Type", JSON));
        HeldStore.hold(dataset);
        var commit = loadEq();
        Thread.sleep(300);
        assertThat(json("/validations?commit=" + commit)).isEmpty();
        HeldStore.open(dataset);
        assertState(commit, "SAVED");
        for (int i = 0; json("/validations?commit=" + commit).isEmpty(); i++) {
            assertThat(i).as("The validation did not start.").isLessThan(200);
            Thread.sleep(25);
        }
    }

    // [utest->dsn~import-saving~2]
    @Test
    void importsAtTheSameTimeAreAllSaved() throws Exception {
        var all = java.util.stream.IntStream.range(0, 6).mapToObj(i -> clients.submit(() -> load(zip(model(id((char) ('1' + i)), "CoreEquipment", "http://example.org/grid" + i, T1, 1, "good " + i)),
                "application/zip", LATER))).toList();
        for (var one : all) {
            assertThat(one.get().statusCode()).as(one.get().body()).isEqualTo(202);
            assertState(id(one.get()), "SAVED");
        }
        assertThat(results()).hasSize(6).containsOnly("DONE");
        assertThat(json("/context").get("models")).hasSize(6);
    }

    // [utest->dsn~saving-events~1]
    @Test
    void aSubscriptionGetsTheStates() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good"));
        try (var before = new EventStream(client, request("GET", "/" + dataset + "/context/events?" + mas(NORTH), new byte[0]))) {
            assertThat(before.next()).contains("event:start");
            HeldStore.hold(dataset);
            var first = loadLater("", model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh 1", EQ));
            assertThat(List.of(before.next(), before.next())).anyMatch(text -> text.contains("event:saving") && text.contains("{\"commit\":\"" + first + "\",\"state\":\"SAVING\"}"))
                    .anyMatch(text -> text.contains("event:change"));
            try (var later = new EventStream(client, request("GET", "/" + dataset + "/models/events", new byte[0]))) {
                assertThat(later.next()).contains("event:start");
                assertThat(later.next()).contains("event:saving", first, "SAVING");
                HeldStore.fail(dataset);
                for (var stream : List.of(before, later)) {
                    var messages = List.of(stream.next(), stream.next());
                    assertThat(messages).anyMatch(text -> text.contains("event:saving") && text.contains(first) && text.contains("FAILED")).anyMatch(text -> text.contains("event:change") && text.contains("SSH"));
                }
                before.assertSilent();
            }
            HeldStore.open(dataset);
            // The browser had the lost data. It must read all names again.
            try (var again = new EventStream(client, request("GET", "/" + dataset + "/context/events?" + mas(NORTH) + "&since=" + first, new byte[0]))) {
                assertThat(again.next()).contains("event:change");
            }
        }
    }
}
