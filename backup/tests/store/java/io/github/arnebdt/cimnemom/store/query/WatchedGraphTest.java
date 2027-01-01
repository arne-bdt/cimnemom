package io.github.arnebdt.cimnemom.store.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

// [utest->dsn~shacl-time-limit~2]
// [utest->dsn~graph-streams~1]
class WatchedGraphTest {

    private static Graph limited(Graph graph) {
        return new WatchedGraph(graph);
    }

    @TestFactory
    Stream<DynamicTest> watchedGraph() {
        return JenaGraphTests.ofReadOnly(WatchedGraphTest::limited);
    }

    @TestFactory
    Stream<DynamicTest> watchedGraphByStreams() {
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
    void stopsASearchAndAStreamAfterTheLimit() {
        var name = NodeFactory.createURI("urn:a");
        var content = GraphState.newGraph();
        content.add(Triple.create(name, name, name));
        try (var watch = new QueryWatch(Runtime.getRuntime().maxMemory(), Duration.ofSeconds(10))) {
            assertThatThrownBy(() -> watch.run(Duration.ofMillis(200), () -> {
                var graph = new WatchedGraph(content);
                // The search and the streams start before the end of the time.
                var found = graph.find();
                var stream = graph.stream();
                var parallel = graph.stream(Node.ANY, Node.ANY, name).parallel();
                assertThatThrownBy(() -> Thread.sleep(5000)).isInstanceOf(InterruptedException.class);
                assertThatThrownBy(found::next).isInstanceOf(QueryCancelledException.class);
                assertThatThrownBy(stream::toList).isInstanceOf(QueryCancelledException.class);
                assertThatThrownBy(parallel::toList).isInstanceOf(QueryCancelledException.class);
                assertThatThrownBy(graph::find).isInstanceOf(QueryCancelledException.class);
                assertThatThrownBy(graph::stream).isInstanceOf(QueryCancelledException.class);
                assertThatThrownBy(() -> graph.contains(name, name, name)).isInstanceOf(QueryCancelledException.class);
                assertThat(graph.size()).isOne();
                graph.close();
                assertThatThrownBy(graph::stream).isInstanceOf(ClosedException.class);
                return null;
            })).isInstanceOf(QueryCancelledException.class);
        }
        // The thread can continue with different work.
        assertThat(Thread.currentThread().isInterrupted()).isFalse();
    }
}
