package io.github.arnebdt.cimnemom.converter;

import static io.github.arnebdt.cimnemom.converter.Cim.V2;
import static io.github.arnebdt.cimnemom.converter.Cim.V3;
import static io.github.arnebdt.cimnemom.converter.Cim.back;
import static io.github.arnebdt.cimnemom.converter.Cim.convert;
import static io.github.arnebdt.cimnemom.converter.Cim.file;
import static io.github.arnebdt.cimnemom.converter.Cim.id;
import static io.github.arnebdt.cimnemom.converter.Cim.object;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The rules for SV. */
// [utest->dsn~conversion-results~1]
class ResultRulesTest {

    private static String voltage(String name, String node, String value) {
        return object("cim:SvVoltage " + name, "cim:SvVoltage.TopologicalNode #" + node, "cim:SvVoltage.v " + value, "cim:SvVoltage.angle 0");
    }

    private static FileIndex switches(CgmesVersion version) {
        return file(version, ModelKind.EQ, object("cim:Breaker a"), object("cim:Breaker b", "cim:Switch.normalOpen true"), object("cim:Disconnector c"),
                object("cim:Breaker d"), object("cim:Terminal t", "cim:Terminal.ConductingEquipment #c"));
    }

    private static final FileIndex TOPOLOGY = file(V2, ModelKind.TP, object("cim:TopologicalNode n"));

    /** The state is the same as in the converted SSH: E3 for a switch without a state, and E5 for a disconnected terminal. */
    @Test
    void s2_eachSwitchGetsItsStateFromSsh() {
        var state = file(V2, ModelKind.SSH, object("about cim:Breaker a", "cim:Switch.open true"), object("about cim:Disconnector c", "cim:Switch.open false"),
                object("about cim:Terminal t", "cim:ACDCTerminal.connected false"), object("about cim:Breaker d", "cim:Switch.open 0"));
        var variables = file(V2, ModelKind.SV, voltage("v", "n", "110"));
        var next = convert(variables, V3, switches(V2), state, TOPOLOGY);
        var states = convert(state, V3, switches(V2));
        for (var name : java.util.List.of("a", "b", "c", "d")) {
            var result = Identifiers.derived(Rule.S2, id(name));
            assertThat(next.value(result, "type")).isEqualTo("cim:SvSwitch");
            assertThat(next.value(result, "cim:SvSwitch.Switch")).isEqualTo(id(name));
            assertThat(next.value(result, "cim:SvSwitch.open")).isEqualTo(String.valueOf(!name.equals("d"))).isEqualTo(
                    states.value(name, "cim:Switch.open").replace("0", "false"));
        }
        assertThat(next.count(Rule.S2, EntryKind.ASSUMED)).isEqualTo(4);
        // The way back needs no data for them.
        assertThat(next.record().restore()).isEmpty();
        var old = convert(next.file(), V2, switches(V3), states.file());
        assertThat(old.count(Rule.S2, EntryKind.CHANGED)).isEqualTo(4);
        assertThat(old.objects()).containsOnlyKeys(id("v"));

        var without = convert(variables, V3, switches(V2), TOPOLOGY);
        assertThat(without.objects()).containsOnlyKeys(id("v"));
        assertThat(without.count(Rule.S2, EntryKind.MISSING)).isEqualTo(1);
        // A grid without switches needs no state.
        assertThat(convert(variables, V3, file(V2, ModelKind.EQ, object("cim:Line l")), TOPOLOGY).count(Rule.S2, EntryKind.MISSING)).isZero();
    }

    @Test
    void s2_anOriginalStateReturnsOnlyIfSshIsTheSame() {
        var equipment = file(V3, ModelKind.EQ, object("cim:Breaker a"), object("cim:Breaker b"), object("cim:Breaker c"));
        var state = file(V3, ModelKind.SSH, object("about cim:Breaker a", "cim:Switch.open false", "cim:Equipment.inService true"),
                object("about cim:Breaker b", "cim:Switch.open false", "cim:Equipment.inService false"),
                object("about cim:Breaker c", "cim:Switch.open false", "cim:Equipment.inService true"));
        var variables = file(V3, ModelKind.SV, object("cim:SvSwitch sa", "cim:SvSwitch.Switch #a", "cim:SvSwitch.open false"),
                object("cim:SvSwitch sb", "cim:SvSwitch.Switch #b", "cim:SvSwitch.open false"),
                object("cim:TopologicalIsland i", "cim:TopologicalIsland.TopologicalNodes #n"));
        var old = convert(variables, V2, equipment, state);
        assertThat(old.objects()).containsOnlyKeys(id("i"));
        assertThat(old.count(Rule.S2, EntryKind.CHANGED)).isEqualTo(1);
        // SSH shows a switch that is out of service as open.
        assertThat(old.count(Rule.S2, EntryKind.LOST)).isEqualTo(1);

        var oldEquipment = convert(equipment, V2, state);
        var oldState = convert(state, V2, equipment);
        var same = back(old.file(), V3, old.record(), oldEquipment.file(), oldState.file());
        assertThat(same.objects()).isEqualTo(content(variables));

        var changed = Cim.index("SSH.xml", oldState.text().replace("cim:Switch.open>false", "cim:Switch.open>true"));
        var other = back(old.file(), V3, old.record(), oldEquipment.file(), changed);
        assertThat(other.value("sa", "cim:SvSwitch.open")).isEqualTo("true");
        assertThat(other.value("sb", "cim:SvSwitch.open")).isEqualTo("false");
        assertThat(other.value(Identifiers.derived(Rule.S2, id("c")), "cim:SvSwitch.open")).isEqualTo("true");
        assertThat(other.objects()).hasSize(4);
    }

    /** The sequence of the values has no meaning. */
    private static java.util.Map<String, java.util.Map<String, java.util.List<String>>> sorted(java.util.Map<String, java.util.Map<String, java.util.List<String>>> objects) {
        objects.values().forEach(object -> object.values().forEach(values -> values.sort(null)));
        return objects;
    }

    private static java.util.Map<String, java.util.Map<String, java.util.List<String>>> content(FileIndex file) {
        try (var in = file.open()) {
            return sorted(Cim.read(in.readAllBytes(), new java.util.TreeMap<>()));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** Version 3.0 moves only the nodes of the boundary that a grid uses. */
    @Test
    void s1_aResultOfAnUnusedNodeOfTheBoundaryIsLost() {
        var boundary = file(V2, ModelKind.TPBD, object("cim:TopologicalNode used"), object("cim:TopologicalNode other"));
        var equipment = file(V2, ModelKind.EQ, object("cim:EnergyConsumer l"), object("cim:Terminal t", "cim:Terminal.ConductingEquipment #l"));
        var topology = file(V2, ModelKind.TP, object("about cim:Terminal t", "cim:Terminal.TopologicalNode #used"));
        var variables = file(V2, ModelKind.SV, voltage("v1", "used", "110"), voltage("v2", "other", "111"),
                object("cim:TopologicalIsland i", "cim:TopologicalIsland.AngleRefTopologicalNode #used", "cim:TopologicalIsland.TopologicalNodes #used",
                        "cim:TopologicalIsland.TopologicalNodes #other"));
        var next = convert(variables, V3, equipment, topology, boundary);
        assertThat(next.objects()).containsOnlyKeys(id("v1"), id("i"));
        assertThat(next.values("i", "cim:TopologicalIsland.TopologicalNodes")).containsExactly(id("used"));
        assertThat(next.count(Rule.S1, EntryKind.LOST)).isEqualTo(4);
        assertThat(sorted(back(next.file(), V2, next.record(), equipment, topology).objects())).isEqualTo(content(variables));
    }

    /** Two grids have different nodes for one boundary point. In version 2.4.15, the first one is in the TPBD. */
    @Test
    void s1_theVoltageAtTheBorderIsAtTheNodeOfTheBoundary() {
        var boundary = file(V3, ModelKind.EQBD, object("cim:ConnectivityNode cn"), object("eu:BoundaryPoint p", "eu:BoundaryPoint.ConnectivityNode #cn"));
        FileIndex[] topologies = new FileIndex[2];
        var names = java.util.stream.Stream.of("n1", "n2").sorted(java.util.Comparator.comparing(Cim::id)).toList();
        for (int i = 0; i < 2; i++) {
            topologies[i] = Cim.index("TP" + i, Cim.document(V3, Cim.header("TP" + i, Cim.profile(V3, ModelKind.TP)), object("cim:TopologicalNode " + names.get(i)),
                    object("about cim:ConnectivityNode cn", "cim:ConnectivityNode.TopologicalNode #" + names.get(i))));
        }
        var first = names.getFirst();
        var second = names.getLast();
        var equipment = file(V3, ModelKind.EQ, object("cim:Line l"));
        var one = file(V3, ModelKind.SV, voltage("v2", second, "110"));
        var single = convert(one, V2, topologies[0], topologies[1], boundary, equipment);
        assertThat(single.value("v2", "cim:SvVoltage.TopologicalNode")).isEqualTo(id(first));
        assertThat(single.count(Rule.S1, EntryKind.CHANGED)).isEqualTo(1);

        var both = file(V3, ModelKind.SV, voltage("v1", first, "109"), voltage("v2", second, "110"),
                object("cim:TopologicalIsland i", "cim:TopologicalIsland.TopologicalNodes #n1", "cim:TopologicalIsland.TopologicalNodes #n2"));
        var old = convert(both, V2, topologies[0], topologies[1], boundary, equipment);
        assertThat(old.objects()).containsOnlyKeys(id("v1"), id("i"));
        assertThat(old.values("i", "cim:TopologicalIsland.TopologicalNodes")).containsExactly(id(first));
        assertThat(old.record().entries()).anySatisfy(entry -> {
            assertThat(entry.rule()).isEqualTo(Rule.S1);
            assertThat(entry.kind()).isEqualTo(EntryKind.LOST);
            assertThat(entry.items().getFirst().before()).isEqualTo("110 kV, 0 degrees");
        });
        assertThat(sorted(back(old.file(), V3, old.record()).objects())).isEqualTo(content(both));

        var equal = file(V3, ModelKind.SV, voltage("v1", first, "110"), voltage("v2", second, "110"));
        assertThat(convert(equal, V2, topologies[0], topologies[1], boundary, equipment).count(Rule.S1, EntryKind.LOST)).isZero();
    }

    /** Version 2.4.15 has no place for the equipment, thus its result has no place, too. */
    @Test
    void s1_aResultOfLostEquipmentIsLost() {
        var equipment = file(V3, ModelKind.EQ, object("cim:Breaker b"), object("cim:Jumper j"), object("cim:SurgeArrester s"));
        var variables = file(V3, ModelKind.SV, object("cim:SvStatus s1", "cim:SvStatus.ConductingEquipment #s", "cim:SvStatus.inService true"),
                object("cim:SvStatus s2", "cim:SvStatus.ConductingEquipment #b", "cim:SvStatus.inService true"),
                object("cim:SvStatus s3", "cim:SvStatus.ConductingEquipment #j", "cim:SvStatus.inService true"));
        var old = convert(variables, V2, equipment);
        assertThat(old.objects()).containsOnlyKeys(id("s2"), id("s3"));
        assertThat(old.count(Rule.S1, EntryKind.LOST)).isEqualTo(2);
    }

    @Test
    void s3_s4_s5_differencesInTheMeaningAreInTheRecord() {
        var variables = file(V2, ModelKind.SV, voltage("v1", "n", "0"), voltage("v2", "n", "110"),
                object("cim:SvInjection i1", "cim:SvInjection.TopologicalNode #n", "cim:SvInjection.pInjection 2.50"),
                object("cim:SvInjection i2", "cim:SvInjection.TopologicalNode #n", "cim:SvInjection.pInjection 0"));
        var next = convert(variables, V3, file(V2, ModelKind.EQ, object("cim:Line l")), TOPOLOGY);
        assertThat(next.count(Rule.S4, EntryKind.WARNING)).isEqualTo(1);
        assertThat(next.count(Rule.S3, EntryKind.ASSUMED)).isEqualTo(1);
        assertThat(next.count(Rule.S5, EntryKind.MISSING)).isEqualTo(1);
        assertThat(next.value("i1", "cim:SvInjection.pInjection")).isEqualTo("2.50");
        var island = file(V2, ModelKind.SV, object("cim:TopologicalIsland i", "cim:TopologicalIsland.TopologicalNodes #n"));
        var second = convert(island, V3);
        assertThat(second.count(Rule.S5, EntryKind.MISSING)).isZero();
        assertThat(second.value("i", "cim:IdentifiedObject.mRID")).isEqualTo(id("i"));
        assertThat(second.count(Rule.H15, EntryKind.WARNING)).isEqualTo(1);
        assertThat(convert(second.file(), V2).value("i", "cim:IdentifiedObject.mRID")).isNull();
    }

    @Test
    void s6_theFilterVoltageOfAConverterIsNotTheVoltageOfItsValve() {
        var equipment = file(V2, ModelKind.EQ, object("cim:VsConverter c"));
        var variables = file(V2, ModelKind.SV, object("about cim:VsConverter c", "cim:VsConverter.uf 124.4", "cim:ACDCConverter.udc 150"));
        var next = convert(variables, V3, equipment, TOPOLOGY);
        assertThat(next.value("c", "cim:VsConverter.uf")).isNull();
        assertThat(next.value("c", "cim:VsConverter.uv")).isNull();
        assertThat(next.value("c", "cim:ACDCConverter.udc")).isEqualTo("150");
        assertThat(next.count(Rule.S6, EntryKind.LOST)).isEqualTo(1);
        assertThat(next.count(Rule.S6, EntryKind.MISSING)).isEqualTo(1);
        assertThat(next.text()).contains("cim:VsConverter rdf:about=");
        assertThat(back(next.file(), V2, next.record(), equipment).value("c", "cim:VsConverter.uf")).isEqualTo("124.4");

        var old = convert(file(V3, ModelKind.SV, object("about cim:VsConverter c", "cim:VsConverter.uv 152")), V2, file(V3, ModelKind.EQ, object("cim:VsConverter c")));
        assertThat(old.count(Rule.S6, EntryKind.LOST)).isEqualTo(1);
        assertThat(old.count(Rule.S6, EntryKind.MISSING)).isEqualTo(1);
    }

    @Test
    void aPropertyOfADifferentProfileIsUnknownInSv() {
        var next = convert(file(V2, ModelKind.SV, object("cim:SvVoltage v", "cim:SvVoltage.v 110", "cim:IdentifiedObject.description x")), V3);
        assertThat(next.value("v", "cim:IdentifiedObject.description")).isEqualTo("x");
        assertThat(next.count(Rule.M1, EntryKind.UNKNOWN)).isEqualTo(1);
    }

    /** A header names all files. The other hours and grids have no effect. */
    @Test
    void h11_svNamesOnlyTheFilesOfItsHour() {
        var states = java.util.stream.Stream.of("s1", "s2").map(name -> Cim.index(name, Cim.document(V3, Cim.header(name, Cim.profile(V3, ModelKind.SSH), "EQ")))).toList();
        var topologies = java.util.stream.Stream.of("1", "2").map(name -> Cim.index("t" + name, Cim.document(V3,
                Cim.header("t" + name, Cim.profile(V3, ModelKind.TP), "s" + name).replace("T10:30", "T1" + name + ":30")))).toList();
        var variables = Cim.index("SV", Cim.document(V3, Cim.header("sv", Cim.profile(V3, ModelKind.SV), "t2")));
        var files = new FileIndex[] {states.getFirst(), states.getLast(), topologies.getFirst(), topologies.getLast()};
        var old = convert(variables, V2, files);
        assertThat(old.header().get("Model.DependentOn")).hasSize(2);
        assertThat(HeaderRules.statesOf(variables, java.util.List.of(files))).containsExactly(states.getLast());

        // Without a name, the time and the authority select the files.
        var unnamed = Cim.index("SV", Cim.document(V3, Cim.header("sv", Cim.profile(V3, ModelKind.SV)).replace("T10:30", "T11:30")));
        assertThat(HeaderRules.topologiesOf(unnamed, java.util.List.of(files))).containsExactly(topologies.getFirst());
        var other = Cim.index("SV", Cim.document(V3, Cim.header("sv", Cim.profile(V3, ModelKind.SV)).replace("example.org/A", "example.org/B")));
        assertThat(HeaderRules.topologiesOf(other, java.util.List.of(files))).isEmpty();
        // Some files of version 2.4.15 name SSH, but not TP.
        var onlyState = Cim.index("SV", Cim.document(V2, Cim.header("sv", Cim.profile(V2, ModelKind.SV), "s1")));
        assertThat(HeaderRules.topologiesOf(onlyState, java.util.List.of(files))).containsExactly(topologies.getFirst());
    }
}
