package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Tests the selection of working data. The models have the same structure as the public test grids of ENTSO-E. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ContextTest extends GridTestBase {

    private static final String REGION = "http://example.org/region";

    private HttpResponse<String> checkVocabulary(String sparql, String type) throws Exception {
        return send("POST", "/" + dataset + "/vocabulary-check", sparql, "Content-Type", "application/sparql-" + type);
    }

    // [utest->dsn~vocabulary-check~2]
    @Test
    void findsIncorrectNamesInAQuery() throws Exception {
        var prefix = "PREFIX cim: <http://iec.ch/TC57/CIM100#> ";
        var query = prefix + "SELECT ?s ?o { GRAPH <cgmes:model:EQ> { ?s a cim:Breaker ; cim:Switch.%s ?o } }";
        var correct = checkVocabulary(query.formatted("normalOpen"), "query");
        assertThat(correct.body()).isEqualTo("{\"isValid\":true,\"findings\":[]}");
        assertThat(checkVocabulary(query.formatted("normalOpne"), "query").body())
                .contains("\"isValid\":false", "\"code\":\"unknown_property\"", "CIM100#Switch.normalOpne");
        assertThat(checkVocabulary(prefix + "INSERT DATA { GRAPH <cgmes:model:EQ> { <urn:x> a cim:Braker } }", "update").body()).contains("unknown_class");
        // The store also needs the prefix.
        assertThat(checkVocabulary("SELECT * { ?s a cim:Breaker }", "query").body()).contains("syntax_error");
        assertThat(checkVocabulary(NAME.formatted("SSH"), "query").body()).contains("\"isValid\":true");
        var report = "PREFIX c: <https://arne-bdt.github.io/cimnemom/vocabulary#> SELECT ?r { GRAPH <cgmes:context> { ?s a c:Selected ; c:reason ?r } }";
        assertThat(checkVocabulary(report, "query").body()).contains("\"isValid\":true");
    }

    private EventStream events(String parameters, String... headers) throws Exception {
        return new EventStream(client, request("GET", "/" + dataset + "/context/events?" + parameters, new byte[0], headers));
    }

    // [utest->dsn~context-events~3]
    @Test
    void aClientGetsTheNamesOfTheChangedGraphs() throws Exception {
        loadNorth();
        load(model(java.util.UUID.randomUUID().toString(), "CoreEquipment", SOUTH, T1, 1, "south"));
        var before = id(send("GET", "/" + dataset + "/context?" + mas(NORTH), null));
        try (var north = events(mas(NORTH)); var south = events("mas=" + encode(SOUTH) + "&scenarioTime=" + T1)) {
            assertThat(north.next()).contains("event:start", "id:" + before, "\"graphs\":[]");
            south.next();
            loadSecondSsh();
            var change = north.next();
            var commit = id(send("GET", "/" + dataset + "/context?" + mas(NORTH), null));
            // The results do not agree with the new input, thus they are not in the context any more.
            assertThat(change).contains("event:change", "id:" + commit, "\"cgmes:model:SSH\"", "\"cgmes:header:SSH\"", "\"cgmes:model:SV\"", "\"cgmes:model:TP\"")
                    .doesNotContain("cgmes:model:EQ", "example.org");
            // A change of other data has no message.
            put("<urn:a> <urn:b> 1");
            north.assertSilent();
            south.assertSilent();

            // A browser that connects again, or a client with older data, does not miss a change.
            for (var stream : List.of(events(mas(NORTH), "Last-Event-ID", before), events("since=" + before + mas(NORTH)),
                    events("since=" + commit + mas(NORTH), "Last-Event-ID", before))) {
                try (stream) {
                    assertThat(stream.next()).contains("event:change", "cgmes:model:SSH").doesNotContain("cgmes:model:EQ");
                }
            }
            try (var unknown = events("since=" + java.util.UUID.randomUUID() + mas(NORTH)); var same = events("since=" + commit + mas(NORTH))) {
                assertThat(unknown.next()).contains("event:change", "cgmes:model:SSH", "cgmes:model:EQ");
                assertThat(same.next()).contains("event:start");
            }
        }
    }

    // [utest->dsn~context-events~3]
    @Test
    void aSubscriptionWithoutATimeFollowsTheNewestScenarioTime() throws Exception {
        loadNorth();
        var before = id(send("GET", "/" + dataset + "/context?" + mas(NORTH), null));
        try (var newest = events(mas(NORTH)); var first = events("scenarioTime=" + T1 + mas(NORTH))) {
            assertThat(newest.next()).contains("event:start", "\"scenarioTime\":\"" + T1);
            first.next();
            load(model(id('c'), "SteadyStateHypothesis", NORTH, T2, 1, "ssh later", EQ));
            assertThat(newest.next()).contains("event:change", "\"scenarioTime\":\"" + T2, "cgmes:model:SSH").doesNotContain("cgmes:model:EQ");
            first.assertSilent();
            try (var late = events("since=" + before + mas(NORTH))) {
                assertThat(late.next()).contains("event:change", T2, "cgmes:model:SSH").doesNotContain("cgmes:model:EQ");
            }
        }
    }

    // [utest->dsn~context-events~3]
    @Test
    void aClientGetsTheNamesOfAllChangedWorkingData() throws Exception {
        loadNorth();
        var path = "/" + dataset + "/models/events";
        try (var all = new EventStream(client, request("GET", path, new byte[0]))) {
            assertThat(all.next()).contains("event:start").doesNotContain("scenarioTime");
            load(model(id('c'), "SteadyStateHypothesis", NORTH, T2, 1, "ssh later", EQ));
            assertThat(all.next()).contains("event:change", "[\"cgmes:model:SSH:example.org_north:20260101T013000Z\"]");
            // A change of data for an old scenario time also has a message.
            loadSecondSsh();
            assertThat(all.next()).contains("[\"cgmes:model:SSH:example.org_north:20260101T003000Z\"]");
        }
        for (var wrong : List.of("tag=x", "mas=" + encode(NORTH), "scenarioTime=" + T1)) {
            assertProblem(send("GET", path + "?" + wrong, null), 400, "invalid");
        }
    }

    // [utest->dsn~context-events~3]
    @Test
    void aSubscriptionNeedsAContextThatCanChange() throws Exception {
        loadNorth();
        var path = "/" + dataset + "/context/events?" + mas(NORTH);
        var commit = id(send("GET", "/" + dataset + "/context?" + mas(NORTH), null));
        for (var fixed : List.of("&commit=" + commit, "&tag=x", "&asOf=2026-01-01T00:00:00Z", "&since=x")) {
            assertProblem(send("GET", path + fixed, null), 400, "invalid");
        }
        assertThat(send("GET", path + "&branch=none", null).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/none/context/events", null).statusCode()).isEqualTo(404);
        assertThat(send("GET", path, null, "Origin", "http://example.org").statusCode()).isEqualTo(403);
        var branch = tools.jackson.databind.json.JsonMapper.shared().readTree(send("POST", "/" + dataset + "/version/branches", "{\"temporary\":true}", "Content-Type", "application/json").body()).get("name").asString();
        try (var stream = events("branch=" + branch + mas(NORTH))) {
            assertThat(stream.next()).contains("event:start");
            assertThat(send("DELETE", "/" + dataset + "/version/branches/" + branch, null).statusCode()).isBetween(200, 204);
            assertThat(stream.next()).contains("event:end", "not available");
            assertThat(stream.next()).isEqualTo(EventStream.CLOSED);
        }
    }

    // [utest->dsn~context-resolution~5]
    // [utest->dsn~context-report~3]
    @Test
    void takesTheResultsOnlyIfTheyAgreeWithTheNewestInputs() throws Exception {
        loadNorth();
        assertThat(versions(context(mas(NORTH)).get("models"))).containsExactly("EQ 1", "EQ 1", "SSH 1", "SV 1", "TP 1");
        loadSecondSsh();
        var context = context(mas(NORTH));
        assertThat(versions(context.get("models"))).containsExactly("EQ 1", "EQ 1", "SSH 2");
        assertThat(versions(context.get("leftOut"))).containsExactly("SV 1", "TP 1");
        assertThat(context.get("leftOut").get(0).get("reason").asString()).contains("version 1", "version 2");
        assertThat(context.get("missing")).isEmpty();
        // The report gives the reason for each selection.
        assertThat(context.get("models").toString()).contains("the newest input", "used by cgmes:model:SSH:example.org_north:20260101T003000Z");
    }

    // [utest->dsn~context-resolution~5]
    @Test
    void aStartUsesExactlyTheVersionsOfItsInputs() throws Exception {
        loadNorth();
        loadSecondSsh();
        var context = context("start=SV" + mas(NORTH));
        assertThat(versions(context.get("models"))).containsExactly("EQ 1", "EQ 1", "SSH 1", "SV 1", "TP 1");
        assertThat(versions(context.get("leftOut"))).containsExactly("SSH 2");
        assertThat(select("SSH", "&start=SV").body()).contains("ssh 1").doesNotContain("ssh 2");
        assertThat(select("SSH", "").body()).contains("ssh 2").doesNotContain("ssh 1");
        assertProblem(send("GET", "/" + dataset + "/context?start=DL", null), 404, "not_found");
    }

    // [utest->dsn~context-gaps~1]
    // [utest->dsn~context-queries~1]
    @Test
    void aQueryForDataThatWasLeftOutIsAnError() throws Exception {
        loadNorth();
        loadSecondSsh();
        var response = select("SV", "");
        assertProblem(response, 409, "model_conflict");
        assertThat(response.body()).contains("start=SV");
        // The query can also use a prefix, or the parameter for the default graph.
        var prefix = "PREFIX m: <cgmes:model:> SELECT * { GRAPH m:SV { ?s ?p ?o } }";
        assertProblem(send("GET", "/" + dataset + "/sparql?query=" + encode(prefix), null), 409, "model_conflict");
        assertProblem(send("GET", "/" + dataset + "/sparql?query=" + encode("ASK { ?s ?p ?o }") + "&default-graph-uri=cgmes:model:SV", null), 409, "model_conflict");
        assertProblem(send("GET", "/" + dataset + "/data?graph=cgmes:model:SV", null), 409, "model_conflict");
        assertThat(select("SV", "&start=SV").body()).contains("sv");
    }

    // [utest->dsn~context-resolution~5]
    // [utest->dsn~context-gaps~1]
    @Test
    void aMissingDependencyIsVisibleUntilItArrives() throws Exception {
        load(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh 1", EQ));
        var missing = context("").get("missing");
        assertThat(missing).hasSize(1);
        assertThat(missing.toString()).contains("urn:uuid:" + EQ, "cgmes:model:SSH:example.org_north");
        assertThat(select("SSH", "").body()).contains("ssh 1");
        assertProblem(select("EQ", ""), 409, "model_conflict");
        load(model(EQ, "CoreEquipment", NORTH, "2025-12-01T00:00:00Z", 1, "eq"));
        assertThat(context("scenarioTime=" + T1 + mas(NORTH)).get("missing")).isEmpty();
        assertThat(select("EQ", "&scenarioTime=" + T1).body()).contains("eq");
    }

    // [utest->dsn~context-parameters~1]
    // [utest->dsn~context-resolution~5]
    @Test
    void theScenarioTimeSelectsTheHour() throws Exception {
        loadNorth();
        load(model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "second hour", EQ));
        var response = select("SSH", "");
        assertProblem(response, 400, "invalid");
        assertThat(response.body()).contains(T1, T2);
        assertThat(select("SSH", "&scenarioTime=" + T2).body()).contains("second hour").doesNotContain("ssh 1");
        // The SSH of the second hour uses the EQ of the first hour.
        assertThat(select("EQ", "&scenarioTime=" + T2).body()).contains("eq");
        assertThat(select("SSH", "&scenarioTime=" + encode("2026-01-01T02:30:00+01:00")).body()).contains("second hour");
        assertProblem(select("SSH", "&scenarioTime=2026-01-02T00:00:00Z" + mas(NORTH)), 404, "not_found");
        assertProblem(select("SSH", mas("http://example.org/none") + "&scenarioTime=" + T1), 404, "not_found");
        assertProblem(select("SSH", "&scenarioTime=today"), 400, "invalid");
        assertProblem(select("SSH", "&start=SV&version=1"), 400, "invalid");
        assertProblem(select("SSH", "&model=" + SV + mas(NORTH)), 400, "invalid");
    }

    // [utest->dsn~context-resolution~5]
    @Test
    void findsExchangedModels() throws Exception {
        loadNorth();
        loadSecondSsh();
        assertThat(versions(context("version=2" + mas(NORTH)).get("models"))).containsExactly("EQ 1", "EQ 1", "SSH 2");
        assertThat(versions(context("version=1" + mas(NORTH)).get("models"))).containsExactly("EQ 1", "EQ 1", "SSH 1", "SV 1", "TP 1");
        assertThat(versions(context("model=" + SSH1).get("models"))).containsExactly("EQ 1", "EQ 1", "SSH 1");
        assertProblem(send("GET", "/" + dataset + "/context?version=7", null), 404, "not_found");
        assertProblem(send("GET", "/" + dataset + "/context?model=" + id('9'), null), 404, "not_found");
        // The two models need different versions of the same SSH.
        assertProblem(send("GET", "/" + dataset + "/context?model=" + SV + "&model=" + SSH2, null), 409, "model_conflict");
    }

    // [utest->dsn~context-resolution~5]
    @Test
    void anEarlierTimeGivesTheEarlierContext() throws Exception {
        loadNorth();
        var before = send("GET", "/" + dataset + "/version/branches/main", null).body().replaceAll("(?s).*\"commit\":\"([^\"]*)\".*", "$1");
        var time = JsonMapper.shared().readTree(send("GET", "/" + dataset + "/version/commits/" + before, null).body()).get("time").asString();
        loadSecondSsh();
        for (var parameters : List.of("commit=" + before, "asOf=" + encode(time))) {
            assertThat(versions(context(parameters + mas(NORTH)).get("models"))).containsExactly("EQ 1", "EQ 1", "SSH 1", "SV 1", "TP 1");
            assertThat(select("SSH", "&" + parameters).body()).contains("ssh 1");
        }
    }

    // [utest->dsn~context-queries~1]
    // [utest->dsn~context-report~3]
    @Test
    void anAnswerRefersToTheReport() throws Exception {
        loadNorth();
        var response = select("EQ", mas(NORTH));
        var link = response.headers().firstValue("Link").orElseThrow();
        assertThat(link).endsWith("rel=\"describedby\"");
        var report = send("GET", link.replaceAll("^<(.*?)>.*", "$1"), null);
        assertThat(versions(JsonMapper.shared().readTree(report.body()).get("models"))).hasSize(5);
        // A query can read the report also.
        assertThat(query("SELECT ?p { GRAPH <cgmes:context> { ?d <" + WorkingData.NS + "profile> ?p } } ORDER BY ?p", "")).isEqualTo("p\nEQ\nEQ\nSSH\nSV\nTP\n");
        assertThat(query("SELECT DISTINCT ?g { GRAPH ?g { ?s ?p ?o } FILTER (!STRSTARTS(STR(?g), 'cgmes:schema:')) } ORDER BY ?g", "").lines().skip(1)).containsExactly(
                "cgmes:boundary-header:EQ", "cgmes:boundary:EQ", "cgmes:context", "cgmes:header:EQ", "cgmes:header:SSH", "cgmes:header:SV", "cgmes:header:TP",
                "cgmes:model:EQ", "cgmes:model:SSH", "cgmes:model:SV", "cgmes:model:TP", "cgmes:profile-types");
        // Without a name of a context, the store answers the query alone.
        var plain = send("GET", "/" + dataset + "/sparql?query=" + encode("ASK { GRAPH <urn:x:g> { ?s ?p ?o } }"), null);
        assertThat(plain.headers().firstValue("Link")).isEmpty();
    }

    // [utest->dsn~context-queries~1]
    // [utest->dsn~managed-change~3]
    @Test
    void anUpdateChangesTheDataOfTheContext() throws Exception {
        loadNorth();
        load(model(id('5'), "CoreEquipment", SOUTH, T1, 1, "south"), model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "second hour", EQ));
        assertThat(select("EQ", "&scenarioTime=" + T1).body().lines().skip(1)).containsExactly("eq", "south");
        var insert = "INSERT DATA { GRAPH <cgmes:model:EQ> { <urn:x:a> a <http://iec.ch/TC57/CIM100#Breaker> ; <http://iec.ch/TC57/CIM100#IdentifiedObject.name> 'new' } }";
        var type = new String[] {"Content-Type", "application/sparql-update"};
        // With two grids, the place of the new object is not clear.
        assertProblem(send("POST", "/" + dataset + "/update?scenarioTime=" + T1, insert, type), 400, "invalid");
        assertThat(send("POST", "/" + dataset + "/update?scenarioTime=" + T1 + mas(NORTH), insert, type).statusCode()).isEqualTo(201);
        assertThat(select("EQ", "&scenarioTime=" + T1 + mas(SOUTH)).body()).doesNotContain("new");
        // The correction applies to each hour with this EQ immediately.
        assertThat(select("EQ", "&scenarioTime=" + T2 + mas(NORTH)).body()).contains("new");
        var context = context("scenarioTime=" + T2 + mas(NORTH));
        for (var item : context.get("models")) {
            boolean isSsh = item.get("profile").asString().equals("SSH");
            boolean isEq = item.get("data").asString().startsWith("cgmes:model:EQ");
            assertThat(item.get("edited").asBoolean()).isEqualTo(isEq);
            if (isSsh) {
                assertThat(item.get("uses").get(0).get("outdated").asBoolean()).isTrue();
            }
        }
        // The results of the first hour belong to the old EQ.
        assertThat(versions(context("scenarioTime=" + T1 + mas(NORTH)).get("leftOut"))).containsExactly("SV 1", "TP 1");
        // An earlier version never changes.
        assertProblem(send("POST", "/" + dataset + "/update?start=SV&scenarioTime=" + T1 + mas(NORTH), insert.replace("'new'", "'x'"), type), 400, "invalid");
    }

    // [utest->dsn~model-export~8]
    // [utest->dsn~cimxml-interface~17]
    @Test
    void anExportRegistersNewModelsOneTime() throws Exception {
        loadNorth();
        var type = new String[] {"Content-Type", "application/sparql-update"};
        // Without a change, the partner gets the models that the partner has already.
        assertThat(send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:SSH", null).body()).contains("rdf:about=\"urn:uuid:" + SSH1);
        var update = "INSERT DATA { GRAPH <cgmes:model:EQ> { <urn:x:a> a <http://iec.ch/TC57/CIM100#Breaker> } }";
        assertThat(send("POST", "/" + dataset + "/update", update, type).statusCode()).isEqualTo(201);
        var eq = send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:EQ", null).body();
        assertThat(eq).contains("<md:Model.version>2</md:Model.version>", "Supersedes rdf:resource=\"urn:uuid:" + EQ, "DependentOn rdf:resource=\"urn:uuid:" + id('b'))
                .doesNotContain("rdf:about=\"urn:uuid:" + EQ);
        var id = eq.replaceAll("(?s).*FullModel rdf:about=\"([^\"]*)\".*", "$1");
        // The SSH now needs the new EQ. Thus it is also a new model.
        var ssh = send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:SSH", null).body();
        assertThat(ssh).contains("<md:Model.version>2</md:Model.version>", "DependentOn rdf:resource=\"" + id + "\"");
        assertThat(send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:SSH", null).body()).isEqualTo(ssh);
        assertThat(versions(context("").get("models"))).containsExactly("EQ 1", "EQ 2", "SSH 2");
        // The old models stay available.
        assertThat(send("GET", "/" + dataset + "/cimxml?model=" + SSH1 + "&graph=cgmes:model:SSH", null).body()).contains("rdf:about=\"urn:uuid:" + SSH1);
        // The client imports its own export without a change.
        var again = load(zip(eq, ssh), "application/zip");
        assertThat(again.statusCode()).as(again.body() + eq).isEqualTo(204);
        assertProblem(send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:SV", null), 409, "model_conflict");
    }

    // [utest->dsn~context-neighbours~2]
    @Test
    void addsDataThatRefersToTheGrid() throws Exception {
        loadNorth();
        var period = CimXmlTest.dataset(id('6'), "DL", "diagram").replace("</dcat:Dataset>", "<dcterms:requires rdf:resource=\"urn:uuid:" + EQ + "\"/></dcat:Dataset>");
        load(period, period.replace(id('6'), id('7')).replace("example.org/border", "example.org/late").replace("2026-01-01T00:00:00Z", "2026-02-01T00:00:00Z"));
        var context = context("scenarioTime=" + T1 + mas(NORTH));
        assertThat(context.get("models").toString()).contains("cgmes:model:DL:example.org_border", "data that refers to the selected data").doesNotContain("example.org_late");
    }

    // [utest->dsn~shared-data~1]
    @Test
    void addsCommonDataOnlyTogetherWithAllOfItsGrids() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(id('5'), "CoreEquipment", SOUTH, T1, 1, "south"));
        assertThat(load(zip(model(id('6'), "DiagramLayout", REGION, T1, 1, "shared", EQ, id('5'))), "application/zip", "kind=common").statusCode()).isEqualTo(201);
        var shared = "cgmes:common:DL:example.org_region:20260101T003000Z";
        for (var parameters : List.of("", mas(NORTH) + mas(SOUTH), mas(SOUTH) + mas(NORTH) + "&scenarioTime=" + T1)) {
            assertThat(context(parameters).get("models").toString()).as(parameters).contains(shared);
        }
        assertThat(context(mas(NORTH)).get("models").toString()).doesNotContain(shared);
        // At a different time, the diagram must not add the grid of the first time to the context.
        load(model(id('7'), "CoreEquipment", NORTH, T2, 2, "eq later"));
        for (var parameters : List.of("", mas(NORTH))) {
            assertThat(context("scenarioTime=" + T2 + parameters).get("models").toString()).contains("cgmes:model:EQ:example.org_north:20260101T013000Z").doesNotContain(shared, "20260101T003000Z\",\"kind");
        }
        assertThat(context("scenarioTime=" + T1).get("models").toString()).contains(shared);
    }

    // [utest->dsn~context-interface~6]
    @Test
    void listsAllDataWithItsExchangedModels() throws Exception {
        loadNorth();
        loadSecondSsh();
        assertThat(send("PUT", "/" + dataset + "/time-resolutions", "{\"profiles\":{\"SSH\":\"hourly\"}}", "Content-Type", "application/json").statusCode()).isBetween(200, 299);
        var models = JsonMapper.shared().readTree(send("GET", "/" + dataset + "/models", null).body());
        assertThat(models).hasSize(5);
        for (var model : models) {
            var profile = model.get("data").get("profile").asString();
            boolean isSsh = profile.equals("SSH");
            assertThat(model.get("operating").asBoolean()).as(profile).isEqualTo(model.get("kind").asString().equals("grid") && !profile.equals("EQ"));
            assertThat(model.get("exchanged")).hasSize(isSsh ? 2 : 1);
            if (isSsh) {
                assertThat(model.get("exchanged").get(0).get("model").asString()).isEqualTo("urn:uuid:" + SSH2);
                assertThat(model.get("result").asBoolean()).isFalse();
            }
        }
        assertThat(models.toString()).contains("\"kind\":\"boundary\"", "\"result\":true", "\"applies\":{\"from\":\"2026-01-01T00:00:00Z\",\"until\":\"2026-01-01T01:00:00Z\"}");
    }

    // [utest->dsn~shacl-interface~3]
    @Test
    void validatesTheDataOfAContext() throws Exception {
        loadNorth();
        loadSecondSsh();
        var shapes = "PREFIX sh: <http://www.w3.org/ns/shacl#> PREFIX cim: <http://iec.ch/TC57/CIM100#> [] a sh:NodeShape ; "
                + "sh:targetClass cim:Breaker ; sh:property [ sh:path cim:IdentifiedObject.name ; sh:pattern '^ssh 1' ] .";
        var newest = send("POST", "/" + dataset + "/shacl?graph=cgmes:model:SSH", shapes, "Content-Type", TURTLE, "Accept", "application/n-triples");
        assertThat(newest.body()).as(newest.body()).contains("ssh 2");
        var old = send("POST", "/" + dataset + "/shacl?graph=cgmes:model:SSH&start=SV", shapes, "Content-Type", TURTLE, "Accept", "application/n-triples");
        assertThat(old.body()).contains("\"true\"").doesNotContain("ssh 2");
        assertThat(send("POST", "/" + dataset + "/shacl", shapes, "Content-Type", TURTLE).statusCode()).isEqualTo(200);
    }

    // [utest->dsn~sparql-parameters~1]
    @Test
    void aParameterCanNameAGraphOfTheContext() throws Exception {
        loadNorth();
        var query = "/" + dataset + "/sparql?query=" + encode("SELECT ?n { GRAPH $g { ?s <http://iec.ch/TC57/CIM100#IdentifiedObject.name> ?n } }") + "&$g=";
        assertThat(send("GET", query + encode("<cgmes:model:EQ>"), null, "Accept", "text/csv").body()).isEqualTo("n\r\neq\r\n");
        // This name has no data, and the context tells the reason.
        loadSecondSsh();
        assertProblem(send("GET", query + encode("<cgmes:model:SV>"), null), 409, "model_conflict");
    }

    private JsonNode differences(String parameters, String with) throws Exception {
        var response = send("GET", "/" + dataset + "/context/differences?" + parameters + "&with=" + encode(with), null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JsonMapper.shared().readTree(response.body());
    }

    private void power(String time, String values) throws Exception {
        var response = send("POST", "/" + dataset + "/update?scenarioTime=" + time + mas(NORTH), "PREFIX cim: <http://iec.ch/TC57/CIM100#> PREFIX xsd: <http://www.w3.org/2001/XMLSchema#>"
                + " INSERT DATA { GRAPH <cgmes:model:SSH> { " + values + " } }", "Content-Type", "application/sparql-update");
        assertThat(response.statusCode()).as(response.body()).isLessThan(300);
    }

    // [utest->dsn~context-differences~3]
    @Test
    void aClientCanCompareTwoStates() throws Exception {
        loadNorth();
        load(model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "ssh 2", EQ));
        assertThat(differences("scenarioTime=" + T2 + mas(NORTH), "scenarioTime=" + T1 + mas(NORTH)).get("graphs").toString())
                .contains("{\"graph\":\"cgmes:model:SV\",\"state\":\"MISSING\"}");
        power(T1, "<urn:uuid:a> cim:EnergyConsumer.p \"10.1\"^^xsd:float . <urn:uuid:b> cim:EnergyConsumer.p \"5\"^^xsd:float . <urn:uuid:c> cim:EnergyConsumer.p \"1.0\"^^xsd:float . <urn:uuid:old> a cim:Switch ; cim:Switch.open true");
        power(T2, "<urn:uuid:a> cim:EnergyConsumer.p \"10.3\"^^xsd:float . <urn:uuid:b> cim:EnergyConsumer.p \"-7\"^^xsd:float . <urn:uuid:c> cim:EnergyConsumer.p \"1\"^^xsd:float . <urn:uuid:new> a cim:Switch");
        var second = "scenarioTime=" + T2 + mas(NORTH);
        var result = differences(second, "scenarioTime=" + T1 + mas(NORTH));
        assertThat(result.get("graphs").toString()).contains("{\"graph\":\"cgmes:model:EQ\",\"state\":\"SAME\"}", "{\"graph\":\"cgmes:model:SSH\",\"state\":\"DIFFERENT\"}");
        var group = "{\"graph\":\"cgmes:model:SSH\",\"kind\":\"%s\",\"name\":\"http://iec.ch/TC57/CIM100#%s\",\"count\":%s}";
        // The consumer c has the same number. An object that exists on one side has no different values.
        assertThat(result.get("groups").toString()).contains(group.formatted("NEW", "Switch", 1), group.formatted("DELETED", "Switch", 1),
                group.formatted("VALUE", "EnergyConsumer.p", "2,\"largest\":-12,\"sum\":-11.8")).doesNotContain("Switch.open");
        assertThat(result.has("items")).isFalse();
        var name = "&graph=cgmes:model:SSH&name=" + encode("http://iec.ch/TC57/CIM100#EnergyConsumer.p");
        var items = differences(second + name, "scenarioTime=" + T1 + mas(NORTH)).get("items");
        assertThat(items.size()).isEqualTo(2);
        assertThat(items.get(0).get("object").asString()).isEqualTo("urn:uuid:b");
        assertThat(items.get(0).get("before").get(0).get("value").asString()).isEqualTo("5");
        assertThat(items.get(1).get("difference").asString()).isEqualTo("0.2");
        assertThat(differences(second + name + "&offset=1&limit=1", "scenarioTime=" + T1 + mas(NORTH)).get("items").get(0).get("object").asString()).isEqualTo("urn:uuid:a");
        assertThat(differences(second, second).get("groups").isEmpty()).isTrue();
    }

    /** A result of a different program has new identifiers. The node tells which voltage it is. */
    // [utest->dsn~context-differences~3]
    @Test
    void comparesObjectsWithoutAnIdentity() throws Exception {
        loadNorth();
        load(model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "ssh 2", EQ));
        var voltage = "<urn:uuid:%s> a cim:SvVoltage ; cim:SvVoltage.TopologicalNode <urn:uuid:%s> ; cim:SvVoltage.v \"%s\"^^xsd:float . ";
        power(T1, voltage.formatted("v1", "n1", "110") + voltage.formatted("v2", "n2", "220") + voltage.formatted("v3", "n3", "20") + voltage.formatted("v4", "n3", "21"));
        power(T2, voltage.formatted("w1", "n1", "111.5") + voltage.formatted("w2", "n2", "220.0") + voltage.formatted("w3", "n3", "20"));
        var second = "scenarioTime=" + T2 + mas(NORTH);
        var result = differences(second, "scenarioTime=" + T1 + mas(NORTH));
        var group = "{\"graph\":\"cgmes:model:SSH\",\"kind\":\"%s\",\"name\":\"http://iec.ch/TC57/CIM100#%s\",\"count\":%s}";
        // The node n3 has two old voltages. Then nothing tells which one is the same.
        assertThat(result.get("groups").toString()).contains(group.formatted("VALUE", "SvVoltage.v", "1,\"largest\":1.5,\"sum\":1.5"), group.formatted("NEW", "SvVoltage", 1),
                group.formatted("DELETED", "SvVoltage", 2)).doesNotContain("TopologicalNode", "type");
        var items = differences(second + "&graph=cgmes:model:SSH&name=" + encode("http://iec.ch/TC57/CIM100#SvVoltage.v"), "scenarioTime=" + T1 + mas(NORTH)).get("items");
        assertThat(items.get(0).get("object").asString()).isEqualTo("urn:uuid:w1");
    }

    // [utest->dsn~context-differences~3]
    @Test
    void aClientCanCompareTwoVersions() throws Exception {
        loadNorth();
        var first = context("mas=" + encode(NORTH)).get("commit").asString();
        power(T1, "<urn:uuid:a> cim:EnergyConsumer.p \"10\"^^xsd:float");
        var result = differences("mas=" + encode(NORTH), "commit=" + first + mas(NORTH));
        assertThat(result.get("otherCommit").asString()).isEqualTo(first);
        assertThat(result.get("groups").size()).isEqualTo(1);
        assertThat(result.get("groups").get(0).get("count").asInt()).isEqualTo(1);
        assertThat(send("GET", "/" + dataset + "/context/differences?with=" + encode("branch=nothing"), null).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/" + dataset + "/context/differences?with=&name=x", null).statusCode()).isEqualTo(400);
    }

    // [utest->dsn~context-events~3]
    @Test
    void theMessagesEndTogetherWithTheDataset() throws Exception {
        loadNorth();
        try (var context = events(mas(NORTH)); var all = new EventStream(client, request("GET", "/" + dataset + "/models/events", new byte[0]))) {
            context.next();
            all.next();
            assertThat(send("DELETE", "/datasets/" + dataset, null).statusCode()).isEqualTo(204);
            for (var stream : List.of(context, all)) {
                assertThat(stream.next()).contains("event:end", "not available");
                assertThat(stream.next()).isEqualTo(EventStream.CLOSED);
            }
        }
    }

    // [utest->dsn~context-events~3]
    @Test
    void aContextCanLoseItsDataAndGetItAgain() throws Exception {
        loadNorth();
        load(model(id('5'), "CoreEquipment", SOUTH, T1, 1, "south"));
        try (var south = events("mas=" + encode(SOUTH))) {
            south.next();
            var graphs = "<cgmes:%s:EQ:example.org_south:20260101T003000Z>";
            assertThat(update("DROP GRAPH " + graphs.formatted("model") + " ; DROP GRAPH " + graphs.formatted("model-info")).statusCode()).isEqualTo(201);
            assertThat(south.next()).contains("event:change", "\"cgmes:model:EQ\"");
            assertProblem(send("GET", "/" + dataset + "/context?mas=" + encode(SOUTH), null), 404, "not_found");
            load(model(id('6'), "CoreEquipment", SOUTH, T1, 2, "south again"));
            assertThat(south.next()).contains("event:change", "\"cgmes:model:EQ\"");
        }
    }

    // [utest->dsn~context-resolution~5]
    @Test
    void anAuthorityWithOnlyAnOldResultGetsTheReason() throws Exception {
        loadNorth();
        load(model(id('5'), "StateVariables", SOUTH, T1, 1, "merged", TP, SSH1));
        assertThat(versions(context("scenarioTime=" + T1 + mas(SOUTH)).get("models"))).contains("SV 1");
        loadSecondSsh();
        var answer = send("GET", "/" + dataset + "/context?scenarioTime=" + T1 + mas(SOUTH), null);
        assertProblem(answer, 409, "model_conflict");
        assertThat(answer.body()).contains("does not agree with the newest data", "set start=SV");
        assertThat(versions(context("start=SV&scenarioTime=" + T1 + mas(SOUTH)).get("models"))).contains("SV 1", "SSH 1");
    }
}
