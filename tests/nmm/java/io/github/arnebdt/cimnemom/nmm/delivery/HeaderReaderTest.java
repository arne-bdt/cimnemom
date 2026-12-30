package io.github.arnebdt.cimnemom.nmm.delivery;

import io.github.arnebdt.cimnemom.nmm.delivery.DeliveryHeader.Statement;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HeaderReaderTest {

    private static final int LIMIT = 20_000;
    private static final ProfileNames NAMES = new ProfileNames(Map.of("EQ", List.of("EquipmentCore", "CoreEquipment"), "SSH", List.of("SteadyStateHypothesis"), "TP", List.of("Topology"),
            "OP", List.of("Operation")));

    private static DeliveryHeader read(InputStream in, ByteArrayOutputStream bytes) throws IOException {
        var stream = new BlockStream(in);
        var reader = new HeaderReader(stream, NAMES, LIMIT);
        reader.start();
        reader.header();
        stream.start((number, block) -> bytes.writeBytes(block));
        reader.finish();
        stream.finish();
        assertThat(stream.size()).isEqualTo(bytes.size());
        return reader.header();
    }

    private static DeliveryHeader read(String text) throws IOException {
        var bytes = new ByteArrayOutputStream();
        var header = read(new ByteArrayInputStream(Files.bytes(text)), bytes);
        assertThat(bytes.toString(StandardCharsets.UTF_8)).isEqualTo(text);
        return header;
    }

    // [utest->dsn~archive-headers~1]
    @Test
    void readsAFullModel() throws Exception {
        var header = read(Files.full("A", "http://example.org/north", "SSH", "2026-01-01T00:30:00", "2026-01-01T00:10:00+01:00", "1", "EQ1", "EQ2"));
        assertThat(header.identifier()).isEqualTo("urn:uuid:A");
        assertThat(header.isDifference()).isFalse();
        assertThat(header.authority()).isEqualTo("http://example.org/north");
        assertThat(header.profile()).isEqualTo("SSH");
        // A time without a zone is in UTC.
        assertThat(header.start()).isEqualTo(Instant.parse("2026-01-01T00:30:00Z"));
        assertThat(header.created()).isEqualTo(Instant.parse("2025-12-31T23:10:00Z"));
        assertThat(header.end()).isNull();
        assertThat(header.dependsOn()).containsExactly("urn:uuid:EQ1", "urn:uuid:EQ2");
        assertThat(header.statements()).contains(new Statement("http://iec.ch/TC57/61970-552/ModelDescription/1#Model.version", "1"));
    }

    // [utest->dsn~archive-headers~1]
    @Test
    void readsTheHeaderAfterTheDifferences() throws Exception {
        var header = read(Files.difference("D", "A", "2026-01-01T00:10:00Z", Files.more("http://example.org/north", "TP", "2026-01-01T01:30:00Z", "A")));
        assertThat(header.isDifference()).isTrue();
        assertThat(header.supersedes()).containsExactly("urn:uuid:A");
        assertThat(header.profile()).isEqualTo("TP");
        assertThat(header.start()).isEqualTo(Instant.parse("2026-01-01T01:30:00Z"));
    }

    // [utest->dsn~archive-headers~1]
    @Test
    void readsTheNewerHeader() throws Exception {
        var header = read("""
                <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:dcat="http://www.w3.org/ns/dcat#" xmlns:dcterms="http://purl.org/dc/terms/">
                  <dcat:Dataset rdf:about="#_7"><dcat:startDate>2026-01-01T00:00:00Z</dcat:startDate><dcat:endDate>2026-01-01T02:00:00Z</dcat:endDate>
                    <dcterms:conformsTo rdf:resource="http://iec.ch/TC57/CIM100#"/><dcterms:conformsTo rdf:resource="http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0"/>
                    <dcterms:conformsTo rdf:resource="http://iec.ch/TC57/ns/CIM/Operation-EU/3.0"/></dcat:Dataset></rdf:RDF>""");
        assertThat(header.identifier()).isEqualTo("urn:uuid:7");
        assertThat(header.profiles()).containsExactly("EQ", "OP");
        assertThat(header.end()).isEqualTo(Instant.parse("2026-01-01T02:00:00Z"));
    }

    // [utest->dsn~archive-headers~1]
    @Test
    void findsTheShortNames() {
        assertThat(NAMES.of(List.of("https://ap.cim4.eu/AvailabilitySchedule/2.3"), List.of())).containsExactly("AvailabilitySchedule");
        assertThat(NAMES.of(List.of("http://iec.ch/TC57/CIM100#"), List.of("BD"))).containsExactly("EQBD");
        assertThat(NAMES.of(List.of(), List.of("CD"))).containsExactly("CD");
        assertThat(NAMES.of(List.of(), List.of("A b"))).containsExactly("A_b");
        assertThat(NAMES.of(List.of("1/2"), List.of())).isEmpty();
        assertThat(ProfileNames.forPermission("EQBD")).isEqualTo("EQ");
        assertThat(ProfileNames.forPermission("CD")).isEqualTo("EQ");
        assertThat(ProfileNames.forPermission("BD")).isEqualTo("BD");
    }

    private static void assertUnreadable(String text, String message) {
        assertThatThrownBy(() -> read(text)).isInstanceOf(UnreadableException.class).hasMessageContaining(message);
    }

    // [utest->dsn~archive-headers~1]
    @Test
    void rejectsDangerousAndIncorrectDocuments() {
        var correct = Files.full("A", null, "SSH", null, null, "1");
        assertUnreadable("<!DOCTYPE x [<!ENTITY a SYSTEM \"file:///etc/passwd\">]>" + correct.substring(correct.indexOf("<rdf:RDF")), "document type");
        assertUnreadable("", "XML is not correct");
        assertUnreadable("text", "XML is not correct");
        assertUnreadable("<a/>", "first element is not rdf:RDF");
        assertUnreadable("<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"/>", "not the header");
        assertUnreadable(correct.replace("md:FullModel", "cim:Load"), "not the header");
        assertUnreadable(correct.replace("rdf:about=\"urn:uuid:A\"", ""), "no identifier");
        assertUnreadable(Files.full("A", null, "SSH", "yesterday", null, "1"), "incorrect time: yesterday");
        assertUnreadable(correct.replace("<md:Model.version>1", "<md:Model.version>" + "9".repeat(LIMIT)), "nmm.archive.max-header-size");
        assertUnreadable("<!--" + " ".repeat(5 * LIMIT) + "-->" + correct.substring(correct.indexOf("<rdf:RDF")), "nmm.archive.max-header-size");
        assertUnreadable(correct.substring(0, correct.indexOf("</md:FullModel>")), "XML is not correct");
    }

    // [utest->dsn~archive-headers~1]
    @Test
    void doesNotCollectALargeTextInADifferenceModel() throws Exception {
        // The parser gives a text in small parts, but it collects an attribute.
        assertThat(read(Files.difference("D", "A", null, "").replace(">5<", ">" + "5".repeat(20 * LIMIT) + "<")).supersedes()).containsExactly("urn:uuid:A");
        var text = Files.difference("D", "A", null, "").replace("#_1", "#_" + "1".repeat(20 * LIMIT));
        assertThatThrownBy(() -> read(text)).isInstanceOf(UnreadableException.class).hasMessageContaining("max-header-size");
    }

    // [utest->dsn~archive-upload~1]
    @Test
    void anErrorOfTheConnectionIsNoErrorOfTheDocument() {
        var broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("lost");
            }
        };
        var start = new ByteArrayInputStream(Files.bytes(Files.full("A", null, "SSH", null, null, "1")), 0, 300);
        assertThatThrownBy(() -> read(new SequenceInputStream(start, broken), new ByteArrayOutputStream())).isExactlyInstanceOf(IOException.class).hasMessage("lost");
    }

    private static boolean hasEnd(String text, java.nio.charset.Charset charset) throws IOException {
        var stream = new BlockStream(new ByteArrayInputStream(text.getBytes(charset)));
        stream.start((number, block) -> { });
        stream.finish();
        return stream.hasEnd();
    }

    // [utest->dsn~archive-upload~1]
    @Test
    void findsTheEndOfADocument() throws Exception {
        assertThat(hasEnd("<a></rdf:RDF>", StandardCharsets.UTF_8)).isTrue();
        assertThat(hasEnd("</RDF >\n <!-- made by --> <?x y?>\n", StandardCharsets.UTF_8)).isTrue();
        assertThat(hasEnd("<a></rdf:RDF>\n", StandardCharsets.UTF_16)).isTrue();
        assertThat(hasEnd("<a></rdf:RD", StandardCharsets.UTF_8)).isFalse();
        // The end can be in two blocks.
        assertThat(hasEnd(" ".repeat(Contents.BLOCK - 5) + "</rdf:RDF>", StandardCharsets.UTF_8)).isTrue();
        assertThat(hasEnd("", StandardCharsets.UTF_8)).isFalse();
    }

    // [utest->dsn~archive-contents~1]
    @Test
    void dividesAFileIntoBlocks() throws Exception {
        var stream = new BlockStream(new ByteArrayInputStream(new byte[2 * Contents.BLOCK + 1]));
        var sizes = new java.util.ArrayList<Integer>();
        stream.start((number, block) -> sizes.add(block.length));
        stream.finish();
        assertThat(sizes).containsExactly(Contents.BLOCK, Contents.BLOCK, 1);
        assertThat(stream.blocks()).isEqualTo(3);
        assertThat(stream.hash()).isEqualTo(BlockStream.sha256().digest(new byte[2 * Contents.BLOCK + 1]));
    }
}
