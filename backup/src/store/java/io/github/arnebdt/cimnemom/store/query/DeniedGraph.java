package io.github.arnebdt.cimnemom.store.query;

import io.github.arnebdt.cimnemom.web.Access;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.util.iterator.ExtendedIterator;
import org.apache.jena.util.iterator.NullIterator;

/** A graph that the user cannot read. It looks empty, and each change gives an error, also if the change has no effect. */
// [impl->dsn~graph-permissions~1]
final class DeniedGraph extends GraphBase {

    private final Node name;

    DeniedGraph(Node name) {
        this.name = name;
    }

    @Override
    protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
        return NullIterator.instance();
    }

    // [impl->dsn~graph-streams~1]
    @Override
    public Stream<Triple> stream(Node subject, Node predicate, Node object) {
        checkOpen();
        return Stream.empty();
    }

    @Override
    public void performAdd(Triple triple) {
        throw Access.denied(name);
    }

    @Override
    public void performDelete(Triple triple) {
        throw Access.denied(name);
    }
}
