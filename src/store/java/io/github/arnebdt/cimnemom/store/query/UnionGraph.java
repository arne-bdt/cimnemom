package io.github.arnebdt.cimnemom.store.query;

import io.github.arnebdt.cimnemom.version.GraphContent;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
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

    /** The same results as {@link #graphBaseFind}. More than one thread can read a stream, thus it does not use the iterators. */
    // [impl->dsn~graph-streams~1]
    @Override
    public Stream<Triple> stream(Node subject, Node predicate, Node object) {
        checkOpen();
        open();
        var streams = new ArrayList<Stream<Triple>>();
        var before = new ArrayList<Graph>();
        for (var part : parts) {
            if (part.contains(subject, predicate, object)) {
                var others = before.toArray(Graph[]::new);
                var found = part.stream(subject, predicate, object);
                streams.add(others.length == 0 ? found : found.filter(triple -> !isInOne(others, triple)));
                before.add(part);
            }
        }
        return concat(streams);
    }

    /** Connect halves. A chain of many streams needs too much space on the stack. */
    private static Stream<Triple> concat(List<Stream<Triple>> streams) {
        int half = streams.size() / 2;
        return switch (streams.size()) {
            case 0 -> Stream.empty();
            case 1 -> streams.getFirst();
            default -> Stream.concat(concat(streams.subList(0, half)), concat(streams.subList(half, streams.size())));
        };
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

    /** Usually, only one part contains triples, and it knows its size. */
    @Override
    protected int graphBaseSize() {
        var filled = parts.stream().filter(part -> !part.isEmpty()).toList();
        return filled.size() == 1 ? filled.getFirst().size() : Math.toIntExact(stream().count());
    }

    @Override
    public boolean isEmpty() {
        checkOpen();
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
