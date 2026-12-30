package io.github.arnebdt.cimnemom.version;

import de.soptim.opencgmes.cimxml.graph.FastDeltaGraph;
import java.lang.ref.Reference;
import java.lang.ref.SoftReference;
import java.lang.ref.WeakReference;
import java.util.Collection;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.util.iterator.ExtendedIterator;

/** A graph that opens its file at the first search. The size is known before. */
// [impl->dsn~graph-files~2]
final class LazyGraph extends GraphBase {

    private final int size;
    private final Supplier<Graph> source;
    /** {@link GraphFiles} keeps the graphs with a file. A graph without a file stays until the process needs the memory. */
    private volatile Reference<Graph> known = new SoftReference<>(null);
    private volatile boolean isMissing;

    LazyGraph(int size, Supplier<Graph> source) {
        this.size = size;
        this.source = source;
    }

    private Graph opened() {
        var graph = known.get();
        return graph instanceof PackedGraph packed && packed.isRetired() ? null : graph;
    }

    private Graph open() {
        var graph = opened();
        if (graph != null) {
            return graph;
        }
        synchronized (this) {
            graph = opened();
            if (graph == null) {
                try {
                    graph = source.get();
                } catch (MissingGraphException e) {
                    isMissing = true;
                    throw e;
                }
                known = graph instanceof PackedGraph packed && packed.hasFile() ? new WeakReference<>(graph) : new SoftReference<>(graph);
            }
            return graph;
        }
    }

    /** Open more than one graph at the same time. */
    static void open(Collection<Graph> graphs) {
        GraphTasks.forEach(graphs.stream().map(graph -> graph instanceof FastDeltaGraph delta ? delta.getBase() : graph)
                .filter(LazyGraph.class::isInstance).map(LazyGraph.class::cast).filter(graph -> graph.opened() == null).distinct().toList(), LazyGraph::open);
    }

    boolean isMissing() {
        return isMissing;
    }

    @Override
    protected int graphBaseSize() {
        return size;
    }

    @Override
    public boolean isEmpty() {
        checkOpen();
        return size == 0;
    }

    @Override
    protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
        return open().find(pattern);
    }

    // [impl->dsn~graph-streams~1]
    @Override
    public Stream<Triple> stream(Node subject, Node predicate, Node object) {
        checkOpen();
        return open().stream(subject, predicate, object);
    }

    @Override
    protected boolean graphBaseContains(Triple pattern) {
        return open().contains(pattern);
    }
}
