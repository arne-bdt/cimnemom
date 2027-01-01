package io.github.arnebdt.cimnemom.version;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.version.Changes.Created;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;

// [utest->dsn~created-graphs~1]
class CreatedGraphsTest {

    private static final Node P = NodeFactory.createURI("urn:p");

    private static Node name(int hour) {
        return NodeFactory.createURI("urn:created:SSH:a:20260101T" + (10 + hour) + "0000Z");
    }

    private static Triple triple(int number, String value) {
        return Triple.create(NodeFactory.createURI("urn:s" + number), P, NodeFactory.createLiteralString(value));
    }

    private static Set<Triple> content(int triples, String value) {
        var result = new HashSet<Triple>();
        for (int i = 0; i < triples; i++) {
            result.add(triple(i, i == 0 ? value : "x"));
        }
        return result;
    }

    private static GraphChange change(Set<Triple> additions, Set<Triple> deletions) {
        return new GraphChange(additions, deletions);
    }

    private static byte[] write(Changes changes) {
        var out = new ByteArrayOutputStream();
        Blobs.writeChanges(changes, out);
        return out.toByteArray();
    }

    private static Changes sent(Changes changes) {
        return Blobs.readFinalChanges(new ByteArrayInputStream(write(changes)));
    }

    private static Changes hours(int triples) {
        var last = GraphState.newGraph();
        content(triples, "last").forEach(last::add);
        var changes = new Changes();
        changes.create(name(2), last, new Created(null, change(content(triples, "last"), Set.of())));
        for (int hour = 0; hour < 2; hour++) {
            var step = change(Set.of(triple(0, "" + hour)), Set.of(triple(0, "last")));
            changes.create(name(hour), ChangedGraph.of(last, step), new Created(name(2), step));
        }
        return changes;
    }

    @Test
    void theStoreMakesTheContentsFromTheDifferences() {
        var changes = hours(2000);
        // Each test of the changes sees all statements.
        assertThat(changes.graphs().get(name(0)).additions()).isEqualTo(content(2000, "0"));
        assertThat(changes.additions()).isEqualTo(6000);
        assertThat(write(changes).length).isLessThan(20_000);
        var received = sent(changes);
        assertThat(received.newGraphs()).containsExactlyInAnyOrder(name(0), name(1), name(2));
        assertThat(received.graphs()).isEqualTo(changes.graphs());
        var state = DatasetState.EMPTY.with(received);
        var base = state.state(name(2)).content();
        assertThat(base.isComplete()).isTrue();
        for (int hour = 0; hour < 2; hour++) {
            assertThat(state.state(name(hour)).content().root()).isSameAs(base);
            assertThat(state.state(name(hour)).content().added()).containsExactly(triple(0, "" + hour));
            assertThat(state.graph(name(hour)).find().toSet()).isEqualTo(content(2000, "" + hour));
        }
        // An equal graph exists, thus the memory does not contain it two times.
        assertThat(DatasetState.EMPTY.with(sent(hours(2000))).state(name(2)).content()).isSameAs(base);
        // A similar graph is not sufficient.
        var other = new Changes();
        var graph = GraphState.newGraph();
        content(2000, "other").forEach(graph::add);
        other.create(name(2), graph, new Created(null, change(content(2000, "other"), Set.of())));
        var step = change(Set.of(), Set.of(triple(1, "x")));
        other.create(name(1), ChangedGraph.of(graph, step), new Created(name(2), step));
        assertThat(DatasetState.EMPTY.with(sent(other)).state(name(2)).content()).matches(GraphContent::isComplete).isNotSameAs(base);
    }

    @Test
    void aGraphThatNobodyUsesAsABaseCanUseASimilarOne() {
        var base = DatasetState.EMPTY.with(sent(hours(3000))).state(name(2)).content();
        var graph = GraphState.newGraph();
        content(3000, "single").forEach(graph::add);
        var changes = new Changes();
        changes.create(name(5), graph, new Created(null, change(content(3000, "single"), Set.of())));
        var content = DatasetState.EMPTY.with(sent(changes)).state(name(5)).content();
        assertThat(content.root()).isSameAs(base);
        assertThat(content.view().find().toSet()).isEqualTo(content(3000, "single"));
    }

    @Test
    void usualChangesKeepTheOldFormat() {
        var changes = new Changes();
        changes.in(name(0)).add(triple(1, "a"));
        assertThat(ByteBuffer.wrap(write(changes)).getInt()).isEqualTo(0x434e4331);
        assertThat(sent(changes).newGraphs()).isEmpty();
        assertThat(ByteBuffer.wrap(write(hours(10))).getInt()).isEqualTo(0x434e4332);
        // A graph that somebody changed after its creation is a usual change with all statements.
        var changed = hours(10);
        changed.graphs().put(name(2), change(content(10, "new"), Set.of()));
        var received = sent(changed);
        assertThat(received.newGraphs()).isEmpty();
        assertThat(received.graphs()).isEqualTo(changed.graphs());
    }

    private static void assertRejected(Map<Node, Created> created, String message) {
        assertThatThrownBy(() -> new Changes().createAll(created, Map.of())).isInstanceOfSatisfying(VersionException.class,
                e -> assertThat(e.code()).isEqualTo(VersionException.Code.INVALID)).hasMessageContaining(message);
    }

    @Test
    void rejectsGraphsThatDoNotAgreeWithTheirBase() {
        var complete = new Created(null, change(content(5, "a"), Set.of()));
        var empty = change(Set.of(), Set.of());
        assertRejected(Map.of(name(0), new Created(name(1), empty)), "same request");
        assertRejected(Map.of(name(0), new Created(name(0), empty)), "same request");
        assertRejected(Map.of(name(0), new Created(name(1), empty), name(1), new Created(name(2), empty), name(2), complete), "same request");
        assertRejected(Map.of(name(0), new Created(name(1), change(Set.of(), Set.of(triple(9, "x")))), name(1), complete), "do not agree");
        assertRejected(Map.of(name(0), new Created(name(1), change(Set.of(triple(1, "x")), Set.of())), name(1), complete), "do not agree");
        assertRejected(Map.of(name(0), new Created(name(1), change(Set.of(), content(5, "a"))), name(1), complete), "no statements");
        assertRejected(Map.of(name(0), new Created(null, empty)), "no statements");
        var bytes = write(hours(10));
        for (int length : new int[] {5, 60, bytes.length - 1}) {
            assertThatThrownBy(() -> Blobs.readFinalChanges(new ByteArrayInputStream(bytes, 0, length))).isInstanceOf(VersionException.class);
        }
        assertThatThrownBy(() -> Blobs.readChanges(new ByteArrayInputStream(bytes))).isInstanceOf(VersionException.class);
    }

    @Test
    void anEqualGraphUsesTheContentOfItsBase() {
        var none = change(Set.of(), Set.of());
        var changes = new Changes();
        changes.createAll(Map.of(name(0), new Created(name(1), none), name(1), new Created(null, change(content(5, "a"), Set.of()))), Map.of());
        var state = DatasetState.EMPTY.with(changes);
        assertThat(state.state(name(0)).content()).isSameAs(state.state(name(1)).content());
    }
}
