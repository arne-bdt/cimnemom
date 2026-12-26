package io.github.arnebdt.cimnemom.powsybl;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.Deque;
import javax.xml.stream.XMLStreamWriter;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.system.StreamRDF;
import org.apache.jena.vocabulary.RDF;

/**
 * Makes statements from the calls that write a CIMXML document. PowSyBl has no different interface for its results.
 *
 * <p>There is no XML text at any time. An unknown call is an error, because a lost statement is worse than no result.
 */
// [impl->dsn~powsybl-results~1]
final class TripleWriter implements InvocationHandler {

    private static final String RDF_NS = RDF.getURI();
    private static final String UUID = "urn:uuid:";

    /** An open element. The subject is null for the root, and the property is null for an object. */
    private static final class Element {
        private final Node name;
        private final boolean isEmpty;
        private Node subject;
        private boolean isProperty;
        private Node resource;
        private StringBuilder text;

        private Element(Node name, boolean isEmpty) {
            this.name = name;
            this.isEmpty = isEmpty;
        }
    }

    private final StreamRDF out;
    private final Deque<Element> open = new ArrayDeque<>();

    private TripleWriter(StreamRDF out) {
        this.out = out;
    }

    static XMLStreamWriter of(StreamRDF out) {
        return (XMLStreamWriter) Proxy.newProxyInstance(TripleWriter.class.getClassLoader(), new Class<?>[]{XMLStreamWriter.class}, new TripleWriter(out));
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] a) {
        var call = method.getName() + (a == null ? 0 : a.length);
        switch (call) {
            case "setPrefix2" -> out.prefix((String) a[0], (String) a[1]);
            case "writeNamespace2", "writeStartDocument0", "writeStartDocument2", "flush0", "close0" -> { }
            case "writeStartElement2" -> start((String) a[0], (String) a[1], false);
            case "writeEmptyElement2" -> start((String) a[0], (String) a[1], true);
            case "writeAttribute3" -> attribute((String) a[0], (String) a[1], (String) a[2]);
            case "writeCharacters1" -> {
                var element = open.element();
                element.text = (element.text == null ? new StringBuilder() : element.text).append(a[0]);
            }
            case "writeEndElement0" -> {
                closeEmpty();
                end();
            }
            case "writeEndDocument0" -> {
                closeEmpty();
                while (!open.isEmpty()) {
                    end();
                }
            }
            default -> throw new IllegalStateException("PowSyBl uses a function that this adapter does not know: " + method);
        }
        return null;
    }

    private void start(String namespace, String name, boolean isEmpty) {
        closeEmpty();
        var element = new Element(NodeFactory.createURI(namespace + name), isEmpty);
        // The levels are the root, an object, and a property of the object.
        element.isProperty = open.size() == 2;
        if (open.size() > 2) {
            throw new IllegalStateException("The element " + element.name + " is in a property.");
        }
        open.push(element);
    }

    /** An empty element ends with the next call that is not an attribute. */
    private void closeEmpty() {
        if (!open.isEmpty() && open.element().isEmpty) {
            end();
        }
    }

    private static Node identifier(String text) {
        var id = text.startsWith("#") ? text.substring(1) : text;
        return NodeFactory.createURI(id.contains(":") ? id : UUID + (id.startsWith("_") ? id.substring(1) : id));
    }

    private void attribute(String namespace, String name, String value) {
        var element = open.element();
        if (!namespace.equals(RDF_NS)) {
            throw new IllegalStateException("Unknown attribute: " + namespace + name);
        }
        switch (name) {
            case "ID", "about" -> {
                element.subject = identifier(value);
                out.triple(Triple.create(element.subject, RDF.type.asNode(), element.name));
            }
            case "resource" -> element.resource = identifier(value);
            default -> throw new IllegalStateException("Unknown attribute: " + namespace + name);
        }
    }

    private void end() {
        var element = open.pop();
        if (element.isProperty) {
            // The NMM service adds the datatype from the schema.
            out.triple(Triple.create(open.element().subject, element.name,
                    element.resource != null ? element.resource : NodeFactory.createLiteralString(element.text == null ? "" : element.text.toString())));
        }
    }
}
