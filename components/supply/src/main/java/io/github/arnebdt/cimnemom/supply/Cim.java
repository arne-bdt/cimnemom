package io.github.arnebdt.cimnemom.supply;

import io.github.arnebdt.cimnemom.core.api.Grid;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.apache.jena.atlas.iterator.Iter;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;

/** The statements of a grid at one time. Each version of CIM has its own namespace, and the data tells which one it uses. */
final class Cim {

    private static final String KNOWN_CLASS = "Terminal";

    private final List<Graph> graphs;
    private final String namespace;

    Cim(Grid grid) {
        var data = grid.data();
        graphs = Iter.toList(Iter.map(data.listGraphNodes(), data::getGraph));
        namespace = graphs.stream().flatMap(graph -> graph.stream(Node.ANY, RDF.type.asNode(), Node.ANY)).map(triple -> triple.getObject().toString())
                .filter(type -> type.endsWith("#" + KNOWN_CLASS)).findFirst().map(type -> type.substring(0, type.length() - KNOWN_CLASS.length())).orElse("");
    }

    Node property(String name) {
        return NodeFactory.createURI(namespace + name);
    }

    Stream<Triple> all(String property) {
        return graphs.stream().flatMap(graph -> graph.stream(Node.ANY, property(property), Node.ANY));
    }

    /** The objects for which this property has the value. XML has two forms for each of them. */
    Stream<Node> with(String property, boolean value) {
        var wanted = NodeFactory.createLiteralDT(Boolean.toString(value), XSDDatatype.XSDboolean);
        return all(property).filter(triple -> wanted.sameValueAs(triple.getObject())).map(Triple::getSubject);
    }

    Optional<Node> value(Node object, String property) {
        return graphs.stream().flatMap(graph -> graph.stream(object, property(property), Node.ANY)).findFirst().map(Triple::getObject);
    }

    String name(Node object) {
        return value(object, "IdentifiedObject.name").map(Node::getLiteralLexicalForm).orElse(object.toString());
    }
}
