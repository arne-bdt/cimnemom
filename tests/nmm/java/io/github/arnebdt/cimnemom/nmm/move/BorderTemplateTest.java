package io.github.arnebdt.cimnemom.nmm.move;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.shacl.ShaclValidator;
import org.apache.jena.shacl.Shapes;
import org.apache.jena.shacl.validation.ReportEntry;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.exec.UpdateExec;
import org.apache.jena.sparql.syntax.syntaxtransform.UpdateTransformOps;
import org.apache.jena.update.UpdateRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The supplied templates for boundary points, and the errors of other ones. The test needs no schema, thus it also examines the template for the older version. */
// [utest->dsn~move-border-templates~2]
class BorderTemplateTest {

    private static final String CIM = "http://iec.ch/TC57/CIM100#";
    /** Two grids: the line of the source and the switch of the target have the same node. The boundary has one point of this border, and one point of a different border. */
    private static final String DATA = """
            PREFIX cim: <http://iec.ch/TC57/CIM100#> PREFIX eu: <http://iec.ch/TC57/CIM100-European#> PREFIX nc: <https://cim4.eu/ns/nc#>
            PREFIX entsoe: <http://entsoe.eu/CIM/SchemaExtension/3/1#> PREFIX : <urn:uuid:>
            GRAPH :from_EQ { :node a cim:ConnectivityNode ; cim:IdentifiedObject.name "N" ; cim:ConnectivityNode.ConnectivityNodeContainer :level . :level a cim:VoltageLevel ; cim:VoltageLevel.Substation :station .
              :station a cim:Substation . :line a cim:ACLineSegment ; cim:IdentifiedObject.name "L" ; cim:ConductingEquipment.BaseVoltage :voltage .
              :lineEnd a cim:Terminal ; cim:Terminal.ConductingEquipment :line ; cim:Terminal.ConnectivityNode :node .
              :fromArea a cim:ControlArea ; cim:ControlArea.type cim:ControlAreaTypeKind.Interchange }
            GRAPH :to_EQ { :toArea a cim:ControlArea ; cim:ControlArea.type cim:ControlAreaTypeKind.Interchange . :switchEnd a cim:Terminal ; cim:Terminal.ConductingEquipment :switch ; cim:Terminal.ConnectivityNode :node . :switch a cim:Breaker }
            GRAPH :boundary_EQ { :oldLine a cim:Line ; cim:Line.Region :region . :oldNode a cim:ConnectivityNode ; cim:ConnectivityNode.ConnectivityNodeContainer :oldLine ;
              entsoe:ConnectivityNode.boundaryPoint true ; entsoe:ConnectivityNode.fromEndIsoCode "AA" ; entsoe:ConnectivityNode.toEndIsoCode "BB" .
              :oldPoint a eu:BoundaryPoint ; eu:BoundaryPoint.ConnectivityNode :oldNode ; eu:BoundaryPoint.fromEndIsoCode "AA" ; eu:BoundaryPoint.toEndIsoCode "BB" .
              :ncPoint a nc:BoundaryPoint ; nc:CommonResponsibilityPoint.ConnectivityNode :oldNode ; nc:BoundaryPoint.BoundaryPointBorder :ncBorder . :ncBorder a nc:BoundaryPointBorder .
              :firstLine a cim:Line ; cim:Line.Region :aRegion . :firstNode a cim:ConnectivityNode ; cim:ConnectivityNode.ConnectivityNodeContainer :firstLine ;
              entsoe:ConnectivityNode.boundaryPoint true ; entsoe:ConnectivityNode.fromEndIsoCode "A1" ; entsoe:ConnectivityNode.toEndIsoCode "A2" .
              :firstPoint a eu:BoundaryPoint ; eu:BoundaryPoint.ConnectivityNode :firstNode ; eu:BoundaryPoint.fromEndIsoCode "A1" ; eu:BoundaryPoint.toEndIsoCode "A2" .
              :aPoint a nc:BoundaryPoint ; nc:CommonResponsibilityPoint.ConnectivityNode :firstNode ; nc:BoundaryPoint.BoundaryPointBorder :aBorder . :aBorder a nc:BoundaryPointBorder }
            GRAPH :shared { :oldNode a cim:ConnectivityNode }
            GRAPH :result_SV { :flow a cim:SvPowerFlow ; cim:SvPowerFlow.Terminal :lineEnd ; cim:SvPowerFlow.p 7.5 ; cim:SvPowerFlow.q -2.5 }
            """;

    private static Node node(String name) {
        return NodeFactory.createURI("urn:uuid:" + name);
    }

    private static BorderTemplate template(String id) {
        return BorderTemplate.read(null).stream().filter(files -> files.id().equals(id)).map(files -> BorderTemplate.of(files, CIM)).findFirst().orElseThrow();
    }

    private static void execute(DatasetGraph dataset, UpdateRequest update, String option) {
        // These two graphs are empty at each start.
        List.of("work", "notes").forEach(graph -> dataset.deleteAny(node(graph), Node.ANY, Node.ANY, Node.ANY));
        var parameters = new HashMap<Var, Node>();
        BorderTemplate.graphs(update).keySet().forEach(variable -> parameters.put(variable, node(variable.getVarName())));
        BorderTemplate.variables(update, Pattern.compile("new_[A-Za-z_]+")).keySet().forEach(variable -> parameters.put(variable, node(variable.getVarName())));
        parameters.put(Var.alloc("node"), node("node"));
        parameters.put(Var.alloc("option"), NodeFactory.createLiteralString(option));
        parameters.put(Var.alloc("work"), node("work"));
        parameters.put(Var.alloc("notes"), node("notes"));
        parameters.put(Var.alloc("shared"), node("shared"));
        parameters.put(Var.alloc("from"), NodeFactory.createLiteralString("North"));
        parameters.put(Var.alloc("to"), NodeFactory.createLiteralString("South"));
        UpdateExec.dataset(dataset).update(UpdateTransformOps.transform(update, parameters)).execute();
    }

    private static DatasetGraph data(String... more) {
        var dataset = RDFParser.fromString(DATA, Lang.TRIG).toDatasetGraph();
        for (var text : more) {
            change(dataset, text);
        }
        return dataset;
    }

    private static void change(DatasetGraph dataset, String text) {
        UpdateExec.dataset(dataset).update("PREFIX cim: <" + CIM + "> PREFIX eu: <http://iec.ch/TC57/CIM100-European#> PREFIX nc: <https://cim4.eu/ns/nc#> PREFIX : <urn:uuid:> "
                + "PREFIX entsoe: <http://entsoe.eu/CIM/SchemaExtension/3/1#> " + text).execute();
    }

    private static List<String> notes(DatasetGraph dataset) {
        return dataset.stream(node("notes"), Node.ANY, Node.ANY, Node.ANY).map(quad -> quad.getObject().getLiteralLexicalForm()).sorted().toList();
    }

    /** The active power of the injections of the two sides. */
    private static List<Double> powers(DatasetGraph dataset) {
        return Stream.of("from", "to").map(side -> Double.valueOf(value(dataset, side + "_SSH", "new_" + side + "_injection", "EquivalentInjection.p"))).toList();
    }

    private static List<String> values(DatasetGraph dataset, String graph, String object, String property) {
        return dataset.stream(node(graph), node(object), NodeFactory.createURI(CIM + property), Node.ANY).map(quad -> quad.getObject().isLiteral() ? quad.getObject().getLiteralLexicalForm()
                : quad.getObject().getURI().replace("urn:uuid:", "")).sorted().toList();
    }

    private static String value(DatasetGraph dataset, String graph, String object, String property) {
        return dataset.stream(node(graph), node(object), Node.ANY, Node.ANY).filter(quad -> quad.getPredicate().getURI().endsWith("#" + property))
                .map(quad -> quad.getObject().isLiteral() ? quad.getObject().getLiteralLexicalForm() : quad.getObject().getURI().replace("urn:uuid:", "")).findFirst().orElse(null);
    }

    @ParameterizedTest
    @CsvSource({"network-codes,new_point,BoundaryPoint.BoundaryPointBorder,ncBorder", "cgmes-3.0,new_point,BoundaryPoint.fromEndIsoCode,AA",
            "cgmes-2.4.15,node,ConnectivityNode.fromEndIsoCode,AA"})
    void eachSuppliedTemplateMakesAndRemovesAPoint(String id, String point, String property, String value) {
        var template = template(id);
        // The profile for boundaries of CGMES 2.4.15 contains no voltage level.
        assertThat(template.options()).extracting(MovePreview.BorderOption::id).isEqualTo(id.equals("cgmes-2.4.15") ? List.of("line") : List.of("line", "copy"));
        for (var option : template.options().stream().map(MovePreview.BorderOption::id).toList()) {
            var dataset = data();
            execute(dataset, template.make(), option);
            // The node leaves its grid and keeps its identifier.
            assertThat(value(dataset, "from_EQ", "node", "type")).isNull();
            assertThat(value(dataset, "boundary_EQ", "node", "IdentifiedObject.name")).isEqualTo("N");
            assertThat(value(dataset, "boundary_EQ", "node", "ConnectivityNode.ConnectivityNodeContainer")).isEqualTo(option.equals("line") ? "new_line" : "level");
            assertThat(value(dataset, "boundary_EQ", "new_line", "Line.Region")).isEqualTo(option.equals("line") ? "region" : null);
            assertThat(value(dataset, "boundary_EQ", "station", "type")).isEqualTo(option.equals("line") ? null : CIM + "Substation");
            assertThat(value(dataset, "boundary_EQ", point, property)).isEqualTo(value);
            // The two injections have opposite powers.
            for (var side : List.of("from", "to")) {
                double sign = side.equals("from") ? -1 : 1;
                assertThat(Double.parseDouble(value(dataset, side + "_SSH", "new_" + side + "_injection", "EquivalentInjection.p"))).isEqualTo(sign * 7.5);
                assertThat(Double.parseDouble(value(dataset, side + "_SSH", "new_" + side + "_injection", "EquivalentInjection.q"))).isEqualTo(sign * -2.5);
                assertThat(value(dataset, side + "_EQ", "new_" + side + "_injection", "ConductingEquipment.BaseVoltage")).isEqualTo("voltage");
                assertThat(value(dataset, side + "_EQ", "new_" + side + "_terminal", "Terminal.ConnectivityNode")).isEqualTo("node");
            }
            assertThat(dataset.find(node("notes"), Node.ANY, Node.ANY, Node.ANY)).isExhausted();

            execute(dataset, template.remove(), "line");
            assertThat(value(dataset, "to_EQ", "node", "type")).isEqualTo(CIM + "ConnectivityNode");
            assertThat(value(dataset, "boundary_EQ", "node", "type")).isNull();
            assertThat(value(dataset, "to_EQ", "new_to_injection", "type")).isNull();
            assertThat(value(dataset, "to_EQ", "new_to_terminal", "type")).isNull();
            assertThat(value(dataset, "boundary_EQ", "new_point", "type")).isNull();
            assertThat(value(dataset, "to_EQ", "node", "ConnectivityNode.boundaryPoint")).isNull();
            assertThat(value(dataset, "boundary_EQ", "oldNode", "type")).isEqualTo(CIM + "ConnectivityNode");
            assertThat(dataset.find(Node.ANY, Node.ANY, NodeFactory.createURI(CIM + "TieFlow.Terminal"), Node.ANY)).isExhausted();
        }
    }

    @ParameterizedTest
    @CsvSource({"network-codes,new_point,BoundaryPoint.BoundaryPointBorder", "cgmes-3.0,new_point,BoundaryPoint.fromEndIsoCode", "cgmes-2.4.15,node,ConnectivityNode.fromEndIsoCode"})
    void theCodesOfADifferentBorderAreNoProposal(String id, String point, String property) {
        for (var change : List.of("DELETE WHERE { GRAPH :shared { ?s ?p ?o } }", "INSERT DATA { GRAPH :shared { :firstNode a cim:ConnectivityNode } }")) {
            var dataset = data(change);
            execute(dataset, template(id).make(), "line");
            assertThat(value(dataset, "boundary_EQ", point, property)).isNull();
            assertThat(notes(dataset)).hasSize(1).allMatch(note -> note.contains("country codes"));
            // The two borders have lines in different regions.
            assertThat(value(dataset, "boundary_EQ", "new_line", "Line.Region")).isNull();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"network-codes", "cgmes-3.0", "cgmes-2.4.15"})
    void thePowerComesFromACompleteSideOnly(String id) {
        // A result does not contain the flow of a switch. The line and a load are thus not the complete sum.
        var load = "INSERT DATA { GRAPH :from_EQ { :loadEnd a cim:Terminal ; cim:Terminal.ConductingEquipment :load ; cim:Terminal.ConnectivityNode :node . :load a cim:EnergyConsumer } "
                + "GRAPH :result_SV { :loadFlow a cim:SvPowerFlow ; cim:SvPowerFlow.Terminal :loadEnd ; cim:SvPowerFlow.p 2.0 ; cim:SvPowerFlow.q 1.0 } }";
        var closed = "INSERT DATA { GRAPH :from_EQ { :innerEnd a cim:Terminal ; cim:Terminal.ConductingEquipment :inner ; cim:Terminal.ConnectivityNode :node . :inner a cim:Breaker } }";
        var dataset = data(load);
        execute(dataset, template(id).make(), "line");
        assertThat(powers(dataset)).containsExactly(-9.5, 9.5);

        dataset = data(load, closed);
        execute(dataset, template(id).make(), "line");
        assertThat(powers(dataset)).containsExactly(0.0, 0.0);
        assertThat(notes(dataset)).hasSize(1).allMatch(note -> note.contains("does not contain all flows"));

        // The other side has all flows.
        dataset = data(load, closed, "INSERT DATA { GRAPH :result_SV { :switchFlow a cim:SvPowerFlow ; cim:SvPowerFlow.Terminal :switchEnd ; cim:SvPowerFlow.p -4.0 ; cim:SvPowerFlow.q 1.0 } }");
        execute(dataset, template(id).make(), "line");
        assertThat(powers(dataset)).containsExactly(-4.0, 4.0);
        assertThat(notes(dataset)).isEmpty();

        // An open switch, equipment out of service and a busbar have no flow.
        for (var without : List.of("GRAPH :from_SSH { :inner cim:Switch.open true }", "GRAPH :from_SSH { :innerEnd cim:ACDCTerminal.connected false }",
                "GRAPH :from_SSH { :inner cim:Equipment.inService false }", "GRAPH :from_EQ { :inner a cim:BusbarSection }")) {
            dataset = data(load, closed, "INSERT DATA { " + without + " }");
            execute(dataset, template(id).make(), "line");
            assertThat(powers(dataset)).as(without).containsExactly(-9.5, 9.5);
        }

        dataset = data("DELETE WHERE { GRAPH :result_SV { ?s ?p ?o } }");
        execute(dataset, template(id).make(), "line");
        assertThat(notes(dataset)).hasSize(1).allMatch(note -> note.contains("no result of a power flow"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"network-codes", "cgmes-3.0", "cgmes-2.4.15"})
    void eachConnectionGetsATieFlow(String id) {
        var dataset = data("INSERT DATA { GRAPH :from_EQ { :busbarEnd a cim:Terminal ; cim:Terminal.ConductingEquipment :busbar ; cim:Terminal.ConnectivityNode :node . :busbar a cim:BusbarSection } "
                + "GRAPH :from_SSH { :fromArea cim:ControlArea.netInterchange 5 } }");
        execute(dataset, template(id).make(), "line");
        for (var side : List.of("from,lineEnd", "to,switchEnd")) {
            var names = side.split(",");
            var flows = dataset.stream(node(names[0] + "_EQ"), Node.ANY, NodeFactory.createURI(CIM + "TieFlow.Terminal"), Node.ANY).toList();
            assertThat(flows).extracting(quad -> quad.getObject()).containsExactly(node(names[1]));
            var flow = flows.getFirst().getSubject().getURI().replace("urn:uuid:", "");
            assertThat(UUID.fromString(flow)).hasToString(flow);
            assertThat(value(dataset, names[0] + "_EQ", flow, "TieFlow.ControlArea")).isEqualTo(names[0] + "Area");
            assertThat(value(dataset, names[0] + "_EQ", flow, "TieFlow.positiveFlowIn")).isEqualTo("true");
            assertThat(value(dataset, names[0] + "_EQ", flow, "IdentifiedObject.mRID")).isEqualTo(flow);
        }
        assertThat(notes(dataset)).hasSize(1).allMatch(note -> note.contains("net interchange") && note.contains("North"));

        // Two areas: the user must decide.
        dataset = data("INSERT DATA { GRAPH :to_EQ { :second a cim:ControlArea ; cim:ControlArea.type cim:ControlAreaTypeKind.Interchange } }");
        execute(dataset, template(id).make(), "line");
        assertThat(dataset.find(node("to_EQ"), Node.ANY, NodeFactory.createURI(CIM + "TieFlow.Terminal"), Node.ANY)).isExhausted();
        assertThat(notes(dataset)).hasSize(1).allMatch(note -> note.startsWith("South does not have exactly one control area"));
    }

    @Test
    void theRuleOfEntsoeFindsATieFlowAtEachConnection() {
        var rules = Shapes.parse(RDFParser.source("tests/nmm/resources/shapes/cgmes-3.0/61970-301_EquipmentBoundary-AP-Con-Complex-NotSolvedMAS-SHACL.ttl").toGraph());
        // The rule only examines equipment with two terminals.
        var dataset = data("INSERT DATA { GRAPH :from_EQ { :lineEnd cim:ACDCTerminal.sequenceNumber 1 . :farEnd a cim:Terminal ; cim:Terminal.ConductingEquipment :line ; "
                + "cim:Terminal.ConnectivityNode :far ; cim:ACDCTerminal.sequenceNumber 2 } GRAPH :to_EQ { :switchEnd cim:ACDCTerminal.sequenceNumber 2 . "
                + ":innerEnd a cim:Terminal ; cim:Terminal.ConductingEquipment :switch ; cim:Terminal.ConnectivityNode :inner ; cim:ACDCTerminal.sequenceNumber 1 } }");
        execute(dataset, template("cgmes-3.0").make(), "line");
        assertThat(violations(rules, dataset)).isEmpty();
        change(dataset, "DELETE WHERE { GRAPH :to_EQ { ?flow cim:TieFlow.Terminal ?t } }");
        assertThat(violations(rules, dataset)).isNotEmpty();
    }

    /** What the rule finds at the new point. */
    private static List<Node> violations(Shapes rules, DatasetGraph dataset) {
        var all = GraphMemFactory.createDefaultGraph();
        List.of("from_EQ", "to_EQ", "boundary_EQ").forEach(graph -> dataset.getGraph(node(graph)).find().forEach(all::add));
        return ShaclValidator.get().validate(rules, all).getEntries().stream().map(ReportEntry::focusNode).filter(node("new_point")::equals).toList();
    }

    @Test
    void theOldVersionAlsoGetsATopologicalNode() {
        var template = template("cgmes-2.4.15");
        assertThat(template.profiles("boundary")).containsExactlyInAnyOrder("EQ", "TP");
        var dataset = data();
        execute(dataset, template.make(), "line");
        assertThat(value(dataset, "boundary_TP", "node", "ConnectivityNode.TopologicalNode")).isEqualTo("new_topology");
        assertThat(value(dataset, "boundary_TP", "new_topology", "TopologicalNode.BaseVoltage")).isEqualTo("voltage");
        assertThat(value(dataset, "boundary_TP", "new_topology", "TopologicalNode.ConnectivityNodeContainer")).isEqualTo("new_line");
        assertThat(value(dataset, "boundary_TP", "new_topology", "TopologicalNode.boundaryPoint")).isEqualTo("true");
        assertThat(value(dataset, "boundary_TP", "new_topology", "TopologicalNode.fromEndIsoCode")).isEqualTo("AA");
        assertThat(value(dataset, "boundary_TP", "new_topology", "IdentifiedObject.shortName")).isEqualTo("L");
        // The profile demands these values.
        assertThat(value(dataset, "boundary_EQ", "node", "IdentifiedObject.description")).isEqualTo("L");
        assertThat(value(dataset, "boundary_EQ", "node", "IdentifiedObject.shortName")).isEqualTo("L");
        execute(dataset, template.remove(), "line");
        assertThat(dataset.find(node("boundary_TP"), Node.ANY, Node.ANY, Node.ANY)).isExhausted();
    }

    @ParameterizedTest
    @ValueSource(strings = {"network-codes", "cgmes-3.0", "cgmes-2.4.15"})
    void aRemovedPointGoesBackIntoItsVoltageLevel(String id) {
        var level = "INSERT DATA { GRAPH :to_EQ { :level2 a cim:VoltageLevel . :switch cim:Equipment.EquipmentContainer :level2 } }";
        var dataset = data(level);
        execute(dataset, template(id).make(), "line");
        execute(dataset, template(id).remove(), "line");
        assertThat(values(dataset, "to_EQ", "node", "ConnectivityNode.ConnectivityNodeContainer")).containsExactly("level2");
        for (var graph : List.of("boundary_EQ", "to_EQ", "from_EQ")) {
            assertThat(dataset.find(node(graph), node("new_line"), Node.ANY, Node.ANY)).as(graph).isExhausted();
        }
        assertThat(dataset.find(node("from_EQ"), node("new_from_injection"), Node.ANY, Node.ANY)).isExhausted();

        // Two bays of one voltage level
        var bays = "INSERT DATA { GRAPH :to_EQ { :bay1 a cim:Bay ; cim:Bay.VoltageLevel :level2 . :bay2 a cim:Bay ; cim:Bay.VoltageLevel :level2 . :level2 a cim:VoltageLevel . "
                + ":switch cim:Equipment.EquipmentContainer :bay1 . :end2 a cim:Terminal ; cim:Terminal.ConnectivityNode :node ; cim:Terminal.ConductingEquipment :switch2 . "
                + ":switch2 a cim:Breaker ; cim:Equipment.EquipmentContainer :bay2 } }";
        dataset = data(bays);
        execute(dataset, template(id).make(), "line");
        execute(dataset, template(id).remove(), "line");
        assertThat(values(dataset, "to_EQ", "node", "ConnectivityNode.ConnectivityNodeContainer")).containsExactly("level2");

        // Two voltage levels: the line stays, and the user knows it.
        dataset = data(bays, "DELETE DATA { GRAPH :to_EQ { :bay2 cim:Bay.VoltageLevel :level2 } } ; INSERT DATA { GRAPH :to_EQ { :bay2 cim:Bay.VoltageLevel :level3 } }");
        execute(dataset, template(id).make(), "line");
        execute(dataset, template(id).remove(), "line");
        assertThat(values(dataset, "to_EQ", "node", "ConnectivityNode.ConnectivityNodeContainer")).containsExactly("new_line");
        assertThat(value(dataset, "to_EQ", "new_line", "type")).isEqualTo(CIM + "Line");
        assertThat(notes(dataset)).hasSize(1).allMatch(note -> note.contains("more than one voltage level"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"network-codes", "cgmes-3.0"})
    void aCopyDoesNotGiveTwoValues(String id) {
        var dataset = data("INSERT DATA { GRAPH :from_EQ { :level cim:IdentifiedObject.name \"new name\" ; cim:VoltageLevel.highVoltageLimit 5 } "
                + "GRAPH :boundary_EQ { :level a cim:VoltageLevel ; cim:IdentifiedObject.name \"old name\" } }");
        execute(dataset, template(id).make(), "copy");
        assertThat(values(dataset, "boundary_EQ", "level", "IdentifiedObject.name")).containsExactly("old name");
        assertThat(values(dataset, "boundary_EQ", "level", "VoltageLevel.highVoltageLimit")).containsExactly("5");
        assertThat(notes(dataset)).hasSize(1).allMatch(note -> note.contains("already contains old name"));
    }

    @Test
    void anOperatorCanReplaceTheTemplates(@TempDir Path directory) throws Exception {
        assertThat(BorderTemplate.read(directory)).isEmpty();
        var good = "# @link <http://example.org/node>\n# @option one \"One\"\nPREFIX cim: <CIM_NAMESPACE>\nINSERT { GRAPH ?boundary_XY { ?node a cim:A } } WHERE { GRAPH ?from_XY { ?node ?p ?o } }";
        Files.writeString(directory.resolve("own.make.ru"), good.replace("<http://example.org/node>", "cim:B.C"));
        var template = BorderTemplate.of(BorderTemplate.read(directory).getFirst(), "http://example.org/x#");
        assertThat(template.link().getURI()).isEqualTo("http://example.org/x#B.C");
        assertThat(template.title()).isEqualTo("own");
        assertThat(template.remove()).isNull();
        assertThat(template.profiles("boundary")).containsExactly("XY");
        assertThat(template.options()).containsExactly(new MovePreview.BorderOption("one", "One"));

        // An error names the file at the start of the service.
        for (var text : List.of("INSERT", good.replace("@link", "link"), good.replace("@option", "option"), good.replace("<http://example.org/node>", "none:B"),
                good.replace("<http://example.org/node>", "cim:B.C") + " ; LOAD <file:///etc/passwd>", good.replace("<http://example.org/node>", "cim:B.C") + " ; CLEAR ALL")) {
            Files.writeString(directory.resolve("own.make.ru"), text);
            assertThatThrownBy(() -> BorderTemplate.read(directory)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("own.make.ru");
        }
        // SPARQL gives no message about an incorrect name of a variable.
        var correct = good.replace("<http://example.org/node>", "cim:B.C");
        for (var change : List.of(List.of("?boundary_XY", "?boundry_XY"), List.of("?from_XY", "?source_XY"), List.of("cim:A ", "?unknown "))) {
            Files.writeString(directory.resolve("own.make.ru"), correct.replace(change.getFirst(), change.getLast()));
            assertThatThrownBy(() -> BorderTemplate.read(directory)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("own.make.ru").hasMessageContaining(change.getLast().strip());
        }
        assertThatThrownBy(() -> BorderTemplate.read(directory.resolve("absent"))).hasMessageContaining("nmm.moves.templates-directory");
    }
}
