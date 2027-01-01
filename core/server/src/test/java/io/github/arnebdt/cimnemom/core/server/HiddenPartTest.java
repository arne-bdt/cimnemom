package io.github.arnebdt.cimnemom.core.server;

import static io.github.arnebdt.cimnemom.core.server.TestSystem.DAY;
import static io.github.arnebdt.cimnemom.core.server.TestSystem.graph;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.api.Part;
import io.github.arnebdt.cimnemom.core.grid.Problem;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.NoSuchElementException;
import org.apache.jena.graph.NodeFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The filter for permissions, before the login of part B sets real permissions. For Ben, the part "SECRET" does not exist. */
class HiddenPartTest {

    private static final Part OPEN = new Part("a", "EQ");
    private static final Part SECRET = new Part("a", "SECRET");

    @Test
    void hiddenDataIsTheSameAsAbsentData(@TempDir Path folder) throws Exception {
        try (var test = TestSystem.start(folder, Duration.ofHours(1), Duration.ofSeconds(10), (who, right, part) -> !who.equals("Ben") || !part.equals(SECRET))) {
            var ada = test.system().grids("Ada");
            var ben = test.system().grids("Ben");
            var start = test.newStudy("Ada");
            start.replace(OPEN, DAY, graph("one"));
            start.replace(SECRET, DAY, graph("secret"));
            start.save("The secret", null);
            var ref = start.study().ref();
            var hidden = ada.change(ref);
            hidden.replace(SECRET, DAY, graph("new secret"));
            var change = hidden.save("Only the secret", null);

            var seen = ben.open(ref);
            assertThat(seen.entries()).extracting(entry -> entry.part()).containsExactly(OPEN);
            assertThat(seen.history()).hasSize(1).allSatisfy(line -> {
                assertThat(line.text()).isEmpty();
                assertThat(line.parts()).containsExactly(OPEN);
            });
            assertThat(ben.open(seen.ref()).entries()).isEqualTo(seen.entries());
            assertThatThrownBy(() -> ben.open(new GridRef("earlier:" + change.id()))).isInstanceOf(NoSuchElementException.class);
            assertThatThrownBy(() -> ben.change(ref).undo(change.id())).isInstanceOf(NoSuchElementException.class);
            assertThat(seen.lastChange(NodeFactory.createURI("urn:x"), NodeFactory.createURI("urn:name"))).isEmpty();

            // Ben cannot write into the hidden part, and his own save keeps it.
            var correct = ben.change(ref);
            assertThatThrownBy(() -> correct.replace(SECRET, DAY, graph("mine"))).isInstanceOfSatisfying(Problem.class, e -> assertThat(e.code()).isEqualTo("not-permitted"));
            assertThatThrownBy(() -> correct.set(SECRET, DAY, TestSystem.OBJECT, TestSystem.NAME, List.of(), null)).isInstanceOf(Problem.class).hasMessageContaining("not-permitted");
            correct.replace(OPEN, DAY, graph("two"));
            correct.save("Two", null);
            var all = ada.open(ref);
            assertThat(all.entries()).extracting(entry -> entry.part()).containsExactlyInAnyOrder(OPEN, SECRET);
            assertThat(List.of("two", "new secret")).allSatisfy(text -> assertThat(all.data().contains(null, null, null, NodeFactory.createLiteralString(text))).isTrue());
        }
    }
}
