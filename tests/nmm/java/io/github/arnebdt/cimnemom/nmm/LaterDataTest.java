package io.github.arnebdt.cimnemom.nmm;

import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Newer data for a later time, after a person changed the data of an earlier time. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LaterDataTest extends GridTestBase {

    private static final String T3 = "2026-01-01T02:30:00Z";
    private static final String HEADER = "Cimnemom-Changes-Left-Out";
    private static final String EQ_NAME = "cgmes:model:EQ:example.org_north:20260101T0";
    private static final String SSH_NAME = "cgmes:model:SSH:example.org_north:20260101T0";

    private void resolutions(String json) throws Exception {
        var response = send("PUT", "/" + dataset + "/time-resolutions", "{\"profiles\":{" + json + "}}", "Content-Type", "application/json");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    private void edit(String profile, String time, String name) throws Exception {
        var statement = "<http://iec.ch/TC57/CIM100#IdentifiedObject.name>";
        var graph = "GRAPH <cgmes:model:" + profile + ">";
        var response = send("POST", "/" + dataset + "/update?scenarioTime=" + time, "DELETE { %1$s { ?s %2$s ?n } } INSERT { %1$s { ?s %2$s '%3$s' } } WHERE { %1$s { ?s %2$s ?n } }"
                .formatted(graph, statement, name), "Content-Type", "application/sparql-update");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    /** A difference model for a different time than its base. It only changes the name. */
    private static String difference(char id, String base, String time, String oldName, String newName) {
        return CimXmlTest.difference(id(id), base, oldName, newName).replaceAll("<cim:Breaker (?s:.*?)</cim:Breaker>", "")
                .replaceAll("<md:Model.profile>.*?</md:Model.profile>", "<md:Model.scenarioTime>" + time + "</md:Model.scenarioTime>");
    }

    private static String left(HttpResponse<String> response) {
        return response.headers().firstValue(HEADER).orElse("");
    }

    // [utest->dsn~changes-left-out~1]
    @Test
    void theUserLearnsThatNewerEquipmentDoesNotContainAChange() throws Exception {
        resolutions("\"EQ\":\"global\",\"SSH\":\"hourly\"");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        edit("EQ", T1, "mine");
        assertThat(select("EQ", "&scenarioTime=" + T3).body()).contains("mine");
        var response = load(difference('7', EQ, T2, "eq", "eq 2"), difference('8', id('7'), T3, "eq 2", "eq 3"));
        // The change applied to all times, and now it does not apply to the later ones.
        assertThat(select("EQ", "&scenarioTime=" + T1).body()).contains("mine");
        assertThat(select("EQ", "&scenarioTime=" + T3).body()).contains("eq 3").doesNotContain("mine");
        assertThat(left(response)).contains(EQ_NAME + "03000Z", EQ_NAME + "13000Z", "1 more", "applied");
        var log = JsonMapper.shared().readTree(send("GET", "/" + dataset + "/cimxml/log", null).body()).get(0);
        assertThat(log.get("result").asString()).isEqualTo("DONE");
        assertThat(log.get("detail").asString()).isEqualTo(left(response));
    }

    /** A chain of hours is the usual form of a delivery. A change of one hour must not stop it. */
    // [utest->dsn~changes-left-out~1]
    @Test
    void aChangeOfAnHourDoesNotStopTheNextHours() throws Exception {
        resolutions("\"EQ\":\"global\",\"SSH\":\"hourly\"");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "a", EQ));
        edit("SSH", T1, "mine");
        assertThat(left(load(difference('7', SSH1, T2, "a", "b")))).contains(SSH_NAME + "03000Z", SSH_NAME + "13000Z", "different time");
        assertThat(select("SSH", "&scenarioTime=" + T1).body()).contains("mine");
        assertThat(select("SSH", "&scenarioTime=" + T2).body()).contains("b").doesNotContain("mine");
        // The next hour starts from data without a change.
        assertThat(left(load(difference('8', id('7'), T3, "b", "c")))).isEmpty();
        // A new version of an hour that starts from a different hour also replaces a change.
        edit("SSH", T3, "mine 3");
        load(model(SSH2, "SteadyStateHypothesis", NORTH, T1, 2, "a2", EQ));
        assertThat(left(load(difference('9', SSH2, T3, "a2", "c2")))).contains(SSH_NAME + "23000Z", "Only the history").doesNotContain(SSH_NAME + "03000Z");
    }

    // [utest->dsn~changes-left-out~1]
    @Test
    void anExportedChangeIsInTheNextDifference() throws Exception {
        resolutions("\"EQ\":\"global\"");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        edit("EQ", T1, "mine");
        var xml = send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:EQ&scenarioTime=" + T1, null).body();
        var exported = xml.replaceAll("(?s).*FullModel rdf:about=\"urn:uuid:([^\"]*)\".*", "$1");
        assertThat(left(load(difference('7', exported, T2, "mine", "next")))).isEmpty();
        assertThat(select("EQ", "&scenarioTime=" + T2).body()).contains("next");
    }

    // [utest->dsn~context-resolution~4]
    // [utest->dsn~context-report~2]
    @Test
    void theReportTellsThatALinkHidesNewerEquipment() throws Exception {
        resolutions("\"EQ\":\"global\",\"DL\":\"global\"");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "old"), model(id('5'), "DiagramLayout", NORTH, T1, 1, "dl", EQ));
        load(model(id('9'), "CoreEquipment", NORTH, T2, 2, "new"));
        assertThat(select("EQ", "&scenarioTime=" + T2).body()).contains("old").doesNotContain("new");
        var left = context("scenarioTime=" + T2).get("leftOut");
        assertThat(left).hasSize(1);
        assertThat(left.get(0).get("newer").asBoolean()).isTrue();
        assertThat(left.get(0).get("reason").asString()).contains("cgmes:model:DL:example.org_north:20260101T003000Z refers to", EQ_NAME + "03000Z");
    }

    // [utest->dsn~changes-left-out~1]
    @Test
    void aFullModelTellsWhichChangesItPossiblyReplaces() throws Exception {
        resolutions("\"EQ\":\"global\",\"SSH\":\"hourly\"");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "a", EQ));
        edit("EQ", T1, "mine");
        edit("SSH", T1, "mine");
        // A usual delivery of the next hour has no text, although the hour before contains a change.
        assertThat(left(load(model(SSH2, "SteadyStateHypothesis", NORTH, T2, 2, "b", EQ)))).isEmpty();
        var response = load(model(id('7'), "CoreEquipment", NORTH, T2, 2, "eq 2"));
        assertThat(left(response)).contains(EQ_NAME + "03000Z", EQ_NAME + "13000Z", "possibly do not contain", "applied").doesNotContain(SSH_NAME);
        // The next one replaces data without a change.
        assertThat(left(load(model(id('8'), "CoreEquipment", NORTH, T3, 3, "eq 3")))).isEmpty();
        // A full model of the same hour.
        assertThat(left(load(model(id('9'), "SteadyStateHypothesis", NORTH, T1, 3, "c", EQ)))).contains(SSH_NAME + "03000Z", "only the history").doesNotContain(EQ_NAME);
    }

    /** An archive with a full model and a chain of hours, also in Jelly. Nobody changed the data, thus there is no text. */
    // [utest->dsn~changes-left-out~1]
    @Test
    void usualDeliveriesHaveNoText() throws Exception {
        for (var resolution : new String[] {null, "hourly", "quarter-hourly", "global"}) {
            createDataset();
            if (resolution != null) {
                resolutions("\"EQ\":\"global\",\"SSH\":\"" + resolution + "\"");
            }
            assertThat(left(load(difference('8', id('7'), T3, "b", "c"), model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"),
                    model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "a", EQ), difference('7', SSH1, T2, "a", "b")))).as(resolution).isEmpty();
            assertThat(left(load(difference('9', id('8'), "2026-01-01T03:30:00Z", "c", "d")))).as(resolution).isEmpty();
            assertThat(left(load(model(SSH2, "SteadyStateHypothesis", NORTH, T1, 2, "a2", EQ)))).as(resolution).isEmpty();
        }
    }

    // [utest->dsn~changes-left-out~1]
    @Test
    void aCopyOfAnEditedStudyKeepsTheChange() throws Exception {
        resolutions("\"EQ\":\"global\"");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        edit("EQ", T1, "mine");
        var name = "study-" + UUID.randomUUID();
        assertThat(send("POST", "/" + dataset + "/scenarios", "{\"name\":\"" + name + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-02T00:00:00Z\"}",
                "Content-Type", "application/json").statusCode()).isEqualTo(201);
        dataset = name;
        assertThat(select("EQ", "&scenarioTime=" + T2).body()).contains("mine");
        // The study contains only the changed EQ, and not the exchanged one from which this difference starts.
        assertProblem(load(zip(difference('7', EQ, T2, "eq", "eq 2")), "application/zip"), 409, "model_conflict");
        assertThat(left(load(model(id('8'), "CoreEquipment", NORTH, T2, 2, "eq 3")))).contains(EQ_NAME + "03000Z", "applied");
    }

    // [utest->dsn~changes-left-out~1]
    @Test
    void aCopyForADifferentTimeContainsTheChange() throws Exception {
        resolutions("\"EQ\":\"global\",\"SSH\":\"hourly\"");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "a", EQ));
        edit("SSH", T1, "mine");
        var copy = send("POST", "/" + dataset + "/context/copy?scenarioTime=" + T1, "{\"scenarioTime\":\"" + T2 + "\"}", "Content-Type", "application/json");
        assertThat(copy.statusCode()).as(copy.body()).isEqualTo(201);
        assertThat(select("SSH", "&scenarioTime=" + T2).body()).contains("mine");
        // The import replaces the copy. Nobody exchanged it.
        assertThat(left(load(difference('7', SSH1, T2, "a", "b")))).contains(SSH_NAME + "13000Z", "Only the history");
    }
}
