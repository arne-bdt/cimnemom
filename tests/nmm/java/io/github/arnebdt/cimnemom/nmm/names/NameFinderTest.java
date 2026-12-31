package io.github.arnebdt.cimnemom.nmm.names;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.nmm.names.NameFinder.Found;
import io.github.arnebdt.cimnemom.nmm.names.NameFinder.Language;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class NameFinderTest {

    private static NameFinder finder;

    @BeforeAll
    static void read() throws IOException {
        finder = new NameFinder(ProfileNames.read(NameCheck.PRESENT), Set.of("Reader", "Reader.java"));
    }

    private static List<String> names(Language language, String text) {
        return finder.find(text, language).stream().map(Found::name).distinct().toList();
    }

    @Test
    void namesWithAPrefix() {
        assertThat(names(Language.JAVA, "\"\"\"\n?s a cim:Swich ; ^cim:A.b/nc:C.d ?x\n\"\"\"")).containsExactly("Swich", "A.b", "C.d");
        assertThat(names(Language.TEXT, "dcat:Swich ex:Other ?cim:x $cim:x xcim:Swich")).isEmpty();
        assertThat(finder.find("cim:A\nPREFIX cim: <http://iec.ch/TC57/CIM99#>\ncim:A", Language.TEXT))
                .extracting(Found::namespace).containsExactly(null, "http://iec.ch/TC57/CIM99#", "http://iec.ch/TC57/CIM99#");
        assertThat(names(Language.TEXT, "@prefix cim: <http://example.org/cim#> .\ncim:Swich")).isEmpty();
        assertThat(finder.find("xmlns:x=\"http://iec.ch/TC57/CIM100#\"\nx:A", Language.TEXT)).extracting(Found::namespace).containsOnly("http://iec.ch/TC57/CIM100#").hasSize(2);
    }

    @Test
    void aPrefixOfAnExampleDoesNotApplyToTheTextAroundIt() {
        assertThat(finder.find("```\nPREFIX cim: <http://iec.ch/TC57/CIM99#>\n```\n`cim:A`", Language.TEXT)).last().extracting(Found::namespace).isNull();
    }

    @Test
    void namesWithAPoint() {
        assertThat(names(Language.PROGRAM, "['Switch.opne', \"Swich.open\", `${cim}Switch.oepn`, 'LimitKind#ptal']")).containsExactly("Switch.opne", "Swich.open", "Switch.oepn", "LimitKind.ptal");
        assertThat(names(Language.TEXT, "A Switch.opne, and `Swich.open`")).containsExactly("Switch.opne", "Swich.open");
        assertThat(names(Language.JAVA, "Switch.create(); Location.WHITE; \"Reader.open\"; \"Other.java\"; \"PLAN.north\"")).isEmpty();
        assertThat(names(Language.JAVA, "text.endsWith(\".normalValue\") || text.endsWith(\".zip\")")).containsExactly("normalValue");
    }

    /** An unknown word counts only if the words around it are names. */
    @Test
    void singleWords() {
        assertThat(names(Language.PROGRAM, "['Breaker', 'Fuse', 'Jumper', 'Swich', 'EQ']")).containsExactly("Breaker", "Fuse", "Jumper", "Swich");
        assertThat(names(Language.PROGRAM, "{ Breaker: 1, Fuse: 1,\n  Jumper: 1 }")).containsExactly("Breaker", "Fuse", "Jumper");
        assertThat(names(Language.PROGRAM, "['Title', 'Terminal', 'Author']")).containsExactly("Terminal");
        assertThat(names(Language.PROGRAM, "cim('Breaker')\ncim('Fuse')\ncim('Swich')\nother('Swoch')")).containsExactly("Breaker", "Fuse", "Swich");
        assertThat(names(Language.PROGRAM, "CIM + 'Breaker'\nCIM + 'Fuse'\nCIM + 'Swich'")).containsExactly("Breaker", "Fuse", "Swich");
        assertThat(names(Language.PROGRAM, "/[#/]GeographicalRegion$/")).containsExactly("GeographicalRegion");
        assertThat(names(Language.JAVA, "VoltageLevel level = null;")).isEmpty();
    }

    /** The values of settings have no quotation marks. */
    @Test
    void settings() {
        assertThat(Language.of("src/nmm/resources/nmm.properties")).isEqualTo(Language.SETTINGS);
        assertThat(names(Language.SETTINGS, "nmm.input-if.TP.property=Terminal.TopologicalNod\nnmm.input-if.TP.of=Terminl.ConductingEquipment"))
                .containsExactly("Terminal.TopologicalNod", "Terminl.ConductingEquipment");
        assertThat(names(Language.SETTINGS, "p: Switch.opne2\n- Switch.opne4\nlist: Switch.opne5, Terminal.phases\nq: 'Switch.opne3'\nr: [Switch.opne6]\ns: cim:Swich\nSwitch.opne7: 1"))
                .containsExactly("Switch.opne2", "Switch.opne4", "Switch.opne5", "Terminal.phases", "Switch.opne3", "Switch.opne6", "Swich", "Switch.opne7");
        assertThat(names(Language.SETTINGS, "type: Switch\nname: The Status of it\nfile: Reader.java\nclass: org.example.Main.start")).containsExactly("Switch");
        assertThat(names(Language.SETTINGS, "# The property Switch.opne is an example. Other.text is not.")).containsExactly("Switch.opne");
    }

    @Test
    void namesBesideAnEscapeSequence() {
        assertThat(names(Language.JAVA, "\"\\ncim:Swich ?x\"")).containsExactly("Swich");
        assertThat(names(Language.PROGRAM, "{\"q\":\"a\\tcim:Swich ?x\\r\\ncim:Swoch\"}")).containsExactly("Swich", "Swoch");
        assertThat(names(Language.JAVA, "\"FILTER(?p = \\\"Switch.opne\\\")\"")).containsExactly("Switch.opne");
    }

    /** The text after the sign # is the end of an IRI. */
    @Test
    void theEndOfAnIri() {
        assertThat(names(Language.JAVA, "\"FILTER(STRENDS(STR(?t), \\\"#Substation\\\"))\"")).containsExactly("Substation");
        assertThat(names(Language.JAVA, "\"FILTER(STRENDS(STR(?t), \\\"#Substaton\\\"))\"")).containsExactly("Substaton");
        assertThat(names(Language.JAVA, "uri.replaceFirst(\"Substation$\", \"\")")).containsExactly("Substation");
        assertThat(names(Language.PROGRAM, "color: '#FFAA00', other: '#Fafafa'")).isEmpty();
    }

    @Test
    void symbolsOfJulia() {
        assertThat(names(Language.JULIA, "a.refs[:Terminal]\nget(a.refs, :ConnectivityNode, 1)\nget(a.refs, :ConectivityNode, 1)\nside === :from"))
                .containsExactly("Terminal", "ConnectivityNode", "ConectivityNode");
        assertThat(names(Language.PROGRAM, "a[:Terminal]")).isEmpty();
    }
}
