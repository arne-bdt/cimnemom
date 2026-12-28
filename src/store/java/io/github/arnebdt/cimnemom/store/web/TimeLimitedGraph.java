package io.github.arnebdt.cimnemom.store.web;

import java.time.Duration;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.query.QueryCancelledException;
import org.apache.jena.util.iterator.ExtendedIterator;

/** A graph that stops its reader after a time limit. Jena has no time limit for a SHACL validation. */
// [impl->dsn~shacl-time-limit~1]
final class TimeLimitedGraph extends GraphBase {

    private final Graph graph;
    private final long end;

    TimeLimitedGraph(Graph graph, Duration limit) {
        this.graph = graph;
        this.end = System.nanoTime() + limit.toNanos();
    }

    private void checkTime() {
        if (System.nanoTime() - end > 0) {
            throw new QueryCancelledException();
        }
    }

    @Override
    protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
        checkTime();
        return graph.find(pattern).mapWith(triple -> {
            checkTime();
            return triple;
        });
    }

    // [impl->dsn~graph-streams~1]
    @Override
    public Stream<Triple> stream(Node subject, Node predicate, Node object) {
        checkOpen();
        checkTime();
        return graph.stream(subject, predicate, object).peek(triple -> checkTime());
    }

    @Override
    protected boolean graphBaseContains(Triple pattern) {
        checkTime();
        return graph.contains(pattern);
    }

    @Override
    protected int graphBaseSize() {
        return graph.size();
    }
}
