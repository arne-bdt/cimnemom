package io.github.arnebdt.cimnemom.core.store;

import static io.github.arnebdt.cimnemom.core.store.Graphs.packed;
import static io.github.arnebdt.cimnemom.core.store.Graphs.triples;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;

class DifferenceTest {

    private final Random random = new Random(1);

    private Node node(String name, int count) {
        return NodeFactory.createURI("urn:" + name + random.nextInt(count));
    }

    private Triple triple() {
        return Triple.create(node("s", 8), node("p", 3), node("o", 6));
    }

    private Graph graph(int size) {
        var graph = Difference.newGraph();
        for (int i = 0; i < size; i++) {
            graph.add(triple());
        }
        return graph;
    }

    @Test
    void aChangedGraphIsEqualToACopy() {
        for (int round = 0; round < 300; round++) {
            Graph graph = packed(graph(random.nextInt(60)));
            var root = graph;
            var expected = new HashSet<>(triples(graph));
            for (int step = 0; step < 6; step++) {
                var added = graph(random.nextInt(8));
                var removed = graph(random.nextInt(8));
                var before = graph;
                graph = new Difference(added, removed).applyTo(graph);
                expected.removeAll(triples(removed));
                expected.addAll(triples(added));
                assertSame(graph, expected);
                assertThat(graph instanceof ChangedGraph changed ? changed.root() : graph).as("no chain").isSameAs(root);

                for (var other : new Graph[] {before, root, packed(graph(20)), Difference.newGraph()}) {
                    var difference = Difference.between(other, graph);
                    assertThat(triples(difference.added())).isEqualTo(without(expected, triples(other)));
                    assertThat(triples(difference.removed())).isEqualTo(without(triples(other), expected));
                    assertThat(Difference.size(other, graph)).isEqualTo(difference.size());
                    assertSame(difference.applyTo(other), expected);
                }
            }
        }
    }

    private void assertSame(Graph graph, Set<Triple> expected) {
        assertThat(graph.size()).isEqualTo(expected.size());
        assertThat(graph.find().toList()).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(graph.stream().parallel().toList()).containsExactlyInAnyOrderElementsOf(expected);
        var wanted = triple();
        assertThat(graph.contains(wanted)).isEqualTo(expected.contains(wanted));
        var bySubject = expected.stream().filter(triple -> triple.getSubject().equals(wanted.getSubject())).toList();
        assertThat(graph.find(wanted.getSubject(), Node.ANY, Node.ANY).toList()).containsExactlyInAnyOrderElementsOf(bySubject);
        assertThat(graph.contains(wanted.getSubject(), Node.ANY, Node.ANY)).isEqualTo(!bySubject.isEmpty());
    }

    private static Set<Triple> without(Set<Triple> triples, Set<Triple> others) {
        return triples.stream().filter(triple -> !others.contains(triple)).collect(Collectors.toSet());
    }
}
