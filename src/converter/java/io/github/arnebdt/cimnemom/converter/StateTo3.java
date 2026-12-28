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
        if (equipmentFiles.isEmpty()) {
            throw error(Rule.H15, "the conversion of SSH to version 3.0 needs EQ");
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
        }
        if (!object.has(IN_SERVICE)) {
            boolean inService = inService(object.id, object.type);
            object.text(IN_SERVICE, String.valueOf(inService));
            notes.fact(inService ? Rule.E1 : Items.isA(object.type, "cim:GeneratingUnit") ? Rule.E2 : Rule.E1, EntryKind.ASSUMED,
                    inService ? "Equipment is in service, because at least one terminal is connected or it has no terminal"
                            : "Equipment is out of service, because all its terminals are disconnected");
        }
        if (Items.isA(object.type, "cim:Switch")) {
            if (!object.has("cim:Switch.locked")) {
                object.text("cim:Switch.locked", "false");
                notes.fact(Rule.E4, EntryKind.ASSUMED, "No switch is locked");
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
            if ("true".equals(status) || !isZero(goal)) {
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
                if (equipment.isSwitch() && !object.has(OPEN)) {
                    object.text(OPEN, "false");
                    notes.item(Rule.E3, EntryKind.ASSUMED, "A switch without data in SSH is closed", id, OPEN, null, "false");
                }
                finish(object, out);
            });
        }
        for (var file : equipmentFiles) {
            file.limits.forEach((id, limit) -> {
                if (limit.value() != null) {
                    notes.fact(Rule.L1, EntryKind.MOVED, "SSH gets the value of each limit in EQ");
                    finish(new ModelObject(limit.type(), id, false).text((limit.type() + ".value").intern(), limit.value()), out);
                }
            });
        }
    }
}
