package io.github.arnebdt.cimnemom.version;

import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;

/** The graphs of a dataset at one commit. A graph without triples does not exist. */
public interface State {

    /** The names of the named graphs. */
    Set<Node> graphNames();

    /** Read a graph. The caller must not change it. */
    Graph graph(Node name);

    default boolean contains(Node graph) {
        return size(graph) > 0;
    }

    /** The number of triples in a graph. */
    default long size(Node graph) {
        return graph(graph).size();
    }
}
