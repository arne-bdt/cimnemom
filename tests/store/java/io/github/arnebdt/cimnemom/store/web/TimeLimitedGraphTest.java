package io.github.arnebdt.cimnemom.store.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.store.query.JenaGraphTests;
import io.github.arnebdt.cimnemom.version.GraphState;
import java.time.Duration;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.QueryCancelledException;
import org.apache.jena.shared.ClosedException;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

// [utest->dsn~shacl-time-limit~1]
// [utest->dsn~graph-streams~1]
class TimeLimitedGraphTest {

    private static Graph limited(Graph graph) {
        return new TimeLimitedGraph(graph, Duration.ofHours(1));
    }

    @TestFactory
    Stream<DynamicTest> timeLimitedGraph() {
        return JenaGraphTests.ofReadOnly(TimeLimitedGraphTest::limited);
    }

    @TestFactory
    Stream<DynamicTest> timeLimitedGraphByStreams() {
        return JenaGraphTests.ofReadOnly(graph -> JenaGraphTests.byStreams(limited(graph)));
    }

    /** The inner graph gives an error if the stream comes from an iterator. */
    @Test
    void usesTheStreamOfTheInnerGraph() {
        var name = NodeFactory.createURI("urn:a");
        var content = GraphState.newGraph();
        content.add(Triple.create(name, name, name));
        assertThat(limited(JenaGraphTests.onlyStreams(content)).stream()).containsExactly(Triple.create(name, name, name));
        assertThat(limited(JenaGraphTests.onlyStreams(content)).stream(name, null, null)).hasSize(1);
    }

    @Test
    void stopsASearchAndAStreamAfterTheLimit() throws InterruptedException {
        var name = NodeFactory.createURI("urn:a");
        var content = GraphState.newGraph();
        content.add(Triple.create(name, name, name));
        var graph = new TimeLimitedGraph(content, Duration.ofMillis(200));
        // The search and the streams start before the end of the time.
        var found = graph.find();
        var stream = graph.stream();
        var parallel = graph.stream(Node.ANY, Node.ANY, name).parallel();
        Thread.sleep(250);
        assertThatThrownBy(found::next).isInstanceOf(QueryCancelledException.class);
        assertThatThrownBy(stream::toList).isInstanceOf(QueryCancelledException.class);
        assertThatThrownBy(parallel::toList).isInstanceOf(QueryCancelledException.class);
        assertThatThrownBy(graph::find).isInstanceOf(QueryCancelledException.class);
        assertThatThrownBy(graph::stream).isInstanceOf(QueryCancelledException.class);
        assertThatThrownBy(() -> graph.contains(name, name, name)).isInstanceOf(QueryCancelledException.class);
        assertThat(graph.size()).isOne();
        graph.close();
        assertThatThrownBy(graph::stream).isInstanceOf(ClosedException.class);
    }
}
