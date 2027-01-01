package io.github.arnebdt.cimnemom.core.store;

import static io.github.arnebdt.cimnemom.core.store.Graphs.graph;
import static io.github.arnebdt.cimnemom.core.store.Graphs.triples;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.junit.jupiter.api.Test;

class MergeTest {

    private static final Instant NOON = Instant.parse("2027-01-01T12:00:00Z");
    private static final String GRID = """
            :line a :Line ; :name "L1" ; :r 10.0 ; :end :a, :b .
            :load a :Load ; :p 0.8 .
            :limits a :Limits ; :value [ :kind :high ; :at 110 ], [ :kind :low ; :at 90 ] .
            """;

    private final Map<UUID, Graph> graphs = new HashMap<>();

    private Entries always(String turtle) {
        var id = UUID.randomUUID();
        graphs.put(id, graph(turtle));
        return Entries.of(List.of(new Entry("p", Instant.MIN, Instant.MAX, id)));
    }

    private Merge merge(Entries base, Entries now, Entries mine, Map<Conflict, Boolean> decisions) {
        var merge = Merge.of(base, now, mine, graphs::get, decisions);
        merge.versions().forEach(version -> graphs.put(version.id(), version.graph()));
        return merge;
    }

    private Merge merge(String base, String now, String mine) {
        return merge(always(base), always(now), always(mine), Map.of());
    }

    private void assertResult(Merge merge, String expected) {
        var found = merge.entries().of("p");
        assertThat(found).hasSize(1);
        assertThat(graphs.get(found.getFirst().version()).isIsomorphicWith(graph(expected))).as(triples(graphs.get(found.getFirst().version())).toString()).isTrue();
    }

    @Test
    void joinsChangesOfDifferentProperties() {
        var merge = merge(GRID, GRID.replace("10.0", "11.0"), GRID.replace("L1", "L2").replace("0.8", "0.9") + ":new a :Load .");
        assertThat(merge.conflicts()).isEmpty();
        assertResult(merge, GRID.replace("10.0", "11.0").replace("L1", "L2").replace("0.8", "0.9") + ":new a :Load .");
        assertThat(merge.versions()).hasSize(1);
    }

    /** Scenario 3: two people write the same value in two forms. */
    @Test
    void equalValuesAreNoConflict() {
        var ada = always(GRID.replace("0.8", "0.9"));
        var merge = merge(always(GRID), ada, always(GRID.replace("0.8", "0.90").replace("10.0", "10.00")), Map.of());
        assertThat(merge.conflicts()).isEmpty();
        assertThat(merge.entries()).as("the saved version stays").isEqualTo(ada);
        assertThat(merge.versions()).isEmpty();
    }

    /** A "float" in Java has only 7 digits. The result must not depend on the changes of other people. */
    @Test
    void aSmallDifferenceOfANumberIsAChange() {
        var typed = GRID.replace("10.0", "\"-4.20678\"^^<http://www.w3.org/2001/XMLSchema#float>");
        var mine = typed.replace("-4.20678", "-4.2067801");
        assertResult(merge(typed, typed.replace("0.8", "0.7"), mine), mine.replace("0.8", "0.7"));
        assertThat(merge(typed, typed.replace("-4.20678", "-4.206780"), typed.replace("-4.20678", "INF")).conflicts()).isEmpty();
    }

    @Test
    void aBlankNodeWithTwoOwnersStays() {
        var merge = merge(":a :p _:b . :c :q _:b . _:b :v [ :w 1 ] . :d :n 1 .", ":a :p _:b . :c :q _:b . _:b :v [ :w 1 ] . :d :n 2 .", ":c :q _:b . _:b :v [ :w 1 ] . :d :n 1 .");
        assertThat(merge.conflicts()).isEmpty();
        assertResult(merge, ":c :q _:b . _:b :v [ :w 1 ] . :d :n 2 .");
    }

    @Test
    void differentValuesAreAConflict() {
        var base = always(GRID);
        var ada = always(GRID.replace("10.0", "2.5"));
        var ben = always(GRID.replace("10.0", "3.5").replace("L1", "L2"));
        var open = merge(base, ada, ben, Map.of());
        assertThat(open.conflicts()).hasSize(1);
        var conflict = open.conflicts().getFirst();
        assertThat(conflict.predicate()).hasToString("urn:r");
        assertThat(List.of(conflict.base(), conflict.now(), conflict.mine())).isEqualTo(List.of(triples(graph(":line :r 10.0")), triples(graph(":line :r 2.5")), triples(graph(":line :r 3.5"))));
        assertResult(open, GRID.replace("10.0", "2.5").replace("L1", "L2"));

        var isMine = merge(base, ada, ben, Map.of(conflict, true));
        assertThat(isMine.conflicts()).isEmpty();
        assertResult(isMine, GRID.replace("10.0", "3.5").replace("L1", "L2"));
        var isNow = merge(base, ada, ben, Map.of(conflict, false));
        assertThat(isNow.conflicts()).isEmpty();
        assertResult(isNow, GRID.replace("10.0", "2.5").replace("L1", "L2"));

        var carl = always(GRID.replace("10.0", "4.5"));
        assertThat(merge(base, carl, ben, Map.of(conflict, true)).conflicts()).as("the decision was about a different value").hasSize(1);
    }

    @Test
    void aBlankNodeBelongsToItsObject() {
        var ada = always(GRID);
        var merge = merge(always(GRID), ada, always(GRID.replace("110", "110.0")), Map.of());
        assertThat(merge.entries()).as("only the names of the blank nodes and the form of a number are different").isEqualTo(ada);

        merge = merge(GRID, GRID.replace("L1", "L2"), GRID.replace("110", "120"));
        assertThat(merge.conflicts()).isEmpty();
        assertResult(merge, GRID.replace("L1", "L2").replace("110", "120"));

        merge = merge(GRID, GRID.replace("90", "80"), GRID.replace("110", "120"));
        assertThat(merge.conflicts()).singleElement().satisfies(conflict -> {
            assertThat(conflict.subject()).hasToString("urn:limits");
            assertThat(conflict.predicate()).hasToString("urn:value");
            assertThat(conflict.mine()).as("with the content of the blank nodes").hasSize(6);
        });
        assertResult(merge, GRID.replace("90", "80"));
        assertResult(merge(always(GRID), merge.entries(), always(GRID.replace("110", "120")), Map.of(merge.conflicts().getFirst(), true)), GRID.replace("90", "80"));
    }

    @Test
    void blankNodesCanReferToEachOther() {
        var circle = ":o :p _:a . _:a :next _:b ; :v 1 . _:b :next _:a ; :v 2 .";
        var ada = always(circle + " :x :y 1 .");
        assertThat(merge(always(circle), ada, always(circle), Map.of()).entries()).isEqualTo(ada);
        assertResult(merge(circle, circle + " :x :y 1 .", circle.replace(":v 2", ":v 3")), circle.replace(":v 2", ":v 3") + " :x :y 1 .");
    }

    @Test
    void deleteAgainstChangeIsAConflictOfTheObject() {
        var withoutLoad = GRID.replace(":load a :Load ; :p 0.8 .", "");
        for (var isDeletedInNow : List.of(true, false)) {
            var deleted = always(withoutLoad);
            var changed = always(GRID.replace("0.8", "0.9"));
            var base = always(GRID);
            var now = isDeletedInNow ? deleted : changed;
            var mine = isDeletedInNow ? changed : deleted;
            var merge = merge(base, now, mine, Map.of());
            assertThat(merge.entries()).isEqualTo(now);
            assertThat(merge.conflicts()).singleElement().satisfies(conflict -> {
                assertThat(conflict.predicate()).isNull();
                assertThat(conflict.base()).hasSize(2);
                assertThat(isDeletedInNow ? conflict.now() : conflict.mine()).isEmpty();
            });
            assertResult(merge(base, now, mine, Map.of(merge.conflicts().getFirst(), true)), isDeletedInNow ? GRID.replace("0.8", "0.9") : withoutLoad);
        }
        assertThat(merge(GRID, withoutLoad, withoutLoad).conflicts()).as("both deleted it").isEmpty();
        var merge = merge(GRID, GRID.replace("L1", "L2"), withoutLoad);
        assertThat(merge.conflicts()).isEmpty();
        assertResult(merge, withoutLoad.replace("L1", "L2"));
    }

    @Test
    void undoKeepsLaterChanges() {
        var start = always(GRID);
        var ada = always(GRID.replace("10.0", "11.0").replace("L1", "L2"));
        assertThat(merge(ada, ada, start, Map.of()).entries()).as("without later changes, the old version is back").isEqualTo(start);

        var ben = always(GRID.replace("10.0", "11.0").replace("L1", "L2").replace("0.8", "0.9"));
        var undone = merge(ada, ben, start, Map.of());
        assertThat(undone.conflicts()).isEmpty();
        assertResult(undone, GRID.replace("0.8", "0.9"));
        assertResult(merge(undone.entries(), undone.entries(), ben, Map.of()), GRID.replace("10.0", "11.0").replace("L1", "L2").replace("0.8", "0.9"));

        var carl = always(GRID.replace("10.0", "12.0").replace("L1", "L2"));
        var conflict = merge(ada, carl, start, Map.of());
        assertThat(conflict.conflicts()).hasSize(1);
        assertResult(conflict, GRID.replace("10.0", "12.0"));
    }

    @Test
    void mergesEachPeriod() {
        var day = always(GRID).of("p").getFirst();
        var base = Entries.of(List.of(day));
        var later = always(GRID.replace("10.0", "11.0")).of("p").getFirst();
        var earlier = always(GRID.replace("L1", "L2")).of("p").getFirst();
        var ada = base.with(later.during(NOON, Instant.MAX));
        var ben = base.with(earlier.during(Instant.MIN, NOON));
        var merge = merge(base, ada, ben, Map.of());
        assertThat(merge.versions()).as("the two changes are at different times").isEmpty();
        assertThat(merge.entries().of("p")).extracting(Entry::version).containsExactly(earlier.version(), later.version());

        merge = merge(base, ada, base.with(earlier), Map.of());
        assertThat(merge.entries().at(NOON.minusSeconds(1)).all().getFirst().version()).isEqualTo(earlier.version());
        assertThat(triples(graphs.get(merge.entries().at(NOON).all().getFirst().version())))
                .contains(graph(":line :name \"L2\"").find().next(), graph(":line :r 11.0").find().next());
    }

    @Test
    void partsComeAndGo() {
        var grid = always(GRID);
        assertThat(merge(Entries.NONE, Entries.NONE, grid, Map.of()).entries()).isEqualTo(grid);
        assertThat(merge(grid, grid, Entries.NONE, Map.of()).entries()).isEqualTo(Entries.NONE);
        assertThat(merge(grid, Entries.NONE, grid, Map.of()).entries()).isEqualTo(Entries.NONE);
        assertThat(merge(Entries.NONE, always(GRID), always(GRID), Map.of()).conflicts()).as("two people add the same content").isEmpty();
        var changed = always(GRID.replace("0.8", "0.9"));
        var merge = merge(grid, changed, Entries.NONE, Map.of());
        assertThat(merge.conflicts()).as("the deletion of a part deletes all its objects").singleElement().satisfies(conflict -> assertThat(conflict.subject()).hasToString("urn:load"));
        assertThat(merge(grid, changed, Entries.NONE, merge.conflicts().stream().collect(Collectors.toMap(conflict -> conflict, conflict -> true))).entries()).isEqualTo(Entries.NONE);
    }
}
