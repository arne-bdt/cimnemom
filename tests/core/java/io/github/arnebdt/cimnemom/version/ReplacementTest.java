package io.github.arnebdt.cimnemom.version;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.Blobs;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;

// [utest->dsn~replaced-graphs~1]
class ReplacementTest {

    private static final Node NAME = NodeFactory.createURI("urn:replaced");
    private static final int SIZE = 2000;

    private static Triple triple(int subject, String value) {
        return Triple.create(NodeFactory.createURI("urn:s" + subject), NodeFactory.createURI("urn:p"), NodeFactory.createLiteralString(value));
    }

    /** Half of the triples is equal in all versions. */
    private static Set<Triple> triples(String version) {
        var triples = new HashSet<Triple>();
        for (int i = 0; i < SIZE; i++) {
            triples.add(triple(i, i % 2 == 0 ? "same" : version + i));
        }
        return triples;
    }

    private static DatasetState state(Set<Triple> triples) {
        var changes = new Changes();
        triples.forEach(changes.in(NAME)::add);
        return DatasetState.EMPTY.with(changes);
    }

    private static Set<Triple> read(DatasetState state) {
        return new HashSet<>(state.graph(NAME).find().toList());
    }

    @Test
    void theDifferenceOfTwoLargeGraphsKeepsNoTriples() {
        var before = state(triples("a"));
        var after = state(triples("b"));
        var changes = before.changesTo(after);
        var change = changes.graphs().get(NAME);
        var replacement = change.replacement().orElseThrow();
        assertThat(changes.replacements()).containsOnlyKeys(NAME);
        assertThat(change.additions()).hasSize(SIZE / 2).allMatch(triples("b")::contains).noneMatch(triples("a")::contains);
        assertThat(change.deletions()).hasSize(SIZE / 2).allMatch(triples("a")::contains);
        assertThat(change.additions().contains(triple(1, "b1"))).isTrue();
        assertThat(change.additions().contains(triple(0, "same"))).isFalse();
        assertThat(replacement.added().view().contains(Node.ANY, Node.ANY, NodeFactory.createLiteralString("same"))).isFalse();
        assertThat(replacement.added().view().contains(NodeFactory.createURI("urn:s1"), Node.ANY, Node.ANY)).isTrue();
        assertThat(replacement.added().view().isEmpty()).isFalse();
        assertThat(replacement.differences()).containsExactly(replacement.added(), replacement.deleted());
        assertThatThrownBy(() -> change.additions().add(triple(0, "x"))).isInstanceOf(UnsupportedOperationException.class);

        // The state after the change is the second content itself.
        var applied = before.apply(before.effective(changes));
        assertThat(applied.state(NAME).content()).isSameAs(after.state(NAME).content());
        assertThat(before.changesTo(applied).graphs().get(NAME)).isSameAs(change);
        var back = applied.changesTo(before);
        assertThat(back.graphs().get(NAME)).isEqualTo(new GraphChange(change.deletions(), change.additions()));
        assertThat(back.graphs().get(NAME).replacement()).isPresent();
        assertThat(applied.with(back).state(NAME).content()).isSameAs(before.state(NAME).content());
        assertThat(applied.changesTo(after).isEmpty()).isTrue();
    }

    /** A different start needs the usual calculation. */
    @Test
    void aReplacementAppliesToADifferentGraphAsAUsualChange() {
        var change = state(triples("a")).changesTo(state(triples("b")));
        var other = triples("a");
        other.add(triple(-1, "own"));
        var expected = triples("b");
        expected.add(triple(-1, "own"));
        assertThat(read(state(other).with(change))).isEqualTo(expected);
        assertThat(state(triples("b")).effective(change).isEmpty()).isTrue();
    }

    @Test
    void equalGraphsAndGraphsWithoutCommonTriples() {
        assertThat(state(triples("a")).changesTo(state(triples("a"))).isEmpty()).isTrue();
        var before = state(triples("a"));
        var deleted = before.changesTo(DatasetState.EMPTY);
        var replacement = deleted.replacements().get(NAME);
        assertThat(replacement.deleted()).isSameAs(before.state(NAME).content());
        assertThat(replacement.differences()).containsExactly(replacement.deleted());
        assertThat(replacement.added().view().isEmpty()).isTrue();
        assertThat(before.with(deleted).contains(NAME)).isFalse();
    }

    @Test
    void onlyALargeNewContentIsAReplacement() {
        var before = state(triples("a"));
        var changes = new Changes();
        before.changesTo(state(triples("b"))).graphs().get(NAME).deletions().forEach(changes.in(NAME)::delete);
        triples("b").stream().filter(triple -> !read(before).contains(triple)).forEach(changes.in(NAME)::add);
        var after = before.with(changes);
        assertThat(after.replacements(before, changes, SIZE + 1)).isEmpty();
        var found = after.replacements(before, changes, 1000);
        assertThat(found.get(NAME).change()).isEqualTo(changes.graphs().get(NAME));
        assertThat(before.changesTo(after).graphs().get(NAME)).isSameAs(found.get(NAME).change());

        // A small change of the same graph keeps the base.
        var small = new Changes();
        small.in(NAME).add(triple(-1, "one"));
        assertThat(before.with(small).replacements(before, small, 1)).isEmpty();
    }

    /** The receiver of a reference finds the two graphs itself. */
    @Test
    void aReferenceContainsOnlyTheNumbers() {
        var before = state(triples("a"));
        var after = state(triples("b"));
        var changes = before.changesTo(after);
        changes.referToReplacements(SIZE + 1);
        assertThat(changes.hasReferences()).isFalse();
        changes.referToReplacements(SIZE);
        assertThat(changes.isReplacementReference(NAME)).isTrue();
        var bytes = write(changes);
        assertThat(bytes).hasSizeLessThan(60);

        var reads = new int[1];
        Supplier<Graph> source = () -> {
            reads[0]++;
            return before.graph(NAME);
        };
        var received = Blobs.readChanges(new ByteArrayInputStream(bytes), new Blobs.References<Supplier<Graph>>() {
            @Override
            public Supplier<Graph> find(Node name, int statements) {
                throw new IllegalStateException("The graph is not new.");
            }

            @Override
            public void replace(Changes target, Node name, int deletions, int additions) {
                target.refer(name, deletions, additions, source, () -> after.graph(NAME));
            }
        });
        assertThat(received.graphs().get(NAME).size()).isEqualTo(SIZE);
        assertThat(write(received)).isEqualTo(bytes);
        assertThat(reads[0]).isZero();
        assertThat(received.graphs().get(NAME)).isEqualTo(changes.graphs().get(NAME));
        assertThat(reads[0]).isPositive();
        // A later change of the graph is a usual change.
        received.graphs().put(NAME, new GraphChange(Set.of(triple(1, "x")), Set.of()));
        assertThat(received.hasReferences()).isFalse();

        assertThatThrownBy(() -> Blobs.readChanges(new ByteArrayInputStream(bytes))).hasMessageContaining("Only the merge of a service");
        assertThatThrownBy(() -> Blobs.readFinalChanges(new ByteArrayInputStream(bytes), (name, statements) -> null)).isInstanceOf(VersionException.class)
                .hasMessageContaining("does not support a reference to the change");
    }

    private static byte[] write(Changes changes) {
        var out = new ByteArrayOutputStream();
        Blobs.writeChanges(changes, out);
        return out.toByteArray();
    }
}
