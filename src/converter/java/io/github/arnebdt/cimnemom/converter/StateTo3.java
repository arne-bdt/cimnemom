package io.github.arnebdt.cimnemom.converter;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** SSH from version 2.4.15 to 3.0. EQ gives the equipment and the values of the limits. */
// [impl->dsn~conversion-state~1]
final class StateTo3 extends Rules {
    private final Set<String> written = new HashSet<>();

    StateTo3(FileIndex own, Dependencies dependencies, Options options, Recorder notes, boolean check) {
        super(own, CgmesVersion.V3_0, dependencies, options, notes, check);
    }

    @Override
    void start() {
        needEquipment();
        for (var file : equipmentFiles) {
            for (var other : equipmentFiles.subList(0, equipmentFiles.indexOf(file))) {
                file.limits.forEach((id, limit) -> {
                    var second = other.limits.get(id);
                    if (second != null && !sameNumber(limit.value(), second.value())) {
                        throw error(Rule.H15, "the files " + other.name() + " and " + file.name() + " contain different values for the limit " + id);
                    }
                });
            }
        }
        if (!check) {
            setPoints();
        }
    }

    /** The rule R6. The way back needs this entry: it shows that nobody changed the target in version 3.0. */
    private void setPoints() {
        for (var file : equipmentFiles) {
            file.compensators.forEach((id, compensator) -> {
                var known = compensator.control() == null ? null : file.controls.get(compensator.control());
                var target = known == null || isReactive(known) ? null : targetVoltage(own.controls.get(compensator.control()));
                if (target != null && compensator.setPoint() != null && !sameNumber(target, compensator.setPoint())) {
                    notes.item(Rule.R6, EntryKind.WARNING, "The voltage set point of a compensator in EQ is different from the target of its control in SSH. "
                            + "Version 3.0 uses only the target", id, "cim:StaticVarCompensator.voltageSetPoint", compensator.setPoint(), target);
                }
            });
        }
    }

    /** The rules E1 and E2: equipment is out of service if all its terminals are disconnected. */
    private boolean inService(String id, String type) {
        if (Items.isA(type, "cim:GeneratingUnit")) {
            var machines = machinesOf(id);
            return machines.isEmpty() || machines.stream().anyMatch(machine -> inService(machine, "cim:RotatingMachine"));
        }
        var terminals = terminalsOf(id);
        return terminals.isEmpty() || !own.disconnected.containsAll(terminals);
    }

    @Override
    void object(ModelObject object, Consumer<ModelObject> out) {
        var name = object.value(NAME);
        if (name != null) {
            object.remove(NAME);
            notes.item(Rule.M5, EntryKind.LOST, "SSH has no names in version 3.0", object.id, NAME, name, null);
        }
        if (object.type.equals("cim:EquivalentInjection")) {
            injection(object);
        }
        if (Items.isA(object.type, "cim:EnergyConsumer") && (isNegative(object.value("cim:EnergyConsumer.p")) || isNegative(object.value("cim:EnergyConsumer.q")))) {
            var value = object.value("cim:EnergyConsumer.p") + " MW, " + object.value("cim:EnergyConsumer.q") + " Mvar";
            notes.item(Rule.R10, EntryKind.WARNING, "A load has a negative power, and version 3.0 does not permit this", object.id, null, value, value);
        }
        if (Items.isA(object.type, "cim:Equipment")) {
            equipment(object);
        }
        finish(object, out);
    }

    private void equipment(ModelObject object) {
        written.add(object.id);
        if (object.type.equals("cim:EnergySource")) {
            for (var file : equipmentFiles) {
                for (var value : file.sources.getOrDefault(object.id, List.of())) {
                    if (!object.has(value.name())) {
                        object.add(value);
                        notes.item(Rule.P3, EntryKind.MOVED, "The voltage of an energy source moves from EQ to SSH", object.id, value.name(), null, value.value());
                    }
                }
            }
            for (var name : SOURCE) {
                if (isNegative(object.value(name))) {
                    notes.item(Rule.P3, EntryKind.WARNING, "The voltage or the angle of an energy source is negative, and version 3.0 does not permit this",
                            object.id, name, object.value(name), object.value(name));
                }
            }
        }
        if (!object.has(IN_SERVICE)) {
            boolean inService = inService(object.id, object.type);
            object.text(IN_SERVICE, String.valueOf(inService));
            notes.fact(inService ? Rule.E1 : Items.isA(object.type, "cim:GeneratingUnit") ? Rule.E2 : Rule.E1, EntryKind.ASSUMED,
                    inService ? "Equipment is in service, because at least one terminal is connected or it has no terminal"
                            : "Equipment is out of service, because all its terminals are disconnected");
        }
        if (Items.isA(object.type, "cim:Switch")) {
            if (!object.has(LOCKED)) {
                object.text(LOCKED, "false");
                notes.fact(Rule.E4, EntryKind.ASSUMED, "No switch is locked");
            }
            if (!object.has(OPEN)) {
                var equipment = equipment(object.id);
                var normal = equipment == null ? null : ModelObject.truth(equipment.normalOpen());
                object.text(OPEN, String.valueOf(Boolean.TRUE.equals(normal)));
                notes.item(Rule.E3, EntryKind.ASSUMED, normal == null ? "SSH has no state for a switch, and EQ has no normal state. The switch is closed"
                        : "SSH has no state for a switch. It has the normal state from EQ", object.id, OPEN, null, object.value(OPEN));
            }
            if (!object.isTrue(OPEN) && terminalsOf(object.id).stream().anyMatch(own.disconnected::contains)) {
                notes.item(Rule.E5, EntryKind.CHANGED, "A closed switch has a disconnected terminal, thus it is open", object.id, OPEN,
                        object.value(OPEN), "true");
                object.set(OPEN, "true");
            }
        }
    }

    private void injection(ModelObject object) {
        var equipment = equipment(object.id);
        var status = object.value("cim:EquivalentInjection.regulationStatus");
        var goal = object.value("cim:EquivalentInjection.regulationTarget");
        if (equipment == null) {
            return;
        }
        if (!equipment.regulating()) {
            object.remove("cim:EquivalentInjection.regulationStatus");
            object.remove("cim:EquivalentInjection.regulationTarget");
            if (Boolean.TRUE.equals(ModelObject.truth(status)) || !isZero(goal)) {
                notes.item(Rule.V5, EntryKind.LOST, "The control of an injection has no effect, because the injection cannot control the voltage", object.id,
                        null, status + ", " + goal, null);
            } else if (status != null || goal != null) {
                notes.fact(Rule.V5, EntryKind.CHANGED, "An injection that cannot control the voltage has no control values");
            }
        } else {
            if (status == null) {
                object.text("cim:EquivalentInjection.regulationStatus", "false");
                notes.item(Rule.V5, EntryKind.ASSUMED, "The control of an injection is off", object.id, "cim:EquivalentInjection.regulationStatus", null, "false");
            }
            if (goal == null) {
                notes.item(Rule.V5, EntryKind.MISSING, "An injection that can control the voltage has no target", object.id,
                        "cim:EquivalentInjection.regulationTarget", null, null);
            }
        }
    }

    @Override
    void end(Consumer<ModelObject> out) {
        for (var file : equipmentFiles) {
            file.equipment.forEach((id, equipment) -> {
                if (written.contains(id)) {
                    return;
                }
                var item = Items.type(equipment.type());
                boolean concrete = item != null && item.in30().contains("SSH");
                var object = new ModelObject(concrete ? equipment.type() : "cim:Equipment", id, false);
                if (concrete) {
                    notes.fact(Rule.E1, EntryKind.MISSING, "SSH contains no data for equipment of the class " + equipment.type());
                }
                equipment(object);
                finish(object, out);
            });
        }
        for (var file : equipmentFiles) {
            var earlier = equipmentFiles.subList(0, equipmentFiles.indexOf(file));
            file.limits.forEach((id, limit) -> {
                if (limit.value() == null || earlier.stream().anyMatch(other -> other.limits.containsKey(id))) {
                    return;
                }
                limit(limit, id, out);
                LimitSets.terminals(file, limit.set()).stream().skip(1).forEach(terminal -> limit(limit, expect(LimitSets.copy(id, terminal)), out));
            });
        }
    }

    private void limit(FileIndex.Limit limit, String id, Consumer<ModelObject> out) {
        notes.fact(Rule.L1, EntryKind.MOVED, "SSH gets the value of each limit in EQ");
        finish(new ModelObject(limit.type(), id, false).text((limit.type() + ".value").intern(), limit.value()), out);
    }
}
