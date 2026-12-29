package io.github.arnebdt.cimnemom.converter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** EQ from version 2.4.15 to 3.0. */
// [impl->dsn~conversion-equipment~1]
final class EquipmentTo3 extends Rules {
    private static final Set<String> KEEPS_BASE_VOLTAGE = Set.of("cim:ACLineSegment", "cim:EquivalentBranch", "cim:SeriesCompensator");
    private static final List<String> MACHINE_VALUES = List.of("cim:SynchronousMachine.r0", "cim:SynchronousMachine.x0",
            "cim:SynchronousMachine.r2", "cim:SynchronousMachine.x2");
    private final Nodes nodes;
    private final Map<String, Integer> permanentLimits = new HashMap<>();

    EquipmentTo3(FileIndex own, Dependencies dependencies, Options options, Recorder notes, boolean check) {
        super(own, CgmesVersion.V3_0, dependencies, options, notes, check);
        nodes = options.connectivityNodes() && !check ? new Nodes(this) : null;
    }

    @Override
    void start() {
        if (nodes != null) {
            nodes.findUsed();
        }
        for (var limit : own.limits.values()) {
            if (limit.limitType() != null && "patl".equals(own.limitKinds.get(limit.limitType())) && permanentLimits.merge(limit.set() + limit.type(), 1, Integer::sum) == 2) {
                notes.item(Rule.L7, EntryKind.WARNING, "A limit set contains more than one permanent limit of the same class", limit.set(), null, null, null);
            }
        }
        for (var boundary : boundaryFiles) {
            own.baseVoltages.forEach((id, voltage) -> boundary.baseVoltages.forEach((other, value) -> {
                if (!id.equals(other) && sameNumber(voltage, value)) {
                    notes.item(Rule.V1, EntryKind.WARNING, "EQ and the boundary contain different base voltages with the same nominal voltage",
                            id, "cim:BaseVoltage.nominalVoltage", voltage, null);
                }
            }));
        }
    }

    @Override
    void object(ModelObject object, Consumer<ModelObject> out) {
        var extra = new ArrayList<ModelObject>();
        switch (object.type) {
            case "cim:CurrentLimit", "cim:VoltageLimit", "cim:ActivePowerLimit", "cim:ApparentPowerLimit" -> limit(object, extra);
            case "cim:OperationalLimitType" -> limitType(object);
            case "cim:OperationalLimitSet" -> limitSet(object, extra);
            case "cim:EnergySource" -> source(object);
            case "eu:EnergySchedulingType" -> object.type = "cim:EnergySchedulingType";
            case "cim:RatioTapChanger" -> ratioTapChanger(object);
            case "cim:StaticVarCompensator" -> compensator(object);
            case "cim:PhaseTapChangerTabular" -> {
                if (!object.has("cim:PhaseTapChangerTabular.PhaseTapChangerTable")) {
                    notes.item(Rule.R12, EntryKind.MISSING, "A tabular tap changer has no table", object.id, null, null, null);
                }
            }
            case "cim:LoadResponseCharacteristic" -> loadResponse(object);
            case "cim:ControlArea" -> {
                if (!object.has("cim:ControlArea.EnergyArea")) {
                    notes.item(Rule.T8, EntryKind.MISSING, "A control area has no energy area", object.id, null, null, null);
                }
            }
            case "cim:TieFlow" -> tieFlow(object);
            case "cim:AnalogLimitSet", "cim:AccumulatorLimitSet" -> {
                if (!object.has("cim:AnalogLimitSet.Measurements") && !object.has("cim:AccumulatorLimitSet.Measurements")) {
                    notes.item(Rule.D3, EntryKind.MISSING, "A limit set has no measurement", object.id, null, null, null);
                }
            }
            case "cim:SynchronousMachine" -> {
                if (MACHINE_VALUES.stream().anyMatch(name -> object.has(name) && !isZero(object.value(name)))) {
                    notes.fact(Rule.Z1, EntryKind.ASSUMED, "The numbers of r0, x0, r2 and x2 stay the same, but version 3.0 has a different unit");
                }
            }
            case "cim:Terminal" -> {
                if (nodes != null) {
                    nodes.terminal(object);
                } else if (!object.has(NODE)) {
                    notes.fact(Rule.T2, EntryKind.WARNING, "A terminal has no connectivity node. This is usual for working data of a bus-branch grid");
                }
            }
            default -> {
                // Only the mechanical rules apply.
            }
        }
        if (Items.isA(object.type, "cim:ACDCTerminal") && !object.has("cim:ACDCTerminal.sequenceNumber")) {
            sequenceNumber(object);
        }
        if (Items.isA(object.type, "cim:TapChanger")) {
            neutralVoltage(object);
            reactance(object);
        }
        if (Items.isA(object.type, "cim:RotatingMachine") && !object.has("cim:RotatingMachine.ratedS")) {
            notes.item(Rule.G4, EntryKind.MISSING, "A machine has no rated power", object.id, "cim:RotatingMachine.ratedS", null, null);
        }
        if (Items.isA(object.type, "cim:Equipment")) {
            var line = equipmentObject(object);
            if (line != null) {
                extra.add(line);
            }
        }
        finish(object, out);
        extra.forEach(other -> finish(other, out));
    }

    @Override
    void end(Consumer<ModelObject> out) {
        if (nodes != null) {
            for (var id : nodes.used) {
                var node = nodes.equipmentNode(id);
                if (node != null) {
                    finish(node, out);
                }
            }
        }
    }

    private void limit(ModelObject object, List<ModelObject> extra) {
        var value = object.value(object.type + ".value");
        limitValue(object, value);
        var set = own.limits.get(object.id).set();
        for (var terminal : LimitSets.terminals(own, set).stream().skip(1).toList()) {
            var copy = copy(object, terminal);
            if (copy.has("cim:OperationalLimit.OperationalLimitSet")) {
                copy.set("cim:OperationalLimit.OperationalLimitSet", expect(LimitSets.copy(set, terminal)));
            }
            extra.add(copy);
        }
    }

    private ModelObject copy(ModelObject object, String terminal) {
        var copy = new ModelObject(object.type, expect(LimitSets.copy(object.id, terminal)), object.defined, new ArrayList<>(object.properties));
        copy.remove(MRID);
        return copy;
    }

    private void limitValue(ModelObject object, String value) {
        if (value == null) {
            return;
        }
        object.rename(object.type + ".value", (object.type + ".normalValue").intern());
        notes.fact(Rule.L1, EntryKind.MOVED, "The value of a limit is now normalValue in EQ and value in SSH");
        if (isNegative(value)) {
            notes.item(Rule.L7, EntryKind.WARNING, "A limit is negative", object.id, object.type + ".value", value, value);
        }
    }

    private void limitType(ModelObject object) {
        var limitType = object.value("eu:OperationalLimitType.limitType");
        if (limitType == null) {
            notes.item(Rule.L2, EntryKind.MISSING, "A limit type has no kind", object.id, null, null, null);
            return;
        }
        var kind = limitType.substring(limitType.lastIndexOf('.') + 1);
        object.rename("eu:OperationalLimitType.limitType", "eu:OperationalLimitType.kind");
        object.set("eu:OperationalLimitType.kind", "eu:LimitKind." + kind);
        var duration = object.value("cim:OperationalLimitType.acceptableDuration");
        boolean infinite = switch (kind) {
            case "patl" -> true;
            case "tatl", "tc" -> false;
            default -> duration == null;
        };
        if (!object.has("cim:OperationalLimitType.isInfiniteDuration")) {
            object.text("cim:OperationalLimitType.isInfiniteDuration", String.valueOf(infinite));
            notes.item(Rule.L3, EntryKind.ASSUMED, "isInfiniteDuration comes from the kind of the limit", object.id,
                    "cim:OperationalLimitType.isInfiniteDuration", null, String.valueOf(infinite));
        }
        if (kind.equals("patl") && duration != null) {
            object.remove("cim:OperationalLimitType.acceptableDuration");
            notes.item(Rule.L4, EntryKind.LOST, "A permanent limit cannot have a duration", object.id,
                    "cim:OperationalLimitType.acceptableDuration", duration, null);
        } else if (kind.equals("tc") && duration == null) {
            object.text("cim:OperationalLimitType.acceptableDuration", "0");
            notes.item(Rule.L3, EntryKind.ASSUMED, "The limit for the immediate trip has the duration 0", object.id,
                    "cim:OperationalLimitType.acceptableDuration", null, "0");
        } else if (kind.equals("tatl") && duration == null) {
            notes.item(Rule.L3, EntryKind.MISSING, "A temporary limit has no duration", object.id,
                    "cim:OperationalLimitType.acceptableDuration", null, null);
        }
        if (!object.has("cim:OperationalLimitType.direction")) {
            var direction = "cim:OperationalLimitDirectionKind." + switch (kind) {
                case "highVoltage" -> "high";
                case "lowVoltage" -> "low";
                default -> "absoluteValue";
            };
            object.add(Property.name("cim:OperationalLimitType.direction", direction));
            notes.item(Rule.L5, EntryKind.ASSUMED, "The direction comes from the kind of the limit", object.id,
                    "cim:OperationalLimitType.direction", null, direction);
        }
    }

    private void limitSet(ModelObject object, List<ModelObject> extra) {
        if (own.limitSets.get(object.id).terminal() != null) {
            return;
        }
        var terminals = LimitSets.terminals(own, object.id);
        if (terminals.isEmpty()) {
            notes.item(Rule.L5, EntryKind.MISSING, "A limit set has no terminal", object.id, "cim:OperationalLimitSet.Terminal", null, null);
            return;
        }
        object.object("cim:OperationalLimitSet.Terminal", terminals.getFirst());
        notes.item(Rule.L5, EntryKind.ASSUMED, "A limit set got the terminal of its equipment", object.id, "cim:OperationalLimitSet.Terminal", null,
                terminals.getFirst());
        for (var terminal : terminals.subList(1, terminals.size())) {
            var copy = copy(object, terminal);
            copy.set("cim:OperationalLimitSet.Terminal", terminal);
            extra.add(copy);
            notes.item(Rule.L5, EntryKind.ADDED, "A limit set for complete equipment got a copy for each additional terminal", object.id,
                    "cim:OperationalLimitSet.Terminal", null, terminal);
        }
    }

    private void source(ModelObject object) {
        object.rename("eu:EnergySource.EnergySchedulingType", "cim:EnergySource.EnergySchedulingType");
        for (var name : SOURCE) {
            if (object.has(name)) {
                notes.item(Rule.P3, EntryKind.MOVED, "The voltage of an energy source moves from EQ to SSH", object.id, name, object.value(name), null);
                object.remove(name);
            }
        }
    }

    /** @return the control mode that the way back gives (rule R5) */
    static String controlMode(FileIndex.Control control) {
        return control != null && control.mode() != null && control.mode().endsWith(".reactivePower")
                ? "cim:TransformerControlMode.reactive" : "cim:TransformerControlMode.volt";
    }

    private void ratioTapChanger(ModelObject object) {
        var mode = object.value("cim:RatioTapChanger.tculControlMode");
        if (mode == null) {
            return;
        }
        object.remove("cim:RatioTapChanger.tculControlMode");
        var control = object.value("cim:TapChanger.TapChangerControl");
        var back = controlMode(control == null ? null : own.controls.get(control));
        if (mode.equals(back)) {
            notes.fact(Rule.R5, EntryKind.CHANGED, "tculControlMode is not necessary, because the control has the same mode");
        } else {
            notes.item(Rule.R5, EntryKind.LOST, "tculControlMode is different from the mode of the control", object.id,
                    "cim:RatioTapChanger.tculControlMode", mode, null);
        }
    }

    private void compensator(ModelObject object) {
        if (!isZero(object.value("cim:StaticVarCompensator.slope"))) {
            notes.item(Rule.R7, EntryKind.ASSUMED, "The number of the slope stays the same, but version 3.0 has a different unit", object.id,
                    "cim:StaticVarCompensator.slope", object.value("cim:StaticVarCompensator.slope"), object.value("cim:StaticVarCompensator.slope"));
        }
        var inductive = number(object.value("cim:StaticVarCompensator.inductiveRating"));
        if (isNegative(object.value("cim:StaticVarCompensator.capacitiveRating")) || inductive != null && inductive.signum() > 0) {
            notes.item(Rule.R8, EntryKind.WARNING, "The capacitive rating must be positive and the inductive rating negative", object.id, null, null, null);
        }
    }

    private void loadResponse(ModelObject object) {
        if (object.isTrue("cim:LoadResponseCharacteristic.exponentModel")
                && !(isZero(object.value("cim:LoadResponseCharacteristic.pFrequencyExponent"))
                && isZero(object.value("cim:LoadResponseCharacteristic.qFrequencyExponent")))) {
            notes.item(Rule.R14, EntryKind.WARNING, "Version 3.0 uses the frequency exponent of a load, but version 2.4.15 does not", object.id, null, null, null);
        }
    }

    private void tieFlow(ModelObject object) {
        if (!object.has(NAME)) {
            var area = object.value("cim:TieFlow.ControlArea");
            var name = area == null ? null : own.controlAreas.get(area);
            object.text(NAME, name == null ? "TieFlow" : name);
            notes.item(Rule.T9, EntryKind.ASSUMED, "A tie flow got the name of its control area", object.id, NAME, null, object.value(NAME));
        }
    }

    private void neutralVoltage(ModelObject object) {
        var end = object.value("cim:RatioTapChanger.TransformerEnd");
        var found = own.ends.get(end == null ? object.value("cim:PhaseTapChanger.TransformerEnd") : end);
        var neutral = object.value("cim:TapChanger.neutralU");
        if (found != null && neutral != null && !sameNumber(neutral, found.ratedU())) {
            notes.item(Rule.R11, EntryKind.WARNING, "neutralU is not equal to the rated voltage of the transformer end", object.id,
                    "cim:TapChanger.neutralU", neutral, neutral);
        }
    }

    /** The rule R15. */
    private void reactance(ModelObject object) {
        var name = object.type + ".xMin";
        var found = own.ends.get(object.value("cim:PhaseTapChanger.TransformerEnd"));
        if (found != null && found.x() != null && object.has(name) && !sameNumber(object.value(name), found.x())) {
            notes.item(Rule.R15, EntryKind.WARNING, "xMin is different from x of the transformer end. Version 3.0 uses x, and version 2.4.15 does not tell which one",
                    object.id, name, object.value(name), found.x());
        }
    }

    private void sequenceNumber(ModelObject object) {
        var number = own.endNumbers.get(object.id);
        if (number == null) {
            var terminal = terminal(object.id);
            var all = terminal == null ? List.of(object.id) : terminalsOf(terminal.equipment()).stream().sorted().toList();
            number = String.valueOf(Math.max(0, all.indexOf(object.id)) + 1);
        }
        object.text("cim:ACDCTerminal.sequenceNumber", number);
        notes.item(Rule.E8, EntryKind.ASSUMED, "A terminal got a sequence number", object.id, "cim:ACDCTerminal.sequenceNumber", null, number);
    }

    /** @return a new line for a segment without a container, or null */
    private ModelObject equipmentObject(ModelObject object) {
        if (object.has("cim:Equipment.aggregate") && Items.isA(object.type, "cim:EquivalentEquipment")) {
            notes.item(Rule.E7, EntryKind.LOST, "Equivalent equipment cannot have the property aggregate", object.id, "cim:Equipment.aggregate",
                    object.value("cim:Equipment.aggregate"), null);
            object.remove("cim:Equipment.aggregate");
        }
        redundantBaseVoltage(object);
        if (object.type.equals("cim:ACLineSegment") && !object.has("cim:ConductingEquipment.BaseVoltage")) {
            missingBaseVoltage(object);
        }
        if (object.has(CONTAINER)) {
            return null;
        }
        if (object.type.equals("cim:ACLineSegment")) {
            var line = create("cim:Line", Rule.T6, object.id).text(NAME, object.value(NAME));
            object.object(CONTAINER, line.id);
            notes.fact(Rule.T6, EntryKind.ADDED, "A line for a line segment without a container");
            return line;
        }
        if (object.type.equals("cim:EquivalentInjection")) {
            var container = nodes == null ? null : boundaryContainer(object.id);
            if (container != null) {
                object.object(CONTAINER, container);
                notes.item(Rule.V4, EntryKind.ASSUMED, "An equivalent injection got the container of its node", object.id, CONTAINER, null, container);
                return null;
            }
        }
        notes.fact(Rule.T7, EntryKind.WARNING, "Equipment without a container: " + object.type);
        return null;
    }

    private void redundantBaseVoltage(ModelObject object) {
        var name = "cim:ConductingEquipment.BaseVoltage";
        var voltage = object.value(name);
        if (voltage == null || KEEPS_BASE_VOLTAGE.contains(object.type)) {
            return;
        }
        if (object.type.equals("cim:PowerTransformer")) {
            object.remove(name);
            notes.item(Rule.V2, EntryKind.LOST, "The base voltage of a transformer is at its ends", object.id, name, voltage, null);
            return;
        }
        var other = baseVoltage(object.value(CONTAINER));
        if (voltage.equals(other)) {
            object.remove(name);
            notes.fact(Rule.V2, EntryKind.CHANGED, "The base voltage is not necessary, because the voltage level has the same one");
        } else if (other != null) {
            notes.item(Rule.V2, EntryKind.WARNING, "The base voltage is different from the voltage level", object.id, name, voltage, voltage);
        }
    }

    private ModelObject topologicalNodeOf(String equipment) {
        for (var terminal : terminalsOf(equipment)) {
            var id = nodes.topologicalNode(terminal);
            for (var files : List.of(topologyFiles, boundaryTopologyFiles)) {
                for (var file : files) {
                    var node = id == null ? null : file.topologicalNodes.get(id);
                    if (node != null) {
                        return node;
                    }
                }
            }
        }
        return null;
    }

    private void missingBaseVoltage(ModelObject object) {
        var node = nodes == null ? null : topologicalNodeOf(object.id);
        var voltage = node == null ? null : node.value("cim:TopologicalNode.BaseVoltage");
        if (voltage != null) {
            object.object("cim:ConductingEquipment.BaseVoltage", voltage);
            notes.item(Rule.V3, EntryKind.ASSUMED, "A line segment got the base voltage of its node", object.id,
                    "cim:ConductingEquipment.BaseVoltage", null, voltage);
        } else {
            notes.item(Rule.V3, EntryKind.MISSING, "A line segment has no base voltage", object.id,
                    "cim:ConductingEquipment.BaseVoltage", null, null);
        }
    }

    private String boundaryContainer(String injection) {
        var node = topologicalNodeOf(injection);
        return node == null ? null : node.value("cim:TopologicalNode.ConnectivityNodeContainer");
    }
}
