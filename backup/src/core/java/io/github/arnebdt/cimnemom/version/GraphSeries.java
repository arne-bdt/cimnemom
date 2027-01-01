package io.github.arnebdt.cimnemom.version;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import org.apache.jena.graph.Graph;

/**
 * Selects the internal form of similar graphs, for example of one model at different times. The last graph becomes complete. Each other
 * graph becomes one change of a complete graph.
 */
// [impl->dsn~import-differences~1]
public final class GraphSeries {

    private static final int MAX_STEP = 64;

    /**
     * A graph in its internal form.
     *
     * @param base   the position of its complete graph, or -1 if the graph itself is complete
     * @param change the change of the complete graph. It is empty for a complete graph.
     */
    public record Member(int base, GraphChange change, Graph graph) {

        public boolean isComplete() {
            return base < 0;
        }
    }

    private GraphSeries() {
    }

    /**
     * Arrange the graphs. The result depends only on their contents and their sequence, and not on the chains that they come from.
     *
     * @param graphs the graphs in the sequence of their times
     * @return the same graphs in the same sequence
     */
    public static List<Member> arrange(List<Graph> graphs) {
        var result = new Member[graphs.size()];
        int base = graphs.size() - 1;
        if (base < 0) {
            return List.of();
        }
        result[base] = complete(graphs.get(base));
        int step = 1;
        for (int next = base - 1; next >= 0;) {
            // The work in advance is only useful until a graph needs to be complete. Thus the number of graphs starts small.
            int first = Math.max(0, next - step + 1);
            var changes = changes(result[base].graph(), graphs, first, next);
            step = Math.min(MAX_STEP, 2 * step);
            for (; next >= first; next--) {
                var change = changes[next - first];
                if (GraphContent.needsNewBase(result[base].graph().size(), change.size())) {
                    result[next] = complete(graphs.get(next));
                    base = next--;
                    step = 1;
                    break;
                }
                result[next] = new Member(base, change, ChangedGraph.of(result[base].graph(), change));
            }
        }
        return Arrays.asList(result);
    }

    private static GraphChange[] changes(Graph base, List<Graph> graphs, int first, int last) {
        var changes = new GraphChange[last - first + 1];
        GraphTasks.forEach(IntStream.range(0, changes.length).boxed().toList(), i -> changes[i] = ChangedGraph.between(base, graphs.get(first + i)));
        return changes;
    }

    private static Member complete(Graph graph) {
        return new Member(-1, new GraphChange(), ChangedGraph.complete(graph));
    }
}
