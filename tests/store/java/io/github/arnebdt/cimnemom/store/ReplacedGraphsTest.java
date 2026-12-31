package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.store.VersionStore.TemporaryLimits;
import io.github.arnebdt.cimnemom.store.log.UnsavedContents.Limits;
import io.github.arnebdt.cimnemom.text.PatchTexts;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The second calculation: new results replace the saved ones. */
// [utest->dsn~replaced-graphs~1]
class ReplacedGraphsTest extends UnsavedTestBase {

    /** The number of the statements that stay equal in each new calculation. */
    private static final int EQUAL = 300;
    /** All servers of this process share the graphs in memory. Thus each test needs its own values. */
    private static int test;

    @BeforeEach
    void next() {
        test++;
    }

    /** The results of one hour. A part of them is the same in each calculation. */
    private static Set<Triple> values(int hour, int calculation) {
        var triples = content(test * 10_000 + hour * 100 + calculation, STATEMENTS - EQUAL);
        for (int i = 0; i < EQUAL; i++) {
            triples.add(Triple.create(NodeFactory.createURI("urn:e" + i), NodeFactory.createURI("urn:v"), NodeFactory.createLiteralString("equal " + test)));
        }
        return triples;
    }

    /** The changes have the form that the NMM service sends: the differences from the present graph. */
    private static Commit calculate(VersionStore store, String branch, int hour, int calculation) {
        return store.commit(branch, null, INFO, state -> state.contains(name(hour)) ? sent(replace(state.graph(name(hour)), hour, calculation)) : result(name(hour), values(hour, calculation))).orElseThrow();
    }

    private static Changes replace(org.apache.jena.graph.Graph before, int hour, int calculation) {
        var after = values(hour, calculation);
        var changes = new Changes();
        var change = changes.in(name(hour));
        before.stream().filter(triple -> !after.contains(triple)).forEach(change::delete);
        after.stream().filter(triple -> !before.contains(triple)).forEach(change::add);
        return changes;
    }

    private static Changes sent(Changes changes) {
        var out = new ByteArrayOutputStream();
        Blobs.writeChanges(changes, out);
        return Blobs.readFinalChanges(new ByteArrayInputStream(out.toByteArray()));
    }

    /** A dataset with the saved results of two hours. */
    private static VersionStore saved(VersionStore store) {
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        calculate(store, branch, 0, 0);
        calculate(store, branch, 1, 0);
        store.merge("main", branch(branch), null, INFO);
        store.deleteBranch(branch, false, "Ada");
        return store;
    }

    private static void assertIsInFiles(VersionStore store, String branch, Node graph) {
        var commit = store.resolve(branch(branch));
        var changes = store.changes(commit.id()).replacements();
        assertThat(changes).containsKey(graph);
        assertThat(changes.get(graph).after().usesFile()).isTrue();
        assertThat(store.state(commit.id()).state(graph).content()).isSameAs(changes.get(graph).after());
    }

    private long orphans() {
        return count("count(*) FROM content c WHERE NOT EXISTS (SELECT 1 FROM delta WHERE additions = c.id OR deletions = c.id) "
                + "AND NOT EXISTS (SELECT 1 FROM snapshot WHERE content = c.id) AND NOT EXISTS (SELECT 1 FROM content r WHERE r.base = c.id)");
    }

    @Test
    void theSaveOfNewResultsWritesOnlyReferences() {
        var logs = server(LONG, Duration.ZERO);
        var store = saved(store(logs));
        assertThat(contents()).isEqualTo(2);
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        var step = calculate(store, branch, 0, 1);
        calculate(store, branch, 1, 1);
        // The new graph, the added and the deleted statements
        assertThat(contents()).isEqualTo(8);
        assertThat(unsaved()).isEqualTo(6);
        assertThat(logs.unsavedSize()).isEqualTo(count("sum(size) FROM unsaved_content"));
        assertIsInFiles(store, branch, name(1));
        assertThat(read(store, branch, 0)).isEqualTo(values(0, 1));
        assertThat(read(store, "main", 0)).isEqualTo(values(0, 0));
        assertThat(step.additions()).isEqualTo(STATEMENTS - EQUAL);
        assertThat(step.objects()).singleElement().satisfies(count -> assertThat(count.changed()).isEqualTo(STATEMENTS - EQUAL));

        var merged = store.merge("main", branch(branch), null, INFO).commit();
        assertThat(contents()).isEqualTo(8);
        assertThat(unsaved()).isZero();
        assertThat(logs.unsavedSize()).isZero();
        assertThat(merged.additions()).isEqualTo(2 * (STATEMENTS - EQUAL));
        assertThat(merged.deletions()).isEqualTo(2 * (STATEMENTS - EQUAL));
        store.deleteBranch(branch, false, "Ada");
        keep(logs);
        assertThat(orphans()).isZero();

        // A different server reads the same history.
        var other = store(server(LONG, Duration.ZERO));
        assertThat(read(other, "main", 0)).isEqualTo(values(0, 1));
        assertThat(new HashSet<>(other.state(merged.parents().getFirst()).graph(name(1)).find().toList())).isEqualTo(values(1, 0));
        for (var commit : List.of(merged.id(), step.id())) {
            var change = other.changes(commit).graphs().get(name(0));
            assertThat(change.additions()).hasSize(STATEMENTS - EQUAL).allMatch(values(0, 1)::contains);
            assertThat(change.deletions()).hasSize(STATEMENTS - EQUAL).allMatch(values(0, 0)::contains);
        }
    }

    /** A calculation, a new load and one more calculation in the same branch. The save has the change from the saved results to the last ones. */
    @Test
    void twoCalculationsInOneBranchMakeOneChange() {
        var logs = server(LONG, Duration.ZERO);
        var store = saved(store(logs));
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        calculate(store, branch, 0, 1);
        calculate(store, branch, 0, 2);
        var merged = store.merge("main", branch(branch), null, INFO).commit();
        assertThat(merged.additions()).isEqualTo(STATEMENTS - EQUAL);
        assertThat(orphans()).isZero();
        assertThat(unsaved()).isZero();
        var other = store(server(LONG, Duration.ZERO));
        assertThat(read(other, "main", 0)).isEqualTo(values(0, 2));
        assertThat(other.changes(merged.id()).graphs().get(name(0)).deletions()).allMatch(values(0, 0)::contains);

        // The same results again are no change.
        var again = store.createTemporaryBranch(Selector.DEFAULT);
        calculate(store, again, 0, 1);
        calculate(store, again, 0, 2);
        assertThat(store.attemptMerge("main", branch(again), null, List.of()).changes().isEmpty()).isTrue();
    }

    @Test
    void aDiscardAndAStopLeaveOnlyTheSavedResults() {
        var logs = server(LONG, Duration.ZERO);
        var store = saved(store(logs));
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        var first = calculate(store, branch, 0, 1);
        store.deleteSteps(branch, first.id(), first.id());
        keep(logs);
        assertThat(contents()).isEqualTo(2);
        assertThat(read(store, branch, 0)).isEqualTo(values(0, 0));
        calculate(store, branch, 0, 2);
        store.deleteBranch(branch, false, "Ada");
        keep(logs);
        assertThat(contents()).isEqualTo(2);
        assertThat(logs.unsavedSize()).isZero();
        assertThat(read(store, "main", 0)).isEqualTo(values(0, 0));
    }

    /** A revert uses the two contents again, also after a restart. */
    @Test
    void aRevertAndItsRevertWork() {
        var store = saved(store(server(LONG, Duration.ZERO)));
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        calculate(store, branch, 0, 1);
        var merged = store.merge("main", branch(branch), null, INFO).commit();
        for (var server : List.of(store, store(server(LONG, Duration.ZERO)))) {
            var reverted = server.revert("main", merged.id(), null, INFO, List.of()).orElseThrow();
            assertThat(read(server, "main", 0)).isEqualTo(values(0, 0));
            server.revert("main", reverted.id(), null, INFO, List.of());
            assertThat(read(server, "main", 0)).isEqualTo(values(0, 1));
        }
        assertThat(orphans()).isZero();
        assertThat(read(store(server(LONG, Duration.ZERO)), "main", 0)).isEqualTo(values(0, 1));
    }

    /** The revert of the first save deletes the graphs. Their contents stay, because the history needs them. */
    @Test
    void aRevertOfTheFirstSaveDeletesTheGraphs() {
        var store = saved(store(server(LONG, Duration.ZERO)));
        var first = store.resolve(Selector.DEFAULT);
        var reverted = store.revert("main", first.id(), null, INFO, List.of()).orElseThrow();
        assertThat(contents()).isEqualTo(2);
        assertThat(store.state(Selector.DEFAULT).contains(name(0))).isFalse();
        var other = store(server(LONG, Duration.ZERO));
        assertThat(other.state(Selector.DEFAULT).contains(name(0))).isFalse();
        assertThat(other.changes(reverted.id()).graphs().get(name(0)).deletions()).containsExactlyInAnyOrderElementsOf(values(0, 0));
        assertThat(new HashSet<>(other.state(first.id()).graph(name(1)).find().toList())).isEqualTo(values(1, 0));
    }

    /** Somebody else saved different results for the same hour. */
    @Test
    void theOtherSideCanChangeTheSameGraph() {
        var store = saved(store(server(LONG, Duration.ZERO)));
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        calculate(store, branch, 0, 1);
        calculate(store, branch, 1, 1);
        calculate(store, "main", 0, 2);
        assertThatThrownBy(() -> store.merge("main", branch(branch), null, INFO)).isInstanceOfSatisfying(VersionException.class, e -> {
            assertThat(e.code()).isEqualTo(VersionException.Code.MERGE_CONFLICT);
            assertThat(e.conflicts()).hasSize(STATEMENTS - EQUAL).allMatch(conflict -> conflict.graph().equals(name(0).getURI()));
        });
        assertThat(read(store, branch, 0)).isEqualTo(values(0, 1));

        // The change of a different graph is no conflict, and both sides can have the same results.
        var other = store.createTemporaryBranch(Selector.DEFAULT);
        calculate(store, other, 1, 3);
        calculate(store, other, 0, 4);
        calculate(store, "main", 0, 4);
        store.merge("main", branch(other), null, INFO);
        assertThat(read(store, "main", 0)).isEqualTo(values(0, 4));
        assertThat(read(store, "main", 1)).isEqualTo(values(1, 3));
        assertThat(read(store(server(LONG, Duration.ZERO)), "main", 1)).isEqualTo(values(1, 3));
    }

    /** A later edit of the results is a usual change. */
    @Test
    void anEditAfterACalculationIsAUsualChange() {
        var store = saved(store(server(LONG, Duration.ZERO)));
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        calculate(store, branch, 0, 1);
        var added = Triple.create(NodeFactory.createURI("urn:new"), NodeFactory.createURI("urn:v"), NodeFactory.createLiteralString("1"));
        store.commit(branch, null, INFO, state -> {
            var changes = new Changes();
            changes.in(name(0)).add(added);
            return changes;
        });
        var expected = values(0, 1);
        expected.add(added);
        store.merge("main", branch(branch), null, INFO);
        assertThat(read(store, "main", 0)).isEqualTo(expected);
        assertThat(read(store(server(LONG, Duration.ZERO)), "main", 0)).isEqualTo(expected);
        assertThat(orphans()).isZero();
    }

    /** After the retention, the database keeps only the changes of the old versions. */
    @Test
    void oldVersionsStayReadableAfterTheDeletionOfTheirSnapshots() {
        var logs = server(LONG, Duration.ZERO);
        var store = saved(store(logs));
        var commits = new java.util.ArrayList<UUID>();
        for (int i = 1; i <= 3; i++) {
            var branch = store.createTemporaryBranch(Selector.DEFAULT);
            calculate(store, branch, 0, i);
            commits.add(store.merge("main", branch(branch), null, INFO).commit().id());
            store.deleteBranch(branch, false, "Ada");
        }
        // The first results of two hours, and three contents for each new version
        assertThat(contents()).isEqualTo(2 + 3 * 3);
        var cleaner = server(LONG, Duration.ZERO);
        assertThat(cleaner.deleteSnapshots(Instant.now().plusSeconds(60))).isEqualTo(5);
        assertThat(contents()).isEqualTo(2 + 3 * 2 + 1);
        var other = store(server(LONG, Duration.ZERO));
        for (int i = 1; i <= 3; i++) {
            assertThat(new HashSet<>(other.state(commits.get(i - 1)).graph(name(0)).find().toList())).isEqualTo(values(0, i));
        }
    }

    // [utest->dsn~temporary-limits~1]
    @Test
    void theLimitsAlsoApplyToReplacedResults() {
        var logs = server(LONG, Duration.ZERO);
        var probe = saved(store(logs));
        var first = probe.createTemporaryBranch(Selector.DEFAULT);
        calculate(probe, first, 0, 1);
        long size = logs.unsavedSize();
        probe.deleteBranch(first, false, "Ada");
        var store = store(server(new Limits(Long.MAX_VALUE, LONG, Duration.ZERO)), new TemporaryLimits(1000, size * 3 / 2));
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        calculate(store, branch, 0, 1);
        assertThatThrownBy(() -> calculate(store, branch, 1, 1)).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(VersionException.Code.NO_SPACE));
        assertThat(read(store, branch, 1)).isEqualTo(values(1, 0));
        store.merge("main", branch(branch), null, INFO);
        assertThat(read(store, "main", 0)).isEqualTo(values(0, 1));
    }

    /** The mandatory rules of a branch first examine a commit beside it. */
    @Test
    void aCommitBesideTheBranchKeepsTheReferences() {
        var logs = server(LONG, Duration.ZERO);
        var store = saved(store(logs));
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        var step = calculate(store, branch, 0, 1);
        var trial = store.attemptMerge("main", branch(branch), null, List.of());
        var beside = store.commit("main", null, new VersionStore.NewCommit(null, step.id(), true), INFO, state -> trial.changes()).orElseThrow();
        assertThat(contents()).isEqualTo(5);
        assertThat(read(store, "main", 0)).isEqualTo(values(0, 0));
        store.merge("main", new Selector(null, beside.id(), null, null), null, INFO);
        assertThat(contents()).isEqualTo(5);
        assertThat(unsaved()).isZero();
        assertThat(orphans()).isZero();
        assertThat(read(store(server(LONG, Duration.ZERO)), "main", 0)).isEqualTo(values(0, 1));
    }

    /** A change that does not come from a calculation must not refer to a different content. */
    @Test
    void theNumbersOfAReferenceMustAgree() {
        var store = saved(store(server(LONG, Duration.ZERO)));
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        var step = calculate(store, branch, 0, 1);
        var head = store.resolve(Selector.DEFAULT).id();
        int size = STATEMENTS - EQUAL;
        assertThat(store.replacement(head, step.id(), name(0), size, size).additions()).hasSize(size);
        for (var numbers : List.of(List.of(size, size - 1), List.of(size - 1, size), List.of(0, 0))) {
            assertThatThrownBy(() -> store.replacement(head, step.id(), name(0), numbers.getFirst(), numbers.getLast())).hasMessageContaining("does not contain this change");
        }
        assertThatThrownBy(() -> store.replacement(head, step.id(), name(1), 0, 0)).hasMessageContaining("does not contain this change");
    }

    /** The comparison of two versions writes the statements and does not collect them. */
    // [utest->dsn~changes-since~2]
    @Test
    void aComparisonShowsTheStatements() {
        var store = saved(store(server(LONG, Duration.ZERO)));
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        calculate(store, branch, 0, 1);
        var out = new ByteArrayOutputStream();
        store.changesSince(branch(branch), Selector.DEFAULT, graph -> true).changes().write(out);
        var read = PatchTexts.read(new ByteArrayInputStream(out.toByteArray())).graphs().get(name(0));
        assertThat(out.toString(StandardCharsets.UTF_8)).startsWith("TX .").endsWith("TC .\n");
        assertThat(read.additions()).hasSize(STATEMENTS - EQUAL).allMatch(values(0, 1)::contains);
        assertThat(read.deletions()).hasSize(STATEMENTS - EQUAL).allMatch(values(0, 0)::contains);
    }

    /** If the database rejects the write, the branch keeps its earlier results. */
    @Test
    void anErrorOfTheDatabaseChangesNothing() {
        var store = saved(store(server(LONG, Duration.ZERO)));
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        database.read(connection -> connection.createStatement().execute("ALTER TABLE unsaved_content RENAME TO absent"));
        try {
            assertThatThrownBy(() -> calculate(store, branch, 0, 1)).isInstanceOf(DatabaseException.class);
        } finally {
            database.read(connection -> connection.createStatement().execute("ALTER TABLE absent RENAME TO unsaved_content"));
        }
        assertThat(contents()).isEqualTo(2);
        assertThat(read(store, branch, 0)).isEqualTo(values(0, 0));
        calculate(store, branch, 0, 1);
        store.merge("main", branch(branch), null, INFO);
        assertThat(read(store, "main", 0)).isEqualTo(values(0, 1));
    }
}
