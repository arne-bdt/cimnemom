package io.github.arnebdt.cimnemom.core.store;

import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.util.iterator.ExtendedIterator;

/** A large graph together with a small difference. The root is never a changed graph, thus there is no chain. Nobody can change it. */
final class ChangedGraph extends GraphBase {

    private final Graph root;
    /** The root contains all removed statements and none of the added ones. */
    private final Difference difference;

    private ChangedGraph(Graph root, Difference difference) {
        this.root = root;
        this.difference = difference;
    }

    static Graph of(Graph root, Difference difference) {
        return difference.isEmpty() ? root : new ChangedGraph(root, difference);
    }

    Graph root() {
        return root;
    }

    Difference difference() {
        return difference;
    }

    @Override
    protected int graphBaseSize() {
        return root.size() + difference.added().size() - difference.removed().size();
    }

    @Override
    protected boolean graphBaseContains(Triple pattern) {
        return pattern.isConcrete() ? difference.added().contains(pattern) || root.contains(pattern) && !difference.removed().contains(pattern)
                : graphBaseFind(pattern).hasNext();
    }

    @Override
    protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
        return root.find(pattern).filterDrop(difference.removed()::contains).andThen(difference.added().find(pattern));
    }

    @Override
    public Stream<Triple> stream(Node subject, Node predicate, Node object) {
        return Stream.concat(root.stream(subject, predicate, object).filter(triple -> !difference.removed().contains(triple)),
                difference.added().stream(subject, predicate, object));
    }
}
