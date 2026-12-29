package io.github.arnebdt.cimnemom.converter;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

/** EQ from version 3.0 to 2.4.15. SSH gives the values that are in EQ in version 2.4.15. */
// [impl->dsn~conversion-equipment~1]
final class EquipmentTo2 extends Rules {
    private static final String CONTROL_MODE = "cim:StaticVarCompensator.sVCControlMode";
    private static final String SET_POINT = "cim:StaticVarCompensator.voltageSetPoint";
    private static final String INITIAL_POWER = "cim:GeneratingUnit.initialP";
    /** The kinds of limits that version 2.4.15 does not know (rule L2). */
    private static final Set<String> NEW_LIMITS = Set.of("alarmVoltage", "warningVoltage", "operationalVoltageLimit", "stability");
    private static final Set<String> VALUES = Set.of("cim:AnalogValue", "cim:AccumulatorValue", "cim:DiscreteValue", "cim:StringMeasurementValue",
            "cim:MeasurementValueQuality");
    /** Classes that exist only in version 3.0, and the class that replaces them (rule E11). */
    static final Map<String, String> REPLACED = Map.of("cim:Fuse", "cim:Switch", "cim:Jumper", "cim:Switch",
            "cim:DisconnectingCircuitBreaker", "cim:Breaker");

    /** The original values of a record. They are better than a calculated value (rules G1 and R5). */
    private final Restorer originals;
    private final Set<String> madeNodes = new HashSet<>();
    private final Set<String> madeLines = new HashSet<>();
    private final Set<String> removedSets = new HashSet<>();
    private final Set<String> boundary;
    private final boolean busBranch;
    private final LimitSets.Found limitSets;

    EquipmentTo2(FileIndex own, Dependencies dependencies, Options options, Recorder notes, boolean check, Restorer originals) {
        super(own, CgmesVersion.V2_4_15, dependencies, notes, check);
        this.originals = originals;
        this.boundary = boundaryNodes();
        for (var topology : topologyFiles) {
            topology.nodeOf.forEach((node, topological) -> {
                if (node.equals(Identifiers.derived(Rule.T3, topological))) {
                    madeNodes.add(node);
                }
            });
        }
        own.equipment.forEach((id, equipment) -> {
            if (equipment.type().equals("cim:ACLineSegment") && Identifiers.derived(Rule.T6, id).equals(equipment.container())) {
                madeLines.add(equipment.container());
            }
        });
        busBranch = madeNodes.containsAll(own.connectivityNodes);
        limitSets = LimitSets.find(own, stateFiles);
    }

    /** @return true if the conversion from this version removes all objects of the class in EQ or EQBD */
    static boolean isRemoved(String type, CgmesVersion version) {
        var item = Items.type(type);
        return item != null && !item.existsIn(version.other()) && !REPLACED.containsKey(type) && item.rule() != Rule.G3
                || version == CgmesVersion.V3_0 && VALUES.contains(type);
    }

    /** @return the objects of EQ that the conversion to version 2.4.15 removes because of their values. The class alone does not tell it */
    static Set<String> removedObjects(FileIndex equipment) {
        var sets = new HashSet<String>();
        equipment.limitSets.forEach((id, set) -> {
            var item = set.equipment() == null ? null : equipment.equipment.get(set.equipment());
            if (item != null && Items.isA(item.type(), "cim:AuxiliaryEquipment")) {
                sets.add(id);
            }
        });
        var result = new HashSet<>(sets);
        equipment.limitKinds.forEach((id, kind) -> {
            if (NEW_LIMITS.contains(kind)) {
                result.add(id);
            }
        });
        equipment.limits.forEach((id, limit) -> {
            if (sets.contains(limit.set()) || result.contains(limit.limitType())) {
                result.add(id);
            }
        });
        return result;
    }

    /** @return true if version 2.4.15 has no name for the fuel (rule U3) */
    static boolean isUnknownFuel(ModelObject object) {
        var fuel = object.value("cim:FossilFuel.fossilFuelType");
        var item = fuel == null || fuel.equals("cim:FuelType.brownCoalLignite") ? null : Items.value(fuel);
        return item != null && !item.existsIn(CgmesVersion.V2_4_15);
    }

    /** Stops for data that has no place in version 2.4.15, but that changes the power flow. */
    static void examine(FileIndex file) {
        var classes = new TreeSet<String>();
        Rule rule = null;
        for (var name : file.names) {
            var item = Items.type(name);
            var value = item == null ? Items.value(name) : item;
            boolean found = item != null && item.in24().isEmpty() && (item.rule() == Rule.G5 || item.rule() == Rule.E12)
                    || item == null && value != null && value.rule() == Rule.U6 && value.in24().isEmpty();
            if (found) {
                rule = value.rule();
                classes.add(name);
            }
        }
        if (rule != null) {
            throw new ConversionException(rule, file.name(), "version 2.4.15 has no place for " + String.join(", ", classes)
                    + ". Without them, the power flow is different");
        }
    }

    @Override
    void start() {
        if (!check) {
            examine(own);
            if (stateFiles.isEmpty()) {
                notes.fact(Rule.L1, EntryKind.WARNING, "No SSH is given. The limits come from normalValue, and initialP is 0 or from the record");
            }
            if (topologyFiles.isEmpty() && !own.connectivityNodes.isEmpty()) {
                notes.fact(Rule.T3, EntryKind.WARNING, "No TP is given. Connectivity nodes that the converter made can stay in the file");
            }
        }
        limitSets.different().forEach(id -> notes.item(Rule.L5, EntryKind.WARNING,
                "The terminals of the equipment have different limits now. Thus each terminal keeps its own limit set", id, null, null, null));
        own.limitSets.forEach((id, set) -> {
            var equipment = set.equipment() == null ? null : equipment(set.equipment());
            if (equipment != null && Items.isA(equipment.type(), "cim:AuxiliaryEquipment")) {
                removedSets.add(id);
            }
        });
    }

    @Override
    void object(ModelObject object, Consumer<ModelObject> out) {
        var type = object.type;
        if (type.equals("cim:ConnectivityNode") && madeNodes.contains(object.id)) {
            notes.fact(Rule.T3, EntryKind.CHANGED, "A connectivity node that the converter made is not in the output");
            return;
        }
        if (type.equals("cim:Line") && madeLines.contains(object.id)) {
            notes.fact(Rule.T6, EntryKind.CHANGED, "A line that the converter made is not in the output");
            return;
        }
        if (limitSets.copies().contains(object.id)) {
            notes.fact(Rule.L5, EntryKind.CHANGED, "A copy of a limit or of a limit set is not in the output, because the set is for the complete equipment");
            return;
        }
        if (limitSets.complete().contains(object.id)) {
            object.remove("cim:OperationalLimitSet.Terminal");
        }
        if (VALUES.contains(type)) {
            lost(object, Rule.D2, "A measurement value has no number in version 3.0");
            return;
        }
        if (type.equals("eu:BoundaryPoint")) {
            lost(object, Rule.B1, "A boundary point in EQ has no place in version 2.4.15. It must be in the boundary");
            return;
        }
        if (type.equals("cim:OperationalLimitSet") && removedSets.contains(object.id)) {
            lost(object, Rule.E13, "The equipment of the limit set has no place in version 2.4.15");
            return;
        }
        if (type.equals("cim:OperationalLimitType") && isNewLimit(object.id)) {
            lost(object, Rule.L2, "Version 2.4.15 does not know this kind of limit");
            return;
        }
        if (Items.isA(type, "cim:OperationalLimit") && !limit(object)) {
            return;
        }
        switch (type) {
            case "cim:OperationalLimitType" -> limitType(object);
            case "cim:EnergySource" -> source(object);
            case "cim:EnergySchedulingType" -> object.type = "eu:EnergySchedulingType";
            case "cim:RatioTapChanger" -> ratioTapChanger(object);
            case "cim:StaticVarCompensator" -> compensator(object);
            case "cim:SeriesCompensator" -> varistor(object);
            case "cim:FossilFuel" -> {
                if (!fuel(object)) {
                    return;
                }
            }
            case "cim:TieFlow" -> {
                object.remove(NAME);
                object.remove(MRID);
                notes.fact(Rule.T9, EntryKind.CHANGED, "A tie flow has no name in version 2.4.15");
            }
            case "cim:Terminal" -> terminal(object);
            case "cim:SynchronousMachine" -> {
                if (!isZero(object.value("cim:SynchronousMachine.x0")) || !isZero(object.value("cim:SynchronousMachine.x2"))) {
                    notes.fact(Rule.Z1, EntryKind.ASSUMED, "The numbers of r0, x0, r2 and x2 stay the same, but version 2.4.15 has a different unit");
                }
            }
            default -> {
                // Only the mechanical rules apply.
            }
        }
        if (Items.isA(type, "cim:GeneratingUnit")) {
            initialPower(object);
        }
        if (REPLACED.containsKey(type)) {
            object.type = REPLACED.get(type);
            notes.item(Rule.E11, EntryKind.CHANGED, "Version 2.4.15 does not know the class", object.id, null, type, object.type);
        }
        if (madeLines.contains(object.value(CONTAINER)) && type.equals("cim:ACLineSegment")) {
            object.remove(CONTAINER);
        }
        phases(object, notes);
        finish(object, out);
    }

    /** The containers of the boundary that this EQ uses (rule P5). */
    @Override
    void end(Consumer<ModelObject> out) {
        for (var file : boundaryFiles) {
            var needed = new LinkedHashSet<String>();
            for (var equipment : own.equipment.values()) {
                for (var id = equipment.container(); id != null && file.boundaryContainers.containsKey(id); id = file.containers.get(id).parent()) {
                    needed.add(id);
                }
            }
            for (var id : needed) {
                var container = file.boundaryContainers.get(id).copy();
                notes.item(Rule.P5, EntryKind.MOVED, "A container moves from the boundary to EQ", id, null, container.type, null);
                finish(container, out);
            }
        }
    }

    private void lost(ModelObject object, Rule rule, String message) {
        for (var property : object.properties) {
            notes.item(rule, EntryKind.LOST, message, object.id, property.name(), property.value(), null);
        }
    }

    private boolean isNewLimit(String limitType) {
        var kind = limitType == null ? null : own.limitKinds.get(limitType);
        return kind != null && NEW_LIMITS.contains(kind);
    }

    private boolean limit(ModelObject object) {
        if (isNewLimit(object.value("cim:OperationalLimit.OperationalLimitType"))) {
            lost(object, Rule.L2, "Version 2.4.15 does not know this kind of limit");
            return false;
        }
        var set = object.value("cim:OperationalLimit.OperationalLimitSet");
        if (set != null && removedSets.contains(set)) {
            lost(object, Rule.E13, "The equipment of the limit set has no place in version 2.4.15");
            return false;
        }
        var name = object.type + ".normalValue";
        var normal = object.value(name);
        String current = null;
        for (var state : stateFiles) {
            current = current == null ? state.limitValues.get(object.id) : current;
        }
        if (normal == null) {
            normal = current;
            if (current != null) {
                object.text(name, current);
            }
        }
        if (current != null && !current.equals(normal)) {
            object.set(name, current);
            if (!sameNumber(current, normal)) {
                notes.item(Rule.L1, EntryKind.LOST, "The limit in SSH is different from normalValue. EQ gets the value of SSH", object.id, name, normal, current);
            }
        }
        object.rename(name, (object.type + ".value").intern());
        notes.fact(Rule.L1, EntryKind.MOVED, "The value of a limit is in EQ again");
        return true;
    }

    private void limitType(ModelObject object) {
        var kind = own.limitKinds.get(object.id);
        if (kind != null) {
            object.rename("eu:OperationalLimitType.kind", "eu:OperationalLimitType.limitType");
            object.set("eu:OperationalLimitType.limitType", "eu:LimitTypeKind." + kind);
        }
        if (object.has("cim:OperationalLimitType.isInfiniteDuration")) {
            object.remove("cim:OperationalLimitType.isInfiniteDuration");
            notes.fact(Rule.L3, EntryKind.CHANGED, "isInfiniteDuration is not necessary in version 2.4.15");
        }
    }

    private void source(ModelObject object) {
        object.rename("cim:EnergySource.EnergySchedulingType", "eu:EnergySource.EnergySchedulingType");
        for (var state : stateFiles) {
            for (var value : state.sources.getOrDefault(object.id, List.of())) {
                object.add(value);
                notes.item(Rule.P3, EntryKind.MOVED, "The voltage of an energy source moves from SSH to EQ", object.id, value.name(), null, value.value());
            }
        }
    }

    private void ratioTapChanger(ModelObject object) {
        var control = object.value("cim:TapChanger.TapChangerControl");
        var mode = EquipmentTo3.controlMode(control == null ? null : own.controls.get(control));
        object.add(Property.name("cim:RatioTapChanger.tculControlMode", mode));
        notes.fact(Rule.R5, EntryKind.ASSUMED, "tculControlMode comes from the mode of the control");
    }

    private void compensator(ModelObject object) {
        var id = object.value("cim:RegulatingCondEq.RegulatingControl");
        var control = id == null ? null : own.controls.get(id);
        boolean reactive = isReactive(control);
        var oldMode = object.value(CONTROL_MODE);
        var mode = "cim:SVCControlMode." + (reactive ? "reactivePower" : "voltage");
        if (oldMode == null) {
            object.add(Property.name(CONTROL_MODE, mode));
            notes.item(Rule.R6, EntryKind.ASSUMED, "The control mode of a compensator comes from its control", object.id, CONTROL_MODE, null, mode);
        } else if (control != null && control.mode() != null && !oldMode.equals(mode)) {
            object.set(CONTROL_MODE, mode);
            notes.item(Rule.R6, EntryKind.CHANGED, "The control mode of a compensator was different from its control. The control applies", object.id,
                    CONTROL_MODE, oldMode, mode);
        }
        if (check) {
            return;
        }
        String target = null;
        for (var state : stateFiles) {
            target = target == null && id != null && !reactive ? targetVoltage(state.controls.get(id)) : target;
        }
        var old = object.value(SET_POINT);
        if (old != null) {
            if (target == null || sameNumber(old, target)) {
                return;
            }
            if (isOriginal(object.id, target)) {
                notes.item(Rule.R6, EntryKind.WARNING, "The voltage set point of a compensator is different from the target of its control, "
                        + "as in the original file", object.id, SET_POINT, old, old);
                return;
            }
            object.set(SET_POINT, target);
            notes.item(Rule.R6, EntryKind.CHANGED, "The voltage set point of a compensator was different from the target of its control. The control applies",
                    object.id, SET_POINT, old, target);
            return;
        }
        if (target == null) {
            var voltage = object.value("cim:ConductingEquipment.BaseVoltage");
            target = nominalVoltage(voltage == null ? baseVoltage(object.value(CONTAINER)) : voltage);
        }
        if (target == null) {
            notes.item(Rule.R6, EntryKind.MISSING, "A compensator has no voltage set point", object.id, SET_POINT, null, null);
        } else {
            object.text(SET_POINT, target);
            notes.item(Rule.R6, EntryKind.ASSUMED, "The voltage set point of a compensator is calculated", object.id, SET_POINT, null, target);
        }
    }

    /** @return true if the source of the record had the same difference between the two values. Then nobody changed the target */
    private boolean isOriginal(String compensator, String target) {
        var id = identifiers.apply(compensator);
        return records.stream().filter(record -> record.kind() == ModelKind.SSH && record.to().equals(CgmesVersion.V3_0.toString()))
                .flatMap(record -> record.entries().stream()).filter(entry -> entry.rule() == Rule.R6 && entry.kind() == EntryKind.WARNING)
                .flatMap(entry -> entry.items().stream()).anyMatch(item -> item.object().equals(id) && sameNumber(item.after(), target));
    }

    private void varistor(ModelObject object) {
        for (var name : List.of("cim:SeriesCompensator.varistorRatedCurrent", "cim:SeriesCompensator.varistorVoltageThreshold")) {
            if (!object.has(name)) {
                object.text(name, "0");
                notes.item(Rule.P2, EntryKind.ASSUMED, "A series compensator has no data of its varistor. The value is 0", object.id, name, null, "0");
            }
        }
        if (!object.has("cim:SeriesCompensator.varistorPresent")) {
            object.text("cim:SeriesCompensator.varistorPresent", "false");
            notes.item(Rule.P2, EntryKind.ASSUMED, "A series compensator without data of a varistor has none", object.id,
                    "cim:SeriesCompensator.varistorPresent", null, "false");
        }
    }

    /** @return false if version 2.4.15 has no name for the fuel */
    private boolean fuel(ModelObject object) {
        var fuel = object.value("cim:FossilFuel.fossilFuelType");
        if ("cim:FuelType.brownCoalLignite".equals(fuel)) {
            object.set("cim:FossilFuel.fossilFuelType", "cim:FuelType.lignite");
            notes.item(Rule.U3, EntryKind.CHANGED, "The type of the fuel has a different name", object.id, "cim:FossilFuel.fossilFuelType", fuel,
                    "cim:FuelType.lignite");
        } else if (isUnknownFuel(object)) {
            lost(object, Rule.U3, "Version 2.4.15 does not know the type of the fuel");
            return false;
        }
        return true;
    }

    /** Removes phases that version 2.4.15 does not know (rule U4). */
    static void phases(ModelObject object, Recorder notes) {
        for (var name : List.of("cim:Terminal.phases", "cim:Measurement.phases")) {
            var phases = object.value(name);
            var item = phases == null ? null : Items.value(phases);
            if (item != null && !item.existsIn(CgmesVersion.V2_4_15)) {
                object.remove(name);
                notes.item(Rule.U4, EntryKind.LOST, "Version 2.4.15 does not know these phases. The default is three phases", object.id, name, phases, null);
            }
        }
    }

    private void terminal(ModelObject object) {
        var node = object.value(NODE);
        if (node == null) {
            if (!busBranch) {
                notes.item(Rule.T4, EntryKind.MISSING, "A terminal has no connectivity node", object.id, NODE, null, null);
            }
        } else if (madeNodes.contains(node) || busBranch && boundary.contains(node)) {
            object.remove(NODE);
            notes.fact(Rule.T3, EntryKind.CHANGED, "A terminal of a bus-branch grid has no connectivity node in version 2.4.15");
        }
    }

    private void initialPower(ModelObject object) {
        if (check) {
            return;
        }
        var original = originals == null ? null : originals.original(object.id, INITIAL_POWER);
        if (original != null) {
            object.add(original);
            notes.fact(Rule.G1, EntryKind.CHANGED, "initialP comes from the record");
            return;
        }
        var sum = BigDecimal.ZERO;
        for (var machine : machinesOf(object.id)) {
            for (var state : stateFiles) {
                sum = sum.subtract(Objects.requireNonNullElse(number(state.powers.get(machine)), BigDecimal.ZERO));
            }
        }
        object.text(INITIAL_POWER, plain(sum));
        notes.fact(Rule.G1, EntryKind.ASSUMED, "initialP is the power of the machines in SSH, with the opposite sign");
    }
}
