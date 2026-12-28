package io.github.arnebdt.cimnemom.version;

import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphReadOnly;
import org.apache.jena.sparql.graph.GraphReadOnly;

/** A dataset that nobody can change. The graphs of the same class in Jena make each stream from an iterator. */
// [impl->dsn~graph-streams~1]
public final class ReadOnlyDataset extends DatasetGraphReadOnly {

    private static final class ReadOnlyGraph extends GraphReadOnly {

        private ReadOnlyGraph(Graph graph) {
            super(graph);
        }

        @Override
        public Stream<Triple> stream(Node subject, Node predicate, Node object) {
            return getWrapped().stream(subject, predicate, object);
        }
    }

    private final Graph defaultGraph;

    public ReadOnlyDataset(DatasetGraph dataset) {
        super(dataset);
        defaultGraph = new ReadOnlyGraph(dataset.getDefaultGraph());
    }

    @Override
    public Graph getDefaultGraph() {
        return defaultGraph;
    }

    @Override
    public Graph getGraph(Node name) {
        var graph = get().getGraph(name);
        return graph == null ? null : new ReadOnlyGraph(graph);
    }
}
