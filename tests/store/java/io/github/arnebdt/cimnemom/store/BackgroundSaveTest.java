package io.github.arnebdt.cimnemom.store;

import static io.github.arnebdt.cimnemom.version.Selector.MAIN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.data.GraphCopies;
import io.github.arnebdt.cimnemom.store.SaveQueue.State;
import io.github.arnebdt.cimnemom.store.log.EventLog;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.MemoryEventLogs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Commits that all users can read before the database contains them. The tests stop, delay or damage the save. */
// [utest->dsn~background-saving~2]
@Timeout(120)
class BackgroundSaveTest {

    static final Node G = NodeFactory.createURI("http://example.org/graph");
    private static final Node P = NodeFactory.createURI("http://example.org/p");
    private static final Commit.Info INFO = new Commit.Info("Ada", "import");
    private static final Duration PATIENCE = Duration.ofSeconds(30);

    private EventLogs logs;
    private VersionStore store;
    private final SaveLimit limit = new SaveLimit(10_000_000);
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();

    /** The thread that saves needs one permit for each attempt. */
    private final Semaphore permits = new Semaphore(0);
    private final AtomicInteger attempts = new AtomicInteger();
    /** The save fails this number of times before it writes, or after it. */
    private final AtomicInteger failuresBefore = new AtomicInteger();
    private final AtomicInteger failuresAfter = new AtomicInteger();
    private volatile RuntimeException failure = unavailable();

    static RuntimeException unavailable() {
        return new DatabaseException(new SQLException("The connection broke", "08006"));
    }

    /** The tests also run with a database. */
    EventLogs logs() {
        return new MemoryEventLogs();
    }

    @BeforeEach
    void open() {
        logs = logs();
        store = open(logs.create("one"), PATIENCE, Clock.systemUTC());
    }

    @AfterEach
    void close() {
        permits.release(1_000_000);
        store.saves().stop(Instant.now().plusSeconds(20));
        assertThat(limit.isFree()).isTrue();
        threads.shutdownNow();
    }

    private VersionStore open(EventLog log, Duration patience, Clock clock) {
        return new VersionStore(controlled(log), clock, "", patience, limit, Duration.ofMillis(5));
    }

    private static boolean fails(AtomicInteger number) {
        return number.getAndUpdate(left -> Math.max(0, left - 1)) > 0;
    }

    private EventLog controlled(EventLog log) {
        return (EventLog) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {EventLog.class}, (proxy, method, arguments) -> {
            boolean isSave = method.getName().equals("append") && Thread.currentThread().getName().equals("save");
            if (isSave) {
                attempts.incrementAndGet();
                permits.acquireUninterruptibly();
                if (fails(failuresBefore)) {
                    throw failure;
                }
            }
            try {
                var result = method.invoke(log, arguments);
                if (isSave && fails(failuresAfter)) {
                    throw failure;
                }
                return result;
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }

    /** A store of a different server. */
    private VersionStore other() {
        return new VersionStore(logs.open("one"), Clock.systemUTC());
    }

    static Triple value(int value) {
        return Triple.create(G, P, NodeFactory.createLiteralString("value " + value));
    }

    private static Changes add(int value) {
        var changes = new Changes();
        changes.in(G).add(value(value));
        return changes;
    }

    private Commit later(String branch, int value) {
        return later(branch, add(value));
    }

    private Commit later(String branch, Changes changes) {
        return store.commitLater(branch, null, new VersionStore.NewCommit(null, null, false), INFO, changes, state -> { }).orElseThrow();
    }

    private Commit now(String branch, int value) {
        return store.commit(branch, null, INFO, state -> add(value)).orElseThrow();
    }

    private State stateOf(Commit commit) {
        return store.saving(commit.id(), Duration.ZERO).state();
    }

    private State end(Commit commit) {
        return store.saving(commit.id(), PATIENCE).state();
    }

    private static Selector at(Commit commit) {
        return new Selector(null, commit.id(), null, null);
    }

    private static Selector branch(String name) {
        return new Selector(name, null, null, null);
    }

    private int size(Selector selector) {
        return store.state(selector).graph(G).size();
    }

    private static void assertCode(Callable<?> action, Code code) {
        assertThatThrownBy(action::call).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).as(e.getMessage()).isEqualTo(code));
    }

    private static void assertWaits(Future<?> future) throws InterruptedException {
        Thread.sleep(150);
        assertThat(future.isDone()).isFalse();
    }

    // [utest->dsn~saving-state~1]
    @Test
    void aCommitIsReadableBeforeItIsSaved() {
        var commit = later(MAIN, 1);
        assertThat(store.branches()).containsEntry(MAIN, commit.id());
        assertThat(size(Selector.DEFAULT)).isEqualTo(1);
        assertThat(store.changes(commit.id()).additions()).isEqualTo(1);
        assertThat(store.history(Selector.DEFAULT, each -> true, 10)).hasSize(2);
        assertThat(stateOf(commit)).isEqualTo(State.SAVING);
        // A wait has an end.
        assertThat(store.saving(commit.id(), Duration.ofMillis(100)).state()).isEqualTo(State.SAVING);
        assertThat(other().branches()).doesNotContainValue(commit.id());
        permits.release(1);
        assertThat(end(commit)).isEqualTo(State.SAVED);
        assertThat(other().state(at(commit)).graph(G).contains(value(1))).isTrue();
        assertThat(store.saves().age()).isZero();
    }

    /** The memory keeps only some old states. The queue must keep all states that the database does not have. */
    @Test
    void eachUnsavedCommitIsReadable() {
        var commits = new ArrayList<Commit>();
        for (int i = 0; i < 25; i++) {
            commits.add(later(MAIN, i));
        }
        for (int i = 0; i < 25; i++) {
            assertThat(size(at(commits.get(i)))).isEqualTo(i + 1);
        }
        permits.release(25);
        assertThat(end(commits.getLast())).isEqualTo(State.SAVED);
        for (var server : List.of(store, other())) {
            for (int i = 0; i < 25; i++) {
                assertThat(server.state(at(commits.get(i))).graph(G).size()).isEqualTo(i + 1);
            }
        }
    }

    @Test
    void newGraphsWithABaseAreSaved() {
        var commit = later(MAIN, VersionStoreTest.createdHours(0, 4));
        permits.release(1);
        assertThat(end(commit)).isEqualTo(State.SAVED);
        var saved = other().state(at(commit));
        assertThat(saved.names()).hasSize(4).allSatisfy(name -> assertThat(saved.graph(name).find().toSet()).isEqualTo(store.state(at(commit)).graph(name).find().toSet()));
    }

    @Test
    void anEditWaitsForAllImportsBeforeIt() throws Exception {
        var first = later(MAIN, 1);
        var second = later(MAIN, 2);
        var edit = threads.submit(() -> now(MAIN, 3));
        assertWaits(edit);
        permits.release(1);
        assertThat(end(first)).isEqualTo(State.SAVED);
        assertWaits(edit);
        // A later import does not come before the edit.
        var next = threads.submit(() -> later(MAIN, 4));
        assertWaits(next);
        permits.release(1);
        assertThat(edit.get().parents()).containsExactly(second.id());
        assertThat(other().branches()).containsEntry(MAIN, edit.get().id());
        assertThat(next.get().parents()).containsExactly(edit.get().id());
    }

    /** A client finds the commit with the name of its operation. Thus the commit must not disappear later. */
    // [utest->dsn~named-operations~1]
    @Test
    void aChangeWithAnOperationWaitsForAllImportsBeforeIt() throws Exception {
        var before = later(MAIN, 1);
        var operation = new Operation("run/1", 1);
        assertThat(logs.openOperation("one", operation)).isEmpty();
        var change = threads.submit(() -> store.commit(MAIN, null, VersionStore.NewCommit.DEFAULT, INFO, operation, state -> add(2)).orElseThrow());
        assertWaits(change);
        // The save of the import does not get the operation.
        permits.release(1);
        assertThat(change.get().parents()).containsExactly(before.id());
        assertThat(logs.openOperation("one", new Operation("run/1", 2))).contains(change.get().id());
        assertThat(later(MAIN, 3).parents()).containsExactly(change.get().id());
    }

    @Test
    void continuousImportsDoNotStopAnEdit() throws Exception {
        permits.release(1_000_000);
        var isEnd = new AtomicBoolean();
        var imports = new ArrayList<Future<Integer>>();
        for (int thread = 0; thread < 3; thread++) {
            int start = (thread + 1) * 1_000_000;
            imports.add(threads.submit(() -> {
                int number = 0;
                while (!isEnd.get()) {
                    later(MAIN, start + number++);
                }
                return number;
            }));
        }
        for (int i = 0; i < 20; i++) {
            now(MAIN, i);
        }
        isEnd.set(true);
        int total = 20;
        for (var each : imports) {
            total += each.get();
        }
        var last = now(MAIN, 999);
        assertThat(size(Selector.DEFAULT)).isEqualTo(total + 1);
        assertThat(other().state(at(last)).graph(G).size()).isEqualTo(total + 1);
    }

    @Test
    void aWrongPreconditionDoesNotWait() {
        var before = store.resolve(Selector.DEFAULT).id();
        var commit = later(MAIN, 1);
        assertCode(() -> store.commit(MAIN, before, INFO, state -> add(2)), Code.PRECONDITION_FAILED);
        assertCode(() -> store.merge(MAIN, Selector.DEFAULT, before, INFO), Code.PRECONDITION_FAILED);
        assertCode(() -> store.commitLater(MAIN, before, new VersionStore.NewCommit(null, null, false), INFO, add(2), state -> { }), Code.PRECONDITION_FAILED);
        assertThat(stateOf(commit)).isEqualTo(State.SAVING);
    }

    @Test
    void nothingOfAUserRefersToAnUnsavedCommit() {
        permits.release(1);
        var saved = later(MAIN, 1);
        assertThat(end(saved)).isEqualTo(State.SAVED);
        store.createBranch("work", Selector.DEFAULT, "Ada");
        store.close();
        store = open(logs.open("one"), Duration.ofMillis(100), Clock.systemUTC());
        var edit = store.createEdit(Selector.DEFAULT, MAIN, "Ada");
        now(edit, 5);
        var unsaved = later(MAIN, 2);
        var before = store.branches();
        for (var action : List.<Callable<?>>of(
                () -> now(MAIN, 3),
                () -> now("work", 3),
                () -> store.commit(MAIN, null, new VersionStore.NewCommit(null, null, true), INFO, state -> add(3)),
                () -> store.merge("work", Selector.DEFAULT, null, INFO),
                () -> store.merge(MAIN, branch(edit), null, INFO),
                () -> store.merge(edit, Selector.DEFAULT, null, INFO),
                () -> store.commit(edit, null, new VersionStore.NewCommit(null, unsaved.id(), true), INFO, state -> add(3)),
                // The first parent is the unsaved commit.
                () -> store.commit(MAIN, unsaved.id(), new VersionStore.NewCommit(null, store.resolve(branch(edit)).id(), true), INFO, state -> add(3)),
                () -> store.revert(MAIN, saved.id(), null, INFO, List.of()),
                () -> store.createBranch("new", Selector.DEFAULT, "Ada"),
                () -> store.createTag("new", at(saved), "Ada"),
                () -> store.createTemporaryBranch(Selector.DEFAULT),
                () -> store.deleteBranch("work", true, "Ada"),
                () -> {
                    store.setLoaded(MAIN, false, "Ada");
                    return null;
                },
                () -> store.copies(unsaved.id(), List.of(G)))) {
            assertCode(action, Code.BUSY);
        }
        assertThat(store.branches()).isEqualTo(before);
        assertThat(store.tags()).isEmpty();
        // The work in a temporary branch continues, if its data is saved.
        now(edit, 6);
        assertThat(store.createTemporaryBranch(at(saved))).startsWith(Selector.TEMPORARY);
        assertThat(store.deleteBranch(edit, false, "Ada")).hasSize(2);
        permits.release(1);
        assertThat(end(unsaved)).isEqualTo(State.SAVED);
        store.merge("work", Selector.DEFAULT, null, INFO);
        assertThat(store.branches()).containsEntry("work", unsaved.id());
    }

    @Test
    void changesDuringASaveComeAfterIt() throws Exception {
        store.createBranch("work", Selector.DEFAULT, "Ada");
        later(MAIN, 1);
        var merge = threads.submit(() -> store.merge("work", Selector.DEFAULT, null, INFO));
        var copies = threads.submit(() -> store.copies(store.branches().get(MAIN), List.of(G)));
        var tag = threads.submit(() -> store.createTag("t", Selector.DEFAULT, "Ada"));
        var temporary = threads.submit(() -> store.createTemporaryBranch(Selector.DEFAULT));
        assertWaits(merge);
        assertWaits(copies);
        assertWaits(tag);
        assertWaits(temporary);
        permits.release(1);
        assertThat(merge.get().result()).isEqualTo(VersionStore.MergeResult.MOVED_BRANCH);
        assertThat(copies.get()).containsOnlyKeys(G);
        assertThat(size(branch(temporary.get()))).isEqualTo(1);
        var tagged = tag.get().id();
        assertThat(other().tags()).containsEntry("t", tagged);
        store.deleteBranch("work", true, "Ada");
        assertThat(other().branches()).containsOnlyKeys(MAIN);
    }

    // [utest->dsn~saving-state~1]
    @Test
    void theStoreWaitsForTheDatabaseWithoutAnEnd() throws Exception {
        failuresBefore.set(8);
        permits.release(6);
        var commit = later(MAIN, 1);
        while (attempts.get() < 7) {
            Thread.sleep(5);
        }
        var state = store.saving(commit.id(), Duration.ZERO);
        assertThat(state.state()).isEqualTo(State.SAVING);
        assertThat(state.problem()).contains("The database does not answer");
        assertThat(size(Selector.DEFAULT)).isEqualTo(1);
        permits.release(100);
        assertThat(end(commit)).isEqualTo(State.SAVED);
        assertThat(attempts.get()).isEqualTo(9);
        assertThat(other().branches()).containsEntry(MAIN, commit.id());
    }

    /** The database accepted the transaction, but the connection broke before its answer. */
    @Test
    void aLostAnswerGivesNoSecondEvent() {
        failuresAfter.set(1);
        permits.release(10);
        var first = later(MAIN, 1);
        var second = later(MAIN, 2);
        assertThat(end(second)).isEqualTo(State.SAVED);
        assertThat(attempts.get()).isEqualTo(2);
        assertThat(store.lastEvent()).isEqualTo(3);
        assertThat(logs.open("one").read(0)).hasSize(3);
        assertThat(other().commit(second.id()).parents()).containsExactly(first.id());
        assertThat(now(MAIN, 3).parents()).containsExactly(second.id());
    }

    /** The second reading finds different data, because the store wrote a character that is not permitted. */
    // [utest->dsn~saving-state~1]
    @Test
    void anIncorrectCommitDisappearsWithAllCommitsAfterIt() {
        store.createBranch("other", Selector.DEFAULT, "Ada");
        permits.release(1);
        var saved = later(MAIN, 1);
        assertThat(end(saved)).isEqualTo(State.SAVED);
        // Usually, the test before the commit finds an incorrect value. This is a different error.
        failure = new VersionException(Code.INVALID, "This is not correct RDF.");
        failuresBefore.set(1);
        var incorrect = later(MAIN, 5);
        var child = later(MAIN, 2);
        var independent = later("other", 3);
        assertThat(store.branches()).containsEntry(MAIN, child.id());
        permits.release(100);
        assertThat(end(independent)).isEqualTo(State.SAVED);
        assertThat(end(incorrect)).isEqualTo(State.FAILED);
        assertThat(store.saving(child.id(), Duration.ZERO).problem()).contains("not correct RDF");
        assertThat(store.branches()).containsEntry(MAIN, saved.id()).containsEntry("other", independent.id());
        assertThat(store.resolve(new Selector(MAIN, null, null, child.time()))).isEqualTo(saved);
        assertCode(() -> store.commit(child.id()), Code.NOT_FOUND);
        assertCode(() -> store.commit(MAIN, child.id(), INFO, state -> add(4)), Code.PRECONDITION_FAILED);
        assertThat(now(MAIN, 4).parents()).containsExactly(saved.id());
        assertThat(size(Selector.DEFAULT)).isEqualTo(2);
        assertThat(other().branches()).isEqualTo(store.branches());
    }

    /** Without this test, the save would discard this commit and all later commits of other users. */
    @Test
    void anIncorrectValueNeverBecomesReadable() {
        var before = later(MAIN, 1);
        for (var object : List.of(NodeFactory.createLiteralLang("x", "not a language"), NodeFactory.createURI("http://example.org/a b"), NodeFactory.createURI("http://example.org/a\0b"),
                NodeFactory.createLiteralDT("x", NodeFactory.getType("http://example.org/a|b")), NodeFactory.createLiteralString("half \ud83d"))) {
            var bad = new Changes();
            bad.in(G).add(value(2));
            bad.in(NodeFactory.createURI("http://example.org/second")).add(Triple.create(G, P, object));
            assertCode(() -> later(MAIN, bad), Code.INVALID);
        }
        var usual = new Changes();
        for (var object : List.of(NodeFactory.createLiteralLang("x", "de-AT"), NodeFactory.createLiteralString("smile \ud83d\ude00"), NodeFactory.createBlankNode("b"))) {
            usual.in(G).add(Triple.create(G, P, object));
        }
        var next = later(MAIN, usual);
        assertThat(next.parents()).containsExactly(before.id());
        permits.release(100);
        assertThat(end(next)).isEqualTo(State.SAVED);
        assertThat(other().state(at(next)).graph(G).size()).isEqualTo(4);
    }

    /** The test examines only the differences of a new graph. Thus it must not forget one of them. */
    @Test
    void anIncorrectValueInADifferenceIsAnError() {
        var base = NodeFactory.createURI("http://example.org/hour:2");
        var name = NodeFactory.createURI("http://example.org/hour:1");
        for (boolean isInBase : new boolean[] {true, false}) {
            var bad = Triple.create(G, P, NodeFactory.createURI("http://example.org/a b"));
            var changes = new Changes();
            changes.createAll(Map.of(base, new Changes.Created(null, new GraphChange(isInBase ? Set.of(value(1), bad) : Set.of(value(1)), Set.of())),
                    name, new Changes.Created(base, new GraphChange(isInBase ? Set.of(value(2)) : Set.of(bad), Set.of()))), Map.of());
            assertCode(() -> later(MAIN, changes), Code.INVALID);
        }
        assertThat(store.saves().size()).isZero();
    }

    /** Examples: a standby server, a time limit, a deadlock, a lock, a disk. None of them comes from the data. */
    @Test
    void aProblemOfTheDatabaseDiscardsNothing() {
        for (var state : List.of("25006", "57014", "40P01", "55P03", "58030", "28000", "3D000")) {
            failure = new DatabaseException(new SQLException("not now", state));
            failuresBefore.set(7);
            permits.release(8);
            attempts.set(0);
            assertThat(end(later(MAIN, 100 + size(Selector.DEFAULT)))).as(state).isEqualTo(State.SAVED);
            assertThat(attempts.get()).isEqualTo(8);
        }
    }

    @Test
    void theBranchGoesBackAlsoIfAllCommitsHaveTheSameTime() {
        logs.create("fixed");
        store.close();
        store = open(logs.open("fixed"), PATIENCE, Clock.fixed(Instant.parse("2026-12-24T08:00:00Z"), ZoneOffset.UTC));
        permits.release(1);
        var saved = later(MAIN, 1);
        assertThat(end(saved)).isEqualTo(State.SAVED);
        failure = new IllegalStateException("broken");
        failuresBefore.set(100);
        later(MAIN, 2);
        var last = later(MAIN, 3);
        permits.release(100);
        assertThat(end(last)).isEqualTo(State.FAILED);
        assertThat(store.resolve(new Selector(MAIN, null, null, saved.time()))).isEqualTo(saved);
    }

    // [utest->dsn~saving-state~1]
    @Test
    void anErrorThatNeverEndsStopsAfterFiveAttempts() {
        failure = new DatabaseException(new SQLException("value too long", "22001"));
        failuresBefore.set(100);
        permits.release(1000);
        var before = store.resolve(Selector.DEFAULT);
        var commit = later(MAIN, 1);
        assertThat(end(commit)).isEqualTo(State.FAILED);
        assertThat(attempts.get()).isEqualTo(5);
        assertThat(store.saving(commit.id(), Duration.ZERO).problem()).contains("5 attempts").doesNotContain("22001");
        assertThat(store.resolve(Selector.DEFAULT)).isEqualTo(before);
        failuresBefore.set(0);
        // The client can send the same data again.
        assertThat(end(later(MAIN, 1))).isEqualTo(State.SAVED);
    }

    @Test
    void anotherServerCanChangeADifferentBranch() {
        var one = later(MAIN, 1);
        var two = later(MAIN, 2);
        var other = other();
        other.createBranch("work", Selector.DEFAULT, "Bob");
        // The store reads this event before the save.
        store.refresh();
        assertThat(stateOf(one)).isEqualTo(State.SAVING);
        other.commit("work", null, INFO, state -> add(7));
        // It finds this one only during the save.
        permits.release(100);
        assertThat(end(two)).isEqualTo(State.SAVED);
        assertThat(size(branch("work"))).isEqualTo(1);
        other.refresh();
        assertThat(other.branches()).isEqualTo(store.branches());
        assertThat(other.history(Selector.DEFAULT, each -> true, 10)).extracting(Commit::id).startsWith(two.id(), one.id());
    }

    /** Without this rule, the next save would move the branch away from the commit of the other server. */
    @Test
    void aChangeOfAnotherServerOnTheSameBranchStays() {
        for (boolean isReadBefore : new boolean[] {true, false}) {
            var one = later(MAIN, isReadBefore ? 1 : 11);
            var two = later(MAIN, isReadBefore ? 2 : 12);
            var commit = other().commit(MAIN, null, INFO, state -> add(isReadBefore ? 3 : 13)).orElseThrow();
            if (isReadBefore) {
                store.refresh();
                assertThat(stateOf(one)).isEqualTo(State.FAILED);
            }
            // An attempt of the first round can still wait for a permit in the second round.
            permits.release(100);
            assertThat(end(one)).isEqualTo(State.FAILED);
            assertThat(store.saving(two.id(), Duration.ZERO).problem()).contains("A different server changed the branch main");
            assertThat(store.branches()).containsEntry(MAIN, commit.id());
            assertThat(other().branches()).containsEntry(MAIN, commit.id());
            permits.drainPermits();
        }
    }

    @Test
    void anotherServerCanDeleteTheBranch() {
        store.createBranch("work", Selector.DEFAULT, "Ada");
        var commit = later("work", 1);
        var next = later(MAIN, 2);
        other().deleteBranch("work", true, "Bob");
        permits.release(100);
        assertThat(end(next)).isEqualTo(State.SAVED);
        assertThat(end(commit)).isEqualTo(State.FAILED);
        assertThat(store.branches()).containsOnlyKeys(MAIN).isEqualTo(other().branches());
    }

    // [utest->dsn~saving-state~1]
    @Test
    void tellsTheStateOfEachCommit() {
        var saved = now(MAIN, 1);
        assertThat(stateOf(saved)).isEqualTo(State.SAVED);
        var id = Uuid7.create(Instant.now());
        assertCode(() -> store.saving(id, Duration.ZERO), Code.NOT_FOUND);
        // The store reads the body of the request.
        store.saves().start(id);
        assertThat(store.saving(id, Duration.ZERO).state()).isEqualTo(State.SAVING);
        store.saves().end(id);
        assertCode(() -> store.saving(id, Duration.ZERO), Code.NOT_FOUND);
        var edit = now(store.createTemporaryBranch(Selector.DEFAULT), 2);
        assertCode(() -> store.saving(edit.id(), Duration.ZERO), Code.INVALID);
    }

    @Test
    void someCommitsAlwaysWait() {
        var edit = store.createTemporaryBranch(Selector.DEFAULT);
        var id = UUID.randomUUID();
        assertThat(store.canSaveLater(MAIN, new VersionStore.NewCommit(null, null, false))).isTrue();
        assertThat(store.canSaveLater(edit, new VersionStore.NewCommit(null, null, false))).isFalse();
        assertThat(store.canSaveLater(MAIN, new VersionStore.NewCommit(null, null, true))).isFalse();
        assertThat(store.canSaveLater(MAIN, new VersionStore.NewCommit(null, id, false))).isFalse();
        assertThat(store.canSaveLater(MAIN, new VersionStore.NewCommit(null, null, false, id))).isFalse();
        assertCode(() -> later(edit, 1), Code.INVALID);
        assertThat(store.commitLater(MAIN, null, new VersionStore.NewCommit(null, null, false), INFO, new Changes(), state -> { })).isEmpty();
    }

    /** The limit applies to all datasets. A change that waits for the end of the queue must not wait for a request that waits for space. */
    @Test
    void theMemoryForUnsavedCommitsHasALimit() throws Exception {
        var small = new SaveLimit(10_240);
        logs.create("small one");
        logs.create("small two");
        var one = new VersionStore(controlled(logs.open("small one")), Clock.systemUTC(), "", PATIENCE, small, Duration.ofMillis(5));
        var two = new VersionStore(controlled(logs.open("small two")), Clock.systemUTC(), "", Duration.ofMillis(200), small, Duration.ofMillis(5));
        var options = new VersionStore.NewCommit(null, null, false);
        // A commit that is larger than the limit is possible if the queue is empty.
        var many = new Changes();
        for (int i = 1; i <= 100; i++) {
            many.in(G).add(value(i));
        }
        var large = one.commitLater(MAIN, null, options, INFO, many, state -> { }).orElseThrow();
        assertCode(() -> two.commitLater(MAIN, null, options, INFO, add(1), state -> { }), Code.BUSY);
        assertThat(two.history(Selector.DEFAULT, each -> true, 10)).hasSize(1);
        var edit = threads.submit(() -> one.commit(MAIN, null, INFO, state -> add(102)));
        var next = threads.submit(() -> one.commitLater(MAIN, null, options, INFO, add(103), state -> { }));
        assertWaits(edit);
        assertWaits(next);
        permits.release(100);
        assertThat(edit.get()).isPresent();
        assertThat(next.get()).isPresent();
        assertThat(one.saving(next.get().orElseThrow().id(), PATIENCE).state()).isEqualTo(State.SAVED);
        assertThat(one.contains(Selector.DEFAULT, large.id())).isTrue();
        assertThat(two.commitLater(MAIN, null, options, INFO, add(1), state -> { })).isPresent();
        assertThat(two.saves().stop(Instant.now().plusSeconds(20))).isEmpty();
        assertThat(small.isFree()).isTrue();
    }

    // [utest->dsn~saving-state~1]
    @Test
    void theStopOfTheServerSavesTheQueue() throws Exception {
        later(MAIN, 1);
        var last = later(MAIN, 2);
        failuresBefore.set(1);
        var stop = threads.submit(() -> store.saves().stop(Instant.now().plusSeconds(20)));
        assertWaits(stop);
        permits.release(100);
        assertThat(stop.get()).isEmpty();
        assertThat(other().branches()).containsEntry(MAIN, last.id());
    }

    @Test
    void theStopOfTheServerHasALimit() {
        var commit = later(MAIN, 1);
        assertThat(store.saves().stop(Instant.now().plusMillis(100))).containsExactly(commit.id());
        assertThat(other().branches()).doesNotContainValue(commit.id());
        store.close();
    }

    /** The thread that saves has the lock of the dataset while the database does not answer. */
    @Test
    void theStopHasALimitAlsoIfTheDatabaseDoesNotAnswer() throws Exception {
        var log = logs.create("silent");
        var reads = new Semaphore(0);
        var isSilent = new AtomicBoolean();
        var silent = (EventLog) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {EventLog.class}, (proxy, method, arguments) -> {
            if (isSilent.get() && method.getName().equals("read") && Thread.currentThread().getName().equals("save")) {
                reads.acquireUninterruptibly();
            }
            try {
                return method.invoke(log, arguments);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
        var hanging = new VersionStore(silent, Clock.systemUTC());
        isSilent.set(true);
        var options = new VersionStore.NewCommit(null, null, false);
        var first = hanging.commitLater(MAIN, null, options, INFO, add(1), state -> { }).orElseThrow();
        while (!reads.hasQueuedThreads()) {
            Thread.sleep(5);
        }
        var stop = threads.submit(() -> hanging.saves().stop(Instant.now().plusMillis(200)));
        assertThat(stop.get(10, TimeUnit.SECONDS)).containsExactly(first.id());
        reads.release(100);
    }

    /** The first attempt fails. Only during the wait of the stop, the next attempt reads the events and gets no answer. */
    @Test
    void theStopHasALimitAlsoIfTheDatabaseBecomesSilentLater() throws Exception {
        var log = logs.create("later silent");
        var reads = new Semaphore(0);
        var isFailed = new AtomicBoolean();
        var silent = (EventLog) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {EventLog.class}, (proxy, method, arguments) -> {
            if (Thread.currentThread().getName().equals("save")) {
                if (method.getName().equals("append")) {
                    isFailed.set(true);
                    throw unavailable();
                }
                reads.acquireUninterruptibly();
            }
            try {
                return method.invoke(log, arguments);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
        var hanging = new VersionStore(silent, Clock.systemUTC(), "", PATIENCE, new SaveLimit(10_000_000), Duration.ofSeconds(20));
        var first = hanging.commitLater(MAIN, null, new VersionStore.NewCommit(null, null, false), INFO, add(1), state -> { }).orElseThrow();
        while (!isFailed.get()) {
            Thread.sleep(5);
        }
        var stop = threads.submit(() -> hanging.saves().stop(Instant.now().plusMillis(500)));
        assertThat(stop.get(10, TimeUnit.SECONDS)).containsExactly(first.id());
        assertThat(reads.hasQueuedThreads()).as("The stop ends the pause.").isTrue();
        reads.release(100);
    }

    @Test
    void theDeletionOfTheDatasetEndsTheQueue() throws Exception {
        var datasets = new Datasets(logs, Clock.systemUTC(), new StoreSettings(null, null, null, Duration.ZERO, Duration.ofHours(1), "", null, TestSettings.temporaryData(), 32, null, null, null, 10_000, null, null, Duration.ofSeconds(10), null, null));
        for (boolean isOtherServer : new boolean[] {true, false}) {
            datasets.create("gone");
            var gone = datasets.get("gone");
            var commits = new ArrayList<Commit>();
            for (int i = 0; i < 50; i++) {
                int value = i;
                commits.add(gone.commitLater(MAIN, null, new VersionStore.NewCommit(null, null, false), INFO, add(value), state -> { }).orElseThrow());
            }
            assertThat(datasets.unsaved()).isLessThanOrEqualTo(50);
            if (isOtherServer) {
                logs.delete("gone");
                datasets.refresh();
            } else {
                datasets.delete("gone");
            }
            assertThat(gone.saves().size()).isZero();
            assertThat(datasets.unsaved()).isZero();
            assertThat(datasets.unsavedAge()).isZero();
            assertThat(datasets.names()).doesNotContain("gone");
            assertCode(() -> gone.commitLater(MAIN, null, new VersionStore.NewCommit(null, null, false), INFO, add(99), state -> { }), Code.NOT_FOUND);
        }
        datasets.stop();
    }

    @Test
    void copiesASavedImportIntoANewDataset() {
        permits.release(100);
        var datasets = new Datasets(logs, Clock.systemUTC(), new StoreSettings(null, null, null, Duration.ZERO, Duration.ofHours(1), "", null, TestSettings.temporaryData(), 32, null, null, null, 10_000, null, null, Duration.ofSeconds(10), null, null));
        datasets.create("source");
        datasets.create("target");
        var commit = datasets.get("source").commitLater(MAIN, null, new VersionStore.NewCommit(null, null, false), INFO, add(1), state -> { }).orElseThrow();
        datasets.copy("target", MAIN, null, null, INFO, new GraphCopies(List.of(new GraphCopies.Source("source", Map.of(G, commit.id()))), new Changes()));
        assertThat(datasets.get("target").state(Selector.DEFAULT).graph(G).contains(value(1))).isTrue();
        datasets.stop();
    }
}
