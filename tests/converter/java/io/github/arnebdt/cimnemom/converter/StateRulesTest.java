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

import java.util.List;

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
                "cim:RegulatingControl.maxAllowedTargetValue 6")), V2, file(V3, ModelKind.EQ, object("cim:RegulatingControl c")));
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

    private static final String OPEN = "cim:Switch.open";
    private static final String LOCKED = "cim:Switch.locked";
    private static final String IN_SERVICE = "cim:Equipment.inService";

    private static String breaker(boolean open, boolean locked, boolean inService) {
        return object("about cim:Breaker switch", OPEN + " " + open, LOCKED + " " + locked, IN_SERVICE + " " + inService);
    }

    private static String without(String text, String id) {
        return text.replaceAll("(?s)  <cim:\\w+ rdf:about=\"#_" + id(id) + "\">.*?</cim:(Terminal|Breaker|Equipment)>\n", "");
    }

    private static FileIndex with(Cim.Result result, String before, String after) {
        assertThat(result.text()).contains(before);
        return Cim.index("SSH.xml", result.text().replace(before, after));
    }

    private static String written(String id, String property, boolean value) {
        return id(id) + "\">\n    <" + property + ">" + value;
    }

    /** The user connects the terminal and leaves the switch open. The original value "closed" must not return. */
    @Test
    void h16_aConnectedTerminalDoesNotCloseTheSwitch() {
        var file = ssh(V2, object("about cim:Breaker switch", "cim:Switch.open false"), terminal("s1", true), terminal("s2", false));
        var next = convert(file, V3, eq(V2));
        var changed = with(next, written("s2", "cim:ACDCTerminal.connected", false), written("s2", "cim:ACDCTerminal.connected", true));
        var back = back(changed, V2, next.record(), eq(V3));
        assertThat(back.value("s2", "cim:ACDCTerminal.connected")).isEqualTo("true");
        assertThat(back.value("switch", OPEN)).isEqualTo("true");
        assertThat(back.count(Rule.H16, EntryKind.CHANGED)).isEqualTo(1);
        // Without a change, all original values return.
        assertThat(back(next.file(), V2, next.record(), eq(V3)).value("switch", OPEN)).isEqualTo("false");
    }

    /** SSH has no data for the switch. The way back must then write its new state, and not remove it. */
    @Test
    void h16_theNewStateOfASwitchWithoutDataStays() {
        var next = convert(ssh(V2, terminal("s1", true), terminal("s2", false)), V3, eq(V2));
        assertThat(next.value("switch", OPEN)).isEqualTo("true");
        assertThat(back(next.file(), V2, next.record(), eq(V3)).contains("switch")).isFalse();
        var changed = with(next, written("s2", "cim:ACDCTerminal.connected", false), written("s2", "cim:ACDCTerminal.connected", true));
        assertThat(back(changed, V2, next.record(), eq(V3)).value("switch", OPEN)).isEqualTo("true");
    }

    @Test
    void h16_oneConnectedEndDoesNotConnectTheOtherOne() {
        var file = ssh(V3, object("about cim:Equipment line", IN_SERVICE + " false"), terminal("l1", true), terminal("l2", true));
        var old = convert(file, V2, eq(V3));
        var changed = with(old, written("l1", "cim:ACDCTerminal.connected", false), written("l1", "cim:ACDCTerminal.connected", true));
        var back = back(changed, V3, old.record(), eq(V2));
        assertThat(back.value("l1", "cim:ACDCTerminal.connected")).isEqualTo("true");
        assertThat(back.value("l2", "cim:ACDCTerminal.connected")).isEqualTo("false");
        assertThat(back.value("line", IN_SERVICE)).isEqualTo("true");
        var same = back(old.file(), V3, old.record(), eq(V2));
        assertThat(same.value("l2", "cim:ACDCTerminal.connected")).isEqualTo("true");
        assertThat(same.value("line", IN_SERVICE)).isEqualTo("false");
    }

    /** The first line: out of service. The second line: locked and open. In both cases, the user closes the switch in version 2.4.15. */
    @ParameterizedTest
    @CsvSource({"false, false, false", "true, true, true"})
    void h16_aSwitchThatTheUserClosedIsClosed(boolean open, boolean locked, boolean inService) {
        var old = convert(ssh(V3, breaker(open, locked, inService), terminal("s1", true), terminal("s2", true)), V2, eq(V3));
        var back = back(with(old, written("switch", OPEN, true), written("switch", OPEN, false)), V3, old.record(), eq(V2));
        assertThat(back.value("switch", OPEN)).isEqualTo("false");
        assertThat(back.value("switch", LOCKED)).isEqualTo("false");
        assertThat(back.value("switch", IN_SERVICE)).isEqualTo("true");
        assertThat(convert(back.file(), V2, eq(V3)).value("switch", OPEN)).isEqualTo("false");
        var same = back(old.file(), V3, old.record(), eq(V2));
        assertThat(same.value("switch", LOCKED)).isEqualTo(String.valueOf(locked));
        assertThat(same.value("switch", IN_SERVICE)).isEqualTo(String.valueOf(inService));
    }

    /** A unit with two machines is out of service. The user connects one machine, and the other one must stay out of service. */
    @Test
    void h16_theMachinesOfAUnitBelongTogether() {
        String[] objects = {object("cim:GeneratingUnit unit"), object("cim:SynchronousMachine a", "cim:RotatingMachine.GeneratingUnit #unit"),
            object("cim:SynchronousMachine b", "cim:RotatingMachine.GeneratingUnit #unit"), object("cim:Terminal ta", "cim:Terminal.ConductingEquipment #a"),
            object("cim:Terminal tb", "cim:Terminal.ConductingEquipment #b")};
        var machine = "cim:RotatingMachine.p 5";
        var file = ssh(V3, object("about cim:GeneratingUnit unit", IN_SERVICE + " false"), object("about cim:SynchronousMachine a", machine, IN_SERVICE + " true"),
                object("about cim:SynchronousMachine b", machine, IN_SERVICE + " true"), terminal("ta", true), terminal("tb", true));
        var old = convert(file, V2, file(V3, ModelKind.EQ, objects));
        var changed = with(old, written("ta", "cim:ACDCTerminal.connected", false), written("ta", "cim:ACDCTerminal.connected", true));
        var back = back(changed, V3, old.record(), file(V2, ModelKind.EQ, objects));
        assertThat(back.value("tb", "cim:ACDCTerminal.connected")).isEqualTo("false");
        assertThat(back.value("b", IN_SERVICE)).isEqualTo("false");
        assertThat(back.value("a", IN_SERVICE)).isEqualTo("true");
        assertThat(back.value("unit", IN_SERVICE)).isEqualTo("true");
    }

    /** The record of an unchanged group must not have an effect on other equipment, and a removed terminal is a change, too. */
    @Test
    void h16_onlyTheChangedEquipmentKeepsItsNewState() {
        var file = ssh(V2, object("about cim:Breaker switch", "cim:Switch.open false"), terminal("s1", true), terminal("s2", false));
        var next = convert(file, V3, eq(V2));
        var other = Cim.index("SSH.xml", next.text().replace(id("line") + "\">\n", id("line") + "\">\n    <own:note xmlns:own=\"http://example.org/own#\">x</own:note>\n"));
        assertThat(back(other, V2, next.record(), eq(V3)).value("switch", OPEN)).isEqualTo("false");
        assertThat(back(Cim.index("SSH.xml", without(next.text(), "s2")), V2, next.record(), eq(V3)).value("switch", OPEN)).isEqualTo("true");
    }

    @ParameterizedTest
    @CsvSource({"true, true", "false, false", "1, true", "'', false"})
    void e3_aSwitchWithoutAStateHasItsNormalState(String normal, String expected) {
        var equipment = file(V2, ModelKind.EQ, normal.isEmpty() ? object("cim:Breaker s") : object("cim:Breaker s", "cim:Switch.normalOpen " + normal));
        for (var file : List.of(ssh(V2), ssh(V2, object("about cim:Breaker s")))) {
            var next = convert(file, V3, equipment);
            assertThat(next.value("s", OPEN)).isEqualTo(expected);
            assertThat(next.record().entries()).filteredOn(entry -> entry.rule() == Rule.E3).singleElement().satisfies(entry ->
                    assertThat(entry.message()).contains(normal.isEmpty() ? "is closed" : "normal state from EQ"));
        }
    }

    @ParameterizedTest
    @CsvSource({"0", "' false '", "false"})
    void m9_allFormsOfABooleanValueHaveTheSameEffect(String no) {
        var next = convert(ssh(V2, object("about cim:Terminal t", CONNECTED + no)), V3, eq(V2));
        assertThat(next.value("load", IN_SERVICE)).isEqualTo("false");
        assertThat(next.value("t", "cim:ACDCTerminal.connected")).isEqualTo(no);
        var back = convert(ssh(V3, object("about cim:Breaker switch", IN_SERVICE + " " + no, OPEN + " " + no),
                object("about cim:Equipment line", IN_SERVICE + " " + no)), V2, eq(V3));
        assertThat(back.value("switch", OPEN)).isEqualTo("true");
        assertThat(back.value("l1", "cim:ACDCTerminal.connected")).isEqualTo("false");
    }

    @Test
    void m9_aTextThatIsNoBooleanValueGivesAWarning() {
        assertThat(convert(ssh(V2, object("about cim:Terminal t", CONNECTED + "no")), V3, eq(V2)).count(Rule.M9, EntryKind.WARNING)).isEqualTo(1);
    }

    @Test
    void i5_anObjectThatIsNotInEqIsInTheRecord() {
        for (var version : CgmesVersion.values()) {
            var state = ssh(version, object("about cim:EnergyConsumer load", "cim:EnergyConsumer.p 5"), object("about cim:EnergyConsumer stranger",
                    "cim:EnergyConsumer.p 500"));
            var result = convert(state, version.other(), eq(version));
            assertThat(result.value("stranger", "cim:EnergyConsumer.p")).isEqualTo("500");
            assertThat(result.record().entries()).filteredOn(entry -> entry.rule() == Rule.I5).singleElement().satisfies(entry ->
                    assertThat(entry.items()).singleElement().satisfies(item -> assertThat(item.object()).isEqualTo(id("stranger"))));
            assertThatThrownBy(() -> convert(ssh(version, object("about cim:EnergyConsumer stranger", "cim:EnergyConsumer.p 500")), version.other(), eq(version)))
                    .hasMessageContaining("different grid").extracting("rule").isEqualTo(Rule.H15);
        }
    }

    @Test
    void h15_twoEqFilesMustNotContradict() {
        var files = new java.util.ArrayList<FileIndex>();
        for (var value : List.of("600", "600.0", "999")) {
            files.add(Cim.index(value, Cim.document(V2, Cim.header(value, Cim.profile(V2, ModelKind.EQ)), object("cim:CurrentLimit l", "cim:CurrentLimit.value " + value))));
        }
        assertThat(convert(ssh(V2), V3, files.get(0), files.get(1)).values("l", "cim:CurrentLimit.value")).containsExactly("600");
        assertThatThrownBy(() -> convert(ssh(V2), V3, files.get(0), files.get(2))).hasMessageContaining(id("l")).extracting("rule").isEqualTo(Rule.H15);
    }
}
