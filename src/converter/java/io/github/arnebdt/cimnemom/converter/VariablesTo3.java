package io.github.arnebdt.cimnemom.converter;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** SV from version 2.4.15 to 3.0. EQ and SSH give the switches and their state. */
// [impl->dsn~conversion-results~1]
final class VariablesTo3 extends Variables {
    private static final String VOLTAGE = "cim:SvVoltage.v";
    private final Set<String> written = new HashSet<>();
    private final Restorer originals;

    VariablesTo3(FileIndex own, Dependencies dependencies, Recorder notes, boolean check, Restorer originals) {
        super(own, CgmesVersion.V3_0, dependencies, notes, check);
        this.originals = originals;
    }

    @Override
    void start() {
        examine();
        if (!check && !own.names.contains("cim:TopologicalIsland")) {
            notes.fact(Rule.S5, EntryKind.MISSING, "SV contains no topological island, and version 3.0 needs one or more");
        }
    }

    @Override
    void object(ModelObject object, Consumer<ModelObject> out) {
        switch (object.type) {
            case SWITCH -> written.add(object.value(SWITCH_LINK));
            case "cim:SvVoltage" -> {
                var voltage = number(object.value(VOLTAGE));
                if (voltage != null && voltage.signum() <= 0) {
                    notes.fact(Rule.S4, EntryKind.WARNING, "A voltage is not positive, and version 3.0 does not permit this. The node is possibly not energised");
                }
            }
            case "cim:VsConverter" -> {
                if (!object.has("cim:VsConverter.uv")) {
                    notes.item(Rule.S6, EntryKind.MISSING, "The voltage at the valve side has no value in version 2.4.15", object.id, "cim:VsConverter.uv", null, null);
                }
            }
            default -> {
                // Only the rules for all classes apply.
            }
        }
        result(object, out);
    }

    /** The rule S2: each switch has a result in version 3.0. */
    @Override
    void end(Consumer<ModelObject> out) {
        if (equipmentFiles.isEmpty() || stateFiles.isEmpty()) {
            if (!check && (equipmentFiles.isEmpty() || equipmentFiles.stream().flatMap(file -> file.equipment.values().stream())
                    .anyMatch(FileIndex.Equipment::isSwitch))) {
                notes.fact(Rule.S2, EntryKind.MISSING, "Without EQ and SSH, SV has no state of the switches");
            }
            return;
        }
        var known = known();
        for (var file : equipmentFiles) {
            file.equipment.forEach((id, equipment) -> {
                if (!equipment.isSwitch() || !written.add(id)) {
                    return;
                }
                var open = String.valueOf(isOpen(id, equipment));
                var made = Identifiers.derived(Rule.S2, id);
                var original = known.get(identifiers.apply(id));
                if (original != null) {
                    var computed = originals.computed(made, OPEN_RESULT);
                    if (computed != null && computed.value().equals(open)) {
                        // Nobody changed the state, thus the record gives the original object.
                        return;
                    }
                    made = original;
                }
                notes.fact(Rule.S2, EntryKind.ASSUMED, "The state of a switch comes from SSH");
                finish(new ModelObject(SWITCH, expect(made), true).object(SWITCH_LINK, id).text(OPEN_RESULT, open), out);
            });
        }
    }

    /** @return the identifiers of the original results, for each switch of the output */
    private Map<String, String> known() {
        var result = new HashMap<String, String>();
        if (originals != null) {
            for (var entry : originals.absent()) {
                if (SWITCH.equals(entry.type())) {
                    entry.original().stream().filter(property -> property.name().equals(SWITCH_LINK))
                            .forEach(property -> result.put(property.value(), entry.object()));
                }
            }
        }
        return result;
    }
}
