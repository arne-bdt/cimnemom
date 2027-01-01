package io.github.arnebdt.cimnemom.core.server;

import static io.github.arnebdt.cimnemom.core.server.TestSystem.DAY;
import static io.github.arnebdt.cimnemom.core.server.TestSystem.NAME;
import static io.github.arnebdt.cimnemom.core.server.TestSystem.OBJECT;
import static io.github.arnebdt.cimnemom.core.server.TestSystem.PART;
import static io.github.arnebdt.cimnemom.core.server.TestSystem.graph;
import static io.github.arnebdt.cimnemom.core.server.TestSystem.hours;
import static io.github.arnebdt.cimnemom.core.server.TestSystem.node;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.core.api.Part;
import io.github.arnebdt.cimnemom.core.grid.GridDraft;
import io.github.arnebdt.cimnemom.core.grid.NotSaved;
import io.github.arnebdt.cimnemom.core.grid.Period;
import io.github.arnebdt.cimnemom.core.grid.Problem;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The rules of an unsaved change. */
class DraftTest {

    private static TestSystem test;

    @BeforeAll
    static void start(@TempDir Path folder) {
        test = TestSystem.start(folder);
    }

    @AfterAll
    static void stop() {
        test.close();
    }

    private static void set(GridDraft draft, Period period, String value, String old) {
        draft.set(PART, period, OBJECT, NAME, List.of(node(value)), old == null ? null : List.of(node(old)));
    }

    private static void assertNotSaved(GridDraft draft, Integer number, String reason) {
        assertThatThrownBy(() -> draft.save("x", number)).isInstanceOf(NotSaved.class).hasMessage(reason);
    }

    @Test
    void parallelEditsGiveOneValue() throws Exception {
        var ref = test.study();
        var draft = test.system().grids("Ada").change(ref);
        IntStream.range(0, 40).parallel().forEach(i -> set(draft, DAY, "value " + i, null));
        assertThat(test.values(draft.ref(), 5)).hasSize(1);
        draft.save("One value", null);
        assertThat(test.values(ref, 5)).hasSize(1);
    }

    /** The first edit cuts the version of the day. The second one applies to all versions in its period. */
    @Test
    void anEditAppliesToItsCompletePeriod() throws Exception {
        var ref = test.study();
        var draft = test.system().grids("Ada").change(ref);
        set(draft, hours(5, 6), "two", "one");
        set(draft, hours(3, 8), "three", null);
        draft.save("Three", null);
        assertThat(IntStream.of(2, 3, 5, 7, 8).mapToObj(hour -> test.values(ref, hour).getFirst())).containsExactly("one", "three", "three", "three", "one");
    }

    @Test
    void nobodySavesAnEditThatNoPreviewShowed() throws Exception {
        var draft = test.system().grids("Ada").change(test.study());
        assertNotSaved(draft, 1, "new-preview");
        set(draft, DAY, "two", "one");
        int seen = draft.preview().number();
        set(draft, DAY, "three", "two");
        assertNotSaved(draft, seen, "new-preview");
        assertThat(draft.save("Three", draft.preview().number()).text()).isEqualTo("Three");
    }

    @Test
    void anEditOfAnOldValueIsAConflict() throws Exception {
        var ref = test.study();
        var ofBen = test.system().grids("Ben").change(ref);
        var ofAda = test.system().grids("Ada").change(ref);
        set(ofAda, DAY, "two", "one");
        ofAda.save("Two", null);
        // The page of Ben still shows the first value.
        set(ofBen, DAY, "three", "one");
        var preview = ofBen.preview();
        assertThat(preview.conflicts()).hasSize(1);
        assertNotSaved(ofBen, preview.number(), "conflicts");
        assertThatThrownBy(() -> ofBen.decide(preview.number() - 1, 0, true)).isInstanceOf(Problem.class).hasMessageContaining("outdated-preview");
        ofBen.decide(ofBen.preview().number(), 0, true);
        ofBen.save("Three", ofBen.preview().number());
        assertThat(test.values(ref, 1)).containsExactly("three");
    }

    @Test
    void aPersonHasOneUnsavedChangeForEachStudy() throws Exception {
        var ref = test.study();
        var ada = test.system().grids("Ada");
        var draft = ada.change(ref);
        assertThat(ada.change(ref)).isSameAs(draft);
        assertThat(test.system().grids("Ben").change(ref)).isNotSameAs(draft);
        assertThatThrownBy(() -> ada.newChange(ref, UUID.randomUUID())).isInstanceOf(Problem.class).hasMessageContaining("unsaved-change");
        draft.close();
        assertThat(ada.newChange(ref, UUID.randomUUID())).isNotSameAs(draft);
    }

    @Test
    void theLastChangeIsTheOneWithTheValue() throws Exception {
        var ref = test.study();
        var ada = test.system().grids("Ada");
        var other = NodeFactory.createURI("urn:other");
        assertThat(ada.open(ref).lastChange(OBJECT, NAME)).as("the value is there since the object exists").isEmpty();
        var first = ada.change(ref);
        first.set(PART, DAY, OBJECT, other, List.of(node("x")), null);
        first.save("A new property", null);
        var second = ada.change(ref);
        second.replace(new Part("a", "SSH"), DAY, GraphFactory.createDefaultGraph());
        second.save("An other part", null);
        assertThat(ada.open(ref).at(DAY.from()).lastChange(OBJECT, other)).hasValueSatisfying(change -> assertThat(change.text()).isEqualTo("A new property"));
    }
}
