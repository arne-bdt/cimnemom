package io.github.arnebdt.cimnemom.version;

import java.util.concurrent.ConcurrentHashMap;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.vocabulary.RDF;

/**
 * One node for each class, property and enumeration value of the schemas. All graphs of the process use these nodes.
 * Nodes never change, thus many threads can use them at the same time.
 */
// [impl->dsn~node-pool~2]
public final class Vocabulary {

    private static final ConcurrentHashMap<String, Node> NODES = new ConcurrentHashMap<>();

    static {
        NODES.put(RDF.type.getURI(), RDF.type.asNode());
    }

    private Vocabulary() {
    }

    /** Add all names that a schema defines. */
    public static void add(Graph schema) {
        schema.find().forEachRemaining(triple -> {
            if (triple.getSubject().isURI()) {
                NODES.putIfAbsent(triple.getSubject().getURI(), triple.getSubject());
            }
        });
    }

    /** The node of the schemas, or null. */
    static Node get(String iri) {
        return NODES.get(iri);
    }
}
