package io.github.arnebdt.cimnemom.nmm.exchange;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.sparql.util.IsoMatcher;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The values that are rare in a grid, but that a view can contain. */
class JsonLdTest {

    private static final org.apache.jena.graph.Node ONE = NodeFactory.createURI("urn:g1");
    private static final org.apache.jena.graph.Node TWO = NodeFactory.createURI("urn:g2");

    private static Graph graph(String turtle) {
        var graph = GraphFactory.createDefaultGraph();
        RDFDataMgr.read(graph, new StringReader("PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> " + turtle), null, Lang.TURTLE);
        return graph;
    }

    private static String write(Graph one, Graph two) {
        var out = new ByteArrayOutputStream();
        try (var json = new JsonLd(out)) {
            json.write(ONE, one);
            json.write(TWO, two);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    // [utest->dsn~view-export~2]
    @Test
    void aDifferentProgramReadsTheSameData() {
        var before = DatasetGraphFactory.create();
        // The same node is in two graphs. A class can be a blank node, and somebody can write a text as a class.
        var one = graph("<urn:a> a [ <urn:p> 1 ], <urn:C> ; <urn:p> 'x'@de, 'x', 01, '01'^^<urn:own>, <urn:a> .");
        var shared = one.stream().filter(triple -> triple.getSubject().isBlank()).findFirst().orElseThrow().getSubject();
        var two = graph("<urn:a> a 'text', <urn:C> .");
        two.add(Triple.create(shared, NodeFactory.createURI("urn:q"), NodeFactory.createLiteralString("two")));
        before.addGraph(ONE, one);
        before.addGraph(TWO, two);
        var after = DatasetGraphFactory.create();
        RDFParser.source(new ByteArrayInputStream(write(one, two).getBytes(StandardCharsets.UTF_8))).lang(Lang.JSONLD).parse(after);
        assertThat(IsoMatcher.isomorphic(before, after)).as(after.toString()).isTrue();
        assertThat(write(graph(""), graph(""))).isEqualTo("[{\"@id\":\"urn:g1\",\"@graph\":[]},{\"@id\":\"urn:g2\",\"@graph\":[]}]");
    }

    // [utest->dsn~view-export~2]
    @Test
    void theFileKeepsTheDirectionOfAText() {
        assertThat(write(graph("<urn:a> <urn:p> 'x'@ar--rtl"), graph(""))).contains("{\"@value\":\"x\",\"@language\":\"ar\",\"@direction\":\"rtl\"}");
    }

    // [utest->dsn~view-export~2]
    @Test
    void aValueThatJsonLdDoesNotKnowIsAnError() {
        assertThatThrownBy(() -> write(graph("<urn:a> <urn:p> <<( <urn:b> <urn:q> 1 )>>"), graph(""))).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("JSON-LD cannot contain");
    }
}
