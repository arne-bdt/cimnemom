package io.github.arnebdt.cimnemom.store;

import static io.github.arnebdt.cimnemom.version.Selector.MAIN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.GraphCopies;
import io.github.arnebdt.cimnemom.store.log.EventLog;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.MemoryEventLogs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.RevertChoice;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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

    // [utest->dsn~atomic-commits~3]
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

    // [utest->dsn~atomic-commits~3]
    @Test
    void aChangeWithoutEffectMakesNoCommit() {
        put(MAIN, ":a :p 1");
        assertThat(put(MAIN, ":a :p 1")).isEmpty();
        assertThat(store.history(Selector.DEFAULT, c -> true, 10)).hasSize(2);
    }

    // [utest->dsn~atomic-commits~3]
    @Test
    void anExceptionInAChangeHasNoEffect() {
        var before = put(MAIN, ":a :p 1").orElseThrow();
        assertThatThrownBy(() -> store.commit(MAIN, null, INFO, state -> {
            throw new IllegalStateException();
        })).isInstanceOf(IllegalStateException.class);
        assertThat(store.branches()).containsEntry(MAIN, before.id());
        assertContent(Selector.DEFAULT, ":a :p 1");
    }

    // [utest->dsn~atomic-commits~3]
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
        store.revert(MAIN, wrong.id(), null, INFO, List.of());
        assertContent(Selector.DEFAULT, ":a :p 1 . :b :p 2");
        put(MAIN, ":a :p 5 . :b :p 2");
        assertCode(() -> store.revert(MAIN, wrong.id(), null, INFO, List.of()), Code.MERGE_CONFLICT);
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
        store.revert("other", first.id(), null, INFO, List.of());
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

    // [utest->dsn~trial~3]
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

    // [utest->dsn~delete-data~3]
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

    // [utest->dsn~temporary-branches~2]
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
        store.revert(MAIN, last, null, INFO, List.of());
        assertContent(Selector.DEFAULT, ":a :p 3 . :b :p 9");
    }

    // [utest->dsn~temporary-branches~2]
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
        store.revert(name, store.resolve(branch(name)).id(), null, INFO, List.of());
        assertThat(store.merge(name, branch(MAIN), null, INFO).result()).isEqualTo(MergeResult.NEW_COMMIT);
        put(name, ":a :p 4");
        store.merge(MAIN, branch(name), null, INFO);
        assertContent(Selector.DEFAULT, ":a :p 4");
    }

    // [utest->dsn~own-edits~1]
    @Test
    void listsOnlyTheEditsOfOneUser() {
        put(MAIN, ":a :p 1");
        store.createTemporaryBranch(Selector.DEFAULT);
        var name = store.createEdit(Selector.DEFAULT, MAIN, "anna");
        var other = store.createEdit(Selector.DEFAULT, MAIN, "max");
        var step = put(name, ":a :p 2").orElseThrow();
        assertThat(store.edits("anna")).singleElement().satisfies(edit -> {
            assertThat(List.of(edit.branch(), edit.into(), edit.commit())).containsExactly(name, MAIN, step.id());
            assertThat(edit.created()).isNotNull();
        });
        assertThat(store.edits("max")).extracting(VersionStore.Edit::branch).containsExactly(other);
        assertThat(store.edits("anonymous")).isEmpty();
        assertCode(() -> store.createEdit(Selector.DEFAULT, "unknown", "anna"), Code.NOT_FOUND);
        store.deleteBranch(name, false, "anna");
        assertThat(store.edits("anna")).isEmpty();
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

    private static List<String> objects(Commit commit) {
        return commit.objects().stream().map(count -> count.type() + " " + count.added() + " " + count.changed() + " " + count.deleted()).toList();
    }

    // [utest->dsn~commit-summary~1]
    @Test
    void countsTheChangedObjects() {
        assertThat(store.resolve(Selector.DEFAULT).objects()).isEmpty();
        assertThat(objects(put(MAIN, ":a a :T ; :p 1 . :b a :T . :c a :U . :d :p 1").orElseThrow()))
                .containsExactly("null 0 1 0", "http://example.org/T 2 0 0", "http://example.org/U 1 0 0");
        // One object gets a different class, one a new value, and one disappears.
        var second = put(MAIN, ":a a :T ; :p 2 . :c a :T, :V . :d :p 1").orElseThrow();
        assertThat(objects(second)).containsExactly("http://example.org/T 0 2 1");
        assertThat(second.objects()).allMatch(count -> count.graph().equals("http://example.org/graph"));
        reopen();
        assertThat(store.commit(second.id())).isEqualTo(second);
        var name = store.createTemporaryBranch(Selector.DEFAULT);
        assertThat(objects(put(name, ":a a :T ; :p 3 . :c a :T, :V . :d :p 1").orElseThrow())).containsExactly("http://example.org/T 0 1 0");
    }

    // [utest->dsn~commit-summary~1]
    @Test
    void aSummaryHasALimit() {
        var classes = new StringBuilder();
        for (int i = 0; i <= Summary.MAX_ENTRIES; i++) {
            classes.append(":a").append(i).append(" a :T").append(i).append(" . ");
        }
        assertThat(objects(put(MAIN, classes.toString()).orElseThrow())).containsExactly("null 101 0 0");
        for (int count : List.of(Summary.MAX_GRAPHS, Summary.MAX_GRAPHS + 1)) {
            var commit = store.commit(MAIN, null, INFO, state -> {
                var changes = new Changes();
                for (int i = 0; i < count; i++) {
                    changes.in(NodeFactory.createURI("http://example.org/" + count + "/" + i)).add(Triple.create(G, G, G));
                }
                return changes;
            }).orElseThrow();
            if (count == Summary.MAX_GRAPHS) {
                assertThat(commit.objects()).hasSize(count);
            } else {
                assertThat(commit.objects()).isNull();
            }
        }
    }

    // [utest->dsn~revert-link~1]
    @Test
    void aRevertRefersToItsCommit() {
        put(MAIN, ":a :p 1");
        var wrong = put(MAIN, ":a :p 2").orElseThrow();
        assertThat(wrong.reverts()).isNull();
        var name = store.createTemporaryBranch(Selector.DEFAULT);
        var step = store.revert(name, wrong.id(), null, INFO, List.of()).orElseThrow();
        assertThat(step.reverts()).isEqualTo(wrong.id());
        put(name, ":a :p 1 . :b :p 1");
        store.merge(MAIN, branch(name), null, INFO);
        reopen();
        // The merge commit is no revert itself, but the history contains the step.
        assertThat(store.reverted(Selector.DEFAULT, at(wrong.id()))).containsExactly(new VersionStore.Reverted(wrong.id(), step.id()));
        var first = store.history(Selector.DEFAULT, commit -> true, 9).getLast();
        put("main", ":a :p 5");
        store.createBranch("other", at(wrong.id()), "Ada");
        assertCode(() -> store.commit("other", null, new VersionStore.NewCommit(null, null, false, step.id()), INFO, state -> new Changes()), Code.INVALID);
        assertCode(() -> store.commit(MAIN, null, new VersionStore.NewCommit(null, null, false, first.id()), INFO, state -> new Changes()), Code.INVALID);
        var own = store.commit(MAIN, null, new VersionStore.NewCommit(null, null, false, wrong.id()), INFO, state -> Changes.replace(state, G, graph(":a :p 1")));
        assertThat(own.orElseThrow().reverts()).isEqualTo(wrong.id());
    }

    // [utest->dsn~revert-link~1]
    @Test
    void theRevertOfAMergeAlsoCancelsTheRevertsInIt() {
        put(MAIN, ":a :p 1");
        var wrong = put(MAIN, ":a :p 2").orElseThrow().id();
        var name = store.createTemporaryBranch(Selector.DEFAULT);
        var step = store.revert(name, wrong, null, INFO, List.of()).orElseThrow().id();
        // A commit of the usual branch comes into the temporary branch. The merge does not bring it.
        var other = put(MAIN, ":a :p 2 . :b :p 1").orElseThrow().id();
        var update = store.merge(name, branch(MAIN), null, INFO).commit().id();
        var merge = store.merge(MAIN, branch(name), null, INFO).commit().id();
        assertThat(store.reverted(Selector.DEFAULT, at(wrong))).containsExactly(new VersionStore.Reverted(wrong, step));
        var cancelled = store.revert(MAIN, merge, null, INFO, List.of()).orElseThrow().id();
        assertContent(Selector.DEFAULT, ":a :p 2 . :b :p 1");
        // The first commit applies again.
        assertThat(store.reverted(Selector.DEFAULT, at(wrong))).extracting(VersionStore.Reverted::commit).containsExactlyInAnyOrder(merge, step, update).doesNotContain(wrong, other);
        assertThat(store.reverted(Selector.DEFAULT, at(wrong))).extracting(VersionStore.Reverted::by).containsOnly(cancelled);
        var again = store.revert(MAIN, cancelled, null, INFO, List.of()).orElseThrow().id();
        assertContent(Selector.DEFAULT, ":a :p 1 . :b :p 1");
        assertThat(store.reverted(Selector.DEFAULT, at(wrong))).containsExactlyInAnyOrder(new VersionStore.Reverted(cancelled, again), new VersionStore.Reverted(wrong, step));
    }

    // [utest->dsn~temporary-branches~2]
    // [utest->dsn~delete-steps~1]
    @Test
    void aMergeBesideTheBranchDoesNotSaveTheSteps() {
        var start = put(MAIN, ":a :p 1").orElseThrow().id();
        long events = events();
        var name = store.createTemporaryBranch(Selector.DEFAULT);
        put(name, ":a :p 2");
        for (var isPermitted : List.of(false, true)) {
            var step = put(name, isPermitted ? ":a :p 4" : ":a :p 3").orElseThrow().id();
            var content = store.state(step).graph(G);
            var merge = store.commit(MAIN, start, new VersionStore.NewCommit(null, step, true), INFO, state -> Changes.replace(state, G, content)).orElseThrow().id();
            assertThat(events()).isEqualTo(events);
            if (!isPermitted) {
                assertThat(store.deleteSteps(name, step, step).commits()).containsExactlyInAnyOrder(step, merge);
                assertContent(branch(name), ":a :p 2");
                continue;
            }
            // This merge is the one new commit of the branch.
            var moved = store.merge(MAIN, at(merge), start, INFO);
            assertThat(moved.result()).isEqualTo(MergeResult.MOVED_BRANCH);
            assertThat(moved.commit().id()).isEqualTo(merge);
        }
        reopen();
        assertContent(Selector.DEFAULT, ":a :p 4");
        assertThat(store.history(Selector.DEFAULT, commit -> true, 9)).extracting(Commit::parents).element(0).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST).hasSize(2).startsWith(start);
    }

    private static RevertChoice choice(String subject, String predicate, RevertChoice.Keep keep) {
        return new RevertChoice(G.toString(), subject == null ? null : "http://example.org/" + subject, predicate == null ? null : "http://example.org/" + predicate, keep);
    }

    private List<VersionException.Conflict> conflicts(UUID commit, RevertChoice... choices) {
        try {
            store.attemptRevert(MAIN, commit, null, List.of(), List.of(choices));
            return List.of();
        } catch (VersionException e) {
            assertThat(e.code()).isEqualTo(Code.MERGE_CONFLICT);
            return e.conflicts();
        }
    }

    private static VersionException.Conflict conflict(String subject, String predicate) {
        var choice = choice(subject, predicate, RevertChoice.Keep.NOW);
        return new VersionException.Conflict(choice.graph(), choice.subject(), choice.predicate());
    }

    // [utest->dsn~revert-choices~1]
    @Test
    void aClientDecidesAboutTheConflictsOfARevert() {
        put(MAIN, ":a a :T ; :p 1 ; :q 1 . :b a :T ; :p 1 . :c a :T ; :p 1 . :e a :T ; :p 1");
        var wrong = put(MAIN, ":a a :T ; :p 2 ; :q 2 . :b a :T ; :p 2 . :c a :T ; :p 2 . :d a :T ; :p 2 . :e a :T ; :p 2").orElseThrow().id();
        // Later, somebody changes two properties, deletes an object and gives a new object a second value.
        put(MAIN, ":a a :T ; :p 3 ; :q 3 . :b a :T ; :p 2 . :d a :T ; :p 2 ; :q 3 . :e a :T ; :p 2 ; :q 9");
        assertThat(conflicts(wrong)).containsExactlyInAnyOrder(conflict("a", "p"), conflict("a", "q"), conflict("c", null), conflict("d", null));
        var now = RevertChoice.Keep.NOW;
        var before = RevertChoice.Keep.BEFORE;
        // Only the open questions are in the answer. Without all answers, nothing happens.
        var some = List.of(choice("a", "p", now), choice("c", null, before));
        assertThat(conflicts(wrong, some.toArray(RevertChoice[]::new))).containsExactlyInAnyOrder(conflict("a", "q"), conflict("d", null));
        var head = store.resolve(Selector.DEFAULT).id();
        assertCode(() -> store.revert(MAIN, wrong, null, INFO, some), Code.MERGE_CONFLICT);
        assertThat(store.resolve(Selector.DEFAULT).id()).isEqualTo(head);

        store.createBranch("other", Selector.DEFAULT, "Ada");
        store.revert(MAIN, wrong, head, INFO, List.of(choice("a", "p", now), choice("a", "q", before), choice("c", null, before), choice("d", null, now)));
        assertContent(Selector.DEFAULT, ":a a :T ; :p 3 ; :q 1 . :b a :T ; :p 1 . :c a :T ; :p 1 . :d a :T ; :p 2 ; :q 3 . :e a :T ; :p 1 ; :q 9");
        // A choice can also keep data that has no conflict. "Before" cancels later changes of the object too.
        store.revert("other", wrong, null, INFO, List.of(choice("a", null, before), choice("b", null, now), choice("c", null, now), choice("d", null, before), choice("e", null, before)));
        assertContent(branch("other"), ":a a :T ; :p 1 ; :q 1 . :b a :T ; :p 2 . :e a :T ; :p 1");
    }

    // [utest->dsn~revert-choices~1]
    @Test
    void eachConflictIsAPossibleChoice() {
        put(MAIN, ":a a :T ; :p 1");
        var second = put(MAIN, ":a a :T, :U ; :p 1").orElseThrow().id();
        // The later property is not a part of the commit. Thus the question is about the object.
        put(MAIN, ":a a :T, :U ; :p 1 ; :q 1");
        assertThat(conflicts(second)).containsExactly(conflict("a", null));
        assertThat(conflicts(second, choice("a", null, RevertChoice.Keep.BEFORE))).isEmpty();
    }

    // [utest->dsn~revert-choices~1]
    @Test
    void rejectsIncorrectChoices() {
        put(MAIN, ":a a :T ; :p 1 . :b :p 1 . :c a :T ; :p 1");
        var wrong = put(MAIN, ":a a :T ; :p 2 . :b :p 1 . :d a :T").orElseThrow().id();
        put(MAIN, ":a a :T ; :p 3 . :b :p 2 . :d a :T");
        var now = RevertChoice.Keep.NOW;
        for (var choices : List.of(List.of(choice("b", null, now)), List.of(choice("a", "q", now)), List.of(choice("x", null, now)),
                List.of(new RevertChoice("http://example.org/other", null, null, now)),
                // A part of an object that one side made or deleted.
                List.of(new RevertChoice(G.toString(), "http://example.org/d", "http://www.w3.org/1999/02/22-rdf-syntax-ns#type", now)), List.of(choice("c", "p", now)),
                List.of(choice("a", "p", now), choice("a", "p", now)), List.of(choice("a", "p", now), choice("a", null, now)), List.of(choice("a", "p", now), choice(null, null, now)))) {
            assertCode(() -> store.attemptRevert(MAIN, wrong, null, List.of(), choices), Code.INVALID);
        }
        for (var choice : List.of(choice(null, "p", now), choice("a", "p", null), new RevertChoice(null, "a", null, now))) {
            assertCode(() -> RevertChoice.of(List.of(choice)), Code.INVALID);
        }
    }

    // [utest->dsn~revert-choices~1]
    @Test
    void aChoiceCanApplyToACompleteGraph() {
        put(MAIN, ":a a :T ; :p 1");
        var deleted = put(MAIN, "").orElseThrow().id();
        put(MAIN, ":a a :T ; :p 2 . :b a :T");
        assertThat(conflicts(deleted)).containsExactly(conflict(null, null));
        assertCode(() -> store.attemptRevert(MAIN, deleted, null, List.of(), List.of(choice("a", null, RevertChoice.Keep.NOW))), Code.INVALID);
        assertThat(store.revert(MAIN, deleted, null, INFO, List.of(choice(null, null, RevertChoice.Keep.NOW)))).isEmpty();
        store.revert(MAIN, deleted, null, INFO, List.of(choice(null, null, RevertChoice.Keep.BEFORE)));
        assertContent(Selector.DEFAULT, ":a a :T ; :p 1");
    }

    // [utest->dsn~delete-steps~1]
    @Test
    void deletesTheStepsOfATemporaryBranch() {
        var start = put(MAIN, ":a :p 1").orElseThrow().id();
        long events = events();
        var name = store.createTemporaryBranch(Selector.DEFAULT);
        var steps = new ArrayList<UUID>();
        for (int i = 2; i < 7; i++) {
            steps.add(put(name, ":a :p " + i).orElseThrow().id());
        }
        var beside = store.commit(name, null, new VersionStore.NewCommit(null, null, true), INFO, state -> Changes.replace(state, G, graph(":a :p 9"))).orElseThrow().id();
        // A different temporary branch contains the first four steps.
        var other = store.createTemporaryBranch(at(steps.get(3)));
        var last = steps.getLast();
        assertCode(() -> store.deleteSteps(name, steps.get(2), null), Code.INVALID);
        assertCode(() -> store.deleteSteps(name, steps.get(2), steps.get(3)), Code.PRECONDITION_FAILED);
        assertCode(() -> store.deleteSteps(name, UUID.randomUUID(), last), Code.NOT_FOUND);
        assertCode(() -> store.deleteSteps(name, start, last), Code.INVALID);
        assertCode(() -> store.deleteSteps(name, beside, last), Code.INVALID);
        assertCode(() -> store.deleteSteps(MAIN, start, start), Code.INVALID);
        assertCode(() -> store.deleteSteps("none", start, start), Code.NOT_FOUND);

        var result = store.deleteSteps(name, steps.get(2), last);
        assertThat(result.head().id()).isEqualTo(steps.get(1));
        assertThat(result.commits()).containsExactlyInAnyOrder(last, beside);
        assertContent(branch(name), ":a :p 3");
        assertContent(branch(other), ":a :p 5");
        assertCode(() -> store.commit(last), Code.NOT_FOUND);
        assertThat(store.history(branch(name), commit -> true, 9)).extracting(Commit::id).startsWith(steps.get(1), steps.getFirst(), start);
        // The branch continues, and the database gets only the steps that stay.
        put(name, ":a :p 3 . :b :p 1");
        store.merge(MAIN, branch(name), null, INFO);
        assertContent(Selector.DEFAULT, ":a :p 3 . :b :p 1");
        assertThat(events()).isEqualTo(events + 4);
        // A saved step stays in the history.
        var newest = store.resolve(branch(name)).id();
        assertCode(() -> store.deleteSteps(name, newest, newest), Code.INVALID);
        reopen();
        assertThat(store.contains(Selector.DEFAULT, steps.get(1))).isTrue();
        assertCode(() -> store.commit(steps.get(2)), Code.NOT_FOUND);
    }

    // [utest->dsn~delete-steps~1]
    @Test
    void theDeletionOfAMergeKeepsTheOtherBranch() {
        put(MAIN, ":a :p 1");
        var name = store.createTemporaryBranch(Selector.DEFAULT);
        var other = store.createTemporaryBranch(Selector.DEFAULT);
        put(name, ":a :p 2");
        var foreign = put(other, ":a :p 1 . :b :p 1").orElseThrow().id();
        var merged = store.merge(name, branch(other), null, INFO).commit().id();
        assertContent(branch(name), ":a :p 2 . :b :p 1");
        // The commit of the other branch is no step of this one.
        assertCode(() -> store.deleteSteps(name, foreign, merged), Code.INVALID);
        assertThat(store.deleteSteps(name, merged, merged).commits()).containsExactly(merged);
        assertContent(branch(name), ":a :p 2");
        assertContent(branch(other), ":a :p 1 . :b :p 1");
        var all = store.history(branch(name), commit -> true, 1).getFirst().id();
        store.deleteSteps(name, all, all);
        assertContent(branch(name), ":a :p 1");
    }

    // [utest->dsn~delete-steps~1]
    @Test
    void aDeletionAndAChangeAtTheSameTimeDoNotMix() throws Exception {
        put(MAIN, ":a :p 1");
        try (var threads = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < 50; round++) {
                var name = store.createTemporaryBranch(Selector.DEFAULT);
                var step = put(name, ":a :p 2").orElseThrow().id();
                var results = new ArrayList<Future<Boolean>>();
                for (Runnable action : List.<Runnable>of(() -> store.deleteSteps(name, step, step),
                        () -> store.commit(name, step, INFO, state -> Changes.replace(state, G, graph(":a :p 3"))))) {
                    results.add(threads.submit(() -> {
                        try {
                            action.run();
                            return true;
                        } catch (VersionException e) {
                            assertThat(e.code()).isEqualTo(Code.PRECONDITION_FAILED);
                            return false;
                        }
                    }));
                }
                // Exactly one of them wins.
                assertThat(results.get(0).get()).isNotEqualTo(results.get(1).get());
                assertContent(branch(name), results.get(0).get() ? ":a :p 1" : ":a :p 3");
            }
        }
    }

    // [utest->dsn~temporary-branches~2]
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
        return new GraphCopies(List.of(new GraphCopies.Source(source, graphs)), changes);
    }

    static Datasets datasets(EventLogs logs) {
        return new Datasets(logs, Clock.systemUTC(), new StoreSettings(null, null, null, Duration.ZERO, Duration.ofHours(1), "", null, TestSettings.temporaryData(), 32, null, null, null, 10_000, null, null, Duration.ZERO, null, null));
    }

    // [utest->dsn~graph-copies~2]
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

    // [utest->dsn~graph-copies~2]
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
        var target = datasets.get("copy").createTemporaryBranch(Selector.DEFAULT);
        assertCode(() -> datasets.copy("copy", target, null, null, INFO, copyOf("grid", commit, G)), Code.INVALID);
        var known = datasets.get("copy").branches().get(MAIN);
        assertCode(() -> datasets.copy("copy", MAIN, null, known, INFO, copyOf("grid", commit, G)), Code.EXISTS);
        assertThat(datasets.get("copy").state(Selector.DEFAULT).names()).isEmpty();

        var request = copyOf("grid", commit, G);
        var bytes = new java.io.ByteArrayOutputStream();
        request.write(bytes);
        var read = GraphCopies.read(new java.io.ByteArrayInputStream(bytes.toByteArray()));
        assertThat(read.sources()).isEqualTo(request.sources());
        assertThat(read.changes().additions()).isEqualTo(1);
        assertCode(() -> GraphCopies.read(new java.io.ByteArrayInputStream(bytes.toByteArray(), 0, 20)), Code.INVALID);
    }

    // [utest->dsn~graph-copies~2]
    @Test
    void copiesGraphsOfTwoDatasetsWithOneCommit() {
        var datasets = datasets(logs);
        store = datasets.get("grid");
        var one = put(MAIN, ":a :p 1").orElseThrow().id();
        datasets.create("hours");
        var hour = NodeFactory.createURI("http://example.org/hour");
        var two = datasets.get("hours").commit(MAIN, null, INFO, state -> Changes.replace(state, hour, graph(":a :p 2"))).orElseThrow().id();
        datasets.create("copy");
        var sources = List.of(new GraphCopies.Source("grid", java.util.Map.of(G, one)), new GraphCopies.Source("hours", java.util.Map.of(hour, two)));
        var commit = datasets.copy("copy", MAIN, null, null, INFO, new GraphCopies(sources, new Changes()));
        assertThat(commit.graphs()).containsExactlyInAnyOrder(G.getURI(), hour.getURI());
        assertThat(datasets(logs).get("copy").state(Selector.DEFAULT).graph(hour).isIsomorphicWith(graph(":a :p 2"))).isTrue();
        assertCode(() -> new GraphCopies(List.of(sources.getFirst(), new GraphCopies.Source("hours", java.util.Map.of(G, two))), new Changes()), Code.INVALID);
    }

    // [utest->dsn~kept-commits~1]
    @Test
    void keepsACommitOfATemporaryBranch() {
        var datasets = datasets(logs);
        store = datasets.get("grid");
        put(MAIN, ":a :p 1");
        var name = store.createTemporaryBranch(Selector.DEFAULT);
        put(name, ":a :p 2");
        var kept = put(name, ":a :p 3").orElseThrow().id();
        var later = put(name, ":a :p 4").orElseThrow().id();
        store.keep(kept);
        store.keep(kept);
        datasets.create("copy");
        datasets.copy("copy", MAIN, null, null, INFO, copyOf("grid", kept, G));
        store.deleteBranch(name, false, "test");
        for (var server : List.of(datasets, datasets(logs))) {
            assertThat(server.get("grid").state(kept).graph(G).isIsomorphicWith(graph(":a :p 3"))).isTrue();
            assertThat(server.get("grid").state(Selector.DEFAULT).graph(G).isIsomorphicWith(graph(":a :p 1"))).isTrue();
            assertCode(() -> server.get("grid").commit(later), Code.NOT_FOUND);
            assertCode(() -> server.get("grid").keep(later), Code.NOT_FOUND);
        }
        assertThat(datasets.get("copy").state(Selector.DEFAULT).graph(G).isIsomorphicWith(graph(":a :p 3"))).isTrue();
    }

    /** A server that does not use the graphs of the test. */
    EventLogs otherServer() {
        return logs;
    }

    // [utest->dsn~snapshots~4]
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

    // [utest->dsn~delete-data~3]
    @Test
    void theDeletionOfABranchKeepsUnsavedWork() {
        put(MAIN, ":a :p 1");
        store.createBranch("study", Selector.DEFAULT, "Ada");
        put("study", ":a :p 2");
        var edit = store.createTemporaryBranch(branch("study"));
        put(edit, ":a :p 3");
        assertThatThrownBy(() -> store.deleteBranch("study", true, "Bob")).isInstanceOf(VersionException.class).hasMessageContaining("unsaved");
        assertContent(branch(edit), ":a :p 3");
        assertContent(branch("study"), ":a :p 2");
        // An administrator can decide that the work is not necessary.
        assertThat(store.deleteBranch("study", true, true, "Bob")).hasSize(2);
        assertThat(store.isBranch(edit)).isFalse();

        // A temporary branch without a change contains no work, and the work of a saved branch is not lost.
        store.createBranch("study", Selector.DEFAULT, "Ada");
        put("study", ":a :p 2");
        store.createTemporaryBranch(branch("study"));
        var other = store.createTemporaryBranch(Selector.DEFAULT);
        put(other, ":a :p 4");
        assertThat(store.deleteBranch("study", true, "Bob")).hasSize(1);
        assertContent(branch(other), ":a :p 4");
    }

    // [utest->dsn~delete-data~3]
    @Test
    void forgottenWorkDoesNotStopADeletionForEver() {
        put(MAIN, ":a :p 1");
        store.createBranch("study", Selector.DEFAULT, "Ada");
        put("study", ":a :p 2");
        put(store.createTemporaryBranch(branch("study")), ":a :p 3");
        assertCode(() -> store.deleteBranch("study", true, "Bob"), Code.IN_USE);
        store.discardUnused(java.time.Duration.ZERO);
        assertThat(store.deleteBranch("study", true, "Bob")).hasSize(1);
    }

    // [utest->dsn~database-setting~3]
    @Test
    void aLongChangeDoesNotStopTheReadersWithoutEnd() throws Exception {
        var own = new VersionStore(logs.open("grid"), clock, "", java.time.Duration.ofMillis(50));
        var started = new java.util.concurrent.CountDownLatch(1);
        var end = new java.util.concurrent.CountDownLatch(1);
        var change = Thread.startVirtualThread(() -> own.commit(MAIN, null, INFO, state -> {
            started.countDown();
            try {
                end.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return new Changes();
        }));
        started.await();
        assertCode(own::refresh, Code.BUSY);
        // A read of a known version does not wait.
        assertThat(own.state(Selector.DEFAULT).size()).isZero();
        end.countDown();
        change.join();
        own.refresh();
    }

    /** The temporary branch has no commits of its own. Thus it only moves, and the database gets no event. */
    // [utest->dsn~temporary-branches~2]
    @Test
    void aTemporaryBranchGetsNewDataOfItsBranch() {
        var start = put(MAIN, ":a :p 1").orElseThrow();
        var name = store.createTemporaryBranch(Selector.DEFAULT);
        var next = put(MAIN, ":a :p 2").orElseThrow();
        long events = events();
        assertThat(store.merge(name, Selector.DEFAULT, null, INFO)).isEqualTo(new VersionStore.Merged(MergeResult.MOVED_BRANCH, next));
        assertThat(events()).isEqualTo(events);
        assertContent(branch(name), ":a :p 2");
        var edit = put(name, ":a :p 3").orElseThrow();
        assertThat(store.resolve(new Selector(name, null, null, start.time()))).isEqualTo(start);
        assertThat(store.resolve(new Selector(name, null, null, edit.time()))).isEqualTo(edit);
        assertCode(() -> store.resolve(new Selector(name, null, null, Instant.EPOCH)), Code.NOT_FOUND);
        // Only the edit disappears together with the branch.
        assertThat(store.deleteBranch(name, false, "Ada")).containsExactly(edit.id());
        assertContent(Selector.DEFAULT, ":a :p 2");
    }

    /** A different server is always faster. The change must stop, and it must not leave a commit that is not in the database. */
    // [utest->dsn~more-servers~2]
    // [utest->dsn~atomic-commits~3]
    @Test
    void aChangeThatNeverWinsHasNoEffect() {
        var before = put(MAIN, ":a :p 1").orElseThrow();
        var log = logs.open("grid");
        var other = new VersionStore(log, Clock.systemUTC());
        var isSlow = new java.util.concurrent.atomic.AtomicBoolean(true);
        var attempts = new java.util.concurrent.atomic.AtomicInteger();
        store = new VersionStore((EventLog) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {EventLog.class}, (proxy, method, arguments) -> {
            if (method.getName().equals("append") && isSlow.get()) {
                other.createTag("t" + attempts.incrementAndGet(), Selector.DEFAULT, "Bob");
            }
            try {
                return method.invoke(log, arguments);
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw e.getCause();
            }
        }), clock);
        var id = Uuid7.create(Instant.now());
        var options = new VersionStore.NewCommit(id, null, false);
        assertThatThrownBy(() -> store.commit(MAIN, null, options, INFO, state -> Changes.replace(state, G, graph(":a :p 2")))).isInstanceOf(EventLog.OutdatedException.class);
        assertThat(attempts.get()).isGreaterThan(1);
        assertThat(store.branches()).containsEntry(MAIN, before.id());
        assertCode(() -> store.state(id), Code.NOT_FOUND);
        assertContent(Selector.DEFAULT, ":a :p 1");
        isSlow.set(false);
        assertThat(store.commit(MAIN, before.id(), options, INFO, state -> Changes.replace(state, G, graph(":a :p 3")))).isPresent();
        assertThat(store.tags()).hasSize(attempts.get());
        reopen();
        assertContent(Selector.DEFAULT, ":a :p 3");
    }

    // [utest->dsn~database-setting~3]
    @Test
    void aStopOfTheServerEndsTheWait() {
        Thread.currentThread().interrupt();
        try {
            assertCode(store::refresh, Code.BUSY);
        } finally {
            // The caller must see the interruption also.
            assertThat(Thread.interrupted()).isTrue();
        }
        store.refresh();
    }

    private static Node hour(int hour) {
        return NodeFactory.createURI("http://example.org/SSH:20260101T" + (10 + hour) + "0000Z");
    }

    private static Graph values(int hour) {
        var graph = org.apache.jena.graph.GraphMemFactory.createDefaultGraphSameTerm();
        for (int i = 0; i < 1500; i++) {
            graph.add(NodeFactory.createURI("urn:d" + i), G, NodeFactory.createLiteralString(i < 100 ? hour + "." + i : "x"));
        }
        return graph;
    }

    /** New graphs with the last one as the base of all others, in the form that a client sends. */
    static Changes createdHours(int first, int last) {
        var graphs = java.util.stream.IntStream.range(first, last).mapToObj(VersionStoreTest::values).toList();
        var changes = new Changes();
        var members = io.github.arnebdt.cimnemom.version.GraphSeries.arrange(graphs);
        for (int i = members.size() - 1; i >= 0; i--) {
            var member = members.get(i);
            changes.create(hour(first + i), member.graph(), new Changes.Created(member.isComplete() ? null : hour(first + member.base()), member.change()));
        }
        var bytes = new java.io.ByteArrayOutputStream();
        io.github.arnebdt.cimnemom.data.Blobs.writeChanges(changes, bytes);
        return io.github.arnebdt.cimnemom.data.Blobs.readFinalChanges(new java.io.ByteArrayInputStream(bytes.toByteArray()));
    }

    private void assertHours(UUID commit, int number) {
        for (int i = 0; i < number; i++) {
            assertThat(store.state(at(commit)).graph(hour(i)).find().toSet()).isEqualTo(values(i).find().toSet());
        }
    }

    // [utest->dsn~created-graphs~1]
    @Test
    void newGraphsWithABaseGiveTheSameVersionsAsCompleteGraphs() {
        var commit = store.commit(MAIN, null, INFO, state -> createdHours(0, 4)).orElseThrow();
        assertThat(commit.additions()).isEqualTo(6000);
        assertThat(commit.deletions()).isZero();
        assertThat(commit.graphs()).hasSize(4);
        var complete = store.commit(MAIN, null, INFO, state -> {
            var changes = new Changes();
            for (int i = 0; i < 4; i++) {
                changes.graphs().putAll(Changes.replace(DatasetState.EMPTY, NodeFactory.createURI("http://example.org/other" + i), values(i)).graphs());
            }
            return changes;
        }).orElseThrow();
        assertThat(complete.additions()).isEqualTo(commit.additions());
        assertThat(complete.objects().getFirst().changed()).isEqualTo(commit.objects().getFirst().changed()).isEqualTo(1500);
        // An edit of the last hour, which is the base of the others, changes no other hour.
        var edit = store.commit(MAIN, null, INFO, state -> Changes.replace(state, hour(3), graph(":a :p 1"))).orElseThrow();
        var small = store.commit(MAIN, null, INFO, state -> {
            var changes = new Changes();
            changes.in(hour(1)).add(Triple.create(G, G, G));
            return changes;
        }).orElseThrow();
        for (int round = 0; round < 2; round++) {
            assertHours(commit.id(), 4);
            assertHours(edit.id(), 3);
            assertThat(store.state(at(edit.id())).size(hour(3))).isEqualTo(1);
            assertThat(store.state(at(small.id())).size(hour(1))).isEqualTo(1501);
            assertThat(store.changes(commit.id()).graphs().get(hour(0)).additions()).isEqualTo(values(0).find().toSet());
            assertThat(store.changes(commit.id()).deletions()).isZero();
            assertThat(store.changesSince(at(small.id()), at(commit.id()), name -> true).changes().graphs().keySet()).contains(hour(1), hour(3)).doesNotContain(hour(0), hour(2));
            reopen();
        }
    }

    // [utest->dsn~created-graphs~1]
    @Test
    void aNewGraphMustNotExist() {
        var head = store.commit(MAIN, null, INFO, state -> createdHours(0, 2)).orElseThrow().id();
        assertCode(() -> store.commit(MAIN, null, INFO, state -> createdHours(1, 4)), Code.INVALID);
        assertCode(() -> store.attempt(MAIN, null, state -> createdHours(1, 4)), Code.INVALID);
        assertThat(store.resolve(Selector.DEFAULT).id()).isEqualTo(head);
        // The client must know first that the branch moved.
        assertCode(() -> store.commit(MAIN, UUID.randomUUID(), INFO, state -> createdHours(1, 4)), Code.PRECONDITION_FAILED);
        assertThat(store.attempt(MAIN, head, state -> createdHours(2, 4)).changes().additions()).isEqualTo(3000);
        store.commit(MAIN, head, INFO, state -> createdHours(2, 4));
        assertHours(store.resolve(Selector.DEFAULT).id(), 4);
    }

    // [utest->dsn~created-graphs~1]
    @Test
    void aTemporaryBranchAlsoGetsNewGraphs() {
        var name = store.createTemporaryBranch(Selector.DEFAULT);
        var commit = store.commit(name, null, INFO, state -> createdHours(0, 3)).orElseThrow().id();
        assertHours(commit, 3);
        store.commit(name, null, INFO, state -> Changes.replace(state, hour(2), graph(":a :p 1")));
        store.merge(MAIN, branch(name), null, INFO);
        reopen();
        assertHours(store.resolve(Selector.DEFAULT).id(), 2);
        assertThat(store.state(Selector.DEFAULT).size(hour(2))).isEqualTo(1);
    }

    /** A trial changes nothing. Thus it does not wait for a long change of the same dataset. */
    // [utest->dsn~trial~3]
    @Test
    void aTrialDoesNotWaitForAChange() throws Exception {
        var first = put(MAIN, ":a :p 1").orElseThrow();
        store.createBranch("work", Selector.DEFAULT, "Ada");
        put("work", ":a :p 1, 2");
        var isWriting = new CountDownLatch(1);
        var end = new CountDownLatch(1);
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var change = threads.submit(() -> store.commit(MAIN, null, INFO, state -> {
                isWriting.countDown();
                try {
                    end.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return Changes.replace(state, G, graph(":a :p 3"));
            }));
            try {
                assertThat(isWriting.await(20, TimeUnit.SECONDS)).isTrue();
                var trials = threads.submit(() -> {
                    assertThat(store.attempt(MAIN, first.id(), state -> Changes.replace(state, G, graph(":a :p 4"))).head()).isEqualTo(first);
                    assertThat(store.attemptMerge(MAIN, branch("work"), null, List.of()).head()).isEqualTo(first);
                    assertThat(store.attemptRevert(MAIN, first.id(), null, List.of(), List.of()).head()).isEqualTo(first);
                });
                trials.get(10, TimeUnit.SECONDS);
            } finally {
                end.countDown();
            }
            var next = change.get(20, TimeUnit.SECONDS).orElseThrow();
            // The commit after the trial examines the newest state again.
            assertCode(() -> store.commit(MAIN, first.id(), INFO, state -> Changes.replace(state, G, graph(":a :p 4"))), Code.PRECONDITION_FAILED);
            assertThat(store.attempt(MAIN, next.id(), state -> new Changes()).head()).isEqualTo(next);
        }
    }

    /** Do an action while a change holds the lock of a dataset. The change itself then has no effect. */
    private static void duringAChange(VersionStore server, Runnable action) throws Exception {
        var isWriting = new CountDownLatch(1);
        var end = new CountDownLatch(1);
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var change = threads.submit(() -> server.commit(MAIN, null, INFO, state -> {
                isWriting.countDown();
                try {
                    end.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return new Changes();
            }));
            try {
                assertThat(isWriting.await(20, TimeUnit.SECONDS)).isTrue();
                threads.submit(action).get(20, TimeUnit.SECONDS);
            } finally {
                end.countDown();
            }
            change.get(20, TimeUnit.SECONDS);
        }
    }

    /** The trial does not wait. The commit after it must not wait without end, because the client stops to wait and then does not know the result. */
    // [utest->dsn~database-setting~3]
    // [utest->dsn~trial~3]
    @Test
    void aChangeBehindASlowChangeHasALimit() throws Exception {
        var first = put(MAIN, ":a :p 1").orElseThrow();
        var own = new VersionStore(logs.open("grid"), clock, "", Duration.ofMillis(100));
        duringAChange(own, () -> {
            assertThat(own.attempt(MAIN, first.id(), state -> Changes.replace(state, G, graph(":a :p 2"))).head()).isEqualTo(first);
            assertCode(() -> own.commit(MAIN, first.id(), INFO, state -> Changes.replace(state, G, graph(":a :p 2"))), Code.BUSY);
            assertCode(() -> own.commit(MAIN, null, INFO, state -> Changes.replace(state, G, graph(":a :p 2"))), Code.BUSY);
            assertCode(() -> own.createTag("v1", Selector.DEFAULT, "Ada"), Code.BUSY);
        });
        own.refresh();
        assertThat(own.branches()).containsEntry(MAIN, first.id());
        assertThat(own.tags()).isEmpty();
        assertThat(own.commit(MAIN, first.id(), INFO, state -> Changes.replace(state, G, graph(":a :p 2")))).isPresent();
    }

    /** The commit after the trial does not examine the source again. Thus the trial must know its newest commit. */
    // [utest->dsn~trial~3]
    // [utest->dsn~more-servers~2]
    @Test
    void aTrialOfAMergeSeesTheSourceOfADifferentServer() throws Exception {
        put(MAIN, ":a :p 1");
        store.createBranch("work", Selector.DEFAULT, "Ada");
        var other = new VersionStore(logs.open("grid"), Clock.systemUTC());
        var own = new VersionStore(logs.open("grid"), clock, "", Duration.ofMillis(100));
        duringAChange(own, () -> {
            other.commit(MAIN, null, INFO, state -> Changes.replace(state, NodeFactory.createURI("http://example.org/more"), graph(":b :p 1")));
            // An event about a different name does not stop the trial.
            assertThat(own.attemptMerge(MAIN, branch("work"), null, List.of()).result()).isEqualTo(MergeResult.NOTHING_TO_DO);
            other.commit("work", null, INFO, state -> Changes.replace(state, G, graph(":a :p 2")));
            assertCode(() -> own.attemptMerge(MAIN, branch("work"), null, List.of()), Code.BUSY);
        });
        assertThat(own.attemptMerge(MAIN, branch("work"), null, List.of()).from().id()).isEqualTo(other.branches().get("work"));
    }

    // [utest->dsn~commit-origin~1]
    @Test
    void aCommitBelongsToTheFirstBranchWithIt() {
        var start = put(MAIN, ":a :p 1").orElseThrow();
        store.createBranch("one", Selector.DEFAULT, "Ada");
        store.createBranch("two", Selector.DEFAULT, "Ada");
        assertThat(store.origin(start.id())).contains(MAIN);
        var first = put("one", ":a :p 2").orElseThrow();
        var second = put("one", ":a :p 3").orElseThrow();
        // This merge only moves the branch.
        assertThat(store.merge("two", branch("one"), null, INFO).result()).isEqualTo(MergeResult.MOVED_BRANCH);
        store.createBranch("three", branch("one"), "Ada");
        var next = put("two", ":a :p 4").orElseThrow();
        // The branch gets this commit some time later than its start.
        var beside = store.commit("three", null, new VersionStore.NewCommit(Uuid7.create(Instant.now()), null, true), INFO, state -> Changes.replace(state, G, graph(":a :p 5"))).orElseThrow();
        assertThat(store.origin(beside.id())).isEmpty();
        store.merge("three", at(beside.id()), null, INFO);
        store.createBranch("four", branch("three"), "Ada");
        for (int round = 0; round < 2; round++) {
            assertThat(store.origin(first.id())).contains("one");
            assertThat(store.origin(second.id())).contains("one");
            assertThat(store.origin(next.id())).contains("two");
            assertThat(store.origin(beside.id())).contains("three");
            reopen();
        }
        assertCode(() -> store.origin(UUID.randomUUID()), Code.NOT_FOUND);
    }
}
