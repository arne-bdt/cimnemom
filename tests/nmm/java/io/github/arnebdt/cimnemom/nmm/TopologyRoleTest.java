package io.github.arnebdt.cimnemom.nmm;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** In a grid without connectivity nodes, the topology is an input. In all other grids, it is the result of a calculation. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0", "nmm.master-data-type=true"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TopologyRoleTest extends GridTestBase {

    private static final String COORDINATOR = "http://example.org/coordinator";
    private static final String CIM = "http://iec.ch/TC57/CIM100#";
    private static final String TERMINAL = id('7');
    private static final String SOUTH_EQ = id('8');
    private static final String SOUTH_SSH = id('9');
    private static final String SOUTH_TP = id('a');
    private static final String NORTH_EQ_GRAPH = "cgmes:model:EQ:example.org_north:20260101T003000Z";
    private static final String NORTH_TP_GRAPH = NORTH_EQ_GRAPH.replace("EQ", "TP");
    private static final String NORTH_SSH_GRAPH = NORTH_EQ_GRAPH.replace("EQ", "SSH");
    private static final String GLOBAL = "{\"profiles\":{\"EQ\":\"global\",\"SSH\":\"hourly\",\"SV\":\"hourly\",\"TP\":\"global\"}}";

    private static String with(String model, String statements) {
        return model.replace("</rdf:RDF>", statements + "</rdf:RDF>");
    }

    /** @param node the connectivity node, or null in a grid without them */
    private static String equipment(String id, String authority, int version, String name, String node) {
        return with(model(id, "CoreEquipment", authority, T1, version, name), "<cim:Terminal rdf:ID=\"_" + TERMINAL + "\"><cim:Terminal.ConductingEquipment rdf:resource=\"#_"
                + id('0') + "\"/>" + (node == null ? "" : "<cim:Terminal.ConnectivityNode rdf:resource=\"#_" + node + "\"/>") + "</cim:Terminal>");
    }

    private static String topology(String id, String authority, String... needs) {
        return with(model(id, "Topology", authority, T1, 1, "tp", needs), "<cim:Terminal rdf:about=\"#_" + TERMINAL + "\"><cim:Terminal.TopologicalNode rdf:resource=\"#_"
                + id('d') + "\"/></cim:Terminal>");
    }

    /** The north has no connectivity nodes, and the south has them. The topology names only EQ, as in CGMES 2.4.15. */
    private void loadBoth() throws Exception {
        load(equipment(EQ, NORTH, 1, "eq", null), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ), topology(TP, NORTH, EQ),
                equipment(SOUTH_EQ, SOUTH, 1, "eq", id('f')), model(SOUTH_SSH, "SteadyStateHypothesis", SOUTH, T1, 1, "ssh", SOUTH_EQ), topology(SOUTH_TP, SOUTH, SOUTH_EQ));
    }

    private void change(String graph, String update) throws Exception {
        var response = send("POST", "/" + dataset + "/update", "PREFIX cim: <" + CIM + "> WITH <" + graph + "> " + update, "Content-Type", "application/sparql-update");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    private void changeEquipment(String graph) throws Exception {
        change(graph, "DELETE { ?s cim:IdentifiedObject.name ?n } INSERT { ?s cim:IdentifiedObject.name 'new' } WHERE { ?s cim:IdentifiedObject.name ?n }");
    }

    private static List<String> topologies(JsonNode items) {
        return items.valueStream().filter(item -> item.get("profile").asString().equals("TP")).map(item -> item.get("mas").asString()).toList();
    }

    private void resolutions(String text) throws Exception {
        assertThat(send("PUT", "/" + dataset + "/time-resolutions", text, "Content-Type", "application/json").statusCode()).isIn(200, 201);
    }

    // [utest->dsn~topology-role~1]
    // [utest->dsn~context-interface~5]
    @Test
    void theTopologyStaysOnlyInAGridWithoutConnectivityNodes() throws Exception {
        loadBoth();
        assertThat(topologies(context("").get("models"))).containsExactlyInAnyOrder(NORTH, SOUTH);
        changeEquipment(NORTH_EQ_GRAPH);
        changeEquipment(NORTH_EQ_GRAPH.replace("north", "south"));
        var context = context("");
        assertThat(topologies(context.get("models"))).containsExactly(NORTH);
        assertThat(topologies(context.get("leftOut"))).containsExactly(SOUTH);
        for (var item : context.get("models")) {
            assertThat(item.get("result").asBoolean()).isFalse();
            assertThat(item.get("reason").asString().contains("terminals without a connection")).isEqualTo(item.get("profile").asString().equals("TP"));
        }
        for (var item : JsonMapper.shared().readTree(send("GET", "/" + dataset + "/models", null).body())) {
            assertThat(item.get("result").asBoolean()).isEqualTo(item.get("data").get("data").asString().startsWith("cgmes:model:TP:example.org_south"));
        }
    }

    // [utest->dsn~topology-role~1]
    @Test
    void theRoleFollowsTheEquipment() throws Exception {
        loadBoth();
        change(NORTH_EQ_GRAPH, "INSERT { ?t cim:Terminal.ConnectivityNode <urn:uuid:" + id('f') + "> } WHERE { ?t a cim:Terminal }");
        assertThat(topologies(context("").get("models"))).containsExactly(SOUTH);
        change(NORTH_EQ_GRAPH, "DELETE { ?t cim:Terminal.ConnectivityNode ?n } WHERE { ?t cim:Terminal.ConnectivityNode ?n }");
        assertThat(topologies(context("").get("models"))).containsExactlyInAnyOrder(NORTH, SOUTH);
        // A terminal that also the topology does not connect tells nothing about the role.
        change(NORTH_TP_GRAPH, "DELETE { ?t cim:Terminal.TopologicalNode ?n } WHERE { ?t cim:Terminal.TopologicalNode ?n }");
        changeEquipment(NORTH_EQ_GRAPH);
        assertThat(topologies(context("").get("models"))).containsExactly(SOUTH);
    }

    // [utest->dsn~topology-role~1]
    @Test
    void oneTopologyCanConnectTheGridsOfManyAuthorities() throws Exception {
        load(equipment(EQ, NORTH, 1, "eq", null), equipment(SOUTH_EQ, SOUTH, 1, "eq", id('f')), topology(TP, COORDINATOR, SOUTH_EQ, EQ));
        changeEquipment(NORTH_EQ_GRAPH);
        assertThat(topologies(context("").get("models"))).containsExactly(COORDINATOR);
    }

    // [utest->dsn~context-resolution~5]
    @Test
    void theLinkOfAnInputTopologyDoesNotSelectTheOperatingDataOfOneTime() throws Exception {
        // In CGMES 3.0, a topology names the SSH and not the EQ.
        load(equipment(EQ, NORTH, 1, "eq", null), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh 1", EQ), topology(TP, NORTH, SSH1),
                model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "ssh 2", EQ), model(SV, "StateVariables", NORTH, T2, 1, "sv", TP, SSH2));
        resolutions(GLOBAL);
        for (var parameters : List.of("", mas(NORTH), "&start=SV")) {
            var context = context("scenarioTime=" + T2 + parameters);
            assertThat(versions(context.get("models"))).as(parameters).containsExactly("EQ 1", "SSH 1", "SV 1", "TP 1");
            assertThat(select("SSH", "&scenarioTime=" + T2 + parameters).body()).contains("ssh 2").doesNotContain("ssh 1");
        }
        assertThat(select("SSH", "&scenarioTime=" + T1).body()).contains("ssh 1").doesNotContain("ssh 2");
        // A new SSH does not make the result of the other hour incorrect.
        change(NORTH_SSH_GRAPH, "DELETE { ?s cim:IdentifiedObject.name ?n } INSERT { ?s cim:IdentifiedObject.name 'new' } WHERE { ?s cim:IdentifiedObject.name ?n }");
        assertThat(versions(context("scenarioTime=" + T2).get("models"))).contains("SV 1", "TP 1");
    }

    // [utest->dsn~context-resolution~5]
    @Test
    void theContextContainsTheDataBehindAnInputTopology() throws Exception {
        // Only the topology names the SSH, and only the SSH names the EQ.
        load(equipment(EQ, NORTH, 1, "eq", null), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh 1", EQ), topology(TP, COORDINATOR, SSH1),
                model(SV, "StateVariables", COORDINATOR, T1, 1, "sv", TP));
        resolutions(GLOBAL);
        var all = List.of("EQ 1", "SSH 1", "SV 1", "TP 1");
        for (var parameters : List.of("", mas(COORDINATOR), "&start=SV", "&start=SV" + mas(COORDINATOR), "&start=TP" + mas(COORDINATOR))) {
            assertThat(versions(context("scenarioTime=" + T1 + parameters).get("models"))).as(parameters).isEqualTo(all);
        }
        assertThat(versions(context("model=urn:uuid:" + SV).get("models"))).isEqualTo(all);

        // At a different time, the context contains the SSH of this time. The result belongs to the other SSH.
        load(model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "ssh 2", EQ));
        assertThat(versions(context("scenarioTime=" + T2 + mas(COORDINATOR)).get("models"))).containsExactly("EQ 1", "SSH 1", "TP 1");
        assertThat(select("SSH", "&scenarioTime=" + T2 + mas(COORDINATOR)).body()).contains("ssh 2").doesNotContain("ssh 1");

        // After a change of the SSH, the result is old. A start and an exchanged model still give the exact versions.
        change(NORTH_SSH_GRAPH, "DELETE { ?s cim:IdentifiedObject.name ?n } INSERT { ?s cim:IdentifiedObject.name 'new' } WHERE { ?s cim:IdentifiedObject.name ?n }");
        var context = context("scenarioTime=" + T1 + mas(COORDINATOR));
        assertThat(versions(context.get("models"))).hasSize(3).contains("EQ 1", "TP 1");
        assertThat(versions(context.get("leftOut"))).containsExactly("SV 1");
        assertThat(versions(context("scenarioTime=" + T1 + "&start=SV" + mas(COORDINATOR)).get("models"))).isEqualTo(all);
        assertThat(versions(context("model=urn:uuid:" + SV).get("models"))).isEqualTo(all);
    }

    // [utest->dsn~context-resolution~5]
    @Test
    void anEquipmentThatNeedsOtherEquipmentIsNotOperatingData() throws Exception {
        load(equipment(EQ, NORTH, 1, "eq", null).replace("</md:FullModel>", "<md:Model.DependentOn rdf:resource=\"urn:uuid:" + SOUTH_EQ + "\"/></md:FullModel>"),
                equipment(SOUTH_EQ, SOUTH, 1, "eq", id('f')), topology(TP, COORDINATOR, EQ));
        var models = context(mas(COORDINATOR).substring(1)).get("models");
        assertThat(versions(models)).containsExactly("EQ 1", "EQ 1", "TP 1");
    }

    // [utest->dsn~context-resolution~5]
    @Test
    void aResultAfterAChangeOfTheEquipmentAgreesWithTheOldTopology() throws Exception {
        load(equipment(EQ, NORTH, 1, "eq", null), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh 1", EQ), topology(TP, NORTH, SSH1));
        changeEquipment(NORTH_EQ_GRAPH);
        assertThat(send("GET", "/" + dataset + "/cimxml?format=zip" + mas(NORTH), null).statusCode()).isEqualTo(200);
        var needs = context("").get("models").valueStream().map(item -> item.get("model").asString().replace("urn:uuid:", "")).toArray(String[]::new);
        load(model(SV, "StateVariables", NORTH, T1, 1, "sv", needs));
        assertThat(versions(context("").get("models"))).contains("SV 1", "EQ 2").hasSize(4);
    }

    // [utest->dsn~time-copy~3]
    @Test
    void aCopyToADifferentTimeContainsTheInputTopology() throws Exception {
        loadBoth();
        var response = send("POST", "/" + dataset + "/context/copy?scenarioTime=" + T1, "{\"scenarioTime\":\"" + T2 + "\"}", "Content-Type", "application/json");
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 201);
        assertThat(topologies(context("scenarioTime=" + T2).get("models"))).containsExactly(NORTH);
    }

    // [utest->dsn~topology-role~1]
    @Test
    void anExportAfterAChangeOfTheEquipmentContainsTheTopology() throws Exception {
        loadBoth();
        changeEquipment(NORTH_EQ_GRAPH);
        assertThat(send("GET", "/" + dataset + "/cimxml?format=zip" + mas(NORTH), null).statusCode()).isEqualTo(200);
        // The export gives the topology a new header that names the new equipment.
        var models = context(mas(NORTH)).get("models");
        var topology = models.valueStream().filter(item -> item.get("profile").asString().equals("TP")).findFirst().orElseThrow();
        assertThat(topology.get("version").asString()).isEqualTo("2");
        assertThat(topology.get("outdated").asBoolean()).isFalse();
    }

    // [utest->dsn~project-complete-models~5]
    @Test
    void aProjectFindsTheChangesOfAnInputTopology() throws Exception {
        requireTheTopologyInTheChanges(() -> { });
    }

    /** The service proposes "Market Time Unit" for TP. The confirmation of all proposals must not hide the changes. */
    // [utest->dsn~project-complete-models~5]
    // [utest->dsn~profile-types~3]
    @Test
    void theTypesDoNotHideTheChangesOfAnInputTopology() throws Exception {
        // A study keeps its projects. Master data cannot contain the proposed type of the topology.
        requireTheTopologyInTheChanges(() -> {
            assertThat(send("PUT", "/datasets/" + dataset + "/type", "\"STUDY\"", "Content-Type", "application/json").statusCode()).isEqualTo(204);
            var types = new TreeMap<String, String>();
            JsonMapper.shared().readTree(send("GET", "/" + dataset + "/profile-types", null).body()).get("proposals").properties().forEach(item -> types.put(item.getKey(), item.getValue().get("type").asString()));
            assertThat(types).containsEntry("TP", "market-time-unit");
            for (var branch : List.of("main", "a")) {
                assertThat(send("PUT", "/" + dataset + "/profile-types?branch=" + branch, JsonMapper.shared().writeValueAsString(Map.of("profiles", types)), "Content-Type", "application/json").statusCode()).isEqualTo(201);
            }
        });
    }

    /** A step of a test. */
    private interface Action {
        void run() throws Exception;
    }

    /** @param withProject what happens after the start of the project */
    private void requireTheTopologyInTheChanges(Action withProject) throws Exception {
        loadBoth();
        resolutions(GLOBAL);
        var project = JsonMapper.shared().readTree(send("POST", "/" + dataset + "/projects", "{\"title\":\"a\",\"branch\":\"a\",\"target\":\"2030-01-01\"}", "Content-Type", "application/json").body());
        withProject.run();
        var later = List.of(equipment(id('5'), NORTH, 2, "eq", null), equipment(id('6'), SOUTH, 2, "eq", id('f')), topology(id('b'), NORTH, id('5')), topology(id('c'), SOUTH, id('6')))
                .stream().map(model -> model.replace(T1, "2027-01-01T00:30:00Z").replace(id('d'), id('e'))).toArray(String[]::new);
        assertThat(load(zip(later), "application/zip", "branch=a").statusCode()).isEqualTo(201);
        var findings = JsonMapper.shared().readTree(send("GET", "/" + dataset + "/projects/" + project.get("id").asString(), null).body()).get("checks").get("findings");
        assertThat(findings.valueStream().filter(finding -> finding.get("kind").asString().equals("COMPLETE_MODEL")).map(finding -> finding.get("graph").asString()))
                .containsExactlyInAnyOrder(NORTH_EQ_GRAPH, NORTH_EQ_GRAPH.replace("north", "south"), NORTH_TP_GRAPH);
    }
}
