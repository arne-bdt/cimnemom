package io.github.arnebdt.cimnemom.store.query;

import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.util.iterator.ExtendedIterator;

/** A graph that stops its reader when the work must end. Jena examines this neither in a SHACL validation nor in a property path. */
// [impl->dsn~query-end~1]
public final class WatchedGraph extends GraphBase {

    private final Graph graph;
    private final QueryWatch.Work work = QueryWatch.work();

    public WatchedGraph(Graph graph) {
        this.graph = graph;
    }

    @Override
    protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
        work.check();
        return graph.find(pattern).mapWith(triple -> {
            work.check();
            return triple;
        });
    }

    // [impl->dsn~graph-streams~1]
    @Override
    public Stream<Triple> stream(Node subject, Node predicate, Node object) {
        checkOpen();
        work.check();
        return graph.stream(subject, predicate, object).peek(triple -> work.check());
    }

    @Override
    protected boolean graphBaseContains(Triple pattern) {
        work.check();
        return graph.contains(pattern);
    }

    @Override
    protected int graphBaseSize() {
        return graph.size();
    }
}
