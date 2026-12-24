package io.github.arnebdt.cimnemom.store.query;

import java.util.List;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.util.iterator.ExtendedIterator;
import org.apache.jena.util.iterator.NullIterator;

/** The statements of all parts, each of them one time. To delete a statement, this graph deletes it in each part. */
final class UnionGraph extends GraphBase {

    private final Node name;
    private final List<Graph> parts;
    /** The graph for new statements, or null if nobody can change this graph. */
    private final List<Graph> writable;

    /** @param writable the graphs that an update can change, or null */
    UnionGraph(Node name, List<Graph> parts, List<Graph> writable) {
        this.name = name;
        this.parts = parts;
        this.writable = writable;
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
        if (graphBaseContains(triple)) {
            return;
        }
        if (writable == null || writable.size() != 1) {
            throw View.notWritable(name);
        }
        writable.getFirst().add(triple);
    }

    @Override
    public void performDelete(Triple triple) {
        if (!graphBaseContains(triple)) {
            return;
        }
        if (writable == null) {
            throw View.notWritable(name);
        }
        writable.forEach(part -> part.delete(triple));
    }
}
