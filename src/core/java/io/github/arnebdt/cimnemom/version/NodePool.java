package io.github.arnebdt.cimnemom.version;

import java.util.HashMap;
import java.util.Map;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

/**
 * Replaces equal nodes with one object. The names of a schema come from the {@link Vocabulary}, thus they are equal in all
 * graphs. Other nodes, for example the identifiers of the devices, are equal in all graphs that use this pool.
 *
 * <p>Only one thread can use a pool. Release it after the operation.
 */
// [impl->dsn~node-pool~2]
public final class NodePool {

    private final Map<String, Node> iris = new HashMap<>();
    private final Map<Node, Node> others = new HashMap<>();

    public Node iri(String iri) {
        var known = Vocabulary.get(iri);
        return known != null ? known : iris.computeIfAbsent(iri, NodeFactory::createURI);
    }

    public Node share(Node node) {
        if (node.isURI()) {
            var known = Vocabulary.get(node.getURI());
            return known != null ? known : first(iris.putIfAbsent(node.getURI(), node), node);
        }
        return first(others.putIfAbsent(node, node), node);
    }

    private static Node first(Node known, Node node) {
        return known == null ? node : known;
    }

    public Triple share(Triple triple) {
        var subject = share(triple.getSubject());
        var predicate = share(triple.getPredicate());
        var object = share(triple.getObject());
        return subject == triple.getSubject() && predicate == triple.getPredicate() && object == triple.getObject()
                ? triple : Triple.create(subject, predicate, object);
    }
}
