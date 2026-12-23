package io.github.arnebdt.cimnemom.version;

import static io.github.arnebdt.cimnemom.version.Selector.MAIN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionStore.MergeResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VersionStoreTest {

    private static final Node G = NodeFactory.createURI("http://example.org/graph");
    private static final Commit.Info INFO = new Commit.Info("Ada", "a test");
    private static final Instant START = Instant.parse("2026-12-24T08:00:00Z");

    @TempDir
    Path directory;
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

    @BeforeEach
    void open() throws IOException {
        store = new VersionStore(directory, clock);
    }

    @AfterEach
    void close() throws IOException {
        store.close();
    }

    private void reopen() throws IOException {
        store.close();
        open();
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

    // [utest->dsn~atomic-commits~1]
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

    // [utest->dsn~atomic-commits~1]
    @Test
    void aChangeWithoutEffectMakesNoCommit() {
        put(MAIN, ":a :p 1");
        assertThat(put(MAIN, ":a :p 1")).isEmpty();
        assertThat(store.history(Selector.DEFAULT, c -> true, 10)).hasSize(2);
    }

    // [utest->dsn~atomic-commits~1]
    @Test
    void anExceptionInAChangeHasNoEffect() {
        var before = put(MAIN, ":a :p 1").orElseThrow();
        assertThatThrownBy(() -> store.commit(MAIN, null, INFO, state -> {
            throw new IllegalStateException();
        })).isInstanceOf(IllegalStateException.class);
        assertThat(store.branches()).containsEntry(MAIN, before.id());
        assertContent(Selector.DEFAULT, ":a :p 1");
    }

    // [utest->dsn~atomic-commits~1]
    @Test
    void aClientCanProtectItsChangeFromLaterCommits() {
        var first = put(MAIN, ":a :p 1").orElseThrow();
        put(MAIN, ":a :p 2");
        assertCode(() -> store.commit(MAIN, first.id(), INFO, state -> Changes.replace(state, G, graph(":a :p 3"))),
                Code.PRECONDITION_FAILED);
        assertContent(Selector.DEFAULT, ":a :p 2");
    }

    // [utest->dsn~version-selection~1]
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

    // [utest->dsn~immutable-states~1]
    @Test
    void aStateNeverChanges() {
        put(MAIN, ":a :p 1");
        var before = store.state(Selector.DEFAULT);
        put(MAIN, ":a :p 2");
        assertThat(before.graph(G).isIsomorphicWith(graph(":a :p 1"))).isTrue();
        assertThatThrownBy(() -> before.asDataset().getGraph(G).add(Triple.create(G, G, G))).isInstanceOf(RuntimeException.class);
    }

    // [utest->dsn~immutable-states~1]
    @Test
    void manyDifferencesGiveTheSameContentAsOneCopy() {
        var random = new java.util.Random(7);
        var expected = new java.util.HashSet<Triple>();
        var state = GraphState.EMPTY;
        for (int round = 0; round < 60; round++) {
            var change = new GraphChange();
            for (int i = 0; i < 1000; i++) {
                var triple = Triple.create(NodeFactory.createURI("urn:s" + random.nextInt(8000)), G, G);
                if (random.nextBoolean()) {
                    change.add(triple);
                } else {
                    change.delete(triple);
                }
            }
            var previous = state;
            state = state.apply(change.effectiveOn(state.view()));
            expected.addAll(change.additions());
            expected.removeAll(change.deletions());
            assertThat(state.view().stream().toList()).hasSameSizeAs(expected).allMatch(expected::contains);
            assertThat(state.size()).isEqualTo(expected.size());
            var difference = previous.changesTo(state);
            assertThat(difference).isEqualTo(change.effectiveOn(previous.view()));
        }
    }

    // [utest->dsn~commit-log~1]
    // [utest->dsn~old-states~1]
    @Test
    void allVersionsExistAfterARestart() throws IOException {
        var commits = new java.util.ArrayList<Commit>();
        for (int i = 0; i < 40; i++) {
            commits.add(put(MAIN, ":a :p " + i + " . :b :q \"ü\\n\"@de, [] .").orElseThrow());
        }
        store.createBranch("other", at(commits.get(5).id()), "Ada");
        store.createBranch("gone", Selector.DEFAULT, "Ada");
        store.deleteBranch("gone", "Ada");
        store.createTag("t", at(commits.get(7).id()), "Ada");
        reopen();
        assertThat(store.branches()).containsOnlyKeys(MAIN, "other").containsEntry("other", commits.get(5).id());
        assertThat(store.tags()).containsEntry("t", commits.get(7).id());
        for (int i = 0; i < 40; i++) {
            assertThat(store.commit(commits.get(i).id())).isEqualTo(commits.get(i));
            assertContent(at(commits.get(i).id()), ":a :p " + i + " . :b :q \"ü\\n\"@de, [] .");
        }
    }

    // [utest->dsn~commit-log~1]
    @Test
    void anIncompleteLastEventHasNoEffect() throws IOException {
        put(MAIN, ":a :p 1");
        store.close();
        var log = directory.resolve("log.jsonl");
        var complete = Files.readAllBytes(log);
        Files.write(log, "{\"type\":\"BRANCH\",\"na".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        open();
        assertContent(Selector.DEFAULT, ":a :p 1");
        assertThat(Files.readAllBytes(log)).isEqualTo(complete);
        put(MAIN, ":a :p 2");
        reopen();
        assertContent(Selector.DEFAULT, ":a :p 2");
    }

    // [utest->dsn~commit-log~1]
    @Test
    void twoStoresCannotUseTheSameDirectory() {
        assertThatThrownBy(() -> new VersionStore(directory, clock)).isInstanceOfAny(IOException.class, java.nio.channels.OverlappingFileLockException.class);
    }

    @Test
    void checksTheNamesOfBranchesAndTags() {
        for (var name : new String[] {"", "..", "a/b", ".a", "a ", "a.", "ä", "-a"}) {
            assertCode(() -> store.createBranch(name, Selector.DEFAULT, null), Code.INVALID);
        }
        store.createBranch("a.b-c_1", Selector.DEFAULT, null);
        assertCode(() -> store.createBranch("a.b-c_1", Selector.DEFAULT, null), Code.EXISTS);
        assertCode(() -> store.deleteBranch(MAIN, null), Code.INVALID);
    }

    // [utest->dsn~three-way-merge~1]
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

    // [utest->dsn~three-way-merge~1]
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

    // [utest->dsn~three-way-merge~1]
    @Test
    void differentValuesOfOnePropertyAreAConflict() {
        assertMergeConflict(":a :p 1 ; :q 1", ":a :p 2 ; :q 1", ":a :p 3 ; :q 1", "a", "p");
    }

    // [utest->dsn~three-way-merge~1]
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

    // [utest->dsn~model-header-update~1]
    @Test
    void aChangedModelGetsANewIri() {
        var md = "PREFIX md: <http://iec.ch/TC57/61970-552/ModelDescription/1#> ";
        put(MAIN, ":a :p 1 .");
        store.commit(MAIN, null, INFO, state -> Changes.replace(state, G, RDFParser.fromString(md + """
                PREFIX : <http://example.org/>
                :m1 a md:FullModel ; md:Model.version "007" ; md:Model.profile "P" ; md:Model.Supersedes :m0 .
                :a :p 1 .""", Lang.TURTLE).toGraph()));
        assertThat(ModelHeaders.model(store.state(Selector.DEFAULT).graph(G))).contains(NodeFactory.createURI("http://example.org/m1"));
        var insert = new Changes();
        insert.in(G).add(Triple.create(G, G, G));
        store.commit(MAIN, null, INFO, state -> insert);
        var graph = store.state(Selector.DEFAULT).graph(G);
        var model = ModelHeaders.model(graph).orElseThrow();
        assertThat(model.getURI()).startsWith("urn:uuid:");
        assertThat(graph.find(model, ModelHeaders.SUPERSEDES, Node.ANY).toList())
                .singleElement().extracting(Triple::getObject).isEqualTo(NodeFactory.createURI("http://example.org/m1"));
        assertThat(graph.contains(model, ModelHeaders.VERSION, NodeFactory.createLiteralString("008"))).isTrue();
        assertThat(graph.contains(model, ModelHeaders.PROFILE, NodeFactory.createLiteralString("P"))).isTrue();
        assertThat(graph.contains(NodeFactory.createURI("http://example.org/m1"), Node.ANY, Node.ANY)).isFalse();

        // Each branch gives the model a different IRI. This is not a conflict.
        store.createBranch("work", Selector.DEFAULT, "Ada");
        for (var name : new String[] {MAIN, "work"}) {
            var change = new Changes();
            change.in(G).add(Triple.create(NodeFactory.createURI("http://example.org/" + name), G, G));
            store.commit(name, null, INFO, state -> change);
        }
        store.merge(MAIN, branch("work"), null, INFO);
        assertThat(store.state(Selector.DEFAULT).graph(G).find(Node.ANY, ModelHeaders.VERSION, Node.ANY).toList())
                .singleElement().extracting(t -> t.getObject().getLiteralLexicalForm()).isEqualTo("010");
    }

    @Test
    void timesNeverGoBack() {
        var first = put(MAIN, ":a :p 1").orElseThrow();
        clock.now = START.minus(Duration.ofDays(1));
        assertThat(put(MAIN, ":a :p 2").orElseThrow().time()).isEqualTo(first.time());
    }
}
