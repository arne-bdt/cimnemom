package io.github.arnebdt.cimnemom.converter;

import static io.github.arnebdt.cimnemom.converter.Cim.V2;
import static io.github.arnebdt.cimnemom.converter.Cim.V3;
import static io.github.arnebdt.cimnemom.converter.Cim.back;
import static io.github.arnebdt.cimnemom.converter.Cim.convert;
import static io.github.arnebdt.cimnemom.converter.Cim.file;
import static io.github.arnebdt.cimnemom.converter.Cim.id;
import static io.github.arnebdt.cimnemom.converter.Cim.object;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The rules for SSH. Each test has the number of its rule in the name. */
// [utest->dsn~conversion-state~1]
class StateRulesTest {
    private static final String CONNECTED = "cim:ACDCTerminal.connected ";

    private static FileIndex eq(CgmesVersion version) {
        return file(version, ModelKind.EQ, object("cim:EnergyConsumer load"), object("cim:Terminal t", "cim:Terminal.ConductingEquipment #load"),
                object("cim:Breaker switch"), object("cim:Terminal s1", "cim:Terminal.ConductingEquipment #switch"),
                object("cim:Terminal s2", "cim:Terminal.ConductingEquipment #switch"),
                object("cim:ACLineSegment line"), object("cim:Terminal l1", "cim:Terminal.ConductingEquipment #line"),
                object("cim:Terminal l2", "cim:Terminal.ConductingEquipment #line"),
                object("cim:GeneratingUnit unit"), object("cim:SynchronousMachine machine", "cim:RotatingMachine.GeneratingUnit #unit"),
                object("cim:Terminal m", "cim:Terminal.ConductingEquipment #machine"), object("cim:GeneratingUnit empty"));
    }

    private static FileIndex ssh(CgmesVersion version, String... objects) {
        return file(version, ModelKind.SSH, objects);
    }

    private static String terminal(String id, boolean connected) {
        return object("about cim:Terminal " + id, CONNECTED + connected);
    }

    @ParameterizedTest
    @CsvSource({"true, true, true", "true, false, true", "false, false, false"})
    void e1_equipmentIsOutOfServiceIfAllItsTerminalsAreDisconnected(boolean first, boolean second, String expected) {
        var next = convert(ssh(V2, terminal("l1", first), terminal("l2", second)), V3, eq(V2));
        assertThat(next.value("line", "cim:Equipment.inService")).isEqualTo(expected);
        assertThat(next.value("line", "type")).isEqualTo("cim:Equipment");
        assertThat(next.value("line", "cim:IdentifiedObject.mRID")).isEqualTo(id("line"));
        assertThat(convert(next.file(), V2, eq(V3)).contains("line")).isFalse();
    }

    @Test
    void e1_equipmentThatIsOutOfServiceGetsDisconnectedTerminals() {
        var file = ssh(V3, object("about cim:Equipment line", "cim:Equipment.inService false"), terminal("l1", true),
                object("about cim:EnergyConsumer load", "cim:EnergyConsumer.p 5", "cim:EnergyConsumer.q 1", "cim:Equipment.inService false"));
        var back = convert(file, V2, eq(V3));
        assertThat(back.value("l1", "cim:ACDCTerminal.connected")).isEqualTo("false");
        assertThat(back.value("l2", "cim:ACDCTerminal.connected")).isEqualTo("false");
        assertThat(back.value("t", "cim:ACDCTerminal.connected")).isEqualTo("false");
        assertThat(back.value("load", "cim:Equipment.inService")).isNull();
        assertThat(back.count(Rule.E1, EntryKind.WARNING)).isEqualTo(3);

        var again = back(back.file(), V3, back.record(), eq(V2));
        assertThat(again.value("l1", "cim:ACDCTerminal.connected")).isEqualTo("true");
        assertThat(again.value("line", "cim:Equipment.inService")).isEqualTo("false");
    }

    @Test
    void e2_aGeneratingUnitFollowsItsMachines() {
        var next = convert(ssh(V2, terminal("m", false)), V3, eq(V2));
        assertThat(next.value("unit", "cim:Equipment.inService")).isEqualTo("false");
        assertThat(next.value("empty", "cim:Equipment.inService")).isEqualTo("true");
        var back = convert(ssh(V3, object("about cim:GeneratingUnit unit", "cim:Equipment.inService false"), terminal("m", true)), V2, eq(V3));
        assertThat(back.value("m", "cim:ACDCTerminal.connected")).isEqualTo("false");
    }

    @Test
    void e3_e4_aSwitchThatIsOutOfServiceOrLockedIsOpen() {
        var back = convert(ssh(V3, object("about cim:Breaker switch", "cim:Switch.open false", "cim:Switch.locked false", "cim:Equipment.inService false"),
                terminal("s1", true)), V2, eq(V3));
        assertThat(back.value("switch", "cim:Switch.open")).isEqualTo("true");
        assertThat(back.value("s1", "cim:ACDCTerminal.connected")).isEqualTo("true");
        var locked = convert(ssh(V3, object("about cim:Breaker switch", "cim:Switch.open false", "cim:Switch.locked true", "cim:Equipment.inService true")),
                V2, eq(V3));
        assertThat(locked.value("switch", "cim:Switch.open")).isEqualTo("true");
        assertThat(locked.value("switch", "cim:Switch.locked")).isNull();
        assertThat(locked.count(Rule.E4, EntryKind.LOST)).isEqualTo(1);
        assertThat(back(locked.file(), V3, locked.record(), eq(V2)).value("switch", "cim:Switch.open")).isEqualTo("false");
    }

    @Test
    void e4_e5_aClosedSwitchWithADisconnectedTerminalIsOpen() {
        var file = ssh(V2, object("about cim:Breaker switch", "cim:Switch.open false"), terminal("s1", false), terminal("s2", true));
        var next = convert(file, V3, eq(V2));
        assertThat(next.value("switch", "cim:Switch.open")).isEqualTo("true");
        assertThat(next.value("switch", "cim:Switch.locked")).isEqualTo("false");
        assertThat(next.value("s1", "cim:ACDCTerminal.connected")).isEqualTo("false");
        assertThat(next.count(Rule.E5, EntryKind.CHANGED)).isEqualTo(1);
        assertThat(back(next.file(), V2, next.record(), eq(V3)).value("switch", "cim:Switch.open")).isEqualTo("false");
    }

    @Test
    void e3_aSwitchWithoutDataIsClosed() {
        var next = convert(ssh(V2), V3, eq(V2));
        assertThat(next.value("switch", "cim:Switch.open")).isEqualTo("false");
        assertThat(next.value("switch", "type")).isEqualTo("cim:Breaker");
        assertThat(next.count(Rule.E3, EntryKind.ASSUMED)).isEqualTo(1);
    }

    @Test
    void e10_theClassEquipmentBecomesTheClassFromEq() {
        var back = convert(ssh(V3, object("about cim:Equipment switch", "cim:Equipment.inService true", "cim:Switch.open true")), V2, eq(V3));
        assertThat(back.value("switch", "type")).isEqualTo("cim:Breaker");
    }

    @Test
    void m5_aNameInSshIsLost() {
        var file = ssh(V2, object("about cim:EnergyConsumer load", "cim:IdentifiedObject.name Load", "cim:EnergyConsumer.p 5", "cim:EnergyConsumer.q 1"));
        var next = convert(file, V3, eq(V2));
        assertThat(next.value("load", "cim:IdentifiedObject.name")).isNull();
        assertThat(next.count(Rule.M5, EntryKind.LOST)).isEqualTo(1);
        assertThat(back(next.file(), V2, next.record(), eq(V3)).value("load", "cim:IdentifiedObject.name")).isEqualTo("Load");
    }

    @Test
    void r4_theLimitsOfATargetValueAreLost() {
        var back = convert(ssh(V3, object("about cim:RegulatingControl c", "cim:RegulatingControl.targetValue 5",
                "cim:RegulatingControl.maxAllowedTargetValue 6")), V2, eq(V3));
        assertThat(back.objects().get(id("c"))).containsOnlyKeys("type", "cim:RegulatingControl.targetValue");
        assertThat(back.count(Rule.R4, EntryKind.LOST)).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"-5, 1", "5, -1"})
    void r10_aNegativeLoadGivesAWarning(String p, String q) {
        var next = convert(ssh(V2, object("about cim:EnergyConsumer load", "cim:EnergyConsumer.p " + p, "cim:EnergyConsumer.q " + q)), V3, eq(V2));
        assertThat(next.value("load", "cim:EnergyConsumer.p")).isEqualTo(p);
        assertThat(next.count(Rule.R10, EntryKind.WARNING)).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"false, false, 0, CHANGED", "false, true, 110, LOST"})
    void v5_anInjectionThatCannotControlHasNoControlValues(String capability, String status, String target, EntryKind kind) {
        var equipment = file(V2, ModelKind.EQ, object("cim:EquivalentInjection i", "cim:EquivalentInjection.regulationCapability " + capability));
        var next = convert(ssh(V2, object("about cim:EquivalentInjection i", "cim:EquivalentInjection.p -3", "cim:EquivalentInjection.regulationStatus "
                + status, "cim:EquivalentInjection.regulationTarget " + target)), V3, equipment);
        assertThat(next.objects().get(id("i"))).containsOnlyKeys("type", "cim:EquivalentInjection.p", "cim:Equipment.inService");
        assertThat(next.value("i", "cim:EquivalentInjection.p")).isEqualTo("-3");
        assertThat(next.count(Rule.V5, kind)).isEqualTo(1);
        assertThat(back(next.file(), V2, next.record(), file(V3, ModelKind.EQ, object("cim:EquivalentInjection i",
                "cim:EquivalentInjection.regulationCapability " + capability))).value("i", "cim:EquivalentInjection.regulationTarget")).isEqualTo(target);
    }

    @Test
    void v5_anInjectionThatCanControlGetsAStatus() {
        var equipment = file(V2, ModelKind.EQ, object("cim:EquivalentInjection i", "cim:EquivalentInjection.regulationCapability true"));
        var next = convert(ssh(V2, object("about cim:EquivalentInjection i", "cim:EquivalentInjection.p 0")), V3, equipment);
        assertThat(next.value("i", "cim:EquivalentInjection.regulationStatus")).isEqualTo("false");
        assertThat(next.count(Rule.V5, EntryKind.MISSING)).isEqualTo(1);
    }

    @Test
    void h15_sshNeedsEq() {
        assertThatThrownBy(() -> convert(ssh(V2), V3)).hasMessageContaining("needs EQ").extracting("rule").isEqualTo(Rule.H15);
        assertThatThrownBy(() -> convert(ssh(V3), V2)).hasMessageContaining("needs EQ").extracting("rule").isEqualTo(Rule.H15);
    }
}
