package io.github.arnebdt.cimnemom.nmm;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** A small grid in the north with two substations, a grid in the south, one boundary and common data. Each object has a readable name. */
final class MoveTestGrid {

    static final String BORDER = "http://example.org/border";
    static final String COMMON = "http://example.org/common";

    private MoveTestGrid() {
    }

    /** The identifier of an object from its name. */
    static String uuid(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)).toString();
    }

    static String iri(String name) {
        return "urn:uuid:" + uuid(name);
    }

    /** @param values "Class.property=value" or "Class.property>object" */
    static String object(String type, String name, String... values) {
        return element("rdf:ID=\"_", type, name, values);
    }

    /** Values of a different profile for an object. */
    static String about(String type, String name, String... values) {
        return element("rdf:about=\"#_", type, name, values);
    }

    private static String element(String start, String type, String name, String... values) {
        var text = new StringBuilder("<cim:" + type + " " + start + uuid(name) + "\">");
        for (var value : values) {
            boolean isLink = value.contains(">");
            var parts = value.split("[=>]", 2);
            text.append("<cim:").append(parts[0]).append(isLink ? " rdf:resource=\"#_" + uuid(parts[1]) + "\"/>" : ">" + parts[1] + "</cim:" + parts[0] + ">");
        }
        return text.append("</cim:").append(type).append(">").toString();
    }

    static String named(String type, String name, String... values) {
        return object(type, name, values).replaceFirst(">", "><cim:IdentifiedObject.name>" + name + "</cim:IdentifiedObject.name>");
    }

    static String model(String profile, String authority, String time, String objects, String... needs) {
        var model = GridTestBase.model(uuid(profile + authority + time), profile, authority, time, 1, "x", needs);
        int start = model.indexOf("<cim:Breaker");
        return model.substring(0, start) + objects + "</rdf:RDF>";
    }

    static String terminal(String name, String equipment, String node) {
        return object("Terminal", name, "Terminal.ConductingEquipment>" + equipment, "Terminal.ConnectivityNode>" + node);
    }

    /** The objects of the north in EQ. */
    static String north() {
        return named("GeographicalRegion", "country") + named("SubGeographicalRegion", "region", "SubGeographicalRegion.Region>country")
                + named("Substation", "s1", "Substation.Region>region") + named("Substation", "s2", "Substation.Region>region")
                + named("VoltageLevel", "v1", "VoltageLevel.Substation>s1", "VoltageLevel.BaseVoltage>base") + named("VoltageLevel", "v2", "VoltageLevel.Substation>s2", "VoltageLevel.BaseVoltage>base")
                + named("ConnectivityNode", "n1", "ConnectivityNode.ConnectivityNodeContainer>v1") + named("ConnectivityNode", "n2", "ConnectivityNode.ConnectivityNodeContainer>v2")
                + named("Breaker", "b1", "Equipment.EquipmentContainer>v1") + terminal("b1-t", "b1", "n1")
                + named("Breaker", "b2", "Equipment.EquipmentContainer>v2") + terminal("b2-t", "b2", "n2")
                // The limits of a breaker, with a type that all substations use.
                + named("OperationalLimitType", "patl", "OperationalLimitType.isInfiniteDuration=true")
                + named("OperationalLimitSet", "b1-set", "OperationalLimitSet.Terminal>b1-t") + named("OperationalLimitSet", "b2-set", "OperationalLimitSet.Terminal>b2-t")
                + named("CurrentLimit", "b1-limit", "OperationalLimit.OperationalLimitSet>b1-set", "OperationalLimit.OperationalLimitType>patl", "CurrentLimit.normalValue=100")
                + named("CurrentLimit", "b2-limit", "OperationalLimit.OperationalLimitSet>b2-set", "OperationalLimit.OperationalLimitType>patl", "CurrentLimit.normalValue=100")
                // A load belongs to its voltage level, and not to its group.
                + named("LoadArea", "area") + named("SubLoadArea", "sub-area", "SubLoadArea.LoadArea>area") + named("ConformLoadGroup", "group", "LoadGroup.SubLoadArea>sub-area")
                + named("ConformLoad", "load", "Equipment.EquipmentContainer>v1", "ConformLoad.LoadGroup>group") + terminal("load-t", "load", "n1")
                // Only this transformer uses the table.
                + named("PowerTransformer", "tr", "Equipment.EquipmentContainer>s1") + terminal("tr-t", "tr", "n1")
                + named("PowerTransformerEnd", "tr-end", "PowerTransformerEnd.PowerTransformer>tr", "TransformerEnd.Terminal>tr-t")
                + named("RatioTapChanger", "tap", "RatioTapChanger.TransformerEnd>tr-end", "RatioTapChanger.RatioTapChangerTable>table")
                + named("RatioTapChangerTable", "table") + object("RatioTapChangerTablePoint", "point", "RatioTapChangerTablePoint.RatioTapChangerTable>table", "TapChangerTablePoint.step=1")
                // The control measures at the first substation, but its machine is in the second one.
                + named("SynchronousMachine", "machine", "Equipment.EquipmentContainer>v2", "RegulatingCondEq.RegulatingControl>control", "RotatingMachine.GeneratingUnit>unit")
                + terminal("machine-t", "machine", "n2") + named("RegulatingControl", "control", "RegulatingControl.Terminal>b1-t")
                + named("ThermalGeneratingUnit", "unit", "Equipment.EquipmentContainer>s2")
                // A line inside the grid, and a line to the old border with its injection.
                + named("Line", "l1") + named("ACLineSegment", "line", "Equipment.EquipmentContainer>l1") + terminal("line-1", "line", "n1") + terminal("line-2", "line", "n2")
                + named("ACLineSegment", "half", "Equipment.EquipmentContainer>l2") + named("Line", "l2") + terminal("half-1", "half", "n1") + terminal("half-2", "half", "border-node")
                + named("EquivalentInjection", "injection") + terminal("injection-t", "injection", "border-node");
    }

    static String south() {
        return named("SubGeographicalRegion", "south-region", "SubGeographicalRegion.Region>south-country") + named("GeographicalRegion", "south-country")
                + named("ConformLoadGroup", "south-group") + named("OperationalLimitType", "south-long") + object("OperationalLimitType", "south-patl",
                        "IdentifiedObject.name=patl", "OperationalLimitType.isInfiniteDuration=true")
                + named("ACLineSegment", "south-half") + terminal("south-half-t", "south-half", "border-node");
    }

    static String border() {
        return named("Line", "border-line") + named("ConnectivityNode", "border-node", "ConnectivityNode.ConnectivityNodeContainer>border-line");
    }

    static String common() {
        return named("BaseVoltage", "base", "BaseVoltage.nominalVoltage=110");
    }

    static String operation() {
        return about("Breaker", "b1", "Switch.open=false") + about("Breaker", "b2", "Switch.open=true") + about("ConformLoad", "load", "EnergyConsumer.p=5")
                + about("SynchronousMachine", "machine", "RotatingMachine.p=-5");
    }

    static String diagram() {
        return named("Diagram", "diagram") + named("DiagramObject", "drawing", "DiagramObject.Diagram>diagram", "DiagramObject.IdentifiedObject>b1")
                + named("DiagramObject", "other-drawing", "DiagramObject.Diagram>diagram", "DiagramObject.IdentifiedObject>b2")
                + object("DiagramObjectPoint", "drawing-point", "DiagramObjectPoint.DiagramObject>drawing", "DiagramObjectPoint.xPosition=1");
    }

    static String places() {
        return named("CoordinateSystem", "system") + object("Location", "place", "Location.CoordinateSystem>system", "Location.PowerSystemResources>s1")
                + object("Location", "other-place", "Location.CoordinateSystem>system", "Location.PowerSystemResources>s2")
                + object("PositionPoint", "place-point", "PositionPoint.Location>place", "PositionPoint.xPosition=1");
    }
}
