package io.github.arnebdt.cimnemom.version;

import java.util.AbstractSet;
import java.util.Iterator;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;

/** All triples of a graph as a set that nobody can change. It does not copy them. */
final class GraphStatements extends AbstractSet<Triple> {

    private final Supplier<Graph> graph;

    /** @param graph supplies the graph for each use, because the process can move its triples to a file */
    GraphStatements(Supplier<Graph> graph) {
        this.graph = graph;
    }

    @Override
    public Iterator<Triple> iterator() {
        return graph.get().find();
    }

    @Override
    public Stream<Triple> stream() {
        return graph.get().stream();
    }

    @Override
    public boolean contains(Object item) {
        return item instanceof Triple triple && graph.get().contains(triple);
    }

    @Override
    public int size() {
        return graph.get().size();
    }
}
