package io.github.arnebdt.cimnemom.version;

import java.util.List;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.impl.GraphBase;
import org.apache.jena.graph.Node;
import org.apache.jena.util.iterator.ExtendedIterator;

/**
 * The change from one large content to a different one, for example from earlier results to new ones. It keeps no triples: each use calculates them
 * from the two contents. Thus it needs almost no memory if these are in files.
 */
// [impl->dsn~replaced-graphs~1]
public final class Replacement {

    private final GraphContent before;
    private final GraphContent after;
    private final GraphContent added;
    private final GraphContent deleted;
    private final GraphChange change;

    private Replacement(GraphContent before, GraphContent after, GraphContent added, GraphContent deleted) {
        this.before = before;
        this.after = after;
        this.added = added;
        this.deleted = deleted;
        this.change = new GraphChange(new GraphStatements(added::view, this), new GraphStatements(deleted::view, this));
    }

    /** Count the different triples. This needs one pass over the triples, but no copy of them. */
    static Replacement of(GraphContent before, GraphContent after) {
        var start = before.view();
        int common = (int) after.view().stream().filter(start::contains).count();
        return of(before, after, after.size() - common, before.size() - common);
    }

    /**
     * @param additions the number of the triples that only the new content has
     * @param deletions the number of the triples that only the earlier content has
     */
    static Replacement of(GraphContent before, GraphContent after, int additions, int deletions) {
        return new Replacement(before, after, difference(after, before, additions), difference(before, after, deletions));
    }

    /** If the two contents have no common triples, the difference is the content itself. The database then keeps it only one time. */
    private static GraphContent difference(GraphContent content, GraphContent without, int size) {
        return content.isComplete() && content.size() == size ? content : GraphContent.calculated(new Difference(content, without, size));
    }

    Replacement opposite() {
        return new Replacement(after, before, deleted, added);
    }

    GraphContent before() {
        return before;
    }

    public GraphContent after() {
        return after;
    }

    /** The added triples. */
    public GraphContent added() {
        return added;
    }

    /** The deleted triples. */
    public GraphContent deleted() {
        return deleted;
    }

    /** The added and the deleted triples, without an empty content. */
    public List<GraphContent> differences() {
        return Stream.of(added, deleted).filter(content -> content.size() > 0).toList();
    }

    /** The same change for all other functions. Nobody can change its sets. */
    public GraphChange change() {
        return change;
    }

    /** The triples of one content that a different one does not have. */
    private static final class Difference extends GraphBase {

        private final GraphContent content;
        private final GraphContent without;
        private final int size;

        private Difference(GraphContent content, GraphContent without, int size) {
            this.content = content;
            this.without = without;
            this.size = size;
        }

        @Override
        protected int graphBaseSize() {
            return size;
        }

        @Override
        public boolean isEmpty() {
            return size == 0;
        }

        @Override
        protected ExtendedIterator<Triple> graphBaseFind(Triple pattern) {
            var other = without.view();
            return content.view().find(pattern).filterDrop(other::contains);
        }

        // [impl->dsn~graph-streams~1]
        @Override
        public Stream<Triple> stream(Node subject, Node predicate, Node object) {
            Graph other = without.view();
            return content.view().stream(subject, predicate, object).filter(triple -> !other.contains(triple));
        }

        @Override
        protected boolean graphBaseContains(Triple pattern) {
            return pattern.isConcrete() ? content.view().contains(pattern) && !without.view().contains(pattern) : graphBaseFind(pattern).hasNext();
        }
    }
}
