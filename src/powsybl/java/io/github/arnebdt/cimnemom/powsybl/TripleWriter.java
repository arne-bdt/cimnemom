package io.github.arnebdt.cimnemom.powsybl;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
// [impl->dsn~powsybl-results~2]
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
    /** The statements of the open object */
    private final List<Triple> properties = new ArrayList<>();
    private final Set<String> stable = new HashSet<>();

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
                properties.clear();
            }
            case "resource" -> element.resource = identifier(value);
            default -> throw new IllegalStateException("Unknown attribute: " + namespace + name);
        }
    }

    private void end() {
        var element = open.pop();
        if (element.isProperty) {
            // The NMM service adds the datatype from the schema.
            properties.add(Triple.create(open.element().subject, element.name,
                    element.resource != null ? element.resource : NodeFactory.createLiteralString(element.text == null ? "" : element.text.toString())));
        } else if (element.subject != null) {
            var subject = stable(element);
            out.triple(Triple.create(subject, RDF.type.asNode(), element.name));
            properties.forEach(triple -> out.triple(Triple.create(subject, triple.getPredicate(), triple.getObject())));
            properties.clear();
        }
    }

    /**
     * PowSyBl gives a new random identifier to each object of the SV model. No other object refers to it. This identifier depends on the
     * object with the state, for example the terminal. Thus the next result contains the same objects, and only the values change.
     */
    private Node stable(Element element) {
        var references = properties.stream().filter(triple -> triple.getObject().isURI()).map(triple -> triple.getObject().getURI()).sorted().toList();
        if (!element.name.getLocalName().startsWith("Sv") || references.isEmpty()) {
            return element.subject;
        }
        String id;
        int number = 0;
        do {
            id = UUID + java.util.UUID.nameUUIDFromBytes((element.name + " " + references + " " + number++).getBytes(StandardCharsets.UTF_8));
        } while (!stable.add(id));
        return NodeFactory.createURI(id);
    }
}
