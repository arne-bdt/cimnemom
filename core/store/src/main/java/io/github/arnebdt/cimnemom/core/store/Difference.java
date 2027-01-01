package io.github.arnebdt.cimnemom.core.store;

import java.util.function.Function;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Triple;

/** The statements that change one graph into a different one. It compares terms, thus 10 and 10.0 are different. */
public record Difference(Graph added, Graph removed) {

    private static final Graph EMPTY = newGraph();

    /** Many threads can read such a graph if nobody changes it. */
    static Graph newGraph() {
        return GraphMemFactory.createDefaultGraphSameTerm();
    }

    public boolean isEmpty() {
        return added.isEmpty() && removed.isEmpty();
    }

    public int size() {
        return added.size() + removed.size();
    }

    public static Difference between(Graph from, Graph to) {
        if (to instanceof ChangedGraph changed && changed.root() == from) {
            return changed.difference();
        }
        return new Difference(without(to, from), without(from, to));
    }

    /** The size of the difference. This needs almost no memory, also if the graphs are completely different. */
    static int size(Graph from, Graph to) {
        if (from instanceof PackedGraph packed && to instanceof PackedGraph other && packed != other) {
            int removed = packed.missingIn(other).cardinality();
            return removed + to.size() - (from.size() - removed);
        }
        return between(from, to).size();
    }

    /** The statements that only the first graph has. */
    private static Graph without(Graph graph, Graph other) {
        if (other.isEmpty()) {
            return graph;
        }
        // All other statements are in the two roots and in both graphs.
        var candidates = Stream.of(missing(root(graph), root(other)), of(graph).added().stream(), of(other).removed().stream()).flatMap(Function.identity());
        var result = newGraph();
        candidates.filter(triple -> graph.contains(triple) && !other.contains(triple)).forEach(result::add);
        return result;
    }

    private static Stream<Triple> missing(Graph root, Graph other) {
        if (root == other) {
            return Stream.empty();
        }
        return root instanceof PackedGraph packed && other instanceof PackedGraph second ? packed.missingIn(second).stream().mapToObj(packed::triple)
                : root.stream().filter(triple -> !other.contains(triple));
    }

    private static Graph root(Graph graph) {
        return graph instanceof ChangedGraph changed ? changed.root() : graph;
    }

    private static Difference of(Graph graph) {
        return graph instanceof ChangedGraph changed ? changed.difference() : new Difference(EMPTY, EMPTY);
    }

    /** A graph with this difference. It needs memory only for the difference, and the first graph must not change later. */
    public Graph applyTo(Graph graph) {
        var root = root(graph);
        var allAdded = newGraph();
        var allRemoved = newGraph();
        of(graph).added().stream().forEach(allAdded::add);
        of(graph).removed().stream().forEach(allRemoved::add);
        removed.stream().forEach(triple -> {
            allAdded.delete(triple);
            if (root.contains(triple)) {
                allRemoved.add(triple);
            }
        });
        added.stream().forEach(triple -> {
            allRemoved.delete(triple);
            if (!root.contains(triple)) {
                allAdded.add(triple);
            }
        });
        return ChangedGraph.of(root, new Difference(allAdded, allRemoved));
    }
}
