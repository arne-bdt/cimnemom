package io.github.arnebdt.cimnemom.core.store;

import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;

/** Small graphs for the tests, written in Turtle. */
final class Graphs {

    private Graphs() {
    }

    static Graph graph(String turtle) {
        var graph = Difference.newGraph();
        RDFParser.fromString("PREFIX : <urn:> PREFIX xsd: <http://www.w3.org/2001/XMLSchema#> " + turtle, Lang.TURTLE).parse(graph);
        return graph;
    }

    static Graph packed(Graph graph) {
        var packer = new GraphPacker();
        graph.find().forEachRemaining(packer);
        return packer.pack();
    }

    static Set<Triple> triples(Graph graph) {
        return Set.copyOf(graph.find(Node.ANY, Node.ANY, Node.ANY).toList());
    }
}
