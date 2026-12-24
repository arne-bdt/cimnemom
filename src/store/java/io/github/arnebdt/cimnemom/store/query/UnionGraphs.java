package io.github.arnebdt.cimnemom.store.query;

import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphReadOnly;
import org.apache.jena.sparql.core.Quad;

/**
 * Graphs that contain no data of their own. They show the data of their parts as one graph.
 *
 * <p>With the start "urn:x:", the graph "urn:x:a" is the union of its parts "urn:x:a:1" and "urn:x:a:2". A list of all graphs
 * contains the union and not the parts. A client that knows the name of a part can use it nevertheless.
 *
 * @param starts the starts of the names
 */
// [impl->dsn~union-graphs~1]
public record UnionGraphs(List<String> starts) {

    public static final UnionGraphs NONE = new UnionGraphs(List.of());

    public UnionGraphs {
        starts = starts == null ? List.of() : List.copyOf(starts);
    }

    /** Find the union that a stored graph belongs to. */
    Optional<Node> unionOf(Node graph) {
        if (!graph.isURI()) {
            return Optional.empty();
        }
        var name = graph.getURI();
        return starts.stream().filter(start -> name.startsWith(start) && name.length() > start.length()).findFirst().map(start -> {
            int end = name.indexOf(':', start.length());
            return end < 0 ? graph : NodeFactory.createURI(name.substring(0, end));
        });
    }

    boolean isUnion(Node graph) {
        return unionOf(graph).filter(graph::equals).isPresent();
    }

    /** The stored graphs of a union. For all other names, the result is the graph itself, if it exists. */
    public List<Node> parts(Collection<Node> stored, Node graph) {
        return isUnion(graph) ? stored.stream().filter(name -> unionOf(name).filter(graph::equals).isPresent()).toList()
                : stored.contains(graph) ? List.of(graph) : List.of();
    }

    /** The stored graphs of a state for a name, also for the default graph. */
    public List<Node> parts(DatasetState state, Node graph) {
        return Quad.isDefaultGraph(graph) ? List.of(graph) : parts(state.graphNames(), graph);
    }

    /** The dataset for queries. Nobody can change it. */
    public DatasetGraph dataset(DatasetState state) {
        return starts.isEmpty() ? state.asDataset() : new DatasetGraphReadOnly(UnionDataset.of(this, state, graph -> graph));
    }

    /** A new statement needs one of the parts. The store cannot select it. */
    public Changes checked(Changes changes) {
        changes.graphs().forEach((name, change) -> {
            if (isUnion(name) && !change.additions().isEmpty()) {
                throw notWritable(name);
            }
        });
        return changes;
    }

    static VersionException notWritable(Node graph) {
        return new VersionException(Code.INVALID, "The graph " + graph + " is the union of all graphs with a name such as " + graph
                + ":Name. Add the data to one of them.");
    }
}
