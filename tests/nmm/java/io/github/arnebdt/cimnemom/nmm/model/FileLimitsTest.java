package io.github.arnebdt.cimnemom.nmm.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.nmm.CimXmlTest;
import io.github.arnebdt.cimnemom.text.RequestTexts;
import io.github.arnebdt.cimnemom.text.TextLimitException;
import io.github.arnebdt.cimnemom.text.TextLimits;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.ByteArrayInputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** The limits for the content of a CIMXML file. They are small here, thus no test needs much memory. */
@Timeout(60)
class FileLimitsTest {

    private static final CimXml CIM_XML = new CimXml(SchemasTest.read("small"));
    private static final TextLimits NORMAL = TextLimits.current();
    /** The readers read blocks of 4000 bytes, thus a part can be larger than its limit by this number. */
    private static final int VALUE = 50_000;
    private static final int ELEMENT = 20_000;

    @BeforeEach
    void setLimits() {
        TextLimits.configure(new TextLimits(10, 100_000, 3, VALUE, ELEMENT, 20, 100, Duration.ofSeconds(30), 1 << 20));
    }

    @AfterEach
    void resetLimits() {
        TextLimits.configure(NORMAL);
    }

    private static String file(String content) {
        return CimXmlTest.full(CimXmlTest.M1, "a", false).replace("</rdf:RDF>", content + "</rdf:RDF>");
    }

    private static String many(int number, IntFunction<String> part) {
        return IntStream.range(0, number).mapToObj(part).collect(Collectors.joining());
    }

    private static void read(String text, Charset encoding) {
        CIM_XML.read(new ByteArrayInputStream(text.getBytes(encoding)));
    }

    private static void accepts(String content) {
        read(file(content), StandardCharsets.UTF_8);
    }

    private static void rejects(String content, String setting) {
        assertThatThrownBy(() -> accepts(content)).isInstanceOf(TextLimitException.class).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.TOO_LARGE))
                .hasMessageContaining("setting " + setting);
    }

    private static String value(String text) {
        return "<cim:Substation rdf:ID=\"_s\"><cim:IdentifiedObject.name>" + text + "</cim:IdentifiedObject.name></cim:Substation>";
    }

    // [utest->dsn~file-limits~2]
    @Test
    void aValueHasALimit() {
        accepts(value("x".repeat(VALUE - 100)));
        rejects(value("x".repeat(VALUE + 100)), "access.max-value-size");
        // Comments divide the text, but it is one value.
        rejects(value(("x".repeat(1000) + "<!-- -->").repeat(60)), "access.max-value-size");
        rejects("<!--" + "x".repeat(2 * VALUE) + "-->", "access.max-value-size");
        rejects("<cim:Substation rdf:ID=\"_s\"><cim:a rdf:parseType=\"Literal\">" + "<cim:b>text of a part</cim:b>".repeat(5000) + "</cim:a></cim:Substation>", "access.max-value-size");
        // Many values together have no limit.
        accepts(many(200, i -> value("x".repeat(1000)).replace("_s", "_s" + i)));
    }

    // [utest->dsn~file-limits~2]
    @Test
    void anElementHasALimit() {
        accepts("<cim:Substation rdf:about=\"urn:" + "x".repeat(ELEMENT / 2) + "\"/>");
        rejects("<cim:Substation rdf:about=\"urn:" + "x".repeat(ELEMENT + 10_000) + "\"/>", "access.max-xml-element-size");
        rejects("<cim:Substation" + many(3000, i -> " xmlns:n" + i + "=\"u\"") + "/>", "access.max-xml-element-size");
    }

    // [utest->dsn~file-limits~2]
    @Test
    void theLevelsHaveALimit() {
        rejects(value("<cim:a>".repeat(30) + "</cim:a>".repeat(30)), "access.max-xml-depth");
        accepts(many(100, i -> value("").replace("_s", "_s" + i)));
    }

    /** An operator can permit 1000 levels. A thread must have a stack that is large enough. */
    // [utest->dsn~file-limits~2]
    @Test
    void theLargestPermittedNumberOfLevelsNeedsNoLargerStack() throws Exception {
        TextLimits.configure(new TextLimits(10, 10_000_000, 3, VALUE, ELEMENT, 1000, 100, Duration.ofSeconds(30), 1 << 20));
        var result = new AtomicReference<Throwable>();
        // This form needs the largest part of the stack.
        var text = "<cim:A>" + "<cim:b rdf:parseType=\"Resource\">".repeat(998) + "</cim:b>".repeat(998) + "</cim:A>";
        var thread = new Thread(() -> accepts(text));
        thread.setUncaughtExceptionHandler((other, error) -> result.set(error));
        thread.start();
        thread.join();
        assertThat(result.get()).isNull();
    }

    // [utest->dsn~file-limits~2]
    @Test
    void theNamesHaveALimit() {
        accepts(many(5, i -> many(50, j -> "<cim:N" + j + "/>")));
        rejects(many(150, i -> "<cim:N" + i + "/>"), "access.max-xml-names");
        rejects(many(150, i -> "<cim:A cim:a" + i + "=\"1\"/>"), "access.max-xml-names");
        rejects(many(150, i -> "<cim:A xmlns:a" + i + "=\"urn:a\"/>"), "access.max-xml-names");
    }

    // [utest->dsn~name-growth~3]
    @Test
    void theBasesAndTheNamespacesOfAValueCountAsLongNames() {
        accepts(many(100, i -> "<cim:A xml:base=\"urn:a\"/>"));
        for (var text : new String[] {many(100, i -> "<cim:A xml:base=\"urn:a" + i + "\"/>"),
                "<cim:A xmlns:q=\"urn:" + "x".repeat(ELEMENT / 2) + "\"><cim:b rdf:parseType=\"Literal\">" + "<q:x/>".repeat(1000) + "</cim:b></cim:A>"}) {
            assertThatThrownBy(() -> accepts(text)).isInstanceOf(VersionException.class).hasMessageContaining("access.max-name-growth");
        }
    }

    // [utest->dsn~file-limits~2]
    @Test
    void theEncodingHasNoEffect() {
        var text = file(value("ä".repeat(10_000)));
        read(text.replace("encoding=\"UTF-8\"", "encoding=\"UTF-16\"").replace("encoding=\"utf-8\"", "encoding=\"UTF-16\""), StandardCharsets.UTF_16);
        var large = file(value("ä".repeat(2 * VALUE)));
        assertThatThrownBy(() -> read(large.replace("encoding=\"UTF-8\"", "encoding=\"UTF-16\"").replace("encoding=\"utf-8\"", "encoding=\"UTF-16\""), StandardCharsets.UTF_16))
                .isInstanceOf(TextLimitException.class);
    }

    // [utest->dsn~file-limits~2]
    @Test
    void theHeaderHasTheSameLimits() {
        var text = file("").replaceFirst("<md:Model.profile>", "<md:Model.description>" + "x".repeat(4 * VALUE) + "</md:Model.description><md:Model.profile>");
        assertThat(CIM_XML.header(new ByteArrayInputStream(file("").getBytes(StandardCharsets.UTF_8)), new RequestTexts("a"))).isPresent();
        assertThat(text).hasSizeGreaterThan(4 * VALUE);
        assertThat(CIM_XML.header(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), new RequestTexts("a"))).isEmpty();
        assertThatThrownBy(() -> read(text, StandardCharsets.UTF_8)).isInstanceOf(TextLimitException.class);
    }
}
