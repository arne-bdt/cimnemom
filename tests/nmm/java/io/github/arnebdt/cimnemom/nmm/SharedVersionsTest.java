package io.github.arnebdt.cimnemom.nmm;

import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.BORDER;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.iri;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.uuid;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Grids that name different versions of one boundary. */
class SharedVersionsTest extends ValidationTestBase {

    private static final String T0 = "2025-12-31T00:00:00Z";
    private static final String OLD = "cgmes:boundary:EQ:example.org_border:20251231T000000Z";
    private static final String NEW = "cgmes:boundary:EQ:example.org_border:20260101T003000Z";
    private static final String OLD_ID = uuid("EquipmentBoundary" + BORDER + T0);
    private static final String NEW_ID = uuid("EquipmentBoundary" + BORDER + T1);
    private static final String UNKNOWN = id('7');

    /** One boundary point with its line. */
    private static String point(String name) {
        return MoveTestGrid.named("Line", name + "-line") + MoveTestGrid.named("ConnectivityNode", name, "ConnectivityNode.ConnectivityNodeContainer>" + name + "-line");
    }

    private static String border(String time, String... points) {
        var objects = new StringBuilder();
        for (var point : points) {
            objects.append(point(point));
        }
        return MoveTestGrid.model("EquipmentBoundary", BORDER, time, objects.toString());
    }

    /** A line to a boundary point. */
    private static String equipment(String authority, String point, String... needs) {
        var name = authority.substring(authority.lastIndexOf('/') + 1);
        return MoveTestGrid.model("CoreEquipment", authority, T1, MoveTestGrid.named("ACLineSegment", name) + MoveTestGrid.terminal(name + "-t", name, point), needs);
    }

    private static String eqId(String authority) {
        return uuid("CoreEquipment" + authority + T1);
    }

    /** Two versions of the boundary. The north still names the old one, and the south names the new one. */
    private void loadBoth() throws Exception {
        load(border(T0, "p1"), equipment(NORTH, "p1", OLD_ID));
        load(border(T1, "p1", "p2"), equipment(SOUTH, "p2", NEW_ID));
    }

    private static List<String> texts(JsonNode items, String member) {
        var result = new ArrayList<String>();
        items.forEach(item -> result.add(item.get(member).asString()));
        return result.stream().sorted().toList();
    }

    private void change(String text) throws Exception {
        var response = send("POST", "/" + dataset + "/update", "PREFIX cim: <http://iec.ch/TC57/CIM100#> " + text, "Content-Type", "application/sparql-update");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    private JsonNode item(JsonNode context, String start) {
        return context.get("models").valueStream().filter(item -> item.get("data").asString().startsWith(start)).findFirst().orElseThrow();
    }

    // [utest->dsn~shared-versions~1]
    // [utest->dsn~context-report~3]
    @Test
    void twoGridsCanNameTwoVersionsOfOneBoundary() throws Exception {
        loadBoth();
        var context = context("scenarioTime=" + T1);
        assertThat(texts(context.get("models"), "data")).contains(NEW, "cgmes:model:EQ:example.org_north:20260101T003000Z", "cgmes:model:EQ:example.org_south:20260101T003000Z").hasSize(3);
        assertThat(context.get("missing")).isEmpty();
        assertThat(context.get("missingObjects")).isEmpty();
        var north = item(context, "cgmes:model:EQ:example.org_north");
        assertThat(north.get("outdated").asBoolean()).isFalse();
        assertThat(texts(north.get("uses"), "data")).containsExactly(NEW);
        assertThat(context.get("notes")).hasSize(1);
        var note = context.get("notes").get(0);
        assertThat(note.get("neededBy").asString()).startsWith("cgmes:model:EQ:example.org_north");
        assertThat(note.get("named").asString()).isEqualTo(OLD);
        assertThat(note.get("used").toString()).isEqualTo("[\"" + NEW + "\"]");
        assertThat(note.get("text").asString()).contains(OLD, NEW);
        // The same applies to one authority, and to a version of the exchanged models.
        for (var parameters : List.of(mas(NORTH), "&version=1", "&start=EQ")) {
            assertThat(texts(context("scenarioTime=" + T1 + parameters).get("models"), "data")).as(parameters).contains(NEW).doesNotContain(OLD);
        }
        assertThat(query("SELECT ?n { GRAPH <cgmes:context> { ?d <https://arne-bdt.github.io/cimnemom/vocabulary#names> ?n } }", "&scenarioTime=" + T1)).isEqualTo("n\n" + OLD + "\n");
    }

    // [utest->dsn~shared-versions~1]
    @Test
    void theScenarioTimeSelectsTheBoundary() throws Exception {
        loadBoth();
        var before = "2025-12-31T12:30:00Z";
        load(MoveTestGrid.model("CoreEquipment", NORTH, before, MoveTestGrid.named("Line", "l"), NEW_ID));
        // The new boundary starts later, although the header names it.
        assertThat(texts(context("scenarioTime=" + before).get("models"), "data")).contains(OLD).doesNotContain(NEW);
        // Without an earlier version, the first one applies.
        load(MoveTestGrid.model("CoreEquipment", NORTH, "2025-12-01T00:30:00Z", MoveTestGrid.named("Line", "l"), NEW_ID));
        assertThat(texts(context("scenarioTime=2025-12-01T00:30:00Z").get("models"), "data")).contains(OLD).doesNotContain(NEW);
    }

    // [utest->dsn~shared-versions~1]
    @Test
    void anExplicitModelGetsTheBoundaryOfItsHeader() throws Exception {
        loadBoth();
        var context = context("model=" + eqId(NORTH));
        assertThat(texts(context.get("models"), "data")).contains(OLD).doesNotContain(NEW);
        assertThat(context.get("notes")).isEmpty();
        // Two models that do not agree get the valid version.
        assertThat(texts(context("model=" + eqId(NORTH) + "&model=" + eqId(SOUTH)).get("models"), "data")).contains(NEW).doesNotContain(OLD).hasSize(3);
        // The user can also select the boundary.
        assertThat(texts(context("model=" + eqId(SOUTH) + "&model=" + OLD_ID).get("models"), "data")).contains(OLD).doesNotContain(NEW);
    }

    // [utest->dsn~shared-versions~1]
    @Test
    void anUnknownBoundaryIsNotMissingIfThereIsAValidOne() throws Exception {
        load(equipment(NORTH, "p1", UNKNOWN));
        assertThat(texts(context("").get("missing"), "model")).containsExactly("urn:uuid:" + UNKNOWN);
        load(border(T0, "p1"));
        for (var parameters : List.of("", mas(NORTH), "&model=" + eqId(NORTH))) {
            var context = context(parameters);
            assertThat(context.get("missing")).as(parameters).isEmpty();
            assertThat(texts(context.get("models"), "data")).as(parameters).contains(OLD);
            assertThat(texts(context.get("notes"), "named")).containsExactly("urn:uuid:" + UNKNOWN);
            assertThat(context.get("missingObjects")).isEmpty();
        }
        var entry = json(send("GET", "/" + dataset + "/models", null)).valueStream().filter(item -> item.get("kind").asString().equals("grid")).findFirst().orElseThrow();
        assertThat(entry.get("missing")).isEmpty();
        assertThat(texts(entry.get("notes"), "named")).containsExactly("urn:uuid:" + UNKNOWN);
        // An unknown EQ of an SSH is still missing.
        load(model(SSH1, "SteadyStateHypothesis", SOUTH, T1, 1, "ssh", id('8')));
        assertThat(texts(context("").get("missing"), "model")).containsExactly("urn:uuid:" + id('8'));
    }

    // [utest->dsn~shared-versions~1]
    @Test
    void aKnownVersionTellsThatItReplacesAnUnknownModel() throws Exception {
        load(border(T0, "p1").replace("</md:FullModel>", "<md:Model.Supersedes rdf:resource=\"urn:uuid:" + UNKNOWN + "\"/></md:FullModel>"), equipment(NORTH, "p1", OLD_ID),
                model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", eqId(NORTH)), model(TP, "Topology", NORTH, T1, 1, "tp", SSH1, UNKNOWN));
        // Without this fact, a result with an unknown model is not in the context.
        var context = context(mas(NORTH));
        assertThat(context.get("leftOut")).isEmpty();
        assertThat(versions(context.get("models"))).containsExactly("EQ 1", "EQ 1", "SSH 1", "TP 1");
        assertThat(texts(context.get("notes"), "named")).containsExactly("urn:uuid:" + UNKNOWN);
    }

    // [utest->dsn~missing-shared-objects~1]
    @Test
    void theReportNamesAnObjectThatTheValidVersionDoesNotContain() throws Exception {
        load(border(T0, "p1", "p3"), equipment(NORTH, "p3", OLD_ID), border(T1, "p1"), equipment(SOUTH, "p4", UNKNOWN));
        for (var parameters : List.of("", mas(NORTH))) {
            var objects = context("scenarioTime=" + T1 + parameters).get("missingObjects").valueStream().filter(item -> item.get("neededBy").asString().contains("north")).toList();
            assertThat(objects).singleElement().satisfies(item -> {
                assertThat(item.get("object").asString()).isEqualTo(iri("p3"));
                assertThat(item.get("model").asString()).isEqualTo("urn:uuid:" + eqId(NORTH));
            });
        }
        // Nobody can read the unknown boundary. Thus the service examines all links.
        assertThat(texts(context("scenarioTime=" + T1 + mas(SOUTH)).get("missingObjects"), "object")).containsExactly(iri("p4"));
        // An export for the explicit version is complete.
        assertThat(context("model=" + eqId(NORTH)).get("missingObjects")).isEmpty();
    }

    // [utest->dsn~quality-gates~2]
    @Test
    void theGateNamesTheMissingObjects() throws Exception {
        putShapes("names", "@prefix sh: <http://www.w3.org/ns/shacl#> . @prefix cim: <http://iec.ch/TC57/CIM100#> . <urn:s> a sh:NodeShape ; sh:targetClass cim:ACLineSegment ;"
                + " sh:property <urn:p> . <urn:p> sh:path cim:IdentifiedObject.name ; sh:minCount 1 .");
        requireRules("{\"name\":\"g\",\"gate\":true,\"shapes\":[\"names\"],\"needs\":[\"EQ\"]}");
        load(border(T0, "p1", "p3"), border(T1, "p1"), equipment(NORTH, "p1", OLD_ID), equipment(SOUTH, "p3", OLD_ID));
        var validation = send("POST", "/" + dataset + "/validations?rules=g&scenarioTime=" + T1 + mas(NORTH), "");
        validations(json(validation).get("commit").asString());
        var scopes = json(send("GET", "/" + dataset + "/gates", null)).get("gates").get(0).get("scopes");
        assertThat(scopes).hasSize(2);
        assertThat(scopes.get(0).get("status").asString()).isEqualTo("PASSED");
        var south = scopes.get(1);
        assertThat(south.get("status").asString() + " " + south.get("cause").asString()).isEqualTo("NOT_PASSED NO_DATA");
        assertThat(south.get("models")).isEmpty();
        assertThat(south.get("objects")).hasSize(1);
        assertThat(south.get("objects").get(0).get("object").asString()).isEqualTo(iri("p3"));
        assertThat(south.get("objects").get(0).get("neededBy").asString()).contains("south");
    }

    // [utest->dsn~shared-versions~1]
    @Test
    void aResultStaysAfterANewBoundary() throws Exception {
        load(border(T0, "p1"), equipment(NORTH, "p1", OLD_ID), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", eqId(NORTH)), model(TP, "Topology", NORTH, T1, 1, "tp", SSH1),
                model(SV, "StateVariables", NORTH, T1, 1, "sv", TP, SSH1));
        load(border(T1, "p1", "p2"));
        for (var parameters : List.of("", mas(NORTH), "&start=SV")) {
            var context = context(parameters);
            assertThat(versions(context.get("models"))).as(parameters).containsExactly("EQ 1", "EQ 1", "SSH 1", "SV 1", "TP 1");
            assertThat(texts(context.get("models"), "data")).as(parameters).contains(NEW);
            assertThat(context.get("leftOut")).isEmpty();
            context.get("models").forEach(item -> assertThat(item.get("outdated").asBoolean()).isFalse());
        }
        // A new EQ still removes the results, because this reference is exact.
        load(equipment(NORTH, "p1", NEW_ID).replace("<md:Model.version>1<", "<md:Model.version>2<").replace(eqId(NORTH), id('9')));
        assertThat(versions(context(mas(NORTH)).get("leftOut"))).containsExactly("SV 1", "TP 1");
    }

    // [utest->dsn~model-export~6]
    @Test
    void anExportKeepsUnchangedModelsAndNamesTheValidBoundaryInNewOnes() throws Exception {
        loadBoth();
        var path = "/" + dataset + "/cimxml?graph=cgmes:model:EQ&scenarioTime=" + T1 + mas(NORTH);
        assertThat(send("GET", path, null).body()).contains("FullModel rdf:about=\"urn:uuid:" + eqId(NORTH), "DependentOn rdf:resource=\"urn:uuid:" + OLD_ID);
        change("INSERT DATA { GRAPH <cgmes:model:EQ:example.org_north:20260101T003000Z> { <" + iri("north") + "> cim:IdentifiedObject.description 'new' } }");
        assertThat(send("GET", path, null).body()).contains("DependentOn rdf:resource=\"urn:uuid:" + NEW_ID).doesNotContain("FullModel rdf:about=\"urn:uuid:" + eqId(NORTH), OLD_ID);
        // The same applies to a model that named an unknown boundary.
        load(MoveTestGrid.model("CoreEquipment", "http://example.org/west", T1, MoveTestGrid.named("Line", "w"), UNKNOWN));
        var west = path.replace("north", "west");
        assertThat(send("GET", west, null).body()).contains("DependentOn rdf:resource=\"urn:uuid:" + UNKNOWN);
        change("INSERT DATA { GRAPH <cgmes:model:EQ:example.org_west:20260101T003000Z> { <" + iri("w") + "> cim:IdentifiedObject.description 'new' } }");
        assertThat(send("GET", west, null).body()).contains("DependentOn rdf:resource=\"urn:uuid:" + NEW_ID).doesNotContain(UNKNOWN);
    }

    // [utest->dsn~shared-versions~1]
    @Test
    void aStudyGetsTheValidBoundary() throws Exception {
        loadBoth();
        var name = "study-" + dataset;
        var body = "{\"name\":\"" + name + "\",\"start\":\"" + T1 + "\",\"end\":\"" + T2 + "\"}";
        assertThat(send("POST", "/" + dataset + "/studies", body, "Content-Type", "application/json").statusCode()).isEqualTo(201);
        dataset = name;
        var context = context("");
        assertThat(texts(context.get("models"), "data")).contains(NEW).doesNotContain(OLD).hasSize(3);
        assertThat(context.get("missing")).isEmpty();
        assertThat(context.get("notes")).hasSize(1);
        assertThat(context.get("missingObjects")).isEmpty();
    }

    // [utest->dsn~shared-versions~1]
    // [utest->dsn~context-events~3]
    @Test
    void aNewBoundaryChangesTheContextOfEachGrid() throws Exception {
        load(border(T0, "p1"), equipment(NORTH, "p1", OLD_ID));
        try (var events = new EventStream(client, request("GET", "/" + dataset + "/context/events?" + mas(NORTH).substring(1), new byte[0]))) {
            assertThat(events.next().toString()).contains("start");
            load(border(T1, "p1", "p2"));
            assertThat(events.next().toString()).contains("cgmes:boundary:EQ");
        }
    }

    // [utest->dsn~shared-versions~1]
    @Test
    void aBoundaryAfterItsEndIsMissing() throws Exception {
        var border = CimXmlTest.dataset(uuid("dcat"), "BD", "b");
        load(border.replace("</dcat:Dataset>", "<dcat:endDate>2026-01-01T00:10:00Z</dcat:endDate></dcat:Dataset>"), equipment(NORTH, "p1", uuid("dcat")));
        assertThat(texts(context(mas(NORTH)).get("missing"), "model")).singleElement().asString().startsWith("cgmes:boundary:EQ:example.org_border");
    }
}
