package io.github.arnebdt.cimnemom.nmm.exchange;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.vocabulary.RDF;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes named graphs as expanded JSON-LD, one object after the other. The writer of Jena makes the complete document in memory first,
 * and this is too large for a grid.
 */
// [impl->dsn~view-export~1]
public final class JsonLd implements AutoCloseable {

    private final JsonGenerator json;
    /** The document needs its own names, because two graphs can use equal labels for different nodes. */
    private final Map<Node, String> blanks = new HashMap<>();

    /** The caller closes the stream. */
    public JsonLd(OutputStream out) {
        json = JsonMapper.shared().createGenerator(out);
        json.writeStartArray();
    }

    public void write(Node name, Graph graph) {
        json.writeStartObject();
        json.writeStringProperty("@id", id(name));
        json.writeArrayPropertyStart("@graph");
        var subjects = new LinkedHashSet<Node>();
        graph.find().forEach(triple -> subjects.add(triple.getSubject()));
        for (var subject : subjects) {
            var properties = new LinkedHashMap<Node, List<Node>>();
            graph.find(subject, Node.ANY, Node.ANY).forEach(t -> properties.computeIfAbsent(t.getPredicate(), p -> new ArrayList<>()).add(t.getObject()));
            json.writeStartObject();
            json.writeStringProperty("@id", id(subject));
            properties.forEach(this::write);
            json.writeEndObject();
        }
        json.writeEndArray();
        json.writeEndObject();
    }

    private void write(Node property, List<Node> values) {
        // A keyword needs simple names. A literal as a class is not usual, but it is possible in RDF.
        boolean isType = property.equals(RDF.type.asNode()) && values.stream().noneMatch(Node::isLiteral);
        json.writeArrayPropertyStart(isType ? "@type" : property.getURI());
        for (var value : values) {
            if (isType) {
                json.writeString(id(value));
            } else {
                write(value);
            }
        }
        json.writeEndArray();
    }

    private void write(Node value) {
        json.writeStartObject();
        if (value.isLiteral()) {
            json.writeStringProperty("@value", value.getLiteralLexicalForm());
            if (!value.getLiteralLanguage().isEmpty()) {
                json.writeStringProperty("@language", value.getLiteralLanguage());
                if (value.getLiteralBaseDirection() != null) {
                    json.writeStringProperty("@direction", value.getLiteralBaseDirection().direction());
                }
            } else if (!value.getLiteralDatatype().equals(XSDDatatype.XSDstring)) {
                json.writeStringProperty("@type", value.getLiteralDatatypeURI());
            }
        } else {
            json.writeStringProperty("@id", id(value));
        }
        json.writeEndObject();
    }

    private String id(Node node) {
        if (node.isBlank()) {
            return blanks.computeIfAbsent(node, key -> "_:b" + blanks.size());
        }
        if (!node.isURI()) {
            throw new IllegalArgumentException("JSON-LD cannot contain " + node);
        }
        return node.getURI();
    }

    @Override
    public void close() {
        json.writeEndArray();
        json.close();
    }
}
