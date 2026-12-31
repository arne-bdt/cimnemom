package io.github.arnebdt.cimnemom.nmm;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Newer data for a later time, after a person changed the data of an earlier time. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LaterDataTest extends GridTestBase {

    private static final String T3 = "2026-01-01T02:30:00Z";
    private static final String EQ_NAME = "cgmes:model:EQ:example.org_north:20260101T0";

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

    /** An import overrides. The change stays in the data of its own time, and nobody gets a message. */
    // [utest->dsn~model-import~5]
    @Test
    void newerEquipmentAppliesWithoutAChangeOfAUser() throws Exception {
        resolutions("\"EQ\":\"global\",\"SSH\":\"hourly\"");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        edit("EQ", T1, "mine");
        assertThat(select("EQ", "&scenarioTime=" + T3).body()).contains("mine");
        load(difference('7', EQ, T2, "eq", "eq 2"), difference('8', id('7'), T3, "eq 2", "eq 3"));
        assertThat(select("EQ", "&scenarioTime=" + T1).body()).contains("mine");
        assertThat(select("EQ", "&scenarioTime=" + T3).body()).contains("eq 3").doesNotContain("mine");
        var log = JsonMapper.shared().readTree(send("GET", "/" + dataset + "/cimxml/log", null).body()).get(0);
        assertThat(log.get("result").asString()).isEqualTo("DONE");
        assertThat(log.path("detail").asString("")).isEmpty();
    }

    /** A chain of hours is the usual form of a delivery. A change of one hour must not stop it. */
    // [utest->dsn~model-import~5]
    @Test
    void aChangeOfAnHourDoesNotStopTheNextHours() throws Exception {
        resolutions("\"EQ\":\"global\",\"SSH\":\"hourly\"");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "a", EQ));
        edit("SSH", T1, "mine");
        load(difference('7', SSH1, T2, "a", "b"));
        assertThat(select("SSH", "&scenarioTime=" + T1).body()).contains("mine");
        assertThat(select("SSH", "&scenarioTime=" + T2).body()).contains("b").doesNotContain("mine");
        // A full model of the same hour replaces the change.
        load(model(id('9'), "SteadyStateHypothesis", NORTH, T1, 3, "c", EQ));
        assertThat(select("SSH", "&scenarioTime=" + T1).body()).contains("c").doesNotContain("mine");
    }

    /** The result is the same as if nobody had changed the data. The history keeps the change. */
    // [utest->dsn~model-import~5]
    // [utest->dsn~difference-model-import~10]
    @Test
    void aDifferenceForTheSameTimeReplacesTheChangesOfAUser() throws Exception {
        resolutions("\"EQ\":\"global\",\"SSH\":\"hourly\"");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "a", EQ));
        edit("EQ", T1, "my grid");
        var added = "INSERT DATA { GRAPH <cgmes:model:EQ> { <urn:x> <http://iec.ch/TC57/CIM100#IdentifiedObject.name> 'added' } }";
        assertThat(send("POST", "/" + dataset + "/update?scenarioTime=" + T1, added, "Content-Type", "application/sparql-update").statusCode()).isEqualTo(201);
        edit("SSH", T1, "my value");
        load(difference('7', EQ, T1, "eq", "eq 2"), difference('8', SSH1, T1, "a", "b"));
        assertThat(select("EQ", "&scenarioTime=" + T1).body()).contains("eq 2").doesNotContain("my grid", "added");
        assertThat(select("SSH", "&scenarioTime=" + T1).body()).contains("b").doesNotContain("my value");
        // This is also the case after an export of the change. The next difference starts from the model that the sender knows.
        edit("EQ", T1, "my grid 2");
        send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:EQ&scenarioTime=" + T1, null);
        load(difference('9', id('7'), T1, "eq 2", "eq 3").replace("<md:Model.scenarioTime>", "<md:Model.version>9</md:Model.version><md:Model.scenarioTime>"));
        assertThat(select("EQ", "&scenarioTime=" + T1).body()).contains("eq 3").doesNotContain("my grid 2");
    }

    /** Also if the user deleted all data. */
    // [utest->dsn~model-import~5]
    @Test
    void aDifferenceBringsBackDeletedData() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var delete = "DELETE WHERE { GRAPH <cgmes:model:EQ> { ?s ?p ?o } }";
        assertThat(send("POST", "/" + dataset + "/update", delete, "Content-Type", "application/sparql-update").statusCode()).isEqualTo(201);
        assertThat(select("EQ", "").body()).doesNotContain("eq");
        load(difference('7', EQ, T1, "eq", "eq 2"));
        assertThat(select("EQ", "").body()).contains("eq 2");
    }

    /** A client cancels an import. Its model is in the history, but not in the data. */
    // [utest->dsn~difference-model-import~10]
    @Test
    void aCancelledImportDoesNotStopTheNextDifference() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        load(difference('7', EQ, T1, "eq", "wrong"));
        var wrong = JsonMapper.shared().readTree(send("GET", "/" + dataset + "/cimxml/log", null).body()).get(0).get("commit").asString();
        var answer = send("POST", "/" + dataset + "/version/revert", "{\"commit\":\"" + wrong + "\"}", "Content-Type", "application/json");
        assertThat(answer.statusCode()).as(answer.body()).isLessThan(300);
        assertThat(select("EQ", "").body()).contains("eq").doesNotContain("wrong");
        load(difference('8', EQ, T1, "eq", "right"));
        assertThat(select("EQ", "").body()).contains("right");
    }

    // [utest->dsn~model-import~5]
    @Test
    void anExportedChangeIsInTheNextDifference() throws Exception {
        resolutions("\"EQ\":\"global\"");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        edit("EQ", T1, "mine");
        var xml = send("GET", "/" + dataset + "/cimxml?graph=cgmes:model:EQ&scenarioTime=" + T1, null).body();
        var exported = xml.replaceAll("(?s).*FullModel rdf:about=\"urn:uuid:([^\"]*)\".*", "$1");
        load(difference('7', exported, T2, "mine", "next"));
        assertThat(select("EQ", "&scenarioTime=" + T2).body()).contains("next");
    }

    // [utest->dsn~context-resolution~5]
    // [utest->dsn~context-report~3]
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
}
