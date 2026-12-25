package io.github.arnebdt.cimnemom.version;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;

class GraphStateTest {

    private static final Node G = NodeFactory.createURI("http://example.org/graph");

    // [utest->dsn~immutable-states~3]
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
            state = state.apply("g", change.effectiveOn(state.view()), new NodePool());
            expected.addAll(change.additions());
            expected.removeAll(change.deletions());
            assertThat(state.view().stream().toList()).hasSameSizeAs(expected).allMatch(expected::contains);
            assertThat(state.size()).isEqualTo(expected.size());
            var difference = previous.changesTo(state);
            assertThat(difference).isEqualTo(change.effectiveOn(previous.view()));
        }
    }

    /** A model with a name and a value for each device. Only the values are different for each hour. */
    private static Graph model(String name, int devices, int hour) {
        var graph = GraphState.newGraph();
        for (int i = 0; i < devices; i++) {
            var device = NodeFactory.createURI("urn:" + name + i);
            graph.add(device, NodeFactory.createURI("urn:type"), NodeFactory.createURI("urn:Device"));
            graph.add(device, NodeFactory.createURI("urn:name"), NodeFactory.createLiteralString(name + i));
            graph.add(device, NodeFactory.createURI("urn:in"), NodeFactory.createURI("urn:Station" + i % 7));
            graph.add(device, NodeFactory.createURI("urn:label"), NodeFactory.createLiteralString("Device " + i));
            if (i % 2 == 0) {
                graph.add(device, NodeFactory.createURI("urn:value"), NodeFactory.createLiteralString(hour + "." + i));
            }
        }
        return graph;
    }

    private static GraphState imported(String series, Graph graph) {
        var change = new GraphChange();
        graph.find().forEachRemaining(change::add);
        return GraphState.EMPTY.apply(series, change, new NodePool());
    }

    // [utest->dsn~similar-graphs~2]
    @Test
    void similarGraphsShareOneBase() {
        var first = imported("a", model("a", 1000, 0));
        for (int hour = 1; hour < 24; hour++) {
            var expected = model("a", 1000, hour);
            var next = hour % 2 == 0 ? imported("a", expected) : GraphState.of(GraphContent.of(NodeFactory.createURI("a"), model("a", 1000, hour).find().toSet()));
            assertThat(next.sharesBaseWith(first)).isTrue();
            assertThat(next.view().isIsomorphicWith(expected)).isTrue();
            assertThat(next.size()).isEqualTo(expected.size());
        }
        // A change of one version has no effect on the versions with the same base.
        var change = new GraphChange();
        first.view().find(null, NodeFactory.createURI("urn:name"), null).forEachRemaining(change::delete);
        assertThat(imported("a", model("a", 1000, 0)).apply("a", change, new NodePool()).size()).isEqualTo(3500);
        assertThat(first.view().isIsomorphicWith(model("a", 1000, 0))).isTrue();
    }

    // [utest->dsn~content-base~1]
    @Test
    void aContentIsTheSameFromItsDifferences() {
        imported("d", model("d", 1000, 0));
        var content = imported("d", model("d", 1000, 1)).content();
        assertThat(content.isComplete()).isFalse();
        assertThat(content.added()).hasSize(500);
        var again = GraphContent.relative(content.root(), content.added(), content.removed());
        assertThat(again.view().isIsomorphicWith(model("d", 1000, 1))).isTrue();
        assertThat(again.size()).isEqualTo(4500);
        assertThat(GraphContent.relative(content.root(), List.of(), List.of())).isSameAs(content.root());
        var database = new Object();
        content.setId(database, 7L);
        assertThat(content.id(database)).isEqualTo(7L);
        assertThat(content.id(new Object())).isNull();
    }

    // [utest->dsn~similar-graphs~2]
    @Test
    void differentGraphsDoNotShareABase() {
        var one = imported("b", model("b", 1000, 0));
        assertThat(imported("c", model("c", 1000, 0)).sharesBaseWith(one)).isFalse();
        // Most triples of the larger graph are not in the smaller graph.
        assertThat(imported("b", model("b", 3000, 0)).sharesBaseWith(one)).isFalse();
    }

    // [utest->dsn~node-pool~2]
    @Test
    void equalNodesBecomeOneObject() {
        var pool = new NodePool();
        var one = pool.share(Triple.create(NodeFactory.createURI("urn:a"), NodeFactory.createURI("urn:p"), NodeFactory.createURI("urn:b")));
        var other = pool.share(Triple.create(NodeFactory.createURI("urn:b"), NodeFactory.createURI("urn:p"), NodeFactory.createLiteralString("x")));
        assertThat(other.getSubject()).isSameAs(one.getObject());
        assertThat(other.getPredicate()).isSameAs(one.getPredicate());
        assertThat(other).isEqualTo(Triple.create(one.getObject(), one.getPredicate(), NodeFactory.createLiteralString("x")));
    }
}
