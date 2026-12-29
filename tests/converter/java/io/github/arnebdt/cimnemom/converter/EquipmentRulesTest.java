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

/** The rules for EQ. Each test has the number of its rule in the name. */
// [utest->dsn~conversion-equipment~1]
// [utest->dsn~conversion-rules~1]
class EquipmentRulesTest {
    private static final String LIMIT = "cim:CurrentLimit";

    private static FileIndex eq(CgmesVersion version, String... objects) {
        return file(version, ModelKind.EQ, objects);
    }

    private static FileIndex ssh(CgmesVersion version, String... objects) {
        return file(version, ModelKind.SSH, objects);
    }

    /** Converts EQ to 3.0 and back with the record, and expects the first file. */
    private static void sameAfterBothWays(FileIndex file, FileIndex... dependencies) {
        var next = convert(file, V3, dependencies);
        var again = back(next.file(), V2, next.record());
        assertThat(again.objects()).isEqualTo(originals(file));
        assertThat(again.record().target().model()).isEqualTo(file.model());
    }

    private static java.util.Map<String, java.util.Map<String, List<String>>> originals(FileIndex file) {
        try (var input = file.open()) {
            return Cim.read(input.readAllBytes(), new java.util.TreeMap<>());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @ParameterizedTest
    @CsvSource({"CurrentLimit", "VoltageLimit", "ActivePowerLimit", "ApparentPowerLimit"})
    void l1_theValueOfALimitIsInEqAndInSsh(String type) {
        var old = eq(V2, object("cim:" + type + " l", "cim:" + type + ".value 600.0"));
        var next = convert(old, V3);
        assertThat(next.value("l", "cim:" + type + ".normalValue")).isEqualTo("600.0");
        assertThat(next.value("l", "cim:" + type + ".value")).isNull();
        var state = convert(ssh(V2), V3, old);
        assertThat(state.value("l", "cim:" + type + ".value")).isEqualTo("600.0");
        assertThat(state.value("l", "type")).isEqualTo("cim:" + type);

        var back = convert(next.file(), V2, state.file());
        assertThat(back.value("l", "cim:" + type + ".value")).isEqualTo("600.0");
        assertThat(back.value("l", "cim:" + type + ".normalValue")).isNull();
        assertThat(convert(state.file(), V2, next.file()).contains("l")).isFalse();
    }

    @Test
    void l1_theValueOfSshIsMoreImportantThanTheNormalValue() {
        var equipment = eq(V3, object(LIMIT + " l", LIMIT + ".normalValue 600"));
        var back = convert(equipment, V2, ssh(V3, object("about " + LIMIT + " l", LIMIT + ".value 550")));
        assertThat(back.value("l", LIMIT + ".value")).isEqualTo("550");
        assertThat(back.count(Rule.L1, EntryKind.LOST)).isEqualTo(1);
        assertThat(back.record().restore()).singleElement().satisfies(entry ->
                assertThat(entry.original()).containsExactly(Property.text(LIMIT + ".normalValue", "600")));

        var withoutState = convert(equipment, V2);
        assertThat(withoutState.value("l", LIMIT + ".value")).isEqualTo("600");
        assertThat(withoutState.count(Rule.L1, EntryKind.WARNING)).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({
        "patl,        ,    true,  ",
        "patlt,       ,    true,  ",
        "patlt,       60,  false, 60",
        "tatl,        900, false, 900",
        "tatl,        ,    false, ",
        "tc,          ,    false, 0",
        "tct,         ,    true,  ",
        "highVoltage, ,    true,  ",
        "lowVoltage,  30,  false, 30"})
    void l2_l3_theKindOfALimitGivesItsDuration(String kind, String duration, String infinite, String expected) {
        var type = duration == null ? object("cim:OperationalLimitType t", "eu:OperationalLimitType.limitType eu:LimitTypeKind." + kind)
                : object("cim:OperationalLimitType t", "eu:OperationalLimitType.limitType eu:LimitTypeKind." + kind,
                        "cim:OperationalLimitType.acceptableDuration " + duration);
        var next = convert(eq(V2, type), V3);
        assertThat(next.value("t", "eu:OperationalLimitType.kind")).isEqualTo("eu:LimitKind." + kind);
        assertThat(next.value("t", "eu:OperationalLimitType.limitType")).isNull();
        assertThat(next.value("t", "cim:OperationalLimitType.isInfiniteDuration")).isEqualTo(infinite);
        assertThat(next.value("t", "cim:OperationalLimitType.acceptableDuration")).isEqualTo(expected);

        var back = convert(next.file(), V2);
        assertThat(back.value("t", "eu:OperationalLimitType.limitType")).isEqualTo("eu:LimitTypeKind." + kind);
        assertThat(back.value("t", "cim:OperationalLimitType.isInfiniteDuration")).isNull();
        sameAfterBothWays(eq(V2, type));
    }

    @Test
    void l3_aTemporaryLimitWithoutDurationIsInTheRecord() {
        assertThat(convert(eq(V2, object("cim:OperationalLimitType t", "eu:OperationalLimitType.limitType eu:LimitTypeKind.tatl")), V3)
                .count(Rule.L3, EntryKind.MISSING)).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"alarmVoltage", "warningVoltage", "operationalVoltageLimit", "stability"})
    void l2_aNewKindOfLimitIsLost(String kind) {
        var file = eq(V3, object("cim:OperationalLimitType t", "eu:OperationalLimitType.kind eu:LimitKind." + kind),
                object("cim:VoltageLimit l", "cim:VoltageLimit.normalValue 118", "cim:OperationalLimit.OperationalLimitType #t"));
        var back = convert(file, V2);
        assertThat(back.objects()).isEmpty();
        assertThat(back.count(Rule.L2, EntryKind.LOST)).isEqualTo(3);
        assertThat(back.record().restore()).hasSize(2).allMatch(ConversionRecord.Restore::absent);
        assertThat(back(back.file(), V3, back.record()).value("l", "cim:VoltageLimit.normalValue")).isEqualTo("118");
    }

    @Test
    void l4_aPermanentLimitHasNoDuration() {
        var file = eq(V2, object("cim:OperationalLimitType t", "eu:OperationalLimitType.limitType eu:LimitTypeKind.patl",
                "cim:OperationalLimitType.acceptableDuration 45000"));
        var next = convert(file, V3);
        assertThat(next.value("t", "cim:OperationalLimitType.acceptableDuration")).isNull();
        assertThat(next.count(Rule.L4, EntryKind.LOST)).isEqualTo(1);
        sameAfterBothWays(file);
    }

    @Test
    void l5_aLimitSetGetsItsTerminals() {
        var file = eq(V2, object("cim:Junction j"), object("cim:Terminal t2", "cim:Terminal.ConductingEquipment #j", "cim:ACDCTerminal.sequenceNumber 2"),
                object("cim:Terminal t1", "cim:Terminal.ConductingEquipment #j", "cim:ACDCTerminal.sequenceNumber 1"),
                object("cim:OperationalLimitSet s", "cim:OperationalLimitSet.Equipment #j"), object("cim:OperationalLimitSet empty"),
                object("cim:OperationalLimitType high", "eu:OperationalLimitType.limitType eu:LimitTypeKind.highVoltage"),
                object("cim:OperationalLimitType low", "eu:OperationalLimitType.limitType eu:LimitTypeKind.lowVoltage"),
                object("cim:OperationalLimitType patl", "eu:OperationalLimitType.limitType eu:LimitTypeKind.patl"));
        var next = convert(file, V3);
        assertThat(next.value("s", "cim:OperationalLimitSet.Terminal")).isEqualTo(id("t1"));
        assertThat(next.value(LimitSets.copy(id("s"), id("t2")), "cim:OperationalLimitSet.Terminal")).isEqualTo(id("t2"));
        assertThat(next.count(Rule.L5, EntryKind.ADDED)).isEqualTo(1);
        assertThat(next.count(Rule.L5, EntryKind.MISSING)).isEqualTo(1);
        assertThat(next.value("high", "cim:OperationalLimitType.direction")).isEqualTo("cim:OperationalLimitDirectionKind.high");
        assertThat(next.value("low", "cim:OperationalLimitType.direction")).isEqualTo("cim:OperationalLimitDirectionKind.low");
        assertThat(next.value("patl", "cim:OperationalLimitType.direction")).isEqualTo("cim:OperationalLimitDirectionKind.absoluteValue");
        sameAfterBothWays(file);
    }

    @Test
    void l7_aNegativeLimitAndTwoPermanentLimitsGiveWarnings() {
        var next = convert(eq(V2, object("cim:OperationalLimitType t", "eu:OperationalLimitType.limitType eu:LimitTypeKind.patl"),
                object("cim:OperationalLimitSet s"),
                object(LIMIT + " a", LIMIT + ".value -5", "cim:OperationalLimit.OperationalLimitSet #s", "cim:OperationalLimit.OperationalLimitType #t"),
                object(LIMIT + " b", LIMIT + ".value 5", "cim:OperationalLimit.OperationalLimitSet #s", "cim:OperationalLimit.OperationalLimitType #t")), V3);
        assertThat(next.count(Rule.L7, EntryKind.WARNING)).isEqualTo(2);
        assertThat(next.value("a", LIMIT + ".normalValue")).isEqualTo("-5");
    }

    @Test
    void g1_initialPowerComesFromTheRecordOrFromTheMachines() {
        var file = eq(V2, object("cim:GeneratingUnit u", "cim:GeneratingUnit.initialP 41"),
                object("cim:SynchronousMachine m1", "cim:RotatingMachine.GeneratingUnit #u"),
                object("cim:SynchronousMachine m2", "cim:RotatingMachine.GeneratingUnit #u"), object("cim:GeneratingUnit empty", "cim:GeneratingUnit.initialP 0"));
        var next = convert(file, V3);
        assertThat(next.value("u", "cim:GeneratingUnit.initialP")).isNull();
        assertThat(next.count(Rule.G1, EntryKind.LOST)).isEqualTo(2);
        var state = ssh(V3, object("about cim:SynchronousMachine m1", "cim:RotatingMachine.p -30.5"),
                object("about cim:SynchronousMachine m2", "cim:RotatingMachine.p -10"));
        var back = convert(next.file(), V2, state);
        assertThat(back.value("u", "cim:GeneratingUnit.initialP")).isEqualTo("40.5");
        assertThat(back.value("empty", "cim:GeneratingUnit.initialP")).isEqualTo("0");
        assertThat(back(next.file(), V2, next.record(), state).value("u", "cim:GeneratingUnit.initialP")).isEqualTo("41");
    }

    @Test
    void g2_dataThatIsOnlyInVersion3IsLost() {
        var file = eq(V3, object("cim:HydroGeneratingUnit u", "cim:GeneratingUnit.startupTime 5", "cim:HydroGeneratingUnit.dropHeight 50",
                "cim:HydroGeneratingUnit.turbineType cim:HydroTurbineKind.pelton"),
                object("cim:EnergySource s", "cim:EnergySource.pMin 0", "cim:EnergySource.pMax 5"), object("eu:WindPowerPlant p", "cim:IdentifiedObject.name W"));
        var back = convert(file, V2);
        assertThat(back.contains("p")).isFalse();
        assertThat(back.objects().get(id("u"))).containsOnlyKeys("type", "cim:GeneratingUnit.initialP");
        assertThat(back.count(Rule.G2, EntryKind.LOST)).isGreaterThanOrEqualTo(6);
        var again = back(back.file(), V3, back.record());
        assertThat(again.objects()).isEqualTo(originals(file));
    }

    @Test
    void g3_theSchedulingTypeChangesItsNamespace() {
        var file = eq(V2, object("eu:EnergySchedulingType wind", "cim:IdentifiedObject.name Wind"),
                object("cim:EnergySource s", "eu:EnergySource.EnergySchedulingType #wind"));
        var next = convert(file, V3);
        assertThat(next.value("wind", "type")).isEqualTo("cim:EnergySchedulingType");
        assertThat(next.value("s", "cim:EnergySource.EnergySchedulingType")).isEqualTo(id("wind"));
        assertThat(convert(next.file(), V2).objects()).isEqualTo(originals(file));
    }

    @Test
    void g4_aMachineWithoutRatedPowerIsInTheRecord() {
        assertThat(convert(eq(V2, object("cim:SynchronousMachine m")), V3).count(Rule.G4, EntryKind.MISSING)).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"PowerElectronicsConnection, G5", "BatteryUnit, G5", "PhotoVoltaicUnit, G5", "Cut, E12", "Clamp, E12"})
    void g5_e12_dataThatChangesThePowerFlowStopsTheConversion(String type, Rule rule) {
        assertThatThrownBy(() -> convert(eq(V3, object("cim:" + type + " x")), V2)).isInstanceOf(ConversionException.class)
                .hasMessageContaining(type).hasMessageContaining("EQ.xml").extracting("rule").isEqualTo(rule);
    }

    @ParameterizedTest
    @CsvSource({"Fuse, Switch", "Jumper, Switch", "DisconnectingCircuitBreaker, Breaker"})
    void e11_aNewKindOfSwitchBecomesItsSuperclass(String type, String expected) {
        var back = convert(eq(V3, object("cim:" + type + " s", "cim:Switch.retained true")), V2);
        assertThat(back.value("s", "type")).isEqualTo("cim:" + expected);
        assertThat(back.count(Rule.E11, EntryKind.CHANGED)).isEqualTo(1);
        assertThat(back(back.file(), V3, back.record()).value("s", "type")).isEqualTo("cim:" + type);
        var state = convert(ssh(V3, object("about cim:" + type + " s", "cim:Switch.open false")), V2, eq(V3, object("cim:" + type + " s")));
        assertThat(state.value("s", "type")).isEqualTo("cim:" + expected);
    }

    @Test
    void e13_auxiliaryEquipmentIsLostWithItsLimits() {
        var back = convert(eq(V3, object("cim:CurrentTransformer ct", "cim:IdentifiedObject.name CT"),
                object("cim:OperationalLimitSet s", "cim:OperationalLimitSet.Equipment #ct"),
                object(LIMIT + " l", LIMIT + ".normalValue 5", "cim:OperationalLimit.OperationalLimitSet #s")), V2);
        assertThat(back.objects()).isEmpty();
        assertThat(back.count(Rule.E13, EntryKind.LOST)).isEqualTo(4);
    }

    @Test
    void e6_e7_theTwoOptionalPropertiesOfEquipment() {
        var back = convert(eq(V3, object("cim:Breaker b", "cim:Equipment.normallyInService false")), V2);
        assertThat(back.value("b", "cim:Equipment.normallyInService")).isNull();
        assertThat(back.count(Rule.E6, EntryKind.LOST)).isEqualTo(1);
        var next = convert(eq(V2, object("cim:EquivalentInjection i", "cim:Equipment.aggregate true"), object("cim:EnergyConsumer c",
                "cim:Equipment.aggregate true")), V3);
        assertThat(next.value("i", "cim:Equipment.aggregate")).isNull();
        assertThat(next.value("c", "cim:Equipment.aggregate")).isEqualTo("true");
        assertThat(next.count(Rule.E7, EntryKind.LOST)).isEqualTo(1);
    }

    @Test
    void e8_aTerminalGetsASequenceNumber() {
        var file = eq(V2, object("cim:PowerTransformer t"), object("cim:Terminal a", "cim:Terminal.ConductingEquipment #t"),
                object("cim:Terminal b", "cim:Terminal.ConductingEquipment #t"),
                object("cim:PowerTransformerEnd e1", "cim:TransformerEnd.endNumber 1", "cim:TransformerEnd.Terminal #b"),
                object("cim:PowerTransformerEnd e2", "cim:TransformerEnd.endNumber 2", "cim:TransformerEnd.Terminal #a"),
                object("cim:EnergyConsumer c"), object("cim:Terminal single", "cim:Terminal.ConductingEquipment #c"));
        var next = convert(file, V3);
        assertThat(next.value("b", "cim:ACDCTerminal.sequenceNumber")).isEqualTo("1");
        assertThat(next.value("a", "cim:ACDCTerminal.sequenceNumber")).isEqualTo("2");
        assertThat(next.value("single", "cim:ACDCTerminal.sequenceNumber")).isEqualTo("1");
        sameAfterBothWays(file);
    }

    @ParameterizedTest
    @CsvSource({"voltage, volt, CHANGED", "reactivePower, reactive, CHANGED", "reactivePower, volt, LOST"})
    void r5_theModeOfATapChangerIsAtItsControl(String control, String mode, EntryKind kind) {
        var file = eq(V2, object("cim:TapChangerControl c", "cim:RegulatingControl.mode cim:RegulatingControlModeKind." + control),
                object("cim:RatioTapChanger t", "cim:TapChanger.TapChangerControl #c", "cim:RatioTapChanger.tculControlMode cim:TransformerControlMode." + mode));
        var next = convert(file, V3);
        assertThat(next.value("t", "cim:RatioTapChanger.tculControlMode")).isNull();
        assertThat(next.count(Rule.R5, kind)).isEqualTo(1);
        sameAfterBothWays(file);
        assertThat(convert(next.file(), V2).value("t", "cim:RatioTapChanger.tculControlMode"))
                .isEqualTo("cim:TransformerControlMode." + (control.equals("voltage") ? "volt" : "reactive"));
    }

    @ParameterizedTest
    @CsvSource({"k, 225.5, 225.5", "M, 0.2255, 225.5", "none, 225500, 225.5", "'', 225500, 225.5"})
    void r6_aCompensatorGetsItsVoltageFromTheControl(String multiplier, String value, String expected) {
        var file = eq(V3, object("cim:RegulatingControl c", "cim:RegulatingControl.mode cim:RegulatingControlModeKind.voltage"),
                object("cim:StaticVarCompensator s", "cim:RegulatingCondEq.RegulatingControl #c"));
        var control = multiplier.isEmpty() ? object("about cim:RegulatingControl c", "cim:RegulatingControl.targetValue " + value)
                : object("about cim:RegulatingControl c", "cim:RegulatingControl.targetValue " + value,
                        "cim:RegulatingControl.targetValueUnitMultiplier cim:UnitMultiplier." + multiplier);
        var back = convert(file, V2, ssh(V3, control));
        assertThat(back.value("s", "cim:StaticVarCompensator.voltageSetPoint")).isEqualTo(expected);
        assertThat(back.value("s", "cim:StaticVarCompensator.sVCControlMode")).isEqualTo("cim:SVCControlMode.voltage");
        assertThat(back.count(Rule.R6, EntryKind.ASSUMED)).isEqualTo(2);
    }

    @Test
    void r6_withoutAVoltageControlTheNominalVoltageIsTheSetPoint() {
        var back = convert(eq(V3, object("cim:BaseVoltage v", "cim:BaseVoltage.nominalVoltage 220"), object("cim:VoltageLevel l", "cim:VoltageLevel.BaseVoltage #v"),
                object("cim:RegulatingControl c", "cim:RegulatingControl.mode cim:RegulatingControlModeKind.reactivePower"),
                object("cim:StaticVarCompensator s", "cim:RegulatingCondEq.RegulatingControl #c", "cim:Equipment.EquipmentContainer #l")), V2);
        assertThat(back.value("s", "cim:StaticVarCompensator.voltageSetPoint")).isEqualTo("220");
        assertThat(back.value("s", "cim:StaticVarCompensator.sVCControlMode")).isEqualTo("cim:SVCControlMode.reactivePower");
    }

    @Test
    void r7_r8_z1_theNumbersStayTheSame() {
        var file = eq(V2, object("cim:StaticVarCompensator s", "cim:StaticVarCompensator.slope 0.102", "cim:StaticVarCompensator.capacitiveRating -1"),
                object("cim:SynchronousMachine m", "cim:SynchronousMachine.x0 0.05", "cim:RotatingMachine.ratedS 1"));
        var next = convert(file, V3);
        assertThat(next.value("s", "cim:StaticVarCompensator.slope")).isEqualTo("0.102");
        assertThat(next.value("m", "cim:SynchronousMachine.x0")).isEqualTo("0.05");
        assertThat(next.count(Rule.R7, EntryKind.ASSUMED)).isEqualTo(1);
        assertThat(next.count(Rule.R8, EntryKind.WARNING)).isEqualTo(1);
        assertThat(next.count(Rule.Z1, EntryKind.ASSUMED)).isEqualTo(1);
        assertThat(convert(next.file(), V2).value("m", "cim:SynchronousMachine.x0")).isEqualTo("0.05");
    }

    @Test
    void r11_r12_r13_r14_theOtherControls() {
        var next = convert(eq(V2, object("cim:PowerTransformerEnd e", "cim:PowerTransformerEnd.ratedU 110"),
                object("cim:RatioTapChanger t", "cim:RatioTapChanger.TransformerEnd #e", "cim:TapChanger.neutralU 115"), object("cim:PhaseTapChangerTabular p"),
                object("cim:LinearShuntCompensator s", "cim:ShuntCompensator.switchOnCount 5"),
                object("cim:LoadResponseCharacteristic l", "cim:LoadResponseCharacteristic.exponentModel true",
                        "cim:LoadResponseCharacteristic.pFrequencyExponent 1.5")), V3);
        assertThat(next.count(Rule.R11, EntryKind.WARNING)).isEqualTo(1);
        assertThat(next.value("t", "cim:TapChanger.neutralU")).isEqualTo("115");
        assertThat(next.count(Rule.R12, EntryKind.MISSING)).isEqualTo(1);
        assertThat(next.count(Rule.R13, EntryKind.LOST)).isEqualTo(1);
        assertThat(next.value("s", "cim:ShuntCompensator.switchOnCount")).isNull();
        assertThat(next.count(Rule.R14, EntryKind.WARNING)).isEqualTo(1);
    }

    @Test
    void p1_p2_p3_dataInADifferentProfile() {
        var file = eq(V2, object("cim:Season s", "cim:Season.startDate --01-01", "cim:Season.endDate --03-31"),
                object("cim:EnergySource e", "cim:EnergySource.r0 0.5", "cim:EnergySource.voltageMagnitude 110", "cim:EnergySource.voltageAngle 0.1"),
                object("cim:Ground g"));
        var next = convert(file, V3);
        assertThat(next.header().get("Model.profile")).containsExactly("http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0",
                "http://iec.ch/TC57/ns/CIM/ShortCircuit-EU/3.0");
        assertThat(next.value("s", "cim:Season.startDate")).isEqualTo("--01-01");
        assertThat(next.value("e", "cim:EnergySource.voltageMagnitude")).isNull();
        var state = convert(ssh(V2, object("about cim:EnergySource e", "cim:EnergySource.activePower 5")), V3, file);
        assertThat(state.value("e", "cim:EnergySource.voltageMagnitude")).isEqualTo("110");
        var back = convert(next.file(), V2, state.file());
        assertThat(back.objects()).isEqualTo(originals(file));
        assertThat(back.header().get("Model.profile")).containsExactly("http://entsoe.eu/CIM/EquipmentCore/3/1", "http://entsoe.eu/CIM/EquipmentOperation/3/1",
                "http://entsoe.eu/CIM/EquipmentShortCircuit/3/1");
        assertThat(convert(state.file(), V2, next.file()).value("e", "cim:EnergySource.voltageMagnitude")).isNull();
    }

    @Test
    void p2_aSeriesCompensatorGetsTheDataOfItsVaristor() {
        var back = convert(eq(V3, object("cim:SeriesCompensator s", "cim:SeriesCompensator.r 1")), V2);
        assertThat(back.value("s", "cim:SeriesCompensator.varistorPresent")).isEqualTo("false");
        assertThat(back.value("s", "cim:SeriesCompensator.varistorRatedCurrent")).isEqualTo("0");
        assertThat(back.value("s", "cim:SeriesCompensator.varistorVoltageThreshold")).isEqualTo("0");
        assertThat(back.count(Rule.P2, EntryKind.ASSUMED)).isEqualTo(3);
    }

    @Test
    void t6_t7_aLineSegmentGetsALine() {
        var file = eq(V2, object("cim:ACLineSegment a", "cim:IdentifiedObject.name Line A"), object("cim:EnergyConsumer c"));
        var next = convert(file, V3);
        var line = next.value("a", "cim:Equipment.EquipmentContainer");
        assertThat(next.value(line, "type")).isEqualTo("cim:Line");
        assertThat(next.value(line, "cim:IdentifiedObject.name")).isEqualTo("Line A");
        assertThat(next.count(Rule.T6, EntryKind.ADDED)).isEqualTo(1);
        assertThat(next.count(Rule.T7, EntryKind.WARNING)).isEqualTo(1);
        assertThat(convert(next.file(), V2).objects()).isEqualTo(originals(file));
    }

    @Test
    void t8_t9_controlAreasAndTieFlows() {
        var file = eq(V2, object("cim:ControlArea a", "cim:IdentifiedObject.name Area A"), object("cim:TieFlow f", "cim:TieFlow.ControlArea #a"));
        var next = convert(file, V3);
        assertThat(next.count(Rule.T8, EntryKind.MISSING)).isEqualTo(1);
        assertThat(next.value("f", "cim:IdentifiedObject.name")).isEqualTo("Area A");
        assertThat(next.value("f", "cim:IdentifiedObject.mRID")).isEqualTo(id("f"));
        assertThat(convert(next.file(), V2).objects()).isEqualTo(originals(file));
    }

    @Test
    void v1_v2_v3_baseVoltages() {
        var boundary = file(V2, ModelKind.EQBD, object("cim:BaseVoltage bd", "cim:BaseVoltage.nominalVoltage 110.0"));
        var file = eq(V2, object("cim:BaseVoltage v", "cim:BaseVoltage.nominalVoltage 110"), object("cim:BaseVoltage w", "cim:BaseVoltage.nominalVoltage 120"),
                object("cim:VoltageLevel l", "cim:VoltageLevel.BaseVoltage #v"),
                object("cim:EnergyConsumer same", "cim:Equipment.EquipmentContainer #l", "cim:ConductingEquipment.BaseVoltage #v"),
                object("cim:EnergyConsumer different", "cim:Equipment.EquipmentContainer #l", "cim:ConductingEquipment.BaseVoltage #w"),
                object("cim:ACLineSegment line", "cim:ConductingEquipment.BaseVoltage #v"), object("cim:ACLineSegment none"),
                object("cim:PowerTransformer t", "cim:ConductingEquipment.BaseVoltage #v"));
        var next = convert(file, V3, boundary);
        assertThat(next.count(Rule.V1, EntryKind.WARNING)).isEqualTo(1);
        assertThat(next.value("same", "cim:ConductingEquipment.BaseVoltage")).isNull();
        assertThat(next.value("different", "cim:ConductingEquipment.BaseVoltage")).isEqualTo(id("w"));
        assertThat(next.value("line", "cim:ConductingEquipment.BaseVoltage")).isEqualTo(id("v"));
        assertThat(next.value("t", "cim:ConductingEquipment.BaseVoltage")).isNull();
        assertThat(next.count(Rule.V2, EntryKind.LOST)).isEqualTo(1);
        assertThat(next.count(Rule.V2, EntryKind.CHANGED)).isEqualTo(1);
        assertThat(next.count(Rule.V2, EntryKind.WARNING)).isEqualTo(1);
        assertThat(next.count(Rule.V3, EntryKind.MISSING)).isEqualTo(1);
        sameAfterBothWays(file);
    }

    @Test
    void u2_u3_u4_newEnumerationValues() {
        var back = convert(eq(V3, object("cim:FossilFuel brown", "cim:FossilFuel.fossilFuelType cim:FuelType.brownCoalLignite"),
                object("cim:FossilFuel peat", "cim:FossilFuel.fossilFuelType cim:FuelType.peat"),
                object("cim:Terminal t", "cim:Terminal.phases cim:PhaseCode.XY"), object("cim:Terminal abc", "cim:Terminal.phases cim:PhaseCode.ABC"),
                object("cim:Analog a", "cim:Measurement.unitSymbol cim:UnitSymbol.Btu")), V2);
        assertThat(back.value("brown", "cim:FossilFuel.fossilFuelType")).isEqualTo("cim:FuelType.lignite");
        assertThat(back.contains("peat")).isFalse();
        assertThat(back.value("t", "cim:Terminal.phases")).isNull();
        assertThat(back.value("abc", "cim:Terminal.phases")).isEqualTo("cim:PhaseCode.ABC");
        assertThat(back.count(Rule.U3, EntryKind.CHANGED)).isEqualTo(1);
        assertThat(back.count(Rule.U3, EntryKind.LOST)).isEqualTo(1);
        assertThat(back.count(Rule.U4, EntryKind.LOST)).isEqualTo(1);
        assertThat(back.count(Rule.U2, EntryKind.WARNING)).isEqualTo(1);
        assertThat(back.value("a", "cim:Measurement.unitSymbol")).isEqualTo("cim:UnitSymbol.Btu");
    }

    @Test
    void u6_aNewControlOfAConverterStopsTheConversion() {
        var file = eq(V3, object("cim:VsConverter c"));
        assertThatThrownBy(() -> convert(ssh(V3, object("about cim:VsConverter c", "cim:VsConverter.pPccControl cim:VsPpccControlKind.phasePcc")), V2, file))
                .extracting("rule").isEqualTo(Rule.U6);
    }

    @Test
    void d1_d2_d3_directCurrentAndMeasurements() {
        var next = convert(eq(V2, object("cim:DCLineSegment d", "cim:DCLineSegment.length 5"), object("cim:AnalogValue v", "cim:AnalogValue.value 7"),
                object("cim:AnalogLimitSet s")), V3);
        assertThat(next.value("d", "cim:DCLineSegment.length")).isEqualTo("5");
        assertThat(next.count(Rule.D1, EntryKind.UNSUPPORTED)).isEqualTo(1);
        assertThat(next.value("v", "cim:AnalogValue.value")).isNull();
        assertThat(next.count(Rule.D2, EntryKind.LOST)).isEqualTo(1);
        assertThat(next.count(Rule.D3, EntryKind.MISSING)).isEqualTo(1);
        assertThat(convert(next.file(), V2).contains("v")).isFalse();
        assertThat(back(next.file(), V2, next.record()).value("v", "cim:AnalogValue.value")).isEqualTo("7");
    }

    @Test
    void m1_m6_h3_unknownContentIsInTheOutputAndInTheRecord() {
        var file = eq(V2, object("cim:NewThing n", "cim:NewThing.value 5"), object("cim:Breaker b", "cim:Breaker.color red", "own:note hello"),
                object("own:Thing o", "own:size 7"), object("cim:Conductor e"));
        var next = convert(file, V3);
        assertThat(next.value("n", "cim:NewThing.value")).isEqualTo("5");
        assertThat(next.value("b", "cim:Breaker.color")).isEqualTo("red");
        assertThat(next.value("b", "http://example.org/own#note")).isEqualTo("hello");
        assertThat(next.value("o", "http://example.org/own#size")).isEqualTo("7");
        assertThat(next.count(Rule.M1, EntryKind.UNKNOWN)).isEqualTo(3);
        assertThat(next.count(Rule.H3, EntryKind.UNKNOWN)).isEqualTo(3);
        assertThat(next.count(Rule.M6, EntryKind.UNKNOWN)).isEqualTo(1);
        sameAfterBothWays(file);
    }

    @Test
    void m7_aEuropeanNameInTheNamespaceOfCimIsCorrected() {
        var next = convert(eq(V2, object("cim:OperationalLimitType t", "cim:OperationalLimitType.limitType eu:LimitTypeKind.patl")), V3);
        assertThat(next.value("t", "eu:OperationalLimitType.kind")).isEqualTo("eu:LimitKind.patl");
        assertThat(next.count(Rule.M7, EntryKind.CHANGED)).isEqualTo(1);
    }

    @Test
    void m8_aLongTextGivesAWarning() {
        var name = "a name with more than thirty-two characters";
        var back = convert(eq(V3, object("cim:Breaker b", "cim:IdentifiedObject.name " + name)), V2);
        assertThat(back.value("b", "cim:IdentifiedObject.name")).isEqualTo(name);
        assertThat(back.count(Rule.M8, EntryKind.WARNING)).isEqualTo(1);
    }

    @Test
    void i4_theMridIsEqualToTheIdentifier() {
        var file = eq(V2, object("cim:Breaker a"), object("cim:Breaker b", "cim:IdentifiedObject.mRID different"));
        var next = convert(file, V3);
        assertThat(next.value("a", "cim:IdentifiedObject.mRID")).isEqualTo(id("a"));
        assertThat(next.value("b", "cim:IdentifiedObject.mRID")).isEqualTo(id("b"));
        assertThat(next.count(Rule.I4, EntryKind.CHANGED)).isEqualTo(1);
        assertThat(convert(next.file(), V2).value("a", "cim:IdentifiedObject.mRID")).isNull();
        sameAfterBothWays(file);
    }

    @Test
    void i5_aReferenceToAnUnknownObjectIsInTheRecord() {
        var next = convert(eq(V2, object("cim:Line l", "cim:Line.Region #nobody")), V3);
        assertThat(next.value("l", "cim:Line.Region")).isEqualTo(id("nobody"));
        assertThat(next.count(Rule.I5, EntryKind.MISSING)).isEqualTo(1);
    }

    private static final FileIndex COMPLETE_LINE = eq(V2, object("cim:ACLineSegment line"), object("cim:Terminal t1", "cim:Terminal.ConductingEquipment #line",
            "cim:ACDCTerminal.sequenceNumber 1"), object("cim:Terminal t2", "cim:Terminal.ConductingEquipment #line", "cim:ACDCTerminal.sequenceNumber 2"),
            object("cim:OperationalLimitSet s", "cim:OperationalLimitSet.Equipment #line"),
            object("cim:OperationalLimitType p", "eu:OperationalLimitType.limitType eu:LimitTypeKind.patl", "cim:OperationalLimitType.direction "
                    + "cim:OperationalLimitDirectionKind.absoluteValue"),
            object(LIMIT + " l", LIMIT + ".value 600", "cim:OperationalLimit.OperationalLimitSet #s", "cim:OperationalLimit.OperationalLimitType #p"));

    @Test
    void l5_aLimitOfCompleteEquipmentAppliesToEachTerminal() {
        var set = LimitSets.copy(id("s"), id("t2"));
        var limit = LimitSets.copy(id("l"), id("t2"));
        var next = convert(COMPLETE_LINE, V3);
        assertThat(next.value("s", "cim:OperationalLimitSet.Terminal")).isEqualTo(id("t1"));
        assertThat(next.value(set, "cim:OperationalLimitSet.Terminal")).isEqualTo(id("t2"));
        assertThat(next.value(set, "cim:OperationalLimitSet.Equipment")).isEqualTo(id("line"));
        assertThat(next.value(limit, "cim:OperationalLimit.OperationalLimitSet")).isEqualTo(set);
        assertThat(next.value(limit, LIMIT + ".normalValue")).isEqualTo("600");
        assertThat(next.value(limit, "cim:IdentifiedObject.mRID")).isEqualTo(limit);
        assertThat(next.count(Rule.I5, EntryKind.MISSING)).isZero();
        var state = convert(ssh(V2), V3, COMPLETE_LINE);
        assertThat(state.value("l", LIMIT + ".value")).isEqualTo("600");
        assertThat(state.value(limit, LIMIT + ".value")).isEqualTo("600");
        // Also without the record, the limit set is again for the complete line.
        assertThat(convert(next.file(), V2, state.file()).objects()).isEqualTo(originals(COMPLETE_LINE));
        assertThat(convert(state.file(), V2, next.file()).objects()).isEqualTo(java.util.Map.of());
        sameAfterBothWays(COMPLETE_LINE);
        // Version 3.0 is the same after both ways, too.
        var old = convert(next.file(), V2, state.file());
        assertThat(back(old.file(), V3, old.record()).objects()).isEqualTo(next.objects());
    }

    @Test
    void l5_aDifferentLimitAtOneTerminalStays() {
        var next = convert(COMPLETE_LINE, V3);
        var limit = LimitSets.copy(id("l"), id("t2"));
        var state = convert(ssh(V2), V3, COMPLETE_LINE);
        var changed = Cim.index("SSH.xml", state.text().replaceAll("(?s)(" + limit + "\">.*?<" + LIMIT + ".value>)600", "$1450"));
        var back = back(next.file(), V2, next.record(), changed);
        assertThat(back.value("l", LIMIT + ".value")).isEqualTo("600");
        assertThat(back.value("s", "cim:OperationalLimitSet.Terminal")).isEqualTo(id("t1"));
        assertThat(back.value(limit, LIMIT + ".value")).isEqualTo("450");
        assertThat(back.value(LimitSets.copy(id("s"), id("t2")), "cim:OperationalLimitSet.Terminal")).isEqualTo(id("t2"));
        assertThat(back.count(Rule.L5, EntryKind.WARNING)).isEqualTo(1);
    }

    private static final String POINT = "cim:StaticVarCompensator.voltageSetPoint";

    private static FileIndex compensator(String mode) {
        return eq(V2, object("cim:RegulatingControl c", "cim:RegulatingControl.mode cim:RegulatingControlModeKind." + mode),
                object("cim:StaticVarCompensator s", "cim:RegulatingCondEq.RegulatingControl #c", POINT + " 110",
                        "cim:StaticVarCompensator.sVCControlMode cim:SVCControlMode.voltage", "cim:StaticVarCompensator.slope 0"));
    }

    private static FileIndex target(CgmesVersion version, String value) {
        return ssh(version, object("about cim:RegulatingControl c", "cim:RegulatingControl.targetValue " + value,
                "cim:RegulatingControl.targetValueUnitMultiplier cim:UnitMultiplier.k"));
    }

    @Test
    void r6_aNewTargetIsAlsoTheSetPointOfTheCompensator() {
        var next = convert(compensator("voltage"), V3);
        for (var records : List.of(List.<ConversionRecord>of(), List.of(next.record()))) {
            var back = convert(Options.WORKING_DATA, next.file(), V2, Dependencies.of(target(V3, "113")).with(records));
            assertThat(back.value("s", POINT)).isEqualTo("113");
            assertThat(back.count(Rule.R6, EntryKind.CHANGED)).isEqualTo(1);
        }
        assertThat(back(next.file(), V2, next.record(), target(V3, "110.0")).value("s", POINT)).isEqualTo("110");
    }

    @Test
    void r6_aSetPointThatWasAlwaysDifferentStays() {
        var next = convert(compensator("voltage"), V3);
        var state = convert(target(V2, "112"), V3, compensator("voltage"));
        assertThat(state.count(Rule.R6, EntryKind.WARNING)).isEqualTo(1);
        var records = List.of(next.record(), state.record());
        var back = convert(Options.WORKING_DATA, next.file(), V2, Dependencies.of(state.file()).with(records));
        assertThat(back.value("s", POINT)).isEqualTo("110");
        assertThat(back.count(Rule.R6, EntryKind.WARNING)).isEqualTo(1);
        var changed = convert(Options.WORKING_DATA, next.file(), V2, Dependencies.of(target(V3, "113")).with(records));
        assertThat(changed.value("s", POINT)).isEqualTo("113");
    }

    @Test
    void r6_theModeOfTheControlIsTheModeOfTheCompensator() {
        var next = convert(compensator("voltage"), V3);
        var changed = Cim.index("EQ.xml", next.text().replace("RegulatingControlModeKind.voltage", "RegulatingControlModeKind.reactivePower"));
        var name = "cim:StaticVarCompensator.sVCControlMode";
        assertThat(back(changed, V2, next.record()).value("s", name)).isEqualTo("cim:SVCControlMode.reactivePower");
        // An original difference returns, if nobody changed the control.
        sameAfterBothWays(compensator("reactivePower"));
    }

    @ParameterizedTest
    @CsvSource({"Linear, 20, 1", "NonLinear, 20, 1", "Linear, 14.50, 0"})
    void r15_xMinMustAgreeWithTheTransformerEnd(String type, String value, int warnings) {
        var next = convert(eq(V2, object("cim:PowerTransformerEnd e", "cim:PowerTransformerEnd.x 14.5"), object("cim:PhaseTapChanger" + type + " p",
                "cim:PhaseTapChanger.TransformerEnd #e", "cim:PhaseTapChanger" + type + ".xMin " + value)), V3);
        assertThat(next.value("p", "cim:PhaseTapChanger" + type + ".xMin")).isEqualTo(value);
        assertThat(next.count(Rule.R15, EntryKind.WARNING)).isEqualTo(warnings);
    }

    @Test
    void p3_aNegativeAngleGivesAWarning() {
        var file = eq(V2, object("cim:EnergySource e", "cim:EnergySource.voltageMagnitude 110", "cim:EnergySource.voltageAngle -0.1"));
        var state = convert(ssh(V2), V3, file);
        assertThat(state.value("e", "cim:EnergySource.voltageAngle")).isEqualTo("-0.1");
        assertThat(state.count(Rule.P3, EntryKind.WARNING)).isEqualTo(1);
    }
}
