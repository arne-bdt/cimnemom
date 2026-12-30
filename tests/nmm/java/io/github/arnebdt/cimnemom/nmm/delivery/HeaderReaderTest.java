package io.github.arnebdt.cimnemom.nmm.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.nmm.config.ArchiveLimits;
import io.github.arnebdt.cimnemom.nmm.config.TestSettings;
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
import org.junit.jupiter.api.Timeout;

class HeaderReaderTest {

    private static final int LIMIT = 20_000;
    private static final ArchiveLimits LIMITS = TestSettings.with(Map.of("nmm.archive.max-header-size", LIMIT + "B", "nmm.archive.max-name-size", "200B")).archive();
    private static final ProfileNames NAMES = new ProfileNames(Map.of("EQ", List.of("EquipmentCore", "CoreEquipment"), "SSH", List.of("SteadyStateHypothesis"), "TP", List.of("Topology"),
            "OP", List.of("Operation")));

    private static DeliveryHeader read(InputStream in, ByteArrayOutputStream bytes) throws IOException {
        var stream = new BlockStream(in, LIMIT);
        var reader = new HeaderReader(stream, NAMES, LIMITS);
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
        assertUnreadable(correct.replace("<md:Model.version>1", "<md:Model.version>" + "9".repeat(LIMIT)), "nmm.archive.max-header-size");
        assertUnreadable("<!--" + " ".repeat(5 * LIMIT) + "-->" + correct.substring(correct.indexOf("<rdf:RDF")), "nmm.archive.max-header-size");
        assertUnreadable(correct.substring(0, correct.indexOf("</md:FullModel>")), "XML is not correct");
    }

    // [utest->dsn~archive-headers~1]
    @Test
    void anIncorrectValueDoesNotHideTheOthers() throws Exception {
        var header = read(Files.full("A", "north", "SSH", "yesterday", null, "1"));
        assertThat(header.problem()).contains("incorrect time: yesterday");
        assertThat(header.start()).isNull();
        assertThat(header.authority()).isEqualTo("north");
        assertThat(header.profiles()).containsExactly("SSH");
        assertThat(read(Files.full("A", "north", "SSH", null, null, "1")).problem()).isNull();
        var longName = "x".repeat(201);
        var names = read(Files.full(longName, longName, "SSH", "2026-01-01T00:00:00Z", null, "1", longName, "e"));
        assertThat(names.problem()).contains("more than 200 bytes", "max-name-size");
        assertThat(names.identifier()).isNull();
        assertThat(names.authority()).isNull();
        assertThat(names.dependsOn()).containsExactly("urn:uuid:e");
        assertThat(names.start()).isNotNull();
        // Each sign has two bytes.
        assertThat(read(Files.full("A", "\u00e4".repeat(101), "SSH", null, null, "1")).authority()).isNull();
        assertThat(read(Files.full("A", "a</md:Model.modelingAuthoritySet><md:Model.modelingAuthoritySet>b", "SSH", null, null, "1")).problem()).isEqualTo("The header names 2 authorities.");
        var period = """
                <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:dcat="http://www.w3.org/ns/dcat#">
                  <dcat:Dataset rdf:about="#_7"><dcat:startDate>2026-01-01T02:00:00Z</dcat:startDate><dcat:endDate>%s</dcat:endDate></dcat:Dataset></rdf:RDF>""";
        // The database has only six digits of a second.
        for (var end : List.of("2026-01-01T01:00:00Z", "2026-01-01T02:00:00Z", "2026-01-01T02:00:00.0000001Z")) {
            assertThat(read(period.formatted(end)).problem()).as(end).contains("not after its start");
            assertThat(read(period.formatted(end)).start()).isEqualTo(Instant.parse("2026-01-01T02:00:00Z"));
        }
    }

    // [utest->dsn~archive-headers~1]
    @Test
    void readsUnusualButCorrectDocuments() throws Exception {
        assertThat(read(Files.full("ABCDEF00-1111-2222-3333-44445555666A", null, "SSH", null, null, "1")).identifier()).isEqualTo("urn:uuid:abcdef00-1111-2222-3333-44445555666a");
        // The parser of Java has own limits for these two. They come from the settings now.
        assertThat(read(Files.difference("D", "A", null, "").replace(">5<", ">" + "&#53;".repeat(150_000) + "<")).supersedes()).containsExactly("urn:uuid:A");
        assertThat(read(Files.difference("D", "A", null, "").replace(">5<", ">" + "<a>".repeat(900) + "</a>".repeat(900) + "<")).supersedes()).containsExactly("urn:uuid:A");
        assertUnreadable(Files.difference("D", "A", null, "").replace(">5<", ">" + "<a>".repeat(1100) + "</a>".repeat(1100) + "<"), "XML is not correct");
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
        var stream = new BlockStream(new ByteArrayInputStream(text.getBytes(charset)), LIMIT);
        stream.start((number, block) -> { });
        stream.finish();
        return stream.hasEnd();
    }

    // [utest->dsn~archive-upload~1]
    @Test
    @Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void findsTheEndOfADocument() throws Exception {
        assertThat(hasEnd("<a></rdf:RDF>", StandardCharsets.UTF_8)).isTrue();
        assertThat(hasEnd("</RDF >\n <!-- made by --> <?x y?>\n", StandardCharsets.UTF_8)).isTrue();
        assertThat(hasEnd("<a></rdf:RDF>\n", StandardCharsets.UTF_16)).isTrue();
        assertThat(hasEnd("<a></rdf:RD", StandardCharsets.UTF_8)).isFalse();
        // The end can be in two blocks.
        assertThat(hasEnd(" ".repeat(Contents.BLOCK - 5) + "</rdf:RDF>", StandardCharsets.UTF_8)).isTrue();
        assertThat(hasEnd("", StandardCharsets.UTF_8)).isFalse();
        assertThat(hasEnd("-->", StandardCharsets.UTF_8)).isFalse();
        assertThat(hasEnd("</rdf:RDF><!--" + "x".repeat(LIMIT / 2) + "--><!-- y -->", StandardCharsets.UTF_8)).isTrue();
        assertThat(hasEnd("</rdf:RDF><!-- x --><!-- y --><?x?><?y?><!-- z -->", StandardCharsets.UTF_8)).isTrue();
        assertThat(hasEnd("?>", StandardCharsets.UTF_8)).isFalse();
        assertThat(hasEnd("</rdf:RDF> x <!-- y -->", StandardCharsets.UTF_8)).isFalse();
    }

    // [utest->dsn~archive-contents~1]
    @Test
    void dividesAFileIntoBlocks() throws Exception {
        var stream = new BlockStream(new ByteArrayInputStream(new byte[2 * Contents.BLOCK + 1]), LIMIT);
        var sizes = new java.util.ArrayList<Integer>();
        stream.start((number, block) -> sizes.add(block.length));
        stream.finish();
        assertThat(sizes).containsExactly(Contents.BLOCK, Contents.BLOCK, 1);
        assertThat(stream.blocks()).isEqualTo(3);
        assertThat(stream.hash()).isEqualTo(BlockStream.sha256().digest(new byte[2 * Contents.BLOCK + 1]));
    }
}
