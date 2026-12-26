package io.github.arnebdt.cimnemom.store;

import static io.github.arnebdt.cimnemom.version.Selector.MAIN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.GraphCopies;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.MemoryEventLogs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.store.VersionStore.MergeResult;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class VersionStoreTest {

    private static final Node G = NodeFactory.createURI("http://example.org/graph");
    private static final Commit.Info INFO = new Commit.Info("Ada", "a test");
    private static final Instant START = Instant.parse("2026-12-24T08:00:00Z");

    private EventLogs logs;
    private final TestClock clock = new TestClock();
    private VersionStore store;

    private static final class TestClock extends Clock {
        private Instant now = START;

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            now = now.plusSeconds(1);
            return now;
        }
    }

    /** The tests also run with a database. */
    EventLogs logs() {
        return new MemoryEventLogs();
    }

    @BeforeEach
    void open() {
        logs = logs();
        store = new VersionStore(logs.create("Grid"), clock);
    }

    private void reopen() {
        store = new VersionStore(logs.open("grid"), clock);
    }

    private static Graph graph(String turtle) {
        return RDFParser.fromString("PREFIX : <http://example.org/> " + turtle, Lang.TURTLE).toGraph();
    }

    private Optional<Commit> put(String branch, String turtle) {
        return store.commit(branch, null, INFO, state -> Changes.replace(state, G, graph(turtle)));
    }

    private void assertContent(Selector selector, String turtle) {
        assertThat(store.state(selector).graph(G).isIsomorphicWith(graph(turtle))).as(turtle).isTrue();
    }

    private static Selector branch(String name) {
        return new Selector(name, null, null, null);
    }

    private static Selector at(UUID id) {
        return new Selector(null, id, null, null);
    }

    private static org.assertj.core.api.ThrowableAssert.ThrowingCallable call(Runnable action) {
        return action::run;
    }

    private static void assertCode(Runnable action, Code code) {
        assertThatThrownBy(call(action)).isInstanceOfSatisfying(VersionException.class,
                e -> assertThat(e.code()).isEqualTo(code));
    }

    // [utest->dsn~atomic-commits~2]
    @Test
    void eachChangeMakesACommit() {
        var commit = put(MAIN, ":a :p 1, 2").orElseThrow();
        assertThat(commit.author()).isEqualTo("Ada");
        assertThat(commit.message()).isEqualTo("a test");
        assertThat(commit.graphs()).containsExactly("http://example.org/graph");
        assertThat(commit.additions()).isEqualTo(2);
        assertThat(commit.id().version()).isEqualTo(7);
        assertThat(store.branches()).containsEntry(MAIN, commit.id());
        var next = put(MAIN, ":a :p 2, 3").orElseThrow();
        assertThat(next.parents()).containsExactly(commit.id());
        assertThat(next.additions()).isEqualTo(1);
        assertThat(next.deletions()).isEqualTo(1);
    }

    // [utest->dsn~atomic-commits~2]
    @Test
    void aChangeWithoutEffectMakesNoCommit() {
        put(MAIN, ":a :p 1");
        assertThat(put(MAIN, ":a :p 1")).isEmpty();
        assertThat(store.history(Selector.DEFAULT, c -> true, 10)).hasSize(2);
    }

    // [utest->dsn~atomic-commits~2]
    @Test
    void anExceptionInAChangeHasNoEffect() {
        var before = put(MAIN, ":a :p 1").orElseThrow();
        assertThatThrownBy(() -> store.commit(MAIN, null, INFO, state -> {
            throw new IllegalStateException();
        })).isInstanceOf(IllegalStateException.class);
        assertThat(store.branches()).containsEntry(MAIN, before.id());
        assertContent(Selector.DEFAULT, ":a :p 1");
    }

    // [utest->dsn~atomic-commits~2]
    @Test
    void aClientCanProtectItsChangeFromLaterCommits() {
        var first = put(MAIN, ":a :p 1").orElseThrow();
        put(MAIN, ":a :p 2");
        assertCode(() -> store.commit(MAIN, first.id(), INFO, state -> Changes.replace(state, G, graph(":a :p 3"))),
                Code.PRECONDITION_FAILED);
        assertContent(Selector.DEFAULT, ":a :p 2");
    }

    // [utest->dsn~version-selection~2]
    @Test
    void selectsAVersionByBranchCommitTagAndTime() {
        var one = put(MAIN, ":a :p 1").orElseThrow();
        store.createTag("v1", Selector.DEFAULT, "Ada");
        var two = put(MAIN, ":a :p 2").orElseThrow();
        assertContent(at(one.id()), ":a :p 1");
        assertContent(Selector.parse(null, null, "v1", null), ":a :p 1");
        assertContent(Selector.DEFAULT, ":a :p 2");
        assertContent(Selector.parse(MAIN, null, null, one.time().toString()), ":a :p 1");
        assertContent(Selector.parse(null, null, null, two.time().minusMillis(1).toString()), ":a :p 1");
        assertContent(Selector.parse(null, null, null, two.time().toString()), ":a :p 2");
        assertCode(() -> store.resolve(Selector.parse(null, null, null, "2000-01-01T00:00:00Z")), Code.NOT_FOUND);
        assertCode(() -> Selector.parse("a", null, "b", null), Code.INVALID);
        assertCode(() -> Selector.parse(null, one.id().toString(), null, "2000-01-01T00:00:00Z"), Code.INVALID);
        assertCode(() -> Selector.parse(null, "x", null, null), Code.INVALID);
        assertCode(() -> Selector.parse(null, null, null, "2026"), Code.INVALID);
        assertCode(() -> store.resolve(branch("none")), Code.NOT_FOUND);
        assertCode(() -> store.resolve(at(UUID.randomUUID())), Code.NOT_FOUND);
    }

    // [utest->dsn~immutable-states~3]
    @Test
    void aStateNeverChanges() {
        put(MAIN, ":a :p 1");
        var before = store.state(Selector.DEFAULT);
        put(MAIN, ":a :p 2");
        assertThat(before.graph(G).isIsomorphicWith(graph(":a :p 1"))).isTrue();
        assertThatThrownBy(() -> before.asDataset().getGraph(G).add(Triple.create(G, G, G))).isInstanceOf(RuntimeException.class);
    }

    // [utest->dsn~event-log~2]
    // [utest->dsn~old-states~3]
    @Test
    void allVersionsExistAfterARestart() {
        var commits = new java.util.ArrayList<Commit>();
        for (int i = 0; i < 40; i++) {
            commits.add(put(MAIN, ":a :p " + i + " . :b :q \"ü\\n\"@de, [] .").orElseThrow());
        }
        store.createBranch("other", at(commits.get(5).id()), "Ada");
        store.createBranch("gone", Selector.DEFAULT, "Ada");
        store.deleteBranch("gone", false, "Ada");
        store.createTag("t", at(commits.get(7).id()), "Ada");
        reopen();
        assertThat(store.branches()).containsOnlyKeys(MAIN, "other").containsEntry("other", commits.get(5).id());
        assertThat(store.tags()).containsEntry("t", commits.get(7).id());
        for (int i = 0; i < 40; i++) {
            assertThat(store.commit(commits.get(i).id())).isEqualTo(commits.get(i));
            assertContent(at(commits.get(i).id()), ":a :p " + i + " . :b :q \"ü\\n\"@de, [] .");
        }
    }

    @Test
    void checksTheNamesOfBranchesAndTags() {
        for (var name : new String[] {"", "..", "a/b", ".a", "a ", "a.", "ä", "-a"}) {
            assertCode(() -> store.createBranch(name, Selector.DEFAULT, null), Code.INVALID);
        }
        store.createBranch("a.b-c_1", Selector.DEFAULT, null);
        assertCode(() -> store.createBranch("a.b-c_1", Selector.DEFAULT, null), Code.EXISTS);
        assertCode(() -> store.deleteBranch(MAIN, false, null), Code.INVALID);
    }

    // [utest->dsn~three-way-merge~3]
    @Test
    void mergesIndependentChanges() {
        put(MAIN, ":a :p 1 . :b :p 1 . :c a :T ; :p 1");
        store.createBranch("work", Selector.DEFAULT, "Ada");
        put("work", ":a :p 2 . :b :p 1 . :c a :T ; :p 1");
        put(MAIN, ":a :p 1 . :b :p 2");
        var merged = store.merge(MAIN, branch("work"), null, INFO);
        assertThat(merged.result()).isEqualTo(MergeResult.NEW_COMMIT);
        assertThat(merged.commit().parents()).hasSize(2);
        assertContent(Selector.DEFAULT, ":a :p 2 . :b :p 2");
        assertThat(store.merge(MAIN, branch("work"), null, INFO).result()).isEqualTo(MergeResult.NOTHING_TO_DO);
        assertThat(store.merge("work", branch(MAIN), null, INFO).result()).isEqualTo(MergeResult.MOVED_BRANCH);
        assertContent(branch("work"), ":a :p 2 . :b :p 2");
    }

    // [utest->dsn~three-way-merge~3]
    @Test
    void theSameChangeOnTwoBranchesIsNotAConflict() {
        put(MAIN, ":a :p 1");
        store.createBranch("work", Selector.DEFAULT, "Ada");
        put("work", ":a :p 2 ; :q 1");
        put(MAIN, ":a :p 2");
        store.merge(MAIN, branch("work"), null, INFO);
        assertContent(Selector.DEFAULT, ":a :p 2 ; :q 1");
    }

    private void assertMergeConflict(String base, String ours, String theirs, String subject, String predicate) {
        put(MAIN, base);
        store.createBranch("work", Selector.DEFAULT, "Ada");
        put("work", theirs);
        var head = put(MAIN, ours).orElseThrow();
        assertThatThrownBy(() -> store.merge(MAIN, branch("work"), null, INFO))
                .isInstanceOfSatisfying(VersionException.class, e -> {
                    assertThat(e.code()).isEqualTo(Code.MERGE_CONFLICT);
                    assertThat(e.conflicts()).containsExactly(
                            new VersionException.Conflict("http://example.org/graph", "http://example.org/" + subject, "http://example.org/" + predicate));
                });
        assertThat(store.branches()).containsEntry(MAIN, head.id());
    }

    // [utest->dsn~three-way-merge~3]
    @Test
    void differentValuesOfOnePropertyAreAConflict() {
        assertMergeConflict(":a :p 1 ; :q 1", ":a :p 2 ; :q 1", ":a :p 3 ; :q 1", "a", "p");
    }

    // [utest->dsn~three-way-merge~3]
    @Test
    void aNewValueOfADeletedObjectIsAConflict() {
        assertMergeConflict(":a a :T . :b :p 1", ":b :p 1", ":a a :T ; :q 1 . :b :p 1", "a", "q");
    }

    @Test
    void revertsACommitAndKeepsLaterChanges() {
        put(MAIN, ":a :p 1 . :b :p 1");
        var wrong = put(MAIN, ":a :p 2 . :b :p 1").orElseThrow();
        put(MAIN, ":a :p 2 . :b :p 2");
        store.revert(MAIN, wrong.id(), null, INFO);
        assertContent(Selector.DEFAULT, ":a :p 1 . :b :p 2");
        put(MAIN, ":a :p 5 . :b :p 2");
        assertCode(() -> store.revert(MAIN, wrong.id(), null, INFO), Code.MERGE_CONFLICT);
    }

    @Test
    void timesNeverGoBack() {
        var first = put(MAIN, ":a :p 1").orElseThrow();
        clock.now = START.minus(Duration.ofDays(1));
        assertThat(put(MAIN, ":a :p 2").orElseThrow().time()).isEqualTo(first.time());
    }

    // [utest->dsn~event-log~2]
    @Test
    void rejectsAChangeThatWouldBeDifferentAfterARestart() {
        for (var object : new Node[] {NodeFactory.createLiteralLang("a", "e n"), NodeFactory.createURI("_:zz")}) {
            var change = new Changes();
            change.in(G).add(Triple.create(G, G, object));
            assertCode(() -> store.commit(MAIN, null, INFO, state -> change), Code.INVALID);
        }
        reopen();
        assertThat(store.history(Selector.DEFAULT, c -> true, 10)).hasSize(1);
    }

    // [utest->dsn~three-way-merge~3]
    @Test
    void mergesInTwoDirectionsDoNotLoseAChange() {
        put(MAIN, ":a :p 1 . :b :p 1");
        store.createBranch("work", Selector.DEFAULT, "Ada");
        var main = put(MAIN, ":a :p 2 . :b :p 1").orElseThrow();
        var work = put("work", ":a :p 1 . :b :p 2").orElseThrow();
        store.merge(MAIN, at(work.id()), null, INFO);
        store.merge("work", at(main.id()), null, INFO);
        put(MAIN, ":a :p 1 . :b :p 2");
        put("work", ":a :p 2 . :b :p 2 . :c :p 1");
        assertThatThrownBy(() -> store.merge(MAIN, branch("work"), null, INFO)).isInstanceOfSatisfying(VersionException.class,
                e -> assertThat(e.conflicts()).containsExactly(
                        new VersionException.Conflict("http://example.org/graph", "http://example.org/a", "http://example.org/p")));
        // The conflict goes away when the two sides have the same value.
        put("work", ":a :p 1 . :b :p 2 . :c :p 1");
        store.merge(MAIN, branch("work"), null, INFO);
        assertContent(Selector.DEFAULT, ":a :p 1 . :b :p 2 . :c :p 1");
    }

    // [utest->dsn~three-way-merge~3]
    @Test
    void findsAnAncestorWhenAllCommitsHaveTheSameTime() {
        clock.now = START.minus(Duration.ofDays(1));
        for (int i = 0; i < 20; i++) {
            var old = put(MAIN, ":a :p " + i).orElseThrow();
            put(MAIN, ":a :p " + i + " . :b :p " + i);
            clock.now = START.minus(Duration.ofDays(1));
            assertThat(store.merge(MAIN, at(old.id()), null, INFO).result()).isEqualTo(MergeResult.NOTHING_TO_DO);
        }
    }

    // [utest->dsn~version-selection~2]
    @Test
    void aTimeAlwaysSelectsTheSameCommit() {
        var one = put(MAIN, ":a :p 1").orElseThrow();
        store.createBranch("work", Selector.DEFAULT, "Ada");
        var two = put("work", ":a :p 2").orElseThrow();
        store.createTag("later", Selector.DEFAULT, "Ada");
        var time = clock.instant().toString();
        assertThat(store.resolve(Selector.parse(MAIN, null, null, time))).isEqualTo(one);
        store.merge(MAIN, branch("work"), null, INFO);
        assertThat(store.resolve(Selector.parse(MAIN, null, null, time))).isEqualTo(one);
        reopen();
        assertThat(store.resolve(Selector.parse(MAIN, null, null, time))).isEqualTo(one);
        assertThat(store.resolve(Selector.parse("work", null, null, time))).isEqualTo(two);
        // Before the start of a branch, the commits of its origin apply.
        assertThat(store.resolve(Selector.parse("work", null, null, one.time().toString()))).isEqualTo(one);
    }

    // [utest->dsn~three-way-merge~3]
    @Test
    void aGraphWithoutAModelCanBecomeEmpty() {
        var first = put(MAIN, ":a :p 1").orElseThrow();
        store.createBranch("work", Selector.DEFAULT, "Ada");
        put("work", "");
        put(MAIN, ":a :p 1 . :b :p 1");
        store.merge(MAIN, branch("work"), null, INFO);
        assertContent(Selector.DEFAULT, ":b :p 1");
        put("work", ":a :p 1");
        store.createBranch("other", at(first.id()), "Ada");
        put("other", ":a :p 1 . :b :p 1");
        store.revert("other", first.id(), null, INFO);
        assertContent(branch("other"), ":b :p 1");
    }

    // [utest->dsn~three-way-merge~3]
    @Test
    void aMergeTakesAGraphThatOnlyOneSideChanged() {
        var other = NodeFactory.createURI("http://example.org/other");
        put(MAIN, ":a :p 1");
        store.createBranch("work", Selector.DEFAULT, "Ada");
        put("work", "");
        store.commit(MAIN, null, INFO, state -> Changes.replace(state, other, graph(":k :p 1")));
        store.merge(MAIN, branch("work"), null, INFO);
        assertThat(store.state(Selector.DEFAULT).contains(G)).isFalse();
        assertThat(store.state(Selector.DEFAULT).contains(other)).isTrue();
    }

    // [utest->dsn~trial~1]
    @Test
    void aTrialDoesNotChangeTheDataset() {
        var head = put(MAIN, ":a :p 1").orElseThrow();
        var trial = store.attempt(MAIN, null, state -> Changes.replace(state, G, graph(":a :p 1, 2")));
        assertThat(trial.head()).isEqualTo(head);
        assertThat(trial.changes().additions()).isEqualTo(1);
        store.createBranch("work", Selector.DEFAULT, "Ada");
        put("work", ":a :p 2");
        put(MAIN, ":a :p 3");
        assertCode(() -> store.attemptMerge(MAIN, branch("work"), null, List.of("http://example.org/other")), Code.MERGE_CONFLICT);
        var merge = store.attemptMerge(MAIN, branch("work"), null, List.of("http://example.org/"));
        assertThat(merge.changes().isEmpty()).isTrue();
        assertThat(merge.bases()).containsExactly(head.id());
        assertContent(Selector.DEFAULT, ":a :p 3");
        var work = store.branches().get("work");
        var merged = store.commit(MAIN, merge.head().id(), new VersionStore.NewCommit(null, work, false), INFO, state -> Changes.replace(state, G, graph(":a :p 4"))).orElseThrow();
        assertThat(merged.parents()).containsExactly(merge.head().id(), work);
        assertCode(() -> store.commit(MAIN, null, new VersionStore.NewCommit(null, work, false), INFO, state -> new Changes()), Code.INVALID);
    }

    // [utest->dsn~client-commits~1]
    @Test
    void aClientSelectsTheIdentifierAndTheBranchDoesNotMove() {
        var head = put(MAIN, ":a :p 1").orElseThrow();
        var id = Uuid7.create(Instant.now());
        var beside = new VersionStore.NewCommit(id, null, true);
        store.commit(MAIN, null, beside, INFO, state -> Changes.replace(state, G, graph(":a :p 0"))).orElseThrow();
        assertThat(store.branches().get(MAIN)).isEqualTo(head.id());
        assertContent(Selector.DEFAULT, ":a :p 1");
        assertThat(new VersionStore(logs.open("GRID"), Clock.systemUTC()).state(id).graph(G).isIsomorphicWith(graph(":a :p 0"))).isTrue();
        assertCode(() -> store.commit(MAIN, null, beside, INFO, state -> Changes.replace(state, G, graph(":a :p 2"))), Code.EXISTS);
        assertCode(() -> new VersionStore.NewCommit(UUID.randomUUID(), null, false), Code.INVALID);
        // The commit is not a part of the history of the branch.
        assertThat(put(MAIN, ":a :p 3").orElseThrow().parents()).containsExactly(head.id());
    }

    // [utest->dsn~more-servers~2]
    @Test
    void twoServersCanUseTheSameLog() throws Exception {
        put(MAIN, ":a :p 0");
        var other = new VersionStore(logs.open("GRID"), Clock.systemUTC());
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var results = new ArrayList<Future<?>>();
            for (int i = 0; i < 40; i++) {
                var server = i % 2 == 0 ? store : other;
                var change = new Changes();
                change.in(G).add(Triple.create(G, G, NodeFactory.createLiteralString("" + i)));
                results.add(threads.submit(() -> server.commit(MAIN, null, INFO, state -> change)));
            }
            for (var result : results) {
                result.get();
            }
        }
        store.refresh();
        other.refresh();
        assertThat(store.branches()).isEqualTo(other.branches());
        assertThat(store.history(Selector.DEFAULT, c -> true, 100)).hasSize(42);
        assertThat(store.state(Selector.DEFAULT).size()).isEqualTo(41);
        assertThat(other.state(Selector.DEFAULT).changesTo(store.state(Selector.DEFAULT)).isEmpty()).isTrue();
        var old = store.branches().get(MAIN);
        put(MAIN, ":a :p 1");
        assertCode(() -> other.commit(MAIN, old, INFO, state -> new Changes()), Code.PRECONDITION_FAILED);
    }

    private void assertStates(List<Commit> commits, List<io.github.arnebdt.cimnemom.version.DatasetState> expected) {
        reopen();
        for (int i = 0; i < commits.size(); i++) {
            assertThat(store.state(commits.get(i).id()).changesTo(expected.get(i)).isEmpty()).isTrue();
            store.setLoaded(null, false, null);
            store.setLoaded(null, true, null);
        }
    }

    // [utest->dsn~old-states~3]
    @Test
    void aLongHistoryNeedsNoLongChain() {
        var name = NodeFactory.createURI("http://example.org/long");
        for (int i = 0; i < 700; i++) {
            var next = graph(":a :p " + i + " . :b :p " + i / 100);
            store.commit(MAIN, null, INFO, state -> Changes.replace(state, name, next));
        }
        while (logs.deleteSnapshots(Instant.now().plusSeconds(60)) > 0) {
            // Only the newest snapshot stays.
        }
        var before = store.history(Selector.DEFAULT, commit -> true, 9).getLast();
        reopen();
        assertThat(store.state(Selector.DEFAULT).graph(name).isIsomorphicWith(graph(":a :p 699 . :b :p 6"))).isTrue();
        store.setLoaded(null, false, null);
        store.setLoaded(null, true, null);
        assertThat(store.state(before.id()).graph(name).isIsomorphicWith(graph(":a :p 691 . :b :p 6"))).isTrue();
    }

    // [utest->dsn~delete-data~1]
    @Test
    void deletesABranchWithItsData() {
        var first = put(MAIN, ":a :p 1").orElseThrow();
        store.createBranch("study", Selector.DEFAULT, "Ada");
        var shared = put("study", ":a :p 2").orElseThrow();
        store.createTag("kept", at(shared.id()), "Ada");
        var one = put("study", ":a :p 3").orElseThrow();
        var two = put("study", ":a :p 4").orElseThrow();
        assertCode(() -> store.deleteBranch(MAIN, true, "Ada"), Code.INVALID);
        assertThat(store.deleteBranch("study", true, "Ada")).containsExactlyInAnyOrder(one.id(), two.id());
        for (int i = 0; i < 2; i++) {
            assertThat(store.branches()).containsOnlyKeys(MAIN);
            assertCode(() -> store.state(two.id()), Code.NOT_FOUND);
            assertContent(at(shared.id()), ":a :p 2");
            assertContent(at(first.id()), ":a :p 1");
            reopen();
        }
        assertThatThrownBy(() -> logs.open("grid").changes(java.util.Map.of(G, List.of(two.id())))).isInstanceOf(RuntimeException.class);
        put(MAIN, ":a :p 5");
        assertContent(Selector.DEFAULT, ":a :p 5");
        assertThat(store.loaded()).containsExactly(MAIN);
    }

    private long events() {
        var log = logs.open("grid");
        return logs.newest(List.of(log)).get(log);
    }

    // [utest->dsn~temporary-branches~1]
    @Test
    void savesATemporaryBranchAsOneStep() {
        put(MAIN, ":a :p 1 . :b :p 1");
        long events = events();
        var name = store.createTemporaryBranch(Selector.DEFAULT);
        var one = put(name, ":a :p 2 . :b :p 1").orElseThrow();
        var two = put(name, ":a :p 3 . :b :p 1").orElseThrow();
        assertThat(events()).isEqualTo(events);
        assertContent(branch(name), ":a :p 3 . :b :p 1");
        assertContent(at(one.id()), ":a :p 2 . :b :p 1");
        assertContent(Selector.DEFAULT, ":a :p 1 . :b :p 1");
        assertThat(store.changes(two.id()).additions()).isEqualTo(1);
        assertThat(store.branches()).containsOnlyKeys(MAIN);

        // The other branch did not change. The result is one new commit all the same.
        var saved = store.merge(MAIN, branch(name), null, INFO);
        assertThat(saved.result()).isEqualTo(MergeResult.NEW_COMMIT);
        assertThat(store.history(Selector.DEFAULT, commit -> true, 9)).hasSize(3);
        assertThat(events()).isEqualTo(events + 3);
        // The user continues. A second save contains only the new changes.
        put(MAIN, ":a :p 3 . :b :p 9");
        put(name, ":a :p 4 . :b :p 1");
        var last = store.merge(MAIN, branch(name), null, INFO).commit().id();
        assertContent(Selector.DEFAULT, ":a :p 4 . :b :p 9");
        assertThat(store.merge(MAIN, branch(name), null, INFO).result()).isEqualTo(MergeResult.NOTHING_TO_DO);
        reopen();
        assertContent(Selector.DEFAULT, ":a :p 4 . :b :p 9");
        assertContent(at(two.id()), ":a :p 3 . :b :p 1");
        assertCode(() -> store.resolve(branch(name)), Code.NOT_FOUND);
        // One revert cancels all changes of one save.
        store.revert(MAIN, last, null, INFO);
        assertContent(Selector.DEFAULT, ":a :p 3 . :b :p 9");
    }

    // [utest->dsn~temporary-branches~1]
    @Test
    void aConflictSavesNothing() {
        put(MAIN, ":a :p 1");
        var name = store.createTemporaryBranch(Selector.DEFAULT);
        put(name, ":a :p 2");
        put(MAIN, ":a :p 3");
        long events = events();
        assertCode(() -> store.merge(MAIN, branch(name), null, INFO), Code.MERGE_CONFLICT);
        assertThat(events()).isEqualTo(events);
        assertContent(branch(name), ":a :p 2");
        // The user selects a value in the temporary branch, and saves again.
        store.revert(name, store.resolve(branch(name)).id(), null, INFO);
        assertThat(store.merge(name, branch(MAIN), null, INFO).result()).isEqualTo(MergeResult.NEW_COMMIT);
        put(name, ":a :p 4");
        store.merge(MAIN, branch(name), null, INFO);
        assertContent(Selector.DEFAULT, ":a :p 4");
    }

    // [utest->dsn~changes-since~2]
    @Test
    void calculatesTheChangesSinceTheCommonCommit() {
        var base = put(MAIN, ":a :p 1 . :b :p 1").orElseThrow();
        var name = store.createTemporaryBranch(Selector.DEFAULT);
        put(name, ":a :p 2 . :b :p 1");
        put(name, ":a :p 3 . :b :p 1");
        put(MAIN, ":a :p 1 . :b :p 9");
        // The changes of the other branch, and the values between the commits, are not in the result.
        var since = store.changesSince(branch(name), Selector.DEFAULT, graph -> true);
        assertThat(since.base().id()).isEqualTo(base.id());
        assertThat(since.version().id()).isEqualTo(store.resolve(branch(name)).id());
        assertThat(since.changes().additions()).isEqualTo(1);
        assertThat(since.changes().deletions()).isEqualTo(1);
        // After a merge, the newest commit of the other branch is the common commit.
        var newest = store.resolve(Selector.DEFAULT).id();
        store.merge(name, Selector.DEFAULT, null, INFO);
        assertThat(store.changesSince(branch(name), Selector.DEFAULT, graph -> true).base().id()).isEqualTo(newest);
        assertThat(store.changesSince(branch(name), Selector.DEFAULT, graph -> true).changes().additions()).isEqualTo(1);
        assertThat(store.changesSince(Selector.DEFAULT, branch(name), graph -> true).changes().isEmpty()).isTrue();
    }

    // [utest->dsn~temporary-branches~1]
    @Test
    void discardsATemporaryBranch() {
        put(MAIN, ":a :p 1");
        long events = events();
        var name = store.createTemporaryBranch(Selector.DEFAULT);
        var other = store.createTemporaryBranch(Selector.DEFAULT);
        var commits = new ArrayList<UUID>();
        for (int i = 0; i < 40; i++) {
            commits.add(put(name, ":a :p " + i + " . :b :p 1").orElseThrow().id());
        }
        // An old state is not in memory. The store calculates it again without the database.
        assertContent(at(commits.get(3)), ":a :p 3 . :b :p 1");
        assertCode(() -> store.createBranch(Selector.TEMPORARY + "x", Selector.DEFAULT, "Ada"), Code.INVALID);
        var incorrect = new Changes();
        incorrect.in(G).add(Triple.create(G, G, NodeFactory.createLiteralLang("a", "e n")));
        assertCode(() -> store.commit(name, null, INFO, state -> incorrect), Code.INVALID);
        assertThat(store.deleteBranch(name, false, "Ada")).containsExactlyInAnyOrderElementsOf(commits);
        assertCode(() -> store.commit(commits.get(3)), Code.NOT_FOUND);
        assertContent(branch(other), ":a :p 1");
        store.discardUnused(java.time.Duration.ZERO);
        assertCode(() -> store.resolve(branch(other)), Code.NOT_FOUND);
        assertThat(events()).isEqualTo(events);
        // A tag also stores the commits before it.
        var third = store.createTemporaryBranch(Selector.DEFAULT);
        put(third, ":a :p 7");
        store.createTag("t", branch(third), "Ada");
        reopen();
        assertContent(new Selector(null, null, "t", null), ":a :p 7");
    }

    /** The number of the contents in the database. The logs in memory do not count them. */
    long contents(long expected) {
        return expected;
    }

    private static GraphCopies copyOf(String source, UUID commit, Node... names) {
        var graphs = new HashMap<Node, UUID>();
        for (var name : names) {
            graphs.put(name, commit);
        }
        var changes = new Changes();
        changes.in(NodeFactory.createURI("http://example.org/info")).add(Triple.create(G, G, G));
        return new GraphCopies(source, graphs, changes);
    }

    private static Datasets datasets(EventLogs logs) {
        return new Datasets(logs, Clock.systemUTC(), new StoreSettings(null, null, null, Duration.ZERO, Duration.ofHours(1), "", null));
    }

    // [utest->dsn~graph-copies~1]
    @Test
    void copiesGraphsToADifferentDataset() {
        var datasets = datasets(logs);
        store = datasets.get("grid");
        var first = put(MAIN, ":a :p 1 . :b :p 1").orElseThrow().id();
        put(MAIN, ":a :p 2 . :b :p 1");
        var last = put(MAIN, ":a :p 3 . :b :p 1").orElseThrow().id();
        for (var name : List.of("old", "new", "second")) {
            datasets.create(name);
        }
        long before = contents(0);
        var id = Uuid7.create(Instant.now());
        var commit = datasets.copy("old", MAIN, null, id, INFO, copyOf("grid", first, G));
        assertThat(commit.id()).isEqualTo(id);
        assertThat(commit.additions()).isEqualTo(3);
        assertThat(commit.graphs()).containsExactlyInAnyOrder(G.getURI(), "http://example.org/info");
        // Only the small new graph has a new content.
        assertThat(contents(before + 1)).isEqualTo(before + 1);
        // This version has no complete copy. The store writes it one time as a snapshot of the source.
        datasets.copy("new", MAIN, null, null, INFO, copyOf("GRID", last, G));
        assertThat(contents(before + 3)).isEqualTo(before + 3);
        datasets.copy("second", MAIN, null, null, INFO, copyOf("new", datasets.get("new").branches().get(MAIN), G));
        assertThat(contents(before + 4)).isEqualTo(before + 4);

        // The datasets are independent.
        store = datasets.get("new");
        put(MAIN, ":a :p 9");
        assertThat(datasets.get("grid").state(Selector.DEFAULT).graph(G).isIsomorphicWith(graph(":a :p 3 . :b :p 1"))).isTrue();
        datasets.delete("grid");
        for (var server : List.of(datasets, datasets(logs))) {
            assertThat(server.get("old").state(Selector.DEFAULT).graph(G).isIsomorphicWith(graph(":a :p 1 . :b :p 1"))).isTrue();
            assertThat(server.get("second").state(Selector.DEFAULT).graph(G).isIsomorphicWith(graph(":a :p 3 . :b :p 1"))).isTrue();
            assertThat(server.get("new").state(Selector.DEFAULT).graph(G).isIsomorphicWith(graph(":a :p 9"))).isTrue();
        }
        List.of("old", "new", "second").forEach(datasets::delete);
        assertThat(contents(0)).isZero();
    }

    // [utest->dsn~graph-copies~1]
    @Test
    void rejectsIncorrectCopies() {
        var datasets = datasets(logs);
        store = datasets.get("grid");
        var commit = put(MAIN, ":a :p 1").orElseThrow().id();
        datasets.create("copy");
        var other = NodeFactory.createURI("http://example.org/other");
        assertCode(() -> datasets.copy("copy", MAIN, null, null, INFO, copyOf("grid", commit, G, other)), Code.NOT_FOUND);
        assertCode(() -> datasets.copy("copy", MAIN, null, null, INFO, copyOf("none", commit, G)), Code.NOT_FOUND);
        assertCode(() -> datasets.copy("copy", MAIN, commit, null, INFO, copyOf("grid", commit, G)), Code.PRECONDITION_FAILED);
        assertCode(() -> datasets.copy("grid", MAIN, null, null, INFO, copyOf("grid", commit, G)), Code.EXISTS);
        var name = store.createTemporaryBranch(Selector.DEFAULT);
        var unsaved = put(name, ":a :p 2").orElseThrow().id();
        assertCode(() -> datasets.copy("copy", MAIN, null, null, INFO, copyOf("grid", unsaved, G)), Code.INVALID);
        assertThat(datasets.get("copy").state(Selector.DEFAULT).names()).isEmpty();

        var request = copyOf("grid", commit, G);
        var bytes = new java.io.ByteArrayOutputStream();
        request.write(bytes);
        var read = GraphCopies.read(new java.io.ByteArrayInputStream(bytes.toByteArray()));
        assertThat(read.graphs()).isEqualTo(request.graphs());
        assertThat(read.changes().additions()).isEqualTo(1);
        assertCode(() -> GraphCopies.read(new java.io.ByteArrayInputStream(bytes.toByteArray(), 0, 20)), Code.INVALID);
    }

    /** A server that does not use the graphs of the test. */
    EventLogs otherServer() {
        return logs;
    }

    // [utest->dsn~snapshots~3]
    @Test
    void aSnapshotGivesTheSameStates() throws Exception {
        var log = logs.open("grid");
        var random = new java.util.Random(3);
        var commits = new ArrayList<Commit>();
        var stable = NodeFactory.createURI("http://example.org/stable");
        store.commit(MAIN, null, INFO, state -> Changes.replace(state, stable, graph("[] :p 'x'@de")));
        for (int i = 0; i < 30; i++) {
            var data = new StringBuilder();
            for (int k = 0; k < 2000; k++) {
                data.append(":s").append(random.nextInt(4000)).append(" :p ").append(random.nextInt(4)).append(" . ");
            }
            commits.add(put(MAIN, data.toString()).orElseThrow());
        }
        for (int i = 0; i < 100 && log.snapshots().size() < 2; i++) {
            Thread.sleep(50);
        }
        assertThat(log.snapshots()).hasSizeGreaterThan(1);
        // Only a graph with many changes gets snapshots.
        assertThat(log.snapshots().values()).allMatch(graphs -> graphs.equals(java.util.Set.of(G)));
        var expected = commits.stream().map(commit -> store.state(commit.id())).toList();
        assertStates(commits, expected);
        // If the store uses files, it must read the graphs of the expected states before a different server deletes them.
        expected.forEach(state -> state.graph(G).contains(Triple.ANY));
        // Without the old snapshots, the changes give the same states.
        assertThat(otherServer().deleteSnapshots(Instant.now().plusSeconds(60))).isPositive();
        assertThat(log.snapshots()).hasSize(1);
        assertStates(commits, expected);
        // A blank node keeps its identity. Otherwise, later changes would not find it.
        var state = store.state(Selector.DEFAULT);
        store.commit(MAIN, null, INFO, s -> Changes.replace(state, stable, graph("")));
        assertThat(store.state(Selector.DEFAULT).contains(stable)).isFalse();
    }

    // [utest->dsn~three-way-merge~3]
    @Test
    void randomMergesKeepTheChangesOfTheTwoSides() {
        var random = new java.util.Random(7);
        int merged = 0;
        for (int round = 0; round < 150; round++) {
            var branch = "b" + round;
            store.createBranch(branch, Selector.DEFAULT, "Ada");
            var base = store.state(Selector.DEFAULT);
            for (int i = 0; i < 4; i++) {
                var change = randomChange(random, store.state(branch(i % 2 == 0 ? MAIN : branch)));
                store.commit(i % 2 == 0 ? MAIN : branch, null, INFO, state -> change);
            }
            var ours = store.state(Selector.DEFAULT);
            var theirs = store.state(branch(branch));
            try {
                store.merge(MAIN, branch(branch), null, INFO);
            } catch (VersionException e) {
                assertThat(e.code()).isEqualTo(Code.MERGE_CONFLICT);
                assertThat(ours.changesTo(store.state(Selector.DEFAULT)).isEmpty()).isTrue();
                continue;
            }
            merged++;
            // Each triple that one side added or deleted must have the same effect on the result.
            var result = store.state(Selector.DEFAULT);
            for (var side : List.of(ours, theirs)) {
                base.changesTo(side).graphs().forEach((graph, change) -> {
                    assertThat(change.additions()).allMatch(result.graph(graph)::contains);
                    assertThat(change.deletions()).noneMatch(result.graph(graph)::contains);
                });
            }
            assertThat(base.changesTo(result).additions()).isLessThanOrEqualTo(
                    base.changesTo(ours).additions() + base.changesTo(theirs).additions());
        }
        assertThat(merged).isBetween(20, 149);
    }

    private static Changes randomChange(java.util.Random random, DatasetState state) {
        var changes = new Changes();
        for (int i = 0; i < 3; i++) {
            var graph = NodeFactory.createURI("http://example.org/g" + random.nextInt(2));
            var old = state.graph(graph).find().toList();
            if (!old.isEmpty() && random.nextInt(3) == 0) {
                changes.in(graph).delete(old.get(random.nextInt(old.size())));
            }
            changes.in(graph).add(Triple.create(NodeFactory.createURI("http://example.org/s" + random.nextInt(25)),
                    NodeFactory.createURI("http://example.org/p" + random.nextInt(3)), NodeFactory.createLiteralString("" + random.nextInt(4))));
        }
        return changes;
    }
}
