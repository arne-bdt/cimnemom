package io.github.arnebdt.cimnemom.nmm.move;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.move.Ownership.Role;
import io.github.arnebdt.cimnemom.nmm.move.Ownership.Rule;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The owners of objects, only from the descriptions of the profiles and the setting. */
class OwnershipTest {

    private static final Path FILES = Path.of("tests/nmm/resources/schemas");
    private static final List<String> SETTING = List.of("Equipment.EquipmentContainer", "^RegulatingCondEq.RegulatingControl");
    private static final Node OBJECT = node("object");
    private static Schemas cgmes;
    private static Schemas all;

    @BeforeAll
    static void readSchemas() throws Exception {
        cgmes = Schemas.read(FILES.resolve("cgmes-3.0"));
        all = Schemas.read(FILES.resolve("ncp-2.5.0")).with(cgmes.profiles());
    }

    private static Node node(String name) {
        return NodeFactory.createURI("urn:uuid:" + name);
    }

    private static Node cim(String name) {
        return NodeFactory.createURI("http://iec.ch/TC57/CIM100#" + name);
    }

    /** @param links "Class.property target" */
    private static Ownership.Owners owners(Ownership ownership, String... links) {
        return ownership.owners(Arrays.stream(links).map(link -> link.split(" ")).map(link -> Triple.create(OBJECT, cim(link[0]), node(link[1]))).toList(), Set.of(),
                target -> !target.equals(node("absent")));
    }

    // [utest->dsn~move-content~2]
    @Test
    void theFirstLineOfTheRuleApplies() {
        var ownership = new Ownership(all, SETTING, Set.of());
        // A load has a necessary link to its group. Only the setting tells that it belongs to its container.
        assertThat(owners(ownership, "Equipment.EquipmentContainer level", "ConformLoad.LoadGroup group")).isEqualTo(new Ownership.Owners(Rule.SETTING, Set.of(node("level"))));
        assertThat(owners(new Ownership(all, List.of(), Set.of()), "Equipment.EquipmentContainer level", "ConformLoad.LoadGroup group"))
                .isEqualTo(new Ownership.Owners(Rule.NECESSARY, Set.of(node("group"))));
        // The mark of the opposite direction is only in the profile ER, and this version of ER uses a different namespace.
        var limit = List.of("OperationalLimitSet", "OperationalLimitType").stream().map(name -> Triple.create(OBJECT, NodeFactory.createURI("https://cim.ucaiug.io/ns#OperationalLimit." + name), node(name)))
                .toList();
        assertThat(ownership.owners(limit, Set.of(), target -> true)).isEqualTo(new Ownership.Owners(Rule.AGGREGATE, Set.of(node("OperationalLimitSet"))));
        assertThat(owners(new Ownership(cgmes, SETTING, Set.of()), "OperationalLimit.OperationalLimitSet set", "OperationalLimit.OperationalLimitType type"))
                .isEqualTo(new Ownership.Owners(Rule.NECESSARY, Set.of(node("set"), node("type"))));
        assertThat(owners(ownership, "Terminal.ConductingEquipment line", "Terminal.ConnectivityNode node")).isEqualTo(new Ownership.Owners(Rule.NECESSARY, Set.of(node("line"))));
        assertThat(owners(ownership, "Equipment.EquipmentContainer absent", "RatioTapChanger.RatioTapChangerTable table")).isEqualTo(new Ownership.Owners(Rule.OPTIONAL, Set.of(node("table"))));
        // An absent object and the object itself cannot be the owner.
        assertThat(owners(ownership, "Equipment.EquipmentContainer absent", "Equipment.EquipmentContainer object").objects()).isEmpty();
    }

    // [utest->dsn~move-content~2]
    @Test
    void aTerminalOfTheOldVersionIsNoPartOfItsNode() throws Exception {
        var schemas = Schemas.read(FILES.resolve("cgmes-2.4.15"));
        var cim = "http://iec.ch/TC57/2013/CIM-schema-cim16#";
        var links = List.of(Triple.create(OBJECT, NodeFactory.createURI(cim + "Terminal.ConductingEquipment"), node("line")), Triple.create(OBJECT, NodeFactory.createURI(cim + "Terminal.ConnectivityNode"), node("node")));
        var ownership = new Ownership(schemas, SETTING, Set.of(NodeFactory.createURI(cim + "Terminal.ConnectivityNode")));
        assertThat(ownership.owners(links, Set.of(), target -> true)).isEqualTo(new Ownership.Owners(Rule.NECESSARY, Set.of(node("line"))));
    }

    // [utest->dsn~move-content~2]
    @Test
    void anOwnerCanAlsoHaveTheProperty() {
        var ownership = new Ownership(cgmes, SETTING, Set.of());
        assertThat(ownership.opposite()).containsExactly(cim("RegulatingCondEq.RegulatingControl"));
        var terminal = List.of(Triple.create(OBJECT, cim("RegulatingControl.Terminal"), node("terminal")));
        assertThat(ownership.owners(terminal, Set.of(node("machine")), target -> true)).isEqualTo(new Ownership.Owners(Rule.SETTING, Set.of(node("machine"))));
        assertThat(ownership.owners(terminal, Set.of(), target -> true).isIn(Set.of(node("terminal")))).isTrue();
        // The machine does not belong to its control.
        assertThat(owners(ownership, "RegulatingCondEq.RegulatingControl control").objects()).isEmpty();
    }

    // [utest->dsn~move-schemas~3]
    @Test
    void onlySomeProfilesCreateAnObject() {
        var ownership = new Ownership(cgmes, SETTING, Set.of());
        assertThat(ownership.role(List.of("EQ"), cim("Breaker"))).isEqualTo(Role.CREATES);
        assertThat(ownership.role(List.of("SSH"), cim("Breaker"))).isEqualTo(Role.DESCRIBES);
        assertThat(ownership.role(List.of("SSH", "EQ"), cim("Breaker"))).isEqualTo(Role.CREATES);
        assertThat(ownership.role(List.of("EQBD"), cim("Breaker"))).isEqualTo(Role.UNKNOWN);
        assertThat(ownership.role(List.of("none"), cim("Breaker"))).isEqualTo(Role.UNKNOWN);
        assertThat(ownership.contains(List.of("SSH"), cim("Switch.open"))).isTrue();
        assertThat(ownership.contains(List.of("EQ", "none"), cim("Switch.open"))).isFalse();
        assertThat(ownership.isLink(cim("Terminal.ConnectivityNode"))).isTrue();
        assertThat(ownership.isValue(cim("Terminal.phases"))).isTrue();
        assertThat(ownership.isValue(cim("Terminal.ConnectivityNode"))).isFalse();
        assertThat(ownership.isValue(cim("Terminal.unknown"))).isFalse();
    }
}
