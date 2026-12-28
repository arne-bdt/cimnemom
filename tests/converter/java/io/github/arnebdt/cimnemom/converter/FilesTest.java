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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Headers, identifiers, the form of the files, damaged files and the record. */
// [utest->dsn~conversion-header~1]
// [utest->dsn~conversion-identifiers~1]
// [utest->dsn~conversion-streams~1]
// [utest->dsn~conversion-way-back~1]
// [utest->dsn~conversion-record~1]
class FilesTest {
    private static final String EQ2 = Cim.profile(V2, ModelKind.EQ);
    private static final String EQ3 = Cim.profile(V3, ModelKind.EQ);

    private static FileIndex withHeader(CgmesVersion version, String header, String... objects) {
        return Cim.index("test.xml", Cim.document(version, header, objects));
    }

    private static ConversionException error(String document) {
        try {
            Cim.index("test.xml", document);
        } catch (ConversionException e) {
            return e;
        }
        throw new AssertionError("no error");
    }

    // The header

    @ParameterizedTest
    @CsvSource({"2026-01-01T10:30:00, 2026-01-01T10:30:00Z", "2026-01-01T10:30:00.000, 2026-01-01T10:30:00.000Z", "2026-01-01T12:30:00+02:00, 2026-01-01T10:30Z",
        "2026-01-01T10:30:00Z, 2026-01-01T10:30:00Z", "yesterday, yesterday"})
    void h12_aTimeWithoutAZoneIsInUtc(String time, String expected) {
        var next = convert(withHeader(V2, Cim.header("m", EQ2).replace("2026-01-01T10:30:00Z", time)), V3);
        assertThat(next.header().get("Model.scenarioTime")).containsExactly(expected);
        assertThat(back(next.file(), V2, next.record()).header().get("Model.scenarioTime")).containsExactly(time);
    }

    @Test
    void i8_anObjectWithTwoElementsGivesAWarning() {
        var twice = file(V2, ModelKind.TP, object("cim:TopologicalNode n"), object("about cim:TopologicalNode n", "cim:IdentifiedObject.name N"),
                object("about cim:Terminal t"), object("about cim:Terminal t"));
        var next = convert(twice, V3);
        assertThat(next.count(Rule.I8, EntryKind.WARNING)).isEqualTo(2);
        assertThat(next.value("n", "cim:IdentifiedObject.name")).isEqualTo("N");
        assertThat(convert(file(V2, ModelKind.TP, object("cim:TopologicalNode n")), V3).count(Rule.I8, EntryKind.WARNING)).isZero();
    }

    @Test
    void h10_theIdentifierOfAModelIsAlwaysTheSame() {
        var file = file(V2, ModelKind.EQ, object("cim:Line l"));
        var next = convert(file, V3);
        assertThat(next.header().get("id")).isEqualTo(convert(file, V3).header().get("id")).isNotEqualTo(List.of(file.model()));
        var export = convert(Options.EXCHANGE, file, V3, Dependencies.of(file(V2, ModelKind.TP)));
        assertThat(export.header().get("id")).isNotEqualTo(next.header().get("id"));
    }

    @Test
    void h10_aChangedModelGetsANewIdentifierAndKeepsItsAuthority() {
        var file = file(V2, ModelKind.EQ, object("cim:Line l", "cim:IdentifiedObject.name before"));
        var next = convert(file, V3);
        var same = back(next.file(), V2, next.record());
        assertThat(same.record().target().model()).isEqualTo(file.model());
        assertThat(same.header().get("Model.created")).containsExactly("2026-01-01T00:00:00Z");

        var changed = Cim.index("EQ.xml", next.text().replace("before", "after"));
        var back = back(changed, V2, next.record());
        assertThat(back.header().get("id")).isNotEqualTo(List.of(file.model()));
        assertThat(back.header().get("Model.Supersedes")).containsExactly(file.model());
        assertThat(back.header().get("Model.modelingAuthoritySet")).containsExactly("http://example.org/A");
        assertThat(back.value("l", "cim:IdentifiedObject.name")).isEqualTo("after");
    }

    @Test
    void h11_theDependenciesFollowTheVersion() {
        var boundary = file(V2, ModelKind.EQBD);
        var topologyBoundary = file(V2, ModelKind.TPBD);
        var equipment = withHeader(V2, Cim.header("EQ", EQ2, "EQBD"));
        var state = withHeader(V2, Cim.header("SSH", Cim.profile(V2, ModelKind.SSH), "EQ"));
        var topology = withHeader(V2, Cim.header("TP", Cim.profile(V2, ModelKind.TP), "EQ", "TPBD"));
        var nextBoundary = convert(boundary, V3).file();
        var nextEquipment = convert(equipment, V3, boundary).file();
        var nextState = convert(state, V3, equipment).file();
        var nextTopology = convert(topology, V3, equipment, state, topologyBoundary);
        assertThat(nextEquipment.dependentOn()).containsExactly(nextBoundary.model());
        assertThat(nextState.dependentOn()).containsExactly(nextEquipment.model());
        assertThat(nextTopology.header().get("Model.DependentOn")).containsExactly(nextState.model());
        assertThat(nextTopology.count(Rule.H11, EntryKind.CHANGED)).isEqualTo(2);

        var backEquipment = convert(nextEquipment, V2, nextBoundary, nextState);
        var backTopology = convert(Options.WORKING_DATA, nextTopology.file(), V2, new Dependencies(List.of(nextEquipment, nextState, nextBoundary), List.of(),
                java.util.Map.of(nextEquipment.model(), backEquipment.record().target().model())));
        assertThat(backTopology.header().get("Model.DependentOn")).hasSize(2).contains(backEquipment.record().target().model());
        assertThat(convert(topology, V3, equipment).count(Rule.H11, EntryKind.MISSING)).isGreaterThanOrEqualTo(1);
    }

    @Test
    void h13_h14_theOtherValuesOfTheHeaderStay() {
        var header = Cim.header("m", EQ2).replace("</md:FullModel>", "<md:Model.description>Text &amp; &lt;more></md:Model.description></md:FullModel>");
        var next = convert(withHeader(V2, header), V3);
        assertThat(next.header()).containsEntry("Model.description", List.of("Text & <more>")).containsEntry("Model.version", List.of("1"));
        var without = Cim.header("m", EQ2).replaceAll("<md:Model.modelingAuthoritySet>.*\n", "");
        assertThat(convert(withHeader(V2, without), V3).count(Rule.H13, EntryKind.MISSING)).isEqualTo(1);
    }

    // The identifiers

    @Test
    void i1_i2_i3_theFormsOfIdentifiers() {
        var uuid = "0A8C4B2E-1111-4111-8111-000000000001";
        var next = convert(withHeader(V2, Cim.header("m", EQ2), "<cim:Line rdf:ID=\"_" + uuid + "\"/><cim:Line rdf:ID=\"_Line-1\"/><cim:Line rdf:about=\"urn:uuid:"
                + id("x") + "\"/>", "<cim:ACLineSegment rdf:ID=\"_s\"><cim:Equipment.EquipmentContainer rdf:resource=\"#_Line-1\"/></cim:ACLineSegment>"), V3);
        assertThat(next.text()).contains("rdf:ID=\"_" + uuid + "\"").contains("rdf:about=\"#_" + id("x") + "\"").doesNotContain("Line-1");
        assertThat(next.count(Rule.I2, EntryKind.CHANGED)).isEqualTo(2);
        assertThat(next.count(Rule.I3, EntryKind.CHANGED)).isEqualTo(1);
        var changed = next.record().identifiers().entrySet().stream().filter(entry -> entry.getValue().equals("Line-1")).findFirst().orElseThrow().getKey();
        assertThat(Identifiers.isUuid(changed)).isTrue();
        assertThat(changed).isEqualTo(Identifiers.uuid("Line-1")).isNotEqualTo(Identifiers.uuid("line-1"));
        assertThat(next.value(Identifiers.uuid("s"), "cim:Equipment.EquipmentContainer")).isEqualTo(changed);
        assertThat(back(next.file(), V2, next.record()).text()).contains("rdf:ID=\"_Line-1\"").contains("rdf:resource=\"#_Line-1\"");
        assertThat(convert(next.file(), V2).text()).contains("rdf:ID=\"_" + changed + "\"");
    }

    /** The values are fixed, because files of others contain them. A change needs a new version of the rules. */
    @Test
    void i2_i6_theCalculationNeverChanges() {
        assertThat(Identifiers.uuid("Line-1")).isEqualTo("b32ec159-1441-5c84-9810-5eb020e7e1b8");
        assertThat(Identifiers.derived(Rule.T6, "Line-1")).isEqualTo("773f2d56-5ae2-5709-90e3-e42d7410ba67");
        assertThat(java.util.UUID.fromString(Identifiers.uuid("a")).version()).isEqualTo(5);
        assertThat(java.util.UUID.fromString(Identifiers.uuid("a")).variant()).isEqualTo(2);
    }

    // The form of the output

    @Test
    void theOutputIsCorrectRdfAndAlwaysTheSame() {
        var file = file(V2, ModelKind.EQ, object("cim:Line l", "cim:IdentifiedObject.name &lt;A &amp; \"B\"> äöü"), object("own:Thing t", "own:size 7"));
        var next = convert(file, V3);
        assertThat(next.bytes()).isEqualTo(convert(file, V3).bytes());
        assertThat(next.value("l", "cim:IdentifiedObject.name")).isEqualTo("<A & \"B\"> äöü");
        var graph = GraphMemFactory.createDefaultGraph();
        RDFParser.source(new ByteArrayInputStream(next.bytes())).lang(Lang.RDFXML).base("http://example.org/").parse(graph);
        assertThat(graph.size()).isEqualTo(6 + 3 + 2);
    }

    // Damaged and wrong files

    @Test
    void damagedFilesGiveAnErrorWithTheLine() {
        var document = Cim.document(V2, Cim.header("m", EQ2), object("cim:Line l"));
        assertThat(error(document.substring(0, document.length() - 20))).hasMessageContaining("test.xml").hasMessageContaining("line ");
        assertThat(error("")).hasMessageContaining("damaged");
        assertThat(error("no XML")).hasMessageContaining("damaged");
        assertThat(error("<a/>")).hasMessageContaining("rdf:RDF");
        assertThat(error(Cim.document(V2, "", object("cim:Line l")))).hasMessageContaining("first object is not the header");
        assertThat(error(Cim.document(V2, ""))).hasMessageContaining("no header");
        assertThat(error(Cim.document(V2, Cim.header("m", EQ2) + Cim.header("n", EQ2)))).hasMessageContaining("second header");
        assertThat(error(Cim.document(V2, Cim.header("m", EQ2).replace("FullModel", "DifferenceModel")))).hasMessageContaining("only full models");
        assertThat(error(Cim.document(V2, Cim.header("m", EQ2), "<cim:Line/>"))).hasMessageContaining("without rdf:ID");
        assertThat(error(Cim.document(V2, Cim.header("m", EQ2), "<cim:Line rdf:ID=\"_a\"><cim:Line.Region><b/></cim:Line.Region></cim:Line>")))
                .hasMessageContaining("Line.Region");
    }

    @Test
    void anExternalEntityHasNoEffect() {
        var document = Cim.document(V2, Cim.header("m", EQ2), "<cim:Line rdf:ID=\"_a\"><cim:IdentifiedObject.name>&x;</cim:IdentifiedObject.name></cim:Line>")
                .replace("<rdf:RDF", "<!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/hostname\">]>\n<rdf:RDF");
        assertThat(error(document)).hasMessageContaining("damaged");
    }

    @Test
    void h8_h9_wrongProfilesGiveAnError() {
        var state = error(Cim.document(V2, Cim.header("m", "http://entsoe.eu/CIM/StateVariables/4/1")));
        assertThat(state.rule()).isEqualTo(Rule.H8);
        assertThat(state.isUnsupportedProfile()).isTrue();
        assertThat(error(Cim.document(V2, Cim.header("m", "http://example.org/profile")))).hasMessageContaining("unknown profile http://example.org/profile")
                .extracting("rule").isEqualTo(Rule.H9);
        assertThat(error(Cim.document(V2, Cim.header("m", EQ3), object("cim:Line l"))).rule()).isEqualTo(Rule.H9);
        assertThat(error(Cim.document(V2, Cim.header("m", EQ2).replace("</md:FullModel>",
                "<md:Model.profile>" + Cim.profile(V2, ModelKind.SSH) + "</md:Model.profile></md:FullModel>"))).rule()).isEqualTo(Rule.H9);
        assertThat(error(Cim.document(V2, Cim.header("m", EQ2).replaceAll("<md:Model.profile>.*\n", ""))).rule()).isEqualTo(Rule.H9);
    }

    // The record

    @Test
    void h16_aValueOfAUserIsMoreImportantThanTheRecord() {
        var file = file(V2, ModelKind.EQ, object("cim:Breaker b", "cim:ShuntCompensator.x 1"), object("cim:LinearShuntCompensator s",
                "cim:ShuntCompensator.switchOnCount 5"), object("cim:Line gone", "cim:IdentifiedObject.name G"), object("cim:OperationalLimitType t",
                "eu:OperationalLimitType.limitType eu:LimitTypeKind.patl", "cim:OperationalLimitType.acceptableDuration 45000"));
        var next = convert(file, V3);
        var text = next.text().replaceAll("(?s)<cim:Line .*?</cim:Line>", "").replace("LimitKind.patl", "LimitKind.tatl")
                .replace("<cim:OperationalLimitType.isInfiniteDuration>true</cim:OperationalLimitType.isInfiniteDuration>",
                        "<cim:OperationalLimitType.acceptableDuration>60</cim:OperationalLimitType.acceptableDuration>");
        var back = back(Cim.index("EQ.xml", text), V2, next.record());
        assertThat(back.contains("gone")).isFalse();
        assertThat(back.value("s", "cim:ShuntCompensator.switchOnCount")).isEqualTo("5");
        assertThat(back.value("t", "cim:OperationalLimitType.acceptableDuration")).isEqualTo("60");
        assertThat(back.value("t", "eu:OperationalLimitType.limitType")).isEqualTo("eu:LimitTypeKind.tatl");
        assertThat(back.count(Rule.H16, EntryKind.CHANGED)).isEqualTo(2);
    }

    @Test
    void theRecordIsJsonAndText() throws Exception {
        var next = convert(file(V2, ModelKind.EQ, object("cim:GeneratingUnit u", "cim:GeneratingUnit.initialP 41")), V3);
        var out = new ByteArrayOutputStream();
        RecordFile.write(List.of(next.record()), out);
        assertThat(RecordFile.read("record.json", new ByteArrayInputStream(out.toByteArray()))).containsExactly(next.record());
        assertThat(RecordFile.text(List.of(next.record()))).contains("EQ.xml (EQ, 2.4.15 to 3.0)")
                .contains("lost, rule G1, 1 x: cim:GeneratingUnit.initialP is not in version 3.0").contains(id("u") + " cim:GeneratingUnit.initialP: 41 -> (no value)");
        for (var wrong : List.of("", "{}", "[1]", "{\"format\":\"cimnemom conversion record 2\",\"records\":[]}")) {
            assertThatThrownBy(() -> RecordFile.read("record.json", new ByteArrayInputStream(wrong.getBytes()))).isInstanceOf(ConversionException.class)
                    .hasMessageContaining("record.json");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"a", "ab-cd", "0a8c4b2e111141118111000000000001", "Ä ö"})
    void theRecordKeepsIdentifiersInBothDirections(String id) {
        var file = withHeader(V3, Cim.header("m", EQ3), "<cim:Line rdf:ID=\"_" + id + "\"><cim:IdentifiedObject.mRID>" + id
                + "</cim:IdentifiedObject.mRID></cim:Line>");
        var back = convert(file, V2);
        assertThat(back.text()).contains("\"_" + id + "\"");
        assertThat(back(back.file(), V3, back.record()).text()).contains("rdf:ID=\"_" + id + "\"").contains(">" + id + "<");
    }
}
