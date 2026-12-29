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
// [utest->dsn~conversion-locations~1]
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

    /** A rule removes these objects because of their values, and not because of their class. */
    @Test
    void y4_anObjectWithAValueOfVersion3IsLostToo() {
        var equipment = file(V3, ModelKind.EQ, object("cim:FossilFuel peat", "cim:FossilFuel.fossilFuelType cim:FuelType.peat"),
                object("cim:FossilFuel gas", "cim:FossilFuel.fossilFuelType cim:FuelType.gas"),
                object("cim:OperationalLimitType alarm", "eu:OperationalLimitType.kind eu:LimitKind.alarmVoltage"),
                object("cim:OperationalLimitType patl", "eu:OperationalLimitType.kind eu:LimitKind.patl"),
                object("cim:Breaker b"), object("cim:SurgeArrester s"), object("cim:OperationalLimitSet set", "cim:OperationalLimitSet.Equipment #b"),
                object("cim:OperationalLimitSet old", "cim:OperationalLimitSet.Equipment #s"),
                object("cim:VoltageLimit v1", "cim:OperationalLimit.OperationalLimitSet #set", "cim:OperationalLimit.OperationalLimitType #alarm"),
                object("cim:CurrentLimit c1", "cim:OperationalLimit.OperationalLimitSet #set", "cim:OperationalLimit.OperationalLimitType #patl"),
                object("cim:CurrentLimit c2", "cim:OperationalLimit.OperationalLimitSet #old", "cim:OperationalLimit.OperationalLimitType #patl"));
        var names = List.of("peat", "gas", "alarm", "patl", "set", "old", "v1", "c1", "c2");
        var diagram = file(V3, ModelKind.DL, names.stream().map(name -> shows("d" + name, name)).toArray(String[]::new));
        var converted = convert(equipment, V2);
        var old = convert(diagram, V2, equipment);
        for (var name : names) {
            assertThat(old.value("d" + name, SHOWS)).as(name).isEqualTo(converted.contains(name) ? id(name) : null);
        }
        assertThat(old.count(Rule.Y4, EntryKind.LOST)).isEqualTo(5);
        assertThat(back(old.file(), V3, old.record()).value("dpeat", SHOWS)).isEqualTo(id("peat"));
    }

    /** Version 3.0 has one limit for each terminal. In version 2.4.15, the limit of the complete equipment takes their place. */
    @Test
    void y4_aCopyOfALimitBecomesTheLimitOfTheEquipment() {
        var equipment = file(V2, ModelKind.EQ, object("cim:ACLineSegment l"),
                object("cim:Terminal t1", "cim:Terminal.ConductingEquipment #l", "cim:ACDCTerminal.sequenceNumber 1"),
                object("cim:Terminal t2", "cim:Terminal.ConductingEquipment #l", "cim:ACDCTerminal.sequenceNumber 2"),
                object("cim:OperationalLimitSet set", "cim:OperationalLimitSet.Equipment #l"),
                object("cim:CurrentLimit c", "cim:OperationalLimit.OperationalLimitSet #set", "cim:CurrentLimit.value 600"));
        var state = file(V2, ModelKind.SSH, object("about cim:ACLineSegment l"));
        var next = convert(equipment, V3, state);
        var nextState = convert(state, V3, equipment);
        var set = LimitSets.copy(id("set"), id("t2"));
        var limit = LimitSets.copy(id("c"), id("t2"));
        assertThat(next.contains(limit)).isTrue();
        var diagram = Cim.index("DL", Cim.document(V3, Cim.header("DL", Cim.profile(V3, ModelKind.DL)), shows("d1", "@set"), shows("d2", "@limit"), shows("d3", "c"))
                .replace(id("@set"), set).replace(id("@limit"), limit));
        var old = convert(diagram, V2, next.file(), nextState.file());
        assertThat(List.of(old.value("d1", SHOWS), old.value("d2", SHOWS), old.value("d3", SHOWS))).containsExactly(id("set"), id("c"), id("c"));
        assertThat(back(old.file(), V3, old.record()).value("d2", SHOWS)).isEqualTo(limit);
        // A user changed one of the two limits. Then both stay.
        var changed = Cim.index("SSH", nextState.text().replaceFirst("(" + limit + "\"[^/]*value>)600", "$1500"));
        assertThat(changed.limitValues).containsEntry(limit, "500");
        assertThat(convert(diagram, V2, next.file(), changed).value("d2", SHOWS)).isEqualTo(limit);
    }

    /** The official rule for the header of GL permits two profiles, and an EQ alone can have two. EQ names the boundary. */
    @Test
    void h11_aPlaceNamesTheBoundaryOnlyWithoutAnEq() {
        var own = file(V2, ModelKind.EQ, object("cim:Line l"));
        var boundary = file(V2, ModelKind.EQBD, object("cim:Line b"));
        var place = Cim.index("GL", Cim.document(V2, Cim.header("gl", Cim.profile(V2, ModelKind.GL), "EQBD", "EQ")));
        var next = convert(place, V3, own, boundary);
        assertThat(next.header().get("Model.DependentOn")).containsExactly(HeaderRules.version3(id("EQ"), Options.WORKING_DATA));
        assertThat(next.count(Rule.H11, EntryKind.CHANGED)).isEqualTo(1);
        var only = Cim.index("GL", Cim.document(V2, Cim.header("gl", Cim.profile(V2, ModelKind.GL), "EQBD")));
        assertThat(convert(only, V3, boundary).header().get("Model.DependentOn")).containsExactly(HeaderRules.version3(id("EQBD"), Options.WORKING_DATA));
    }

    @Test
    void c1_c2_c3_pointsAndCoordinateSystem() {
        var place = file(V2, ModelKind.GL, object("cim:CoordinateSystem c", "cim:CoordinateSystem.crsUrn urn:ogc:def:uom:EPSG::4326"),
                object("cim:CoordinateSystem d", "cim:CoordinateSystem.crsUrn urn:ogc:def:crs:EPSG::25832"),
                object("cim:Location l", "cim:Location.CoordinateSystem #c"), object("cim:Location m", "cim:Location.CoordinateSystem #c"),
                object("cim:PositionPoint p", "cim:PositionPoint.Location #l", "cim:PositionPoint.xPosition 8.500"));
        var next = convert(place, V3);
        assertThat(next.value("c", "cim:CoordinateSystem.crsUrn")).isEqualTo("urn:ogc:def:crs:EPSG::4326");
        assertThat(next.value("d", "cim:CoordinateSystem.crsUrn")).isEqualTo("urn:ogc:def:crs:EPSG::25832");
        assertThat(next.value("p", "cim:PositionPoint.xPosition")).isEqualTo("8.500");
        assertThat(next.count(Rule.C1, EntryKind.MISSING)).isEqualTo(1);
        assertThat(next.count(Rule.C2, EntryKind.CHANGED)).isEqualTo(1);
        assertThat(back(next.file(), V2, next.record()).value("c", "cim:CoordinateSystem.crsUrn")).isEqualTo("urn:ogc:def:uom:EPSG::4326");

        var service = file(V3, ModelKind.GL, object("cim:ServiceLocation s", "cim:Location.PowerSystemResources #x"),
                object("cim:PositionPoint p", "cim:PositionPoint.Location #s"));
        var old = convert(service, V2);
        assertThat(old.value("s", "type")).isEqualTo("cim:Location");
        assertThat(old.count(Rule.C3, EntryKind.CHANGED)).isEqualTo(1);
        assertThat(old.count(Rule.C1, EntryKind.MISSING)).isZero();
        assertThat(back(old.file(), V3, old.record()).value("s", "type")).isEqualTo("cim:ServiceLocation");
    }

    private static final String ADDRESS = "<cim:StreetAddress><cim:StreetAddress.postalCode>12&amp;3</cim:StreetAddress.postalCode><cim:StreetAddress.townDetail>"
            + "<cim:TownDetail><cim:TownDetail.name>A &lt;town&gt;</cim:TownDetail.name></cim:TownDetail></cim:StreetAddress.townDetail></cim:StreetAddress>";

    private static FileIndex address(String content) {
        return file(V3, ModelKind.GL, object("cim:Location l", "cim:Location.mainAddress @").replace("@", content));
    }

    /** An address has elements in elements. All other properties have only a text or a reference. */
    @Test
    void c4_anAddressIsLostAndReturnsFromTheRecord() {
        var old = convert(address("\n  " + ADDRESS + "\n  "), V2);
        assertThat(old.value("l", "cim:Location.mainAddress")).isNull();
        assertThat(old.record().entries()).anySatisfy(entry -> {
            assertThat(entry.rule()).isEqualTo(Rule.C4);
            assertThat(entry.kind()).isEqualTo(EntryKind.LOST);
            assertThat(entry.items().getFirst().before()).isEqualTo(ADDRESS);
        });
        var again = back(old.file(), V3, old.record());
        assertThat(again.text()).contains("<cim:Location.mainAddress>" + ADDRESS + "</cim:Location.mainAddress>");
        assertThat(again.value("l", "cim:Location.mainAddress")).isEqualTo("12&3A <town>");
        assertThat(convert(Options.EXCHANGE, again.file(), V3, Dependencies.NONE).text()).contains(ADDRESS);
        // An address without elements is a usual text.
        assertThat(convert(address("x"), V2).count(Rule.C4, EntryKind.LOST)).isEqualTo(1);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"x<cim:StreetAddress/>", "<cim:StreetAddress/>x", "<cim:StreetAddress rdf:ID=\"a\"/>",
        "<own:StreetAddress/>", "<StreetAddress/>", "<cim:StreetAddress>x<cim:StreetAddress.poBox/></cim:StreetAddress>",
        "<cim:StreetAddress><cim:StreetAddress.poBox/>x</cim:StreetAddress>"})
    void c4_aDamagedAddressGivesAnError(String content) {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> address(content)).hasMessageContaining("Location.mainAddress").hasMessageContaining("line ");
    }

    @Test
    void c5_theReferenceOfAPlaceFollowsTheObject() {
        var line = Identifiers.derived(Rule.T6, id("l"));
        var equipment = Cim.index("EQ", Cim.document(V3, Cim.header("EQ", Cim.profile(V3, ModelKind.EQ)), object("cim:SurgeArrester s"),
                object("cim:ACLineSegment l", "cim:Equipment.EquipmentContainer #@line"), object("cim:Line @line")).replace(id("@line"), line));
        var place = Cim.index("GL", Cim.document(V3, Cim.header("GL", Cim.profile(V3, ModelKind.GL)), object("cim:Location a", "cim:Location.PowerSystemResources #@line"),
                object("cim:Location b", "cim:Location.PowerSystemResources #s")).replace(id("@line"), line));
        var old = convert(place, V2, equipment);
        assertThat(old.value("a", "cim:Location.PowerSystemResources")).isEqualTo(id("l"));
        assertThat(old.value("b", "cim:Location.PowerSystemResources")).isNull();
        assertThat(old.count(Rule.C5, EntryKind.CHANGED)).isEqualTo(1);
        assertThat(old.count(Rule.C5, EntryKind.LOST)).isEqualTo(1);
        assertThat(back(old.file(), V3, old.record()).value("a", "cim:Location.PowerSystemResources")).isEqualTo(line);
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
