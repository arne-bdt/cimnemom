package io.github.arnebdt.cimnemom.version;

import java.util.HashMap;
import java.util.Map;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * Replaces equal nodes with one object. The properties, the classes, the enumerations and the identifiers of the devices
 * occur in many triples and graphs. Use one pool for all graphs of a change or of a snapshot, and then release it.
 */
// [impl->dsn~node-pool~1]
public final class NodePool {

    private final Map<Node, Node> nodes = new HashMap<>();

    public Triple share(Triple triple) {
        var subject = share(triple.getSubject());
        var predicate = share(triple.getPredicate());
        var object = share(triple.getObject());
        return subject == triple.getSubject() && predicate == triple.getPredicate() && object == triple.getObject()
                ? triple : Triple.create(subject, predicate, object);
    }

    private Node share(Node node) {
        var known = nodes.putIfAbsent(node, node);
        return known == null ? node : known;
    }
}
