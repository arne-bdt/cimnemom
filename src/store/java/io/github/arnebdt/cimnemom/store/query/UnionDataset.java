package io.github.arnebdt.cimnemom.store.query;

import io.github.arnebdt.cimnemom.version.DatasetState;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.sparql.core.DatasetGraphMapLink;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.util.iterator.ExtendedIterator;
import org.apache.jena.util.iterator.NullIterator;

/** A dataset that shows {@link UnionGraphs}. A change of a part is visible in the union immediately. */
final class UnionDataset extends DatasetGraphMapLink {

    private final UnionGraphs unions;

    private UnionDataset(UnionGraphs unions, Graph defaultGraph) {
        super(defaultGraph);
        this.unions = unions;
    }

    /** @param copy makes the graph of the dataset from the graph of the state */
    static UnionDataset of(UnionGraphs unions, DatasetState state, UnaryOperator<Graph> copy) {
        var dataset = new UnionDataset(unions, copy.apply(state.graph(Quad.defaultGraphIRI)));
        state.graphNames().forEach(name -> dataset.store(name, copy.apply(state.graph(name))));
        return dataset;
    }

    private void store(Node name, Graph graph) {
        super.addGraph(name, graph);
    }

    /** The names of the graphs that contain data. */
    Set<Node> storedNames() {
        var names = new LinkedHashSet<Node>();
        super.listGraphNodes().forEachRemaining(names::add);
        return names;
    }

    Graph storedGraph(Node name) {
        return super.getGraph(name);
    }

    @Override
    public Iterator<Node> listGraphNodes() {
        var names = new LinkedHashSet<Node>();
        super.listGraphNodes().forEachRemaining(name -> names.add(unions.unionOf(name).orElse(name)));
        return names.iterator();
    }

    @Override
    public boolean containsGraph(Node name) {
        return unions.isUnion(name) ? !unions.parts(storedNames(), name).isEmpty() : super.containsGraph(name);
    }

    @Override
    public Graph getGraph(Node name) {
        return !Quad.isDefaultGraph(name) && unions.isUnion(name)
                ? new UnionGraph(name, unions.parts(storedNames(), name).stream().map(this::storedGraph).toList()) : super.getGraph(name);
    }

    @Override
    public void addGraph(Node name, Graph graph) {
        if (unions.isUnion(name)) {
            throw UnionGraphs.notWritable(name);
        }
        super.addGraph(name, graph);
    }

    @Override
    public void removeGraph(Node name) {
        if (unions.isUnion(name)) {
            unions.parts(storedNames(), name).forEach(super::removeGraph);
        } else {
            super.removeGraph(name);
        }
    }

    /** The statements of all parts, each of them one time. To delete a statement, delete it in each part. */
    private static final class UnionGraph extends GraphBase {

        private final Node name;
        private final List<Graph> parts;

        private UnionGraph(Node name, List<Graph> parts) {
            this.name = name;
            this.parts = parts;
        }

        @Override
        protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
            ExtendedIterator<Triple> found = NullIterator.instance();
            for (int i = 0; i < parts.size(); i++) {
                var before = parts.subList(0, i);
                var next = parts.get(i).find(pattern);
                found = found.andThen(before.isEmpty() ? next
                        : next.filterDrop(triple -> before.stream().anyMatch(part -> part.contains(triple))));
            }
            return found;
        }

        @Override
        protected boolean graphBaseContains(Triple pattern) {
            return parts.stream().anyMatch(part -> part.contains(pattern));
        }

        @Override
        public void performAdd(Triple triple) {
            if (!graphBaseContains(triple)) {
                throw UnionGraphs.notWritable(name);
            }
        }

        @Override
        public void performDelete(Triple triple) {
            parts.forEach(part -> part.delete(triple));
        }
    }
}
