package io.github.arnebdt.cimnemom.store.query;

import io.github.arnebdt.cimnemom.version.GraphContent;
import java.util.ArrayList;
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
    private volatile boolean isOpen;

    /** @param writable the graphs that an update can change, or null */
    UnionGraph(Node name, List<Graph> parts, List<Graph> writable) {
        this.name = name;
        this.parts = parts;
        this.writable = writable;
    }

    /** The first search opens all files at the same time. */
    // [impl->dsn~graph-files~1]
    private void open() {
        if (!isOpen) {
            GraphContent.open(parts);
            isOpen = true;
        }
    }

    @Override
    protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
        open();
        ExtendedIterator<Triple> found = null;
        // Only a part with a result for the pattern can contain the same triple. Usually, only one part knows a subject.
        var before = new ArrayList<Graph>();
        for (var part : parts) {
            var next = part.find(pattern);
            if (next.hasNext()) {
                var others = before.toArray(Graph[]::new);
                found = found == null ? next : found.andThen(next.filterDrop(triple -> isInOne(others, triple)));
                before.add(part);
            }
        }
        return found == null ? NullIterator.instance() : found;
    }

    private static boolean isInOne(Graph[] graphs, Triple triple) {
        for (var graph : graphs) {
            if (graph.contains(triple)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean graphBaseContains(Triple pattern) {
        open();
        return parts.stream().anyMatch(part -> part.contains(pattern));
    }

    @Override
    public boolean isEmpty() {
        return parts.stream().allMatch(Graph::isEmpty);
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
