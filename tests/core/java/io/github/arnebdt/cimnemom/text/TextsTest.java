package io.github.arnebdt.cimnemom.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.apache.jena.datatypes.TypeMapper;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.query.QueryException;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RiotException;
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
    private static final TextLimits NORMAL = TextLimits.current();

    @BeforeEach
    void setLimits() {
        TextLimits.configure(new TextLimits(10, 100, 3));
    }

    @AfterEach
    void resetLimits() {
        TextLimits.configure(NORMAL);
    }

    private static Graph read(String text, Lang format) {
        var graph = GraphMemFactory.createDefaultGraph();
        RdfTexts.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), "the file", graph, parser -> parser.lang(format).base("http://base/"));
        return graph;
    }

    // [utest->dsn~name-growth~1]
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

    // [utest->dsn~name-growth~1]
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

    // [utest->dsn~name-growth~1]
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

    // [utest->dsn~log-warnings~1]
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void writesOnlyTheFirstWarnings(CapturedOutput output) {
        assertThat(read(IntStream.range(0, 50).mapToObj(i -> "<urn:x:%zz" + i + "> <urn:p> 1 . ").collect(Collectors.joining()), Lang.TURTLE).size()).isEqualTo(50);
        assertThat(output.getOut().lines().filter(line -> line.contains("the file"))).hasSize(4);
        assertThat(output.getOut()).contains("more warnings are not in the log", "The limit for one text is 3 (access.max-warnings).");
    }

    // [utest->dsn~log-warnings~1]
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void shortensAWarningAndKeepsErrors(CapturedOutput output) {
        read("<urn:x:%zz" + "y".repeat(5000) + "> <urn:p> 1 .", Lang.TURTLE);
        assertThat(output.getOut().lines().filter(line -> line.contains("the file"))).isNotEmpty().allMatch(line -> line.length() < 1000);
        assertThatThrownBy(() -> read("<urn:s> <urn:p> .", Lang.TURTLE)).isInstanceOf(RiotException.class);
    }

    // [utest->dsn~name-growth~1]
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
