package io.github.arnebdt.cimnemom.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.apache.jena.datatypes.TypeMapper;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.QueryException;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RiotException;
import org.apache.jena.riot.system.StreamRDFBase;
import org.apache.jena.riot.system.StreamRDFLib;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** The limits are small here, thus no test needs much memory. */
class TextsTest {

    private static final String LONG = "PREFIX a: <urn:" + "x".repeat(1000) + "> PREFIX : <urn:s:> ";
    private static final String RDF = "<rdf:RDF xmlns:rdf='http://www.w3.org/1999/02/22-rdf-syntax-ns#' xmlns:a='urn:a:'";
    private static final TextLimits NORMAL = TextLimits.current();

    @BeforeEach
    void setLimits() {
        TextLimits.configure(new TextLimits(10, 100, 3, 200_000, 20_000, 10, 100, Duration.ofSeconds(30), 1 << 20));
    }

    @AfterEach
    void resetLimits() {
        TextLimits.configure(NORMAL);
    }

    private static Graph read(String text, Lang format) {
        var graph = GraphMemFactory.createDefaultGraph();
        RdfTexts.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), "the file", graph, format, "http://base/");
        return graph;
    }

    // [utest->dsn~name-growth~2]
    @ParameterizedTest
    @ValueSource(strings = {"SELECT * { VALUES ?v { NAMES } }", "SELECT * { SELECT * { VALUES ?v { NAMES } } }", "SELECT * { ?s ?p ?o FILTER(?o IN (NAMES)) }", "DESCRIBE NAMES"})
    void doesNotReadAQueryWithNamesThatGrow(String query) {
        var names = "a:b ".repeat(30);
        if (query.contains("IN")) {
            names = names.strip().replace(" ", ", ");
        }
        var text = LONG + query.replace("NAMES", names);
        assertThatThrownBy(() -> SparqlTexts.query(text, null)).isInstanceOf(QueryException.class).hasMessageContaining("more than 10 times longer").hasMessageContaining("access.max-name-growth");
    }

    // [utest->dsn~name-growth~2]
    @Test
    void doesNotReadOtherTextsWithNamesThatGrow() {
        assertThatThrownBy(() -> SparqlTexts.query("BASE <http://" + "x".repeat(1000) + "/> SELECT * { VALUES ?v { " + "<b> ".repeat(30) + "} }", null)).isInstanceOf(QueryException.class);
        assertThatThrownBy(() -> SparqlTexts.update(LONG + "INSERT DATA { " + "a:b a:b a:b . ".repeat(20) + "}", null)).isInstanceOf(QueryException.class);
        assertThatThrownBy(() -> SparqlTexts.update(LONG + "INSERT { ?s ?p ?o } WHERE { SELECT * { VALUES ?o { " + "a:b ".repeat(30) + "} } }", null)).isInstanceOf(QueryException.class);
        assertThatThrownBy(() -> read(LONG + "a:b a:b a:b . ".repeat(20), Lang.TURTLE)).isInstanceOf(VersionException.class);
        assertThatThrownBy(() -> read(LONG + ":b :b " + "\"1\"^^a:b , ".repeat(30) + "1 .", Lang.TURTLE)).isInstanceOf(VersionException.class);
        assertThatThrownBy(() -> read("<rdf:RDF xmlns:rdf='http://www.w3.org/1999/02/22-rdf-syntax-ns#' xmlns:a='urn:" + "x".repeat(900) + "'><rdf:Description rdf:about='urn:s'>"
                + "<a:b>1</a:b>".repeat(60) + "</rdf:Description></rdf:RDF>", Lang.RDFXML)).isInstanceOf(VersionException.class);
    }

    // [utest->dsn~name-growth~2]
    @Test
    void readsNormalTextsAsBefore() {
        // Many names of a usual length, and one long prefix that a few names use.
        var text = "PREFIX a: <http://example.org/> BASE <http://base/> SELECT * { ?s a:p ?o . ?o a:q <c> { SELECT ?s { ?s a:r a:s } } VALUES ?o { "
                + IntStream.range(0, 200).mapToObj(i -> "a:name" + i).collect(Collectors.joining(" ")) + " } }";
        assertThat(SparqlTexts.query(text, null)).isEqualTo(QueryFactory.create(text));
        assertThat(SparqlTexts.query(text, null).toString()).isEqualTo(QueryFactory.create(text).toString());
        assertThat(SparqlTexts.query("SELECT * { ?s <p> ?o }", "http://base/").toString()).isEqualTo(QueryFactory.create("SELECT * { ?s <p> ?o }", "http://base/").toString());
        var update = "PREFIX a: <http://example.org/> INSERT DATA { a:s a:p a:o , 1 } ; DELETE WHERE { a:s ?p ?o }";
        assertThat(SparqlTexts.update(update, null).toString()).isEqualTo(UpdateFactory.create(update).toString());
        // A list of numbers has very little text for each statement.
        assertThat(read("PREFIX a: <http://example.org/a/long/name/of/a/namespace/> a:s a:p " + IntStream.range(0, 500).mapToObj(String::valueOf).collect(Collectors.joining(",")) + " .",
                Lang.TURTLE).size()).isEqualTo(500);
    }

    // [utest->dsn~log-warnings~2]
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void writesOnlyTheFirstWarnings(CapturedOutput output) {
        assertThat(read(IntStream.range(0, 50).mapToObj(i -> "<urn:x:%zz" + i + "> <urn:p> 1 . ").collect(Collectors.joining()), Lang.TURTLE).size()).isEqualTo(50);
        assertThat(output.getOut().lines().filter(line -> line.contains("the file"))).hasSize(4);
        assertThat(output.getOut()).contains("more warnings are not in the log", "The limit for one request is 3 (access.max-warnings).");
    }

    // [utest->dsn~log-warnings~2]
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void theFilesOfARequestShareTheLimitForWarnings(CapturedOutput output) {
        try (var request = new RequestTexts("the archive")) {
            IntStream.range(0, 50).parallel().forEach(i -> RdfTexts.read(stream("<urn:x:%zz> <urn:p> 1 ."), request, "file " + i, StreamRDFLib.sinkNull(), Lang.TURTLE, null));
        }
        assertThat(output.getOut().lines().filter(line -> line.contains("Bad IRI"))).as(output.getAll()).hasSize(3);
        assertThat(output.getOut().lines().filter(line -> line.contains("the archive"))).singleElement().asString().contains(" 97 more warnings are not in the log");
    }

    // [utest->dsn~name-growth~2]
    @Test
    void theNamesOfAPatchDoNotGrow() {
        var patch = Changes.read(stream("PA \"a\" <urn:" + "x".repeat(5000) + "> .\nTX .\n" + IntStream.range(0, 100).mapToObj(i -> "A a:s" + i + " a:p a:o .\n").collect(Collectors.joining()) + "TC .\n"));
        var out = new ByteArrayOutputStream();
        patch.write(out);
        // The reader of patches does not use the address of a prefix.
        assertThat(out.toString(StandardCharsets.UTF_8)).contains("TX .").doesNotContain("xxxxx");
    }

    // [utest->dsn~file-limits~2]
    @Test
    void aValueHasALimit() {
        for (var format : List.of(Lang.TURTLE, Lang.NTRIPLES)) {
            assertThat(read("<urn:s> <urn:p> \"" + "x".repeat(150_000) + "\" .", format).size()).isEqualTo(1);
            assertThatThrownBy(() -> read("<urn:s> <urn:p> \"" + "x".repeat(400_000) + "\" .", format)).isInstanceOf(TextLimitException.class)
                    .hasMessageContaining("larger than 200000 bytes").hasMessageContaining("access.max-value-size");
        }
        assertThatThrownBy(() -> read(RDF + "><rdf:Description rdf:about='urn:s'><a:b>" + "x".repeat(400_000) + "</a:b></rdf:Description></rdf:RDF>", Lang.RDFXML))
                .isInstanceOf(TextLimitException.class);
        // Many statements together are larger than one value.
        assertThat(read("<urn:s> <urn:p> 1 . ".repeat(30_000), Lang.TURTLE).size()).isEqualTo(1);
    }

    // [utest->dsn~name-growth~2]
    @ParameterizedTest
    @ValueSource(strings = {"UTF-8", "UTF-16", "UTF-32"})
    void manyBasesCountAsLongNames(String encoding) {
        var few = RDF + " xml:base='http://a/'>" + "<rdf:Description xml:base = \"http://b/\" rdf:about='s'><a:b>1</a:b></rdf:Description>".repeat(100) + "</rdf:RDF>";
        TextLimits.configure(new TextLimits(10, 20_000, 3, 200_000, 20_000, 10, 100, Duration.ofSeconds(30), 1 << 20));
        var graph = GraphMemFactory.createDefaultGraph();
        RdfTexts.read(new ByteArrayInputStream(few.getBytes(Charset.forName(encoding))), "the file", graph, Lang.RDFXML, null);
        assertThat(graph.size()).isEqualTo(1);
        var many = RDF + ">" + IntStream.range(0, 100).mapToObj(i -> "<rdf:Description xml:base='http://a/" + i + "' rdf:about='s'/>").collect(Collectors.joining()) + "</rdf:RDF>";
        assertThatThrownBy(() -> RdfTexts.read(new ByteArrayInputStream(many.getBytes(Charset.forName(encoding))), "the file", graph, Lang.RDFXML, null))
                .hasMessageContaining("access.max-name-growth");
    }

    // [utest->dsn~file-limits~2]
    @Test
    void theTimeOfARequestHasALimit() {
        TextLimits.configure(new TextLimits(10, 100, 3, 200_000, 20_000, 10, 100, Duration.ofMillis(20), 1 << 30));
        // The time in which the client sends nothing does not count.
        var waiting = new FilterInputStream(stream("<urn:s> <urn:p> <urn:o> .")) {
            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
                return super.read(buffer, offset, length);
            }
        };
        RdfTexts.read(waiting, "the file", GraphMemFactory.createDefaultGraph(), Lang.NTRIPLES, null);
        try (var request = new RequestTexts("the archive")) {
            var work = new StreamRDFBase() {
                @Override
                public void triple(Triple triple) {
                    long end = threads().getCurrentThreadCpuTime() + 2_000_000;
                    while (threads().getCurrentThreadCpuTime() < end) {
                        Thread.onSpinWait();
                    }
                }
            };
            // Each file needs less than the limit.
            assertThatThrownBy(() -> {
                for (int i = 0; i < 100; i++) {
                    RdfTexts.read(stream("<urn:s> <urn:p> <urn:o> ."), request, "file " + i, work, Lang.NTRIPLES, null);
                }
            }).isInstanceOf(VersionException.class).isNotInstanceOf(TextLimitException.class).hasMessageContaining("access.max-read-time").hasMessageContaining("access.min-read-speed");
        }
    }

    private static ThreadMXBean threads() {
        return ManagementFactory.getThreadMXBean();
    }

    private static InputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    // [utest->dsn~log-warnings~2]
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void shortensAWarningAndKeepsErrors(CapturedOutput output) {
        read("<urn:x:%zz" + "y".repeat(5000) + "> <urn:p> 1 .", Lang.TURTLE);
        assertThat(output.getOut().lines().filter(line -> line.contains("the file"))).isNotEmpty().allMatch(line -> line.length() < 1000);
        assertThatThrownBy(() -> read("<urn:s> <urn:p> .", Lang.TURTLE)).isInstanceOf(RiotException.class);
    }

    // [utest->dsn~name-growth~2]
    @Test
    void forgetsUnknownDatatypes() throws InterruptedException {
        Datatypes.install();
        var types = TypeMapper.getInstance();
        var used = types.getSafeTypeByName("urn:type:used");
        assertThat(types.getSafeTypeByName("urn:type:used")).isSameAs(used).isSameAs(types.getTypeByName("urn:type:used"));
        assertThat(types.getSafeTypeByName("http://www.w3.org/2001/XMLSchema#integer").getURI()).endsWith("integer");
        assertThat(types.getSafeTypeByName(null)).isNull();
        types.getSafeTypeByName("urn:type:unused");
        for (int i = 0; types.getTypeByName("urn:type:unused") != null; i++) {
            assertThat(i).isLessThan(100);
            System.gc();
            Thread.sleep(20);
        }
        assertThat(types.getSafeTypeByName("urn:type:used")).isSameAs(used);
        assertThat(used.getURI()).isEqualTo("urn:type:used");
    }
}
