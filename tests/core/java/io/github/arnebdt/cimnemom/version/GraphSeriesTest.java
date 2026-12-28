package io.github.arnebdt.cimnemom.version;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;

// [utest->dsn~import-differences~1]
class GraphSeriesTest {

    private static final Node P = NodeFactory.createURI("urn:p");

    private static Triple triple(int number) {
        return Triple.create(NodeFactory.createURI("urn:s" + number), P, NodeFactory.createLiteralString("" + number));
    }

    private static Graph graph(Set<Triple> triples) {
        var graph = GraphState.newGraph();
        triples.forEach(graph::add);
        return graph;
    }

    private static Set<Triple> triples(Graph graph) {
        var list = graph.find().toList();
        var set = new HashSet<>(list);
        // A graph never contains a triple two times.
        assertThat(list).hasSameSizeAs(set).hasSize(graph.size());
        return set;
    }

    private static GraphChange step(Set<Triple> before, Set<Triple> after) {
        var step = new GraphChange();
        before.stream().filter(t -> !after.contains(t)).forEach(step.deletions()::add);
        after.stream().filter(t -> !before.contains(t)).forEach(step.additions()::add);
        return step;
    }

    /** Models with any structure: full models, chains in all directions, and many differences from one model. */
    private static List<Graph> models(Random random, List<Set<Triple>> contents) {
        var sequence = new ArrayList<Integer>();
        for (int i = 0; i < contents.size(); i++) {
            sequence.add(i);
        }
        // The sequence of the links has no relation to the sequence of the times.
        java.util.Collections.shuffle(sequence, random);
        var graphs = new Graph[contents.size()];
        for (int i = 0; i < sequence.size(); i++) {
            int model = sequence.get(i);
            if (i == 0 || random.nextInt(10) == 0) {
                graphs[model] = graph(contents.get(model));
            } else {
                int base = sequence.get(switch (random.nextInt(3)) {
                    case 0 -> i - 1;
                    case 1 -> 0;
                    default -> random.nextInt(i);
                });
                graphs[model] = ChangedGraph.of(graphs[base], step(contents.get(base), contents.get(model)));
            }
        }
        return List.of(graphs);
    }

    private static void assertArranged(List<GraphSeries.Member> members, List<Set<Triple>> contents) {
        assertThat(members).hasSameSizeAs(contents);
        assertThat(members.getLast().isComplete()).isTrue();
        for (int i = 0; i < members.size(); i++) {
            var member = members.get(i);
            assertThat(triples(member.graph())).isEqualTo(contents.get(i));
            assertThat(member.graph() instanceof ChangedGraph).isEqualTo(!member.isComplete() && !member.change().isEmpty());
            if (!member.isComplete()) {
                assertThat(member.base()).isGreaterThan(i);
                assertThat(members.get(member.base()).isComplete()).isTrue();
                assertThat(member.change()).isEqualTo(step(contents.get(member.base()), contents.get(i)));
            }
        }
    }

    @Test
    void eachStructureGivesTheSameContentsAndTheSameForm() {
        for (int seed = 0; seed < 3000; seed++) {
            var random = new Random(seed);
            var contents = new ArrayList<Set<Triple>>();
            int number = List.of(1, 2, 3, 24, 40).get(random.nextInt(5));
            for (int i = 0; i < number; i++) {
                // With few different triples, a triple is often in several steps.
                var content = new HashSet<Triple>();
                for (int item = 0; item < 30; item++) {
                    if (random.nextInt(3) > 0) {
                        content.add(triple(item));
                    }
                }
                contents.add(content);
            }
            var members = GraphSeries.arrange(models(random, contents));
            assertArranged(members, contents);
            var fromFullModels = GraphSeries.arrange(contents.stream().map(GraphSeriesTest::graph).toList());
            for (int i = 0; i < number; i++) {
                assertThat(members.get(i).base()).isEqualTo(fromFullModels.get(i).base());
                assertThat(members.get(i).change()).isEqualTo(fromFullModels.get(i).change());
            }
        }
    }

    @Test
    void aWeekOfQuarterHoursGetsAdditionalCompleteGraphs() {
        // Each quarter hour changes 10 of 1,200 values. After 100 quarter hours, almost all values are different.
        var contents = new ArrayList<Set<Triple>>();
        var values = new int[1200];
        for (int time = 0; time < 672; time++) {
            for (int i = 0; i < 10; i++) {
                values[(time * 10 + i) % values.length] = time + 1;
            }
            var content = new HashSet<Triple>();
            for (int i = 0; i < values.length; i++) {
                content.add(Triple.create(NodeFactory.createURI("urn:s" + i), P, NodeFactory.createLiteralString("" + values[i])));
            }
            contents.add(content);
        }
        for (int seed = 0; seed < 2; seed++) {
            var members = GraphSeries.arrange(models(new Random(seed), contents));
            assertArranged(members, contents);
            assertThat(members.stream().filter(GraphSeries.Member::isComplete)).hasSize(14);
            assertThat(members).allMatch(member -> member.change().size() <= BaseGraphs.MIN_TRIPLES);
        }
    }

    @Test
    void differentGraphsAreAllComplete() {
        var contents = new ArrayList<Set<Triple>>();
        for (int time = 0; time < 10; time++) {
            var content = new HashSet<Triple>();
            for (int i = 0; i < 1500; i++) {
                content.add(triple(10_000 * time + i));
            }
            contents.add(content);
        }
        assertThat(GraphSeries.arrange(models(new Random(1), contents))).allMatch(GraphSeries.Member::isComplete);
        assertThat(GraphSeries.arrange(List.of())).isEmpty();
    }

    @Test
    void aChangedGraphAnswersEachSearch() {
        var before = Set.of(triple(1), triple(2), triple(3));
        var graph = ChangedGraph.of(graph(before), step(before, Set.of(triple(1), triple(4))));
        assertThat(graph.contains(triple(4))).isTrue();
        assertThat(graph.contains(triple(2))).isFalse();
        assertThat(graph.contains(Node.ANY, P, triple(4).getObject())).isTrue();
        assertThat(graph.contains(triple(2).getSubject(), Node.ANY, Node.ANY)).isFalse();
        assertThat(graph.find(triple(4).getSubject(), Node.ANY, Node.ANY).toList()).containsExactly(triple(4));
        assertThat(graph.find(Node.ANY, P, Node.ANY).toList()).containsExactlyInAnyOrder(triple(1), triple(4));
        assertThat(graph.stream()).containsExactlyInAnyOrder(triple(1), triple(4));
        // The opposite step gives the first graph again, and not a copy.
        var first = graph(before);
        assertThat(ChangedGraph.of(ChangedGraph.of(first, step(before, Set.of(triple(9)))), step(Set.of(triple(9)), before))).isSameAs(first);
        // The complete graph can also be a view, for example of the store.
        assertThat(triples(ChangedGraph.complete(ChangedGraph.of(GraphContent.relative(GraphContent.complete(P, target -> before.forEach(target)),
                List.of(triple(5)), List.of()).view(), step(before, Set.of(triple(3))))))).containsExactlyInAnyOrder(triple(3), triple(5));
    }

    @Test
    void blankNodesStayTheSame() {
        var blank = Triple.create(NodeFactory.createBlankNode("b"), P, NodeFactory.createLiteralString("x"));
        var contents = List.of(Set.of(blank, triple(1)), Set.of(triple(1), triple(2)), Set.of(blank, triple(2)));
        for (int seed = 0; seed < 20; seed++) {
            assertArranged(GraphSeries.arrange(models(new Random(seed), contents)), contents);
        }
    }
}
