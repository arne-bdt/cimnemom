package io.github.arnebdt.cimnemom.converter;

import static io.github.arnebdt.cimnemom.converter.Cim.V2;
import static io.github.arnebdt.cimnemom.converter.Cim.V3;
import static io.github.arnebdt.cimnemom.converter.Cim.back;
import static io.github.arnebdt.cimnemom.converter.Cim.convert;
import static io.github.arnebdt.cimnemom.converter.Cim.file;
import static io.github.arnebdt.cimnemom.converter.Cim.id;
import static io.github.arnebdt.cimnemom.converter.Cim.object;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** The rules for the files that show the places of the objects. */
// [utest->dsn~conversion-diagrams~1]
class PictureRulesTest {
    private static final String SHOWS = "cim:DiagramObject.IdentifiedObject";

    private static String shows(String name, String object) {
        return object("cim:DiagramObject " + name, SHOWS + " #" + object);
    }

    @Test
    void y1_y2_valuesThatExistOnlyInVersion3() {
        var diagram = file(V3, ModelKind.DL, object("cim:Diagram d", "cim:IdentifiedObject.name D", "cim:IdentifiedObject.description A note",
                "cim:Diagram.orientation cim:OrientationKind.positive"), object("cim:Diagram e", "cim:Diagram.orientation cim:OrientationKind.negative"));
        var old = convert(diagram, V2);
        assertThat(old.value("d", "cim:IdentifiedObject.description")).isNull();
        assertThat(old.count(Rule.Y1, EntryKind.LOST)).isEqualTo(1);
        // Without the value, the picture would be upside down.
        assertThat(old.value("d", "cim:Diagram.orientation")).isEqualTo("cim:OrientationKind.positive");
        assertThat(old.count(Rule.Y2, EntryKind.WARNING)).isEqualTo(1);
        assertThat(back(old.file(), V3, old.record()).value("d", "cim:IdentifiedObject.description")).isEqualTo("A note");
    }

    @Test
    void y3_y5_stricterRulesOfVersion3() {
        var next = convert(file(V2, ModelKind.DL, object("cim:VisibilityLayer a"), object("cim:VisibilityLayer b", "cim:VisibilityLayer.VisibleObjects #o"),
                shows("o", "x"), object("cim:DiagramObjectPoint p", "cim:DiagramObjectPoint.sequenceNumber 0", "cim:DiagramObjectPoint.xPosition 1.50"),
                object("cim:DiagramObjectPoint q", "cim:DiagramObjectPoint.sequenceNumber 1")), V3);
        assertThat(next.count(Rule.Y3, EntryKind.MISSING)).isEqualTo(1);
        assertThat(next.count(Rule.Y5, EntryKind.WARNING)).isEqualTo(1);
        assertThat(next.value("p", "cim:DiagramObjectPoint.xPosition")).isEqualTo("1.50");
        assertThat(next.value("p", "cim:DiagramObjectPoint.sequenceNumber")).isEqualTo("0");
        assertThat(next.count(Rule.H15, EntryKind.WARNING)).isEqualTo(1);
    }

    /** Version 3.0 has no topological node for a boundary point that no grid uses. The point itself stays. */
    @Test
    void y4_anUnusedNodeOfTheBoundaryBecomesItsBoundaryPoint() {
        var boundary = file(V2, ModelKind.TPBD, object("cim:TopologicalNode used"), object("cim:TopologicalNode other"), object("cim:TopologicalNode alone"),
                object("about cim:ConnectivityNode c1", "cim:ConnectivityNode.TopologicalNode #used"),
                object("about cim:ConnectivityNode c2", "cim:ConnectivityNode.TopologicalNode #other"));
        var equipment = file(V2, ModelKind.EQ, object("cim:EnergyConsumer l"), object("cim:Terminal t", "cim:Terminal.ConductingEquipment #l"));
        var topology = file(V2, ModelKind.TP, object("about cim:Terminal t", "cim:Terminal.TopologicalNode #used"));
        var diagram = file(V2, ModelKind.DL, shows("d1", "used"), shows("d2", "other"), shows("d3", "alone"), shows("d4", "l"));
        var next = convert(diagram, V3, equipment, topology, boundary);
        assertThat(next.value("d1", SHOWS)).isEqualTo(id("used"));
        assertThat(next.value("d2", SHOWS)).isEqualTo(id("c2"));
        assertThat(next.contains("d3")).isTrue();
        assertThat(next.value("d3", SHOWS)).isNull();
        assertThat(next.value("d4", SHOWS)).isEqualTo(id("l"));
        assertThat(next.count(Rule.Y4, EntryKind.LOST)).isEqualTo(1);
        assertThat(next.count(Rule.Y4, EntryKind.CHANGED)).isEqualTo(1);
        var old = back(next.file(), V2, next.record(), equipment);
        assertThat(List.of(old.value("d2", SHOWS), old.value("d3", SHOWS))).containsExactly(id("other"), id("alone"));
    }

    /** Nodes, lines and boundary points that only version 3.0 has. */
    @Test
    void y4_objectsOfVersion3GetAnEquivalentOrNothing() {
        var line = Identifiers.derived(Rule.T6, id("l"));
        var node = Identifiers.derived(Rule.T3, id("tn"));
        var equipment = Cim.index("EQ", Cim.document(V3, Cim.header("EQ", Cim.profile(V3, ModelKind.EQ)), object("cim:SurgeArrester s"),
                object("cim:ACLineSegment l", "cim:Equipment.EquipmentContainer #@line"), object("cim:Line @line"), object("cim:ConnectivityNode @node"),
                object("cim:Fuse f")).replace(id("@line"), line).replace(id("@node"), node));
        var topology = Cim.index("TP", Cim.document(V3, Cim.header("TP", Cim.profile(V3, ModelKind.TP)), object("cim:TopologicalNode tn"),
                object("about cim:ConnectivityNode @node", "cim:ConnectivityNode.TopologicalNode #tn")).replace(id("@node"), node));
        var boundary = file(V3, ModelKind.EQBD, object("cim:ConnectivityNode cn"), object("eu:BoundaryPoint p", "eu:BoundaryPoint.ConnectivityNode #cn"));
        var diagram = Cim.index("DL", Cim.document(V3, Cim.header("DL", Cim.profile(V3, ModelKind.DL)), shows("d1", "@line"), shows("d2", "@node"),
                shows("d3", "p"), shows("d4", "s"), shows("d5", "f"), object("cim:DiagramObjectPoint q", "cim:DiagramObjectPoint.DiagramObject #d4"))
                .replace(id("@line"), line).replace(id("@node"), node));
        var old = convert(diagram, V2, equipment, topology, boundary);
        assertThat(old.value("d1", SHOWS)).isEqualTo(id("l"));
        assertThat(old.value("d2", SHOWS)).isEqualTo(id("tn"));
        assertThat(old.value("d3", SHOWS)).isEqualTo(id("cn"));
        assertThat(old.value("d4", SHOWS)).isNull();
        assertThat(old.value("d5", SHOWS)).isEqualTo(id("f"));
        // The drawing of the lost object stays.
        assertThat(old.contains("d4")).isTrue();
        assertThat(old.value("q", "cim:DiagramObjectPoint.DiagramObject")).isEqualTo(id("d4"));
        assertThat(old.count(Rule.Y4, EntryKind.CHANGED)).isEqualTo(3);
        assertThat(old.count(Rule.Y4, EntryKind.LOST)).isEqualTo(1);
        var again = back(old.file(), V3, old.record());
        assertThat(Map.of("d1", again.value("d1", SHOWS), "d2", again.value("d2", SHOWS), "d3", again.value("d3", SHOWS), "d4", again.value("d4", SHOWS)))
                .isEqualTo(Map.of("d1", line, "d2", node, "d3", id("p"), "d4", id("s")));
    }

    @Test
    void h11_aDiagramNamesItsEqAndNotAllGivenFiles() {
        var own = file(V2, ModelKind.EQ, object("cim:Line l"));
        var other = Cim.index("other", Cim.document(V2, Cim.header("other", Cim.profile(V2, ModelKind.EQ)).replace("example.org/A", "example.org/B")));
        var boundary = file(V2, ModelKind.EQBD, object("cim:Line b"));
        var topology = file(V2, ModelKind.TP, object("cim:TopologicalNode n"));
        var files = new FileIndex[] {own, other, boundary, topology};
        var named = Cim.index("DL", Cim.document(V2, Cim.header("dl", Cim.profile(V2, ModelKind.DL), "EQ", "EQBD", "TP")));
        var next = convert(named, V3, files);
        assertThat(next.header().get("Model.DependentOn")).hasSize(2);
        assertThat(next.count(Rule.H11, EntryKind.CHANGED)).isEqualTo(1);
        // The way back needs the identifier of EQ, because it depends on SSH.
        assertThat(convert(Cim.index("DL", next.text()), V2, convert(own, V3).file()).count(Rule.H10, EntryKind.MISSING)).isEqualTo(1);

        var unnamed = Cim.index("DL", Cim.document(V2, Cim.header("dl", Cim.profile(V2, ModelKind.DL))));
        var added = convert(unnamed, V3, files);
        assertThat(added.header().get("Model.DependentOn")).containsExactly(HeaderRules.version3(id("EQ"), Options.WORKING_DATA));
        assertThat(added.count(Rule.H11, EntryKind.ADDED)).isEqualTo(1);
    }

    /** One grid can have more than one diagram. The objects of the first one must not come into the second one. */
    @Test
    void h16_theRecordOfADifferentDiagramHasNoEffect() {
        var first = Cim.index("one.xml", Cim.document(V3, Cim.header("one", Cim.profile(V3, ModelKind.DL)), object("cim:Diagram d", "cim:IdentifiedObject.description x")));
        var old = convert(first, V2);
        var changed = old.text().replace(old.record().target().model(), id("new"));
        assertThat(back(Cim.index("two.xml", changed), V3, old.record()).value("d", "cim:IdentifiedObject.description")).isNull();
        assertThat(back(Cim.index("one.xml", changed), V3, old.record()).value("d", "cim:IdentifiedObject.description")).isEqualTo("x");
    }
}
