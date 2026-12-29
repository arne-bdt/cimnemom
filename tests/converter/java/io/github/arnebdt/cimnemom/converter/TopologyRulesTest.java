package io.github.arnebdt.cimnemom.converter;

import static io.github.arnebdt.cimnemom.converter.Cim.V2;
import static io.github.arnebdt.cimnemom.converter.Cim.V3;
import static io.github.arnebdt.cimnemom.converter.Cim.back;
import static io.github.arnebdt.cimnemom.converter.Cim.convert;
import static io.github.arnebdt.cimnemom.converter.Cim.file;
import static io.github.arnebdt.cimnemom.converter.Cim.id;
import static io.github.arnebdt.cimnemom.converter.Cim.object;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

/** The rules for TP and for the two files of the boundary. */
// [utest->dsn~conversion-topology~1]
// [utest->dsn~conversion-boundary~1]
// [utest->dsn~conversion-nodes~1]
class TopologyRulesTest {
    private static final String[] ENDS = {"fromEndIsoCode AA", "fromEndName Alpha", "fromEndNameTso A", "toEndIsoCode BB", "toEndName Beta", "toEndNameTso B"};

    private static String node(String head, String prefix, String... more) {
        var all = new java.util.ArrayList<>(List.of(more));
        all.add(prefix + "boundaryPoint true");
        for (var end : ENDS) {
            all.add(prefix + end);
        }
        return object(head, all.toArray(String[]::new));
    }

    private static final FileIndex EQBD = file(V2, ModelKind.EQBD, object("cim:Line line", "cim:IdentifiedObject.name L",
            "cim:IdentifiedObject.description Line", "eu:IdentifiedObject.shortName L"),
            node("cim:ConnectivityNode cn", "eu:ConnectivityNode.", "cim:IdentifiedObject.name Border", "cim:IdentifiedObject.description HVDC link",
                    "eu:IdentifiedObject.shortName B", "cim:ConnectivityNode.ConnectivityNodeContainer #line"));
    private static final FileIndex TPBD = file(V2, ModelKind.TPBD,
            node("cim:TopologicalNode btn", "eu:TopologicalNode.", "cim:IdentifiedObject.name Border TN", "cim:IdentifiedObject.description D",
                    "eu:IdentifiedObject.shortName S", "cim:TopologicalNode.ConnectivityNodeContainer #line"),
            object("about cim:ConnectivityNode cn", "cim:ConnectivityNode.TopologicalNode #btn"));
    /** A boundary node of version 3.0, and one line that ends there. TP contains no topological node for the point. */
    private static final FileIndex POINT = file(V3, ModelKind.EQBD, object("cim:ConnectivityNode cn", "cim:IdentifiedObject.name Border"),
            object("eu:BoundaryPoint p", "eu:BoundaryPoint.ConnectivityNode #cn"));
    private static final FileIndex ONE_LINE = file(V3, ModelKind.EQ, object("cim:BaseVoltage bv"), object("cim:ACLineSegment l",
            "cim:ConductingEquipment.BaseVoltage #bv"), object("cim:Terminal t1", "cim:Terminal.ConductingEquipment #l"),
            object("cim:Terminal t2", "cim:Terminal.ConductingEquipment #l", "cim:Terminal.ConnectivityNode #cn"));
    private static final FileIndex ONE_NODE = file(V3, ModelKind.TP, object("cim:TopologicalNode tn"),
            object("about cim:Terminal t1", "cim:Terminal.TopologicalNode #tn"));
    private static final FileIndex EQ = file(V2, ModelKind.EQ, object("cim:ACLineSegment l"), object("cim:EquivalentInjection i",
            "cim:EquivalentInjection.regulationCapability true"),
            object("cim:Terminal t1", "cim:Terminal.ConductingEquipment #l"), object("cim:Terminal t2", "cim:Terminal.ConductingEquipment #l"),
            object("cim:Terminal t3", "cim:Terminal.ConductingEquipment #i"), object("cim:VoltageLevel vl"), object("cim:BaseVoltage bv"));
    private static final FileIndex TP = file(V2, ModelKind.TP, object("cim:TopologicalNode tn", "cim:IdentifiedObject.name Inner",
            "cim:TopologicalNode.ConnectivityNodeContainer #vl", "cim:TopologicalNode.BaseVoltage #bv"),
            object("about cim:Terminal t1", "cim:Terminal.TopologicalNode #tn"), object("about cim:Terminal t2", "cim:Terminal.TopologicalNode #btn"),
            object("about cim:Terminal t3", "cim:Terminal.TopologicalNode #btn"));

    @Test
    void b1_b2_aBoundaryNodeGetsABoundaryPoint() {
        var next = convert(EQBD, V3, TPBD);
        var point = next.objects().entrySet().stream().filter(entry -> entry.getValue().get("type").contains("eu:BoundaryPoint")).findFirst().orElseThrow();
        assertThat(point.getValue()).containsEntry("eu:BoundaryPoint.ConnectivityNode", List.of(id("cn")))
                .containsEntry("eu:BoundaryPoint.fromEndName", List.of("Alpha")).containsEntry("eu:BoundaryPoint.toEndNameTso", List.of("B"))
                .containsEntry("eu:BoundaryPoint.isDirectCurrent", List.of("true")).containsEntry("cim:IdentifiedObject.name", List.of("Border"));
        assertThat(next.objects().get(id("cn"))).doesNotContainKeys("eu:ConnectivityNode.boundaryPoint", "eu:ConnectivityNode.fromEndName");
        assertThat(next.header().get("Model.profile")).containsExactly("http://iec.ch/TC57/ns/CIM/EquipmentBoundary-EU/3.0");

        var back = convert(next.file(), V2);
        assertThat(back.objects()).isEqualTo(source(EQBD));
        assertThat(back.header().get("Model.profile")).hasSize(2);
    }

    @Test
    void b1_b2_b3_b6_valuesOfABoundaryPointThatAreLost() {
        var file = file(V3, ModelKind.EQBD, object("cim:ConnectivityNode cn", "cim:IdentifiedObject.name Border"),
                object("eu:BoundaryPoint p", "eu:BoundaryPoint.ConnectivityNode #cn", "eu:BoundaryPoint.isDirectCurrent true",
                        "eu:BoundaryPoint.isExcludedFromAreaInterchange true", "eu:BoundaryPoint.fromEndName a name with more than thirty-two characters"));
        var back = convert(file, V2);
        assertThat(back.count(Rule.B1, EntryKind.LOST)).isEqualTo(1);
        assertThat(back.count(Rule.B1, EntryKind.MISSING)).isEqualTo(5);
        assertThat(back.count(Rule.B2, EntryKind.LOST)).isEqualTo(1);
        assertThat(back.count(Rule.B3, EntryKind.LOST)).isEqualTo(1);
        assertThat(back.count(Rule.B6, EntryKind.WARNING)).isEqualTo(1);
        assertThat(back.value("cn", "cim:IdentifiedObject.description")).isEqualTo("Border");
        assertThat(back.count(Rule.M4, EntryKind.ASSUMED)).isEqualTo(2);
        assertThat(back(back.file(), V3, back.record()).objects()).isEqualTo(source(file));
    }

    @Test
    void b4_b5_theBoundaryNodeMovesIntoTpAndBack() {
        var next = convert(TP, V3, EQ, EQBD, TPBD);
        assertThat(next.value("btn", "cim:IdentifiedObject.name")).isEqualTo("Border TN");
        assertThat(next.objects().get(id("btn"))).doesNotContainKeys("eu:TopologicalNode.boundaryPoint", "eu:TopologicalNode.fromEndName");
        assertThat(next.value("cn", "cim:ConnectivityNode.TopologicalNode")).isEqualTo(id("btn"));
        assertThat(next.count(Rule.V7, EntryKind.WARNING)).isEqualTo(1);

        var boundary = convert(EQBD, V3, TPBD).file();
        var equipment = convert(EQ, V3).file();
        var back = convert(next.file(), V2, equipment, boundary);
        assertThat(back.objects()).isEqualTo(source(TP));
        var tpbd = tpbd(boundary, List.of(), next.file());
        assertThat(tpbd.objects()).isEqualTo(source(TPBD));
        assertThat(tpbd.header().get("Model.profile")).containsExactly("http://entsoe.eu/CIM/TopologyBoundary/3/1");
        assertThat(back.header().get("Model.DependentOn")).contains(tpbd.record().target().model());
    }

    @Test
    void b4_differentValuesOfTheTwoBoundaryFilesAreInTheRecord() {
        var other = file(V2, ModelKind.TPBD, object("cim:TopologicalNode btn", "eu:TopologicalNode.fromEndName Different"),
                object("about cim:ConnectivityNode cn", "cim:ConnectivityNode.TopologicalNode #btn"));
        assertThat(convert(EQBD, V3, other).count(Rule.B4, EntryKind.LOST)).isEqualTo(1);
    }

    @Test
    void h6_theRecordOfATpbdContainsTheCompleteFile() {
        var next = convert(TPBD, V3);
        assertThat(next.bytes()).isEmpty();
        assertThat(next.record().target()).isNull();
        var boundary = convert(EQBD, V3, TPBD).file();
        var tpbd = tpbd(boundary, List.of(next.record()));
        assertThat(tpbd.objects()).isEqualTo(source(TPBD));
        assertThat(tpbd.record().target().model()).isEqualTo(id("TPBD"));
    }

    @Test
    void b5_aPointWithoutATopologicalNodeGetsOne() {
        var equipment = file(V3, ModelKind.EQ, object("cim:BaseVoltage bv"), object("cim:ACLineSegment l", "cim:ConductingEquipment.BaseVoltage #bv"),
                object("cim:Terminal t", "cim:Terminal.ConductingEquipment #l", "cim:Terminal.ConnectivityNode #cn"));
        var tpbd = tpbd(convert(EQBD, V3, TPBD).file(), List.of(), equipment);
        var made = tpbd.value("cn", "cim:ConnectivityNode.TopologicalNode");
        assertThat(tpbd.value(made, "type")).isEqualTo("cim:TopologicalNode");
        assertThat(tpbd.value(made, "cim:TopologicalNode.BaseVoltage")).isEqualTo(id("bv"));
        assertThat(tpbd.value(made, "eu:TopologicalNode.fromEndName")).isEqualTo("Alpha");
        assertThat(tpbd.count(Rule.B5, EntryKind.ASSUMED)).isEqualTo(1);
    }

    @Test
    void b5_twoDifferentNodesForOnePointBecomeOne() {
        var boundary = convert(EQBD, V3, TPBD).file();
        var files = new java.util.ArrayList<FileIndex>();
        for (var name : List.of("x", "y")) {
            files.add(Cim.index(name, Cim.document(V3, Cim.header(name, Cim.profile(V3, ModelKind.TP)), object("cim:TopologicalNode " + name),
                    object("about cim:ConnectivityNode cn", "cim:ConnectivityNode.TopologicalNode #" + name),
                    object("about cim:Terminal t" + name, "cim:Terminal.TopologicalNode #" + name))));
        }
        var tpbd = tpbd(boundary, List.of(), files.get(0), files.get(1));
        var node = tpbd.value("cn", "cim:ConnectivityNode.TopologicalNode");
        int changed = 0;
        for (var file : files) {
            var back = convert(file, V2, boundary, files.get(0), files.get(1), file(V3, ModelKind.EQ, object("cim:Terminal t" + file.name())));
            assertThat(back.value("t" + file.name(), "cim:Terminal.TopologicalNode")).isEqualTo(node);
            changed += back.count(Rule.B5, EntryKind.CHANGED);
        }
        assertThat(changed).isEqualTo(1);
    }

    @Test
    void t3_v3_v4_anExportGetsConnectivityNodes() {
        var files = Dependencies.of(EQBD, TPBD, TP);
        var next = convert(Options.EXCHANGE, EQ, V3, files);
        var made = next.value("t1", "cim:Terminal.ConnectivityNode");
        assertThat(next.value(made, "type")).isEqualTo("cim:ConnectivityNode");
        assertThat(next.value(made, "cim:ConnectivityNode.ConnectivityNodeContainer")).isEqualTo(id("vl"));
        assertThat(next.value(made, "cim:IdentifiedObject.name")).isEqualTo("Inner");
        assertThat(next.value("t2", "cim:Terminal.ConnectivityNode")).isEqualTo(id("cn"));
        assertThat(next.value("i", "cim:Equipment.EquipmentContainer")).isEqualTo(id("line"));
        assertThat(next.value("l", "cim:ConductingEquipment.BaseVoltage")).isEqualTo(id("bv"));
        assertThat(next.count(Rule.T2, EntryKind.WARNING)).isZero();
        var topology = convert(Options.EXCHANGE, TP, V3, Dependencies.of(EQBD, TPBD, EQ));
        assertThat(topology.value(made, "cim:ConnectivityNode.TopologicalNode")).isEqualTo(id("tn"));

        var boundary = convert(EQBD, V3, TPBD).file();
        var back = back(next.file(), V2, next.record(), topology.file(), boundary);
        assertThat(back.objects()).isEqualTo(source(EQ));
        assertThat(back.header().get("Model.profile")).containsExactly("http://entsoe.eu/CIM/EquipmentCore/3/1");
        assertThat(convert(topology.file(), V2, next.file(), boundary).objects()).isEqualTo(source(TP));
    }

    @Test
    void t3_filesOfVersion3GetNodesForAnExport() {
        var boundary = convert(EQBD, V3, TPBD).file();
        var topology = convert(TP, V3, EQ, EQBD, TPBD).file();
        var equipment = convert(EQ, V3).file();
        var export = convert(Options.EXCHANGE, equipment, V3, Dependencies.of(topology, boundary));
        var made = export.value("t1", "cim:Terminal.ConnectivityNode");
        assertThat(export.value(made, "type")).isEqualTo("cim:ConnectivityNode");
        assertThat(export.value("t2", "cim:Terminal.ConnectivityNode")).isEqualTo(id("cn"));
        assertThat(export.record().target().model()).isNotEqualTo(equipment.model());
        assertThat(convert(Options.EXCHANGE, topology, V3, Dependencies.of(equipment, boundary)).value(made, "cim:ConnectivityNode.TopologicalNode"))
                .isEqualTo(id("tn"));
        assertThatThrownBy(() -> convert(Options.EXCHANGE, equipment, V3, Dependencies.NONE)).extracting("rule").isEqualTo(Rule.H15);
        assertThatThrownBy(() -> convert(equipment, V3)).hasMessageContaining("already has the version 3.0");
    }

    @Test
    void t1_aTerminalGetsTheTopologicalNodeOfItsConnectivityNode() {
        var equipment = file(V3, ModelKind.EQ, object("cim:EnergyConsumer c"),
                object("cim:Terminal t", "cim:Terminal.ConductingEquipment #c", "cim:Terminal.ConnectivityNode #n"), object("cim:ConnectivityNode n"));
        var topology = file(V3, ModelKind.TP, object("cim:TopologicalNode tn"), object("about cim:ConnectivityNode n", "cim:ConnectivityNode.TopologicalNode #tn"));
        var back = convert(topology, V2, equipment);
        assertThat(back.value("t", "cim:Terminal.TopologicalNode")).isEqualTo(id("tn"));
        assertThat(back.value("n", "cim:ConnectivityNode.TopologicalNode")).isEqualTo(id("tn"));
        assertThat(back.count(Rule.T1, EntryKind.ASSUMED)).isEqualTo(1);
        assertThatThrownBy(() -> convert(file(V3, ModelKind.TP), V2, equipment)).extracting("rule").isEqualTo(Rule.T1);
        assertThat(convert(equipment, V2, topology).header().get("Model.profile")).contains("http://entsoe.eu/CIM/EquipmentOperation/3/1");
    }

    /** Some node-breaker grids of version 2.4.15 have no terminals in TP, although the RDFS asks for them. */
    @Test
    void t1_theWayBackAddsNoTerminalsThatTheOriginalDoesNotContain() {
        var equipment = file(V2, ModelKind.EQ, object("cim:EnergyConsumer c"), object("cim:ConnectivityNode n"),
                object("cim:Terminal t", "cim:Terminal.ConductingEquipment #c", "cim:Terminal.ConnectivityNode #n"));
        var topology = file(V2, ModelKind.TP, object("cim:TopologicalNode tn"), object("cim:TopologicalNode other"),
                object("about cim:ConnectivityNode n", "cim:ConnectivityNode.TopologicalNode #tn"));
        var next = convert(topology, V3, equipment);
        var nextEquipment = convert(equipment, V3).file();
        var back = back(next.file(), V2, next.record(), nextEquipment);
        assertThat(back.contains("t")).isFalse();
        assertThat(back.objects()).isEqualTo(Cim.read(Cim.document(V2, "", object("cim:TopologicalNode tn"), object("cim:TopologicalNode other"),
                object("about cim:ConnectivityNode n", "cim:ConnectivityNode.TopologicalNode #tn")).getBytes(java.nio.charset.StandardCharsets.UTF_8),
                new java.util.TreeMap<>()));
        var changed = Cim.index("TP.xml", next.text().replaceAll("(<cim:ConnectivityNode.TopologicalNode rdf:resource=\"#_)" + id("tn"), "$1" + id("other")));
        assertThat(back(changed, V2, next.record(), nextEquipment).value("t", "cim:Terminal.TopologicalNode")).isEqualTo(id("other"));
    }

    @Test
    void t4_t5_missingNodesAreInTheRecord() {
        var equipment = file(V3, ModelKind.EQ, object("cim:ConnectivityNode n"), object("cim:Terminal with", "cim:Terminal.ConnectivityNode #n"),
                object("cim:Terminal without"));
        assertThat(convert(equipment, V2).count(Rule.T4, EntryKind.MISSING)).isEqualTo(1);
        assertThat(convert(file(V2, ModelKind.TP, object("about cim:ConnectivityNode n")), V3, file(V2, ModelKind.EQ, object("cim:ConnectivityNode n"))).count(Rule.T5, EntryKind.MISSING)).isEqualTo(1);
    }

    @Test
    void t10_aClosedSwitchBetweenTwoNodesGivesAWarning() {
        var equipment = file(V2, ModelKind.EQ, object("cim:Breaker s", "cim:Switch.retained false"),
                object("cim:Terminal a", "cim:Terminal.ConductingEquipment #s"), object("cim:Terminal b", "cim:Terminal.ConductingEquipment #s"));
        var topology = file(V2, ModelKind.TP, object("cim:TopologicalNode x"), object("cim:TopologicalNode y"),
                object("about cim:Terminal a", "cim:Terminal.TopologicalNode #x"), object("about cim:Terminal b", "cim:Terminal.TopologicalNode #y"));
        assertThat(convert(topology, V3, equipment, file(V2, ModelKind.SSH, object("about cim:Breaker s", "cim:Switch.open false")))
                .count(Rule.T10, EntryKind.WARNING)).isEqualTo(1);
        assertThat(convert(topology, V3, equipment, file(V2, ModelKind.SSH, object("about cim:Breaker s", "cim:Switch.open true")))
                .count(Rule.T10, EntryKind.WARNING)).isZero();
    }

    @Test
    void r3_twoControlsForOneNodeGiveAWarning() {
        var equipment = file(V2, ModelKind.EQ, object("cim:RegulatingControl a", "cim:RegulatingControl.Terminal #t"),
                object("cim:TapChangerControl b", "cim:RegulatingControl.Terminal #t"), object("cim:Terminal t"));
        var next = convert(file(V2, ModelKind.TP, object("cim:TopologicalNode n"), object("about cim:Terminal t", "cim:Terminal.TopologicalNode #n")), V3,
                equipment);
        assertThat(next.record().entries()).filteredOn(entry -> entry.rule() == Rule.R3).singleElement().satisfies(entry -> {
            assertThat(entry.items().getFirst().object()).isEqualTo(id("n"));
            assertThat(entry.items().getFirst().before()).contains(id("a"), id("b"));
        });
    }

    @Test
    void p5_aContainerOfTheBoundaryMovesIntoEq() {
        var boundary = file(V3, ModelKind.EQBD, object("cim:Substation s", "cim:IdentifiedObject.name S"),
                object("cim:VoltageLevel v", "cim:VoltageLevel.Substation #s"), object("cim:VoltageLevel unused"));
        var equipment = file(V3, ModelKind.EQ, object("cim:EnergyConsumer c", "cim:Equipment.EquipmentContainer #v"));
        var back = convert(equipment, V2, boundary);
        assertThat(back.value("v", "type")).isEqualTo("cim:VoltageLevel");
        assertThat(back.value("s", "cim:IdentifiedObject.name")).isEqualTo("S");
        assertThat(back.contains("unused")).isFalse();
        var other = convert(boundary, V2);
        assertThat(other.objects()).isEmpty();
        assertThat(other.count(Rule.P5, EntryKind.MOVED)).isEqualTo(3);
        assertThat(back(back.file(), V3, back.record()).contains("v")).isFalse();
    }

    private static Cim.Result tpbd(FileIndex boundary, List<ConversionRecord> records, FileIndex... files) {
        var out = new java.io.ByteArrayOutputStream();
        try {
            return Cim.result(new CgmesConverter(Options.WORKING_DATA).boundaryTopology(boundary, Dependencies.of(files).with(records), out), out.toByteArray());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static java.util.Map<String, java.util.Map<String, List<String>>> source(FileIndex file) {
        try (var input = file.open()) {
            return Cim.read(input.readAllBytes(), new java.util.TreeMap<>());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @Test
    void b5_aTerminalAtAPointWithoutATopologicalNodeGetsTheNodeOfTheTpbd() {
        var back = convert(ONE_NODE, V2, ONE_LINE, POINT);
        var node = back.value("t2", "cim:Terminal.TopologicalNode");
        var tpbd = tpbd(POINT, List.of(), ONE_NODE, ONE_LINE);
        assertThat(node).isEqualTo(tpbd.value("cn", "cim:ConnectivityNode.TopologicalNode"));
        assertThat(tpbd.value(node, "cim:TopologicalNode.BaseVoltage")).isEqualTo(id("bv"));
        assertThat(back.count(Rule.B5, EntryKind.ASSUMED)).isEqualTo(1);
        assertThat(back.count(Rule.I5, EntryKind.MISSING)).isZero();
        var equipment = convert(ONE_LINE, V2, ONE_NODE, POINT).file();
        assertThat(back(back.file(), V3, back.record(), equipment, convert(POINT, V2).file(), tpbd.file()).objects()).isEqualTo(source(ONE_NODE));
        // A node of a different grid for the same point is better than a new one.
        var neighbor = Cim.index("other.xml", Cim.document(V3, Cim.header("other", Cim.profile(V3, ModelKind.TP)), object("cim:TopologicalNode x"),
                object("about cim:ConnectivityNode cn", "cim:ConnectivityNode.TopologicalNode #x")));
        assertThat(convert(ONE_NODE, V2, ONE_LINE, POINT, neighbor).value("t2", "cim:Terminal.TopologicalNode")).isEqualTo(id("x"));
        // Other terminals still need a node.
        var inside = file(V3, ModelKind.EQ, object("cim:Terminal t1", "cim:Terminal.ConductingEquipment #l", "cim:Terminal.ConnectivityNode #inside"),
                object("cim:ACLineSegment l"), object("cim:ConnectivityNode inside"));
        assertThatThrownBy(() -> convert(file(V3, ModelKind.TP), V2, inside, POINT)).extracting("rule").isEqualTo(Rule.T1);
    }

    /** The record of the TPBD contains the original node. TP and TPBD must use the same one. */
    @Test
    void b5_theRecordGivesTheNodeOfThePoint() {
        var first = convert(TPBD, V3);
        var boundary = convert(EQBD, V3, TPBD).file();
        var back = convert(Options.WORKING_DATA, ONE_NODE, V2, Dependencies.of(ONE_LINE, boundary).with(List.of(first.record())));
        assertThat(back.value("t2", "cim:Terminal.TopologicalNode")).isEqualTo(id("btn"));
        assertThat(tpbd(boundary, List.of(first.record()), ONE_NODE).contains("btn")).isTrue();
    }

    @Test
    void b4_twoBoundaryFilesGiveOneNode() {
        var second = Cim.index("second.xml", Cim.document(V2, Cim.header("second", Cim.profile(V2, ModelKind.TPBD)),
                object("cim:TopologicalNode btn", "cim:IdentifiedObject.name Different"), object("about cim:ConnectivityNode cn",
                        "cim:ConnectivityNode.TopologicalNode #btn")));
        var next = convert(TP, V3, EQ, EQBD, TPBD, second);
        assertThat(next.values("btn", "cim:IdentifiedObject.name")).containsExactly("Border TN");
        assertThat(next.values("cn", "cim:ConnectivityNode.TopologicalNode")).hasSize(1);
        assertThat(next.count(Rule.B4, EntryKind.WARNING)).isEqualTo(1);
    }

    @Test
    void h15_tpNeedsEqAndTellsAMissingBoundary() {
        assertThatThrownBy(() -> convert(TP, V3)).hasMessageContaining("needs EQ").extracting("rule").isEqualTo(Rule.H15);
        assertThatThrownBy(() -> convert(ONE_NODE, V2)).hasMessageContaining("needs EQ").extracting("rule").isEqualTo(Rule.H15);
        assertThat(convert(TP, V3, EQ).count(Rule.H15, EntryKind.WARNING)).isEqualTo(1);
        assertThat(convert(TP, V3, EQ, EQBD, TPBD).count(Rule.H15, EntryKind.WARNING)).isZero();
        var next = convert(TP, V3, EQ, EQBD, TPBD).file();
        var equipment = convert(EQ, V3).file();
        assertThat(convert(next, V2, equipment).count(Rule.H15, EntryKind.WARNING)).isEqualTo(1);
        assertThat(convert(next, V2, equipment, convert(EQBD, V3, TPBD).file()).count(Rule.H15, EntryKind.WARNING)).isZero();
    }

    /** A changed name of a line that has the same identifier as the line of rule T6. The source contains the line after its segment. */
    @Test
    void t6_anOriginalNameOfALineReturns() {
        var line = Identifiers.derived(Rule.T6, id("l"));
        var file = Cim.index("EQ.xml", Cim.document(V3, Cim.header("EQ", Cim.profile(V3, ModelKind.EQ)), "<cim:ACLineSegment rdf:ID=\"_" + id("l")
                + "\"><cim:IdentifiedObject.name>S</cim:IdentifiedObject.name><cim:Equipment.EquipmentContainer rdf:resource=\"#_" + line + "\"/></cim:ACLineSegment>",
                "<cim:Line rdf:ID=\"_" + line + "\"><cim:IdentifiedObject.name>Better</cim:IdentifiedObject.name></cim:Line>"));
        var old = convert(file, V2);
        assertThat(old.contains(line)).isFalse();
        assertThat(back(old.file(), V3, old.record()).value(line, "cim:IdentifiedObject.name")).isEqualTo("Better");
    }
}
