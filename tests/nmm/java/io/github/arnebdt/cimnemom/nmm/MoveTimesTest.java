package io.github.arnebdt.cimnemom.nmm;

import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.BORDER;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.COMMON;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.iri;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.uuid;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Moves of data that applies to more than one time, or that has a different time in the target. */
class MoveTimesTest extends MoveTestBase {

    private static final String CIM = "http://iec.ch/TC57/CIM100#";
    private static final String COMMON_GRAPH = "cgmes:common:EQ:example.org_common:20260101T003000Z";

    private static String later(String graph) {
        return graph.replace("T003000Z", "T013000Z");
    }

    private void loadCommon(String time, String voltage) throws Exception {
        var response = load(zip(MoveTestGrid.model("CoreEquipment", COMMON, time, MoveTestGrid.common().replace(">110<", ">" + voltage + "<"))), "application/zip", "kind=common");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    /** Equipment of the second time that uses the common data of this time. */
    private static String second(String authority, String objects) {
        return MoveTestGrid.model("CoreEquipment", authority, T2, objects, uuid("EquipmentBoundary" + BORDER + T1), uuid("CoreEquipment" + COMMON + T2));
    }

    private void resolutions(String text) throws Exception {
        assertThat(send("PUT", "/" + dataset + "/time-resolutions", "{\"profiles\":{" + text + "}}", "Content-Type", JSON).statusCode()).isBetween(200, 201);
    }

    private JsonNode move(String body, String time) throws Exception {
        var preview = preview(body, "?scenarioTime=" + time);
        assertThat(preview.get("isPossible").asBoolean()).as(preview.toString()).isTrue();
        var response = post("/moves?scenarioTime=" + time, body, "If-Match", "\"" + preview.get("commit").asString() + "\"");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return preview;
    }

    private String voltage(String time, String authority) throws Exception {
        return query("SELECT ?v { GRAPH ?g { <" + iri("v1") + "> <" + CIM + "VoltageLevel.BaseVoltage> ?b } GRAPH ?h { ?b <" + CIM + "BaseVoltage.nominalVoltage> ?v } }",
                "&scenarioTime=" + time + (authority == null ? "" : mas(authority)));
    }

    // [utest->dsn~move-commit~3]
    // [utest->dsn~move-times~2]
    @Test
    void eachTimeKeepsItsVersionOfTheCommonData() throws Exception {
        loadAll();
        loadCommon(T2, "115");
        load(second(NORTH, MoveTestGrid.north()), second(SOUTH, MoveTestGrid.south()),
                MoveTestGrid.model("SteadyStateHypothesis", NORTH, T2, MoveTestGrid.operation(), uuid("CoreEquipment" + NORTH + T2)));
        assertThat(move(open(FROM_NORTH, TO_SOUTH, "?scenarioTime=" + T1), T1).get("times")).hasSize(2);
        for (var authority : new String[] {null, SOUTH}) {
            assertThat(voltage(T1, authority)).isEqualTo("v\n110\n");
            assertThat(voltage(T2, authority)).isEqualTo("v\n115\n");
        }
        context("scenarioTime=" + T1);
        context("scenarioTime=" + T2);
    }

    // [utest->dsn~move-commit~3]
    @Test
    void theTimeSelectsTheCommonDataOfMovedObjects() throws Exception {
        loadAll();
        loadCommon(T2, "115");
        resolutions("\"EQ\":\"daily\",\"SSH\":\"hourly\"");
        // The equipment of the south applies to both times and has no link to common data.
        load(MoveTestGrid.model("CoreEquipment", SOUTH, T1, MoveTestGrid.south(), uuid("EquipmentBoundary" + BORDER + T1)).replace("<md:Model.version>1<", "<md:Model.version>2<")
                .replaceFirst(uuid("CoreEquipment" + SOUTH + T1), uuid("without")));
        load(second(NORTH, MoveTestGrid.north()));
        move(open(FROM_NORTH, TO_SOUTH, "?scenarioTime=" + T1), T1);
        // One link is sufficient. It does not select the version.
        assertThat(voltage(T1, SOUTH)).isEqualTo("v\n110\n");
        assertThat(voltage(T2, SOUTH)).isEqualTo("v\n115\n");
        assertThat(context("scenarioTime=" + T2 + mas(SOUTH)).get("models").toString()).contains(later(COMMON_GRAPH)).doesNotContain(COMMON_GRAPH);
    }

    // [utest->dsn~move-times~2]
    @Test
    void anObjectIsNotInTheCommonDataAndInTheGridAtTheSameTime() throws Exception {
        loadAll(eq(NORTH, T2, MoveTestGrid.north()), eq(SOUTH, T2, MoveTestGrid.south()));
        // The common data starts at the first time and applies to the second one also.
        var preview = move(request(FROM_NORTH, place("common", COMMON), selected("country"), ""), T2);
        assertThat(preview.get("times").toString()).isEqualTo("[\"" + T1 + "\",\"" + T2 + "\"]");
        assertThat(objectsIn(COMMON_GRAPH)).contains("country");
        assertThat(objectsIn(EQ_NORTH)).doesNotContain("country");
        assertThat(objectsIn(later(EQ_NORTH))).doesNotContain("country");
        // It also applies to the times before its start, because there is no earlier common data.
        var t0 = "2025-12-31T23:30:00Z";
        load(eq(NORTH, t0, MoveTestGrid.north()));
        assertThat(preview(request(FROM_NORTH, place("common", COMMON), only("patl"), ""), "?scenarioTime=" + T1).get("times")).hasSize(3);
    }

    // [utest->dsn~move-times~2]
    @Test
    void theTimesOfTheTargetAreAlsoTimesOfTheMove() throws Exception {
        loadAll(eq(NORTH, T2, MoveTestGrid.north()));
        resolutions("\"EQ\":\"daily\",\"SSH\":\"hourly\"");
        // The south has one equipment for the day.
        var preview = move(open(FROM_NORTH, TO_SOUTH, "?scenarioTime=" + T2), T2);
        assertThat(preview.get("times").toString()).isEqualTo("[\"" + T1 + "\",\"" + T2 + "\"]");
        assertThat(objectsIn(EQ_SOUTH)).contains("s1");
        assertThat(objectsIn(EQ_NORTH)).doesNotContain("s1");
        assertThat(objectsIn(later(EQ_NORTH))).doesNotContain("s1");
    }

    // [utest->dsn~move-times~2]
    @Test
    void anObjectOrAValueOfOnlyOneTimeGivesAProblem() throws Exception {
        loadAll(eq(NORTH, T2, MoveTestGrid.north()));
        resolutions("\"EQ\":\"daily\",\"SSH\":\"hourly\"");
        var body = open(FROM_NORTH, TO_SOUTH, "?scenarioTime=" + T1);
        assertThat(preview(body, "?scenarioTime=" + T1).get("problems")).isEmpty();
        // The order of the times is not important.
        for (var graph : new String[] {EQ_NORTH, later(EQ_NORTH)}) {
            change("DELETE WHERE { GRAPH <" + graph + "> { <" + iri("point") + "> ?p ?o } }");
            var absent = preview(body, "?scenarioTime=" + T1).get("problems");
            assertThat(absent.get(0).get("kind").asString()).isEqualTo("TIMES");
            assertThat(absent.get(0).get("text").asString()).contains(iri("point"));
            change("INSERT DATA { GRAPH <" + graph + "> { <" + iri("point") + "> a cim:RatioTapChangerTablePoint ; cim:RatioTapChangerTablePoint.RatioTapChangerTable <" + iri("table")
                    + "> ; cim:TapChangerTablePoint.step '1' } }");
        }
        assertThat(preview(body, "?scenarioTime=" + T1).get("problems")).isEmpty();
        change("DELETE WHERE { GRAPH <" + later(EQ_NORTH) + "> { <" + iri("b1-limit") + "> cim:CurrentLimit.normalValue ?o } }");
        assertThat(preview(body, "?scenarioTime=" + T1).get("problems").get(0).get("text").asString()).contains(iri("b1-limit"), "CurrentLimit.normalValue");
    }

    // [utest->dsn~move-times~2]
    @Test
    void commonDataCanGetAnObjectOfALaterTime() throws Exception {
        loadAll(eq(NORTH, T2, MoveTestGrid.north() + MoveTestGrid.named("GeographicalRegion", "new", "IdentifiedObject.description=" + "one")), eq(SOUTH, T2, MoveTestGrid.south()));
        move(request(FROM_NORTH, place("common", COMMON), "{\"object\":\"" + iri("new") + "\"}", ""), T2);
        assertThat(objectsIn(COMMON_GRAPH)).contains(iri("new"));
        // A different value is still a problem.
        change("DELETE WHERE { GRAPH <" + EQ_NORTH + "> { <" + iri("country") + "> cim:IdentifiedObject.name ?o } }");
        assertThat(preview(request(FROM_NORTH, place("common", COMMON), selected("country"), ""), "?scenarioTime=" + T2).get("problems").get(0).get("kind").asString()).isEqualTo("TIMES");
    }

    // [utest->dsn~move-times~2]
    @Test
    void equalBlankNodesOfTwoTimesAreEqual() throws Exception {
        loadAll(eq(NORTH, T2, MoveTestGrid.north()));
        resolutions("\"EQ\":\"daily\",\"SSH\":\"hourly\"");
        for (var graph : List.of(EQ_NORTH, later(EQ_NORTH))) {
            change("INSERT DATA { GRAPH <" + graph + "> { <" + iri("s1") + "> cim:test [ cim:part [ cim:value '1' ] ] } }");
        }
        var body = open(FROM_NORTH, TO_SOUTH, "?scenarioTime=" + T1);
        assertThat(preview(body, "?scenarioTime=" + T1).get("problems")).isEmpty();
        change("DELETE { GRAPH ?g { ?b cim:value '1' } } INSERT { GRAPH ?g { ?b cim:value '2' } } WHERE { GRAPH ?g { ?b cim:value '1' } FILTER(STR(?g) = '" + later(EQ_NORTH) + "') }");
        assertThat(preview(body, "?scenarioTime=" + T1).get("problems").get(0).get("kind").asString()).isEqualTo("TIMES");
    }
}
