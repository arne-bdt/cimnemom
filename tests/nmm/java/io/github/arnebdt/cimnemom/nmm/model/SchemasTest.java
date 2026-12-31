package io.github.arnebdt.cimnemom.nmm.model;

import de.soptim.opencgmes.cimxml.graph.CimProfile;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.NodeFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Tests with the official schemas of CGMES 3.0 and of the network codes (NCP 2.5.0). */
public class SchemasTest {

    private static final Path FILES = Path.of("tests/nmm/resources/schemas");

    public static Schemas read(String directory) {
        try {
            return Schemas.read(FILES.resolve(directory));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The schema of the dynamics is larger than all others together. Only few tests need it, thus it has a directory of its own. */
    private static Schemas readAllOfCgmes() {
        return read("cgmes-3.0").with(read("cgmes-3.0-dynamics").profiles());
    }

    private static List<String> names(Schemas schemas) {
        return schemas.list().stream().map(Schemas.Info::name).toList();
    }

    // [utest->dsn~schemas~2]
    @Test
    void theSchemasGiveTheirOwnNames() {
        assertThat(names(readAllOfCgmes())).containsExactly("DL", "DY", "EQ", "EQBD", "FH", "GL", "OP", "SC", "SSH", "SV", "TP");
        assertThat(names(read("ncp-2.5.0"))).containsExactly("AE", "AS", "CO", "DM", "ER", "GD", "IAM", "MA", "OR", "PS", "PSP", "RA", "RAS", "SAR",
                "SHS", "SIS", "SM", "SSI");
    }

    // [utest->dsn~schemas~2]
    // [utest->dsn~schema-graphs~2]
    @ParameterizedTest
    @ValueSource(strings = {"small", "cgmes-3.0", "ncp-2.5.0"})
    void theGraphsOfADatasetContainTheCompleteSchemas(String directory) {
        var original = directory.equals("cgmes-3.0") ? readAllOfCgmes() : read(directory);
        var state = DatasetState.EMPTY.with(original.changes(DatasetState.EMPTY));
        var stored = Schemas.of(state);
        assertThat(stored.list()).isEqualTo(original.list());
        assertThat(stored.changes(state).isEmpty()).isTrue();
        var properties = original.profiles().stream().flatMap(graph -> graph.stream()).map(t -> t.getSubject()).distinct().toList();
        assertThat(properties).allSatisfy(property -> assertThat(stored.datatype(property)).isEqualTo(original.datatype(property)));
    }

    // [utest->dsn~schemas~2]
    @Test
    void twoPublicationsOperateTogether() {
        var all = readAllOfCgmes().with(read("ncp-2.5.0").profiles());
        assertThat(all.list()).hasSize(29);
        assertThat(all.datatype(NodeFactory.createURI("http://iec.ch/TC57/CIM100#ACLineSegment.x"))).isEqualTo(XSDDatatype.XSDfloat);
        assertThat(all.datatype(NodeFactory.createURI("https://cim4.eu/ns/nc#RemedialAction.available"))).isEqualTo(XSDDatatype.XSDboolean);
        assertThat(all.find("https://ap.cim4.eu/RemedialAction/2.5")).contains("RA");
        assertThat(all.find("https://ap.cim4.eu/RemedialAction/2.4")).isEmpty();
    }

    // [utest->dsn~schemas~2]
    @Test
    void rejectsFilesThatAreNoSchemas() throws IOException {
        var small = Files.readString(FILES.resolve("small/test-equipment.rdf"));
        for (var text : List.of("text", small.replace("</rdf:RDF>", ""), small.replaceAll("(?s)<owl:Ontology.*</owl:Ontology>", ""),
                small.replace("http://iec.ch/TC57/CIM100", "http://example.org/other"))) {
            assertThatThrownBy(() -> parse(text)).isInstanceOf(VersionException.class);
        }
        // This is RDF, but it describes no classes.
        assertThat(parse("<rdf:RDF xmlns:rdf='http://www.w3.org/1999/02/22-rdf-syntax-ns#'/>")).isEmpty();
        var profile = parse(small).orElseThrow();
        assertThatThrownBy(() -> Schemas.EMPTY.with(List.of(profile, profile))).isInstanceOf(VersionException.class).hasMessageContaining("EQ");
    }

    // [utest->dsn~schemas~2]
    @Test
    void doesNotReadOtherFiles() throws IOException {
        var attack = Files.readString(FILES.resolve("small/test-equipment.rdf")).replace("<rdf:RDF",
                "<!DOCTYPE rdf:RDF [<!ENTITY secret SYSTEM \"file:///etc/passwd\">]><rdf:RDF").replace(">Breaker<", ">&secret;<");
        try {
            assertThat(parse(attack).orElseThrow().stream().map(Object::toString)).noneMatch(text -> text.contains("root:"));
        } catch (VersionException e) {
            assertThat(e.getMessage()).doesNotContain("root:");
        }
    }

    private static Optional<CimProfile> parse(String text) {
        return Schemas.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), "test");
    }
}
