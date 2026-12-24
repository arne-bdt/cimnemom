package io.github.arnebdt.cimnemom.version;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;

class GraphStateTest {

    private static final Node G = NodeFactory.createURI("http://example.org/graph");

    // [utest->dsn~immutable-states~1]
    @Test
    void manyDifferencesGiveTheSameContentAsOneCopy() {
        var random = new java.util.Random(7);
        var expected = new java.util.HashSet<Triple>();
        var state = GraphState.EMPTY;
        for (int round = 0; round < 60; round++) {
            var change = new GraphChange();
            for (int i = 0; i < 1000; i++) {
                var triple = Triple.create(NodeFactory.createURI("urn:s" + random.nextInt(8000)), G, G);
                if (random.nextBoolean()) {
                    change.add(triple);
                } else {
                    change.delete(triple);
                }
            }
            var previous = state;
            state = state.apply(change.effectiveOn(state.view()));
            expected.addAll(change.additions());
            expected.removeAll(change.deletions());
            assertThat(state.view().stream().toList()).hasSameSizeAs(expected).allMatch(expected::contains);
            assertThat(state.size()).isEqualTo(expected.size());
            var difference = previous.changesTo(state);
            assertThat(difference).isEqualTo(change.effectiveOn(previous.view()));
        }
    }
}
