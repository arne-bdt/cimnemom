package io.github.arnebdt.cimnemom.converter;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/** SSH from version 3.0 to 2.4.15. */
// [impl->dsn~conversion-state~1]
final class StateTo2 extends Rules {
    private final Set<String> outOfService = new HashSet<>();
    private final Set<String> disconnected = new HashSet<>();

    StateTo2(FileIndex own, Dependencies dependencies, Options options, Recorder notes, boolean check) {
        super(own, CgmesVersion.V2_4_15, dependencies, options, notes, check);
    }

    @Override
    void start() {
        if (equipmentFiles.isEmpty()) {
            throw error(Rule.H15, "the conversion of SSH to version 2.4.15 needs EQ");
        }
        if (!check) {
            EquipmentTo2.examine(own);
        }
        outOfService.addAll(own.outOfService);
        for (var id : own.outOfService) {
            var equipment = equipment(id);
            if (equipment != null && Items.isA(equipment.type(), "cim:GeneratingUnit")) {
                outOfService.addAll(machinesOf(id));
            }
        }
        int connected = 0;
        for (var id : outOfService) {
            var equipment = equipment(id);
            if (equipment != null && !equipment.isSwitch()) {
                for (var terminal : terminalsOf(id)) {
                    if (disconnected.add(terminal) && !own.disconnected.contains(terminal)) {
                        connected++;
                    }
                }
            }
        }
        if (connected > 0) {
            notes.add(Rule.E1, EntryKind.WARNING, "A connected terminal becomes disconnected, because its equipment is out of service. "
                    + "Many of them can show that the source does not use inService correctly", connected, null);
        }
    }

    @Override
    void object(ModelObject object, Consumer<ModelObject> out) {
        if (Items.isA(object.type, "cim:OperationalLimit")) {
            if (equipmentFiles.stream().anyMatch(file -> file.limits.containsKey(object.id))) {
                notes.fact(Rule.L1, EntryKind.MOVED, "The value of a limit is in EQ again");
            } else {
                notes.item(Rule.L1, EntryKind.LOST, "The limit is not in EQ", object.id, object.type + ".value", object.value(object.type + ".value"), null);
            }
            return;
        }
        boolean empty = object.properties.isEmpty();
        if (Items.isA(object.type, "cim:Equipment")) {
            equipment(object);
        }
        if (Items.isA(object.type, "cim:ACDCTerminal")) {
            if (disconnected.remove(object.id) && !"false".equals(object.value(CONNECTED))) {
                notes.item(Rule.E1, EntryKind.CHANGED, "A terminal is disconnected, because its equipment is out of service", object.id, CONNECTED,
                        object.value(CONNECTED), "false");
                object.set(CONNECTED, "false");
            }
        }
        if (object.type.equals("cim:EnergySource")) {
            for (var name : SOURCE) {
                if (object.has(name)) {
                    notes.item(Rule.P3, EntryKind.MOVED, "The voltage of an energy source moves from SSH to EQ", object.id, name, object.value(name), null);
                    object.remove(name);
                }
            }
        }
        if (!empty && object.properties.stream().allMatch(property -> property.name().equals(MRID))) {
            // Version 3.0 describes all equipment, but nothing is left for this object.
            return;
        }
        finish(object, out);
    }

    private void equipment(ModelObject object) {
        var equipment = equipment(object.id);
        if (object.type.equals("cim:Equipment") && equipment != null) {
            object.type = equipment.type();
        }
        var service = object.value(IN_SERVICE);
        if (service != null) {
            object.remove(IN_SERVICE);
            notes.fact(Rule.E1, EntryKind.CHANGED, "inService is not in version 2.4.15. The terminals and switches show the state");
        }
        if (Items.isA(object.type, "cim:Switch")) {
            if ("false".equals(service) && !object.isTrue(OPEN)) {
                notes.item(Rule.E3, EntryKind.CHANGED, "A switch that is out of service is open", object.id, OPEN, object.value(OPEN), "true");
                object.set(OPEN, "true");
            }
            if (object.isTrue("cim:Switch.locked")) {
                notes.item(Rule.E4, EntryKind.LOST, "A locked switch is open, and version 2.4.15 does not show the lock", object.id, "cim:Switch.locked", "true", null);
                object.set(OPEN, "true");
            }
            object.remove("cim:Switch.locked");
        }
        if (EquipmentTo2.REPLACED.containsKey(object.type)) {
            object.type = EquipmentTo2.REPLACED.get(object.type);
        }
    }

    @Override
    void end(Consumer<ModelObject> out) {
        for (var file : equipmentFiles) {
            file.terminals.forEach((id, terminal) -> {
                if (disconnected.remove(id) && !own.disconnected.contains(id)) {
                    notes.item(Rule.E1, EntryKind.CHANGED, "A terminal is disconnected, because its equipment is out of service", id, CONNECTED, null, "false");
                    finish(new ModelObject(terminal.type(), id, false).text(CONNECTED, "false"), out);
                }
            });
        }
    }
}
