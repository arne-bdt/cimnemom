package io.github.arnebdt.cimnemom.converter;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** SV from version 3.0 to 2.4.15. */
// [impl->dsn~conversion-results~1]
final class VariablesTo2 extends Variables {
    /** The voltages of the nodes that take the place of a different one. */
    private final Map<String, String> voltages = new HashMap<>();

    VariablesTo2(FileIndex own, Dependencies dependencies, Recorder notes, boolean check) {
        super(own, CgmesVersion.V2_4_15, dependencies, notes, check);
    }

    @Override
    void start() {
        examine();
    }

    @Override
    void object(ModelObject object, Consumer<ModelObject> out) {
        if (object.type.equals(SWITCH)) {
            switchResult(object);
            return;
        }
        if (object.type.equals("cim:VsConverter") && !object.has("cim:VsConverter.uf")) {
            notes.item(Rule.S6, EntryKind.MISSING, "The voltage at the filter has no value in version 3.0", object.id, "cim:VsConverter.uf", null, null);
        }
        result(object, result -> {
            if (!result.type.equals("cim:SvVoltage") || isFirst(result)) {
                out.accept(result);
            }
        });
    }

    /** The rule S2: SSH contains the state of each switch, thus only a different result is lost. */
    private void switchResult(ModelObject object) {
        var id = object.value(SWITCH_LINK);
        var equipment = id == null ? null : equipment(id);
        var open = object.value(OPEN_RESULT);
        if (equipment != null && !stateFiles.isEmpty() && java.util.Objects.equals(ModelObject.truth(open), isOpen(id, equipment))) {
            notes.fact(Rule.S2, EntryKind.CHANGED, "The state of a switch is only in SSH, and there it has the same value");
        } else {
            notes.item(Rule.S2, EntryKind.LOST, "The state of a switch in SV is different from SSH, or the given SSH does not contain it", id == null ? object.id : id,
                    OPEN_RESULT, open, null);
        }
    }

    /** The rule S1: one node takes the place of two, but it can have only one voltage. */
    private boolean isFirst(ModelObject object) {
        var node = object.value("cim:SvVoltage.TopologicalNode");
        if (node == null || !references().isMerged(node)) {
            return true;
        }
        var voltage = object.value("cim:SvVoltage.v") + " kV, " + object.value("cim:SvVoltage.angle") + " degrees";
        var first = voltages.putIfAbsent(node, voltage);
        if (first == null) {
            return true;
        }
        if (first.equals(voltage)) {
            notes.fact(Rule.S1, EntryKind.CHANGED, "Two nodes of one boundary point have the same voltage. Only one is in the output");
        } else {
            notes.item(Rule.S1, EntryKind.LOST, "Two nodes of one boundary point have different voltages. Only the first one is in the output", node, null,
                    voltage, first);
        }
        return false;
    }
}
