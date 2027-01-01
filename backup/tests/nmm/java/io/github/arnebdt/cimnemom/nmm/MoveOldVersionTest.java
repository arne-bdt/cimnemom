package io.github.arnebdt.cimnemom.nmm;

import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.about;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.iri;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.named;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.terminal;
import static io.github.arnebdt.cimnemom.nmm.MoveTestGrid.uuid;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

/** New boundary points in CGMES 2.4.15. There, a boundary has two files, and the short names of their profiles contain the character "_". */
@SpringBootTest(classes = NmmApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-2.4.15")
class MoveOldVersionTest extends MoveTestBase {

    private static final String CIM = "http://iec.ch/TC57/2013/CIM-schema-cim16#";
    private static final String ENTSOE = "http://entsoe.eu/CIM/SchemaExtension/3/1#";
    private static final String NEW_BORDER = "http://example.org/north-south";
    private static final Map<String, String> PROFILES = Map.of("CoreEquipment", "http://entsoe.eu/CIM/EquipmentCore/3/1", "SteadyStateHypothesis", "http://entsoe.eu/CIM/SteadyStateHypothesis/1/1",
            "EquipmentBoundary", "http://entsoe.eu/CIM/EquipmentBoundary/3/1", "TopologyBoundary", "http://entsoe.eu/CIM/TopologyBoundary/3/1");

    private static String old(String profile, String authority, String objects, String... needs) {
        return MoveTestGrid.model(profile, authority, T1, objects, needs).replace("http://iec.ch/TC57/CIM100#", CIM).replace("http://iec.ch/TC57/ns/CIM/" + profile + "-EU/3.0", PROFILES.get(profile))
                .replace("<rdf:RDF", "<rdf:RDF xmlns:entsoe=\"" + ENTSOE + "\"");
    }

    /** The values that make a node to a boundary point. */
    private static String point(String type, String object) {
        var text = new StringBuilder("<entsoe:" + type + ".boundaryPoint>true</entsoe:" + type + ".boundaryPoint>");
        Map.of("fromEndIsoCode", "AA", "toEndIsoCode", "BB", "fromEndNameTso", "TSO A", "toEndNameTso", "TSO B").forEach((name, value) -> text.append("<entsoe:" + type + "." + name + ">" + value
                + "</entsoe:" + type + "." + name + ">"));
        return object.replaceFirst("</cim:" + type + ">$", text + "</cim:" + type + ">");
    }

    private void loadOld() throws Exception {
        var border = uuid("EquipmentBoundary" + MoveTestGrid.BORDER + T1);
        var level = "Equipment.EquipmentContainer>v1";
        load(old("EquipmentBoundary", MoveTestGrid.BORDER, named("Line", "border-line") + named("BaseVoltage", "base", "BaseVoltage.nominalVoltage=110")
                        + point("ConnectivityNode", named("ConnectivityNode", "border-node", "ConnectivityNode.ConnectivityNodeContainer>border-line"))),
                old("TopologyBoundary", MoveTestGrid.BORDER, named("TopologicalNode", "border-topology", "TopologicalNode.BaseVoltage>base", "TopologicalNode.ConnectivityNodeContainer>border-line")
                        + about("ConnectivityNode", "border-node", "ConnectivityNode.TopologicalNode>border-topology"), border),
                old("CoreEquipment", NORTH, named("Substation", "s1") + named("VoltageLevel", "v1", "VoltageLevel.Substation>s1", "VoltageLevel.BaseVoltage>base")
                        + named("ConnectivityNode", "n1", "ConnectivityNode.ConnectivityNodeContainer>v1") + named("Breaker", "b1", level) + terminal("b1-t", "b1", "n1")
                        + named("ACLineSegment", "line", "ConductingEquipment.BaseVoltage>base") + terminal("line-1", "line", "n1")
                        + named("Substation", "s2") + named("VoltageLevel", "v2", "VoltageLevel.Substation>s2", "VoltageLevel.BaseVoltage>base")
                        + named("ConnectivityNode", "n2", "ConnectivityNode.ConnectivityNodeContainer>v2") + terminal("line-2", "line", "n2")
                        + named("ACLineSegment", "half", "ConductingEquipment.BaseVoltage>base") + terminal("half-2", "half", "border-node"), border),
                old("SteadyStateHypothesis", NORTH, about("Breaker", "b1", "Switch.open=false"), uuid("CoreEquipment" + NORTH + T1)),
                old("CoreEquipment", SOUTH, named("ACLineSegment", "south-half", "ConductingEquipment.BaseVoltage>base") + terminal("south-half-t", "south-half", "border-node"), border));
    }

    private String topology(String graph) throws Exception {
        return query("PREFIX cim: <" + CIM + "> PREFIX entsoe: <" + ENTSOE + "> SELECT ?name ?short ?description ?voltage ?from ?tso ?end { GRAPH <" + graph + "> { <" + iri("n1")
                + "> cim:ConnectivityNode.TopologicalNode ?t . ?t a cim:TopologicalNode ; cim:IdentifiedObject.name ?name ; entsoe:IdentifiedObject.shortName ?short ; "
                + "cim:IdentifiedObject.description ?description ; cim:TopologicalNode.BaseVoltage ?voltage ; cim:TopologicalNode.ConnectivityNodeContainer ?line ; "
                + "entsoe:TopologicalNode.boundaryPoint true ; entsoe:TopologicalNode.fromEndName ?end . OPTIONAL { ?t entsoe:TopologicalNode.fromEndIsoCode ?from ; "
                + "entsoe:TopologicalNode.toEndNameTso ?tso } } }", "");
    }

    // [utest->dsn~move-border-templates~2]
    // [utest->dsn~move-border-points~2]
    // [utest->dsn~move-schemas~3]
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void thePointIsInTheTwoFilesOfTheBoundary(boolean isNew) throws Exception {
        loadOld();
        var graphs = query("SELECT DISTINCT ?g { GRAPH ?g { ?s ?p ?o } FILTER(STRSTARTS(STR(?g), 'cgmes:boundary:')) } ORDER BY ?g", "").lines().skip(1).toList();
        assertThat(graphs).as("the graphs of the boundary").hasSize(2);
        var first = preview(request(FROM_NORTH, TO_SOUTH, selected("s1"), ""));
        assertThat(first.get("boundaries").toString()).contains("CGMES 2.4.15");
        var answers = answers(first, "FROM_STAYING Terminal.ConnectivityNode BORDER line");
        var body = request(FROM_NORTH, TO_SOUTH, selected("s1"), isNew ? answers.replace("\"BORDER\"", "\"BORDER\",\"boundary\":\"" + NEW_BORDER + "\"") : answers);
        var preview = preview(body);
        assertThat(preview.get("isPossible").asBoolean()).as(preview.toString()).isTrue();
        var notes = preview.get("borderPoints").get(0).get("notes").valueStream().map(JsonNode::asString).toList();
        assertThat(notes).noneMatch(note -> note.contains("TPBD"));
        moved(body);
        var graph = isNew ? graphs.getLast().replace("example.org_border", "example.org_north-south") : graphs.getLast();
        assertThat(topology(graph).lines().skip(1)).containsExactly("line,line,line," + iri("base") + (isNew ? ",,,line" : ",AA,TSO B,line"));
        // The two files belong to the context of the two sides.
        for (var mas : new String[] {NORTH, SOUTH}) {
            var context = context("scenarioTime=" + T1 + mas(mas));
            assertThat(context.get("missing")).as(context.toString()).isEmpty();
            assertThat(context.get("models").valueStream().filter(item -> item.get("mas").asString().equals(isNew ? NEW_BORDER : MoveTestGrid.BORDER))).hasSize(2);
        }
    }
}
