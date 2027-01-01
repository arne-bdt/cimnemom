package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.GraphCopies;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.MemoryEventLogs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Changes that a client saves only one time. The tests also run with a database. */
// [utest->dsn~named-operations~1]
class OperationTest {

    static final Node G = NodeFactory.createURI("http://example.org/g");
    static final Commit.Info INFO = new Commit.Info("Ada", "a test");

    EventLogs logs;
    Datasets datasets;

    EventLogs logs() {
        return new MemoryEventLogs();
    }

    static Datasets server(EventLogs logs) {
        return new Datasets(logs, Clock.systemUTC(), new StoreSettings(null, null, null, Duration.ZERO, Duration.ofHours(1), "", null, TestSettings.temporaryData(), 32, null, null, null, 10_000, null, null, Duration.ZERO, null, null));
    }

    @BeforeEach
    void open() {
        logs = logs();
        datasets = server(logs);
        datasets.create("Grid");
    }

    static Operation attempt(int number) {
        return new Operation("workflow/1/step/0", number);
    }

    static Changes change(String value) {
        var changes = new Changes();
        changes.in(G).add(Triple.create(G, G, NodeFactory.createLiteralString(value)));
        return changes;
    }

    static void assertCode(ThrowingCallable action, Code code) {
        assertThatThrownBy(action).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    private String branch(String value) {
        var store = datasets.get("grid");
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        store.commit(branch, null, INFO, state -> change(value));
        return branch;
    }

    private UUID merge(String branch, Operation operation) {
        return datasets.get("grid").merge("main", new Selector(branch, null, null, null), null, INFO, operation).commit().id();
    }

    @Test
    void onlyOneChangeOfAnOperationHasACommit() {
        var branch = branch("a");
        // Without an open operation, there is no change.
        assertCode(() -> merge(branch, attempt(1)), Code.OLD_ATTEMPT);
        assertThat(datasets.openOperation("GRID", attempt(1))).isEmpty();
        // The answer can get lost.
        assertThat(datasets.openOperation("grid", attempt(1))).isEmpty();
        var commit = merge(branch, attempt(1));
        assertThat(datasets.openOperation("grid", attempt(1))).contains(commit);
        var other = branch("b");
        assertCode(() -> merge(other, attempt(1)), Code.OLD_ATTEMPT);
        assertThat(datasets.openOperation("grid", attempt(2))).contains(commit);
        assertCode(() -> merge(other, attempt(2)), Code.OLD_ATTEMPT);
        assertThat(datasets.get("grid").branches().get("main")).isEqualTo(commit);
        // The rejected change is not in the memory of the server.
        assertThat(datasets.get("grid").state(Selector.DEFAULT).size()).isEqualTo(1);
        assertThat(server(logs).get("grid").branches().get("main")).isEqualTo(commit);
        // A different name is a different change.
        datasets.openOperation("grid", new Operation("workflow/1/step/1", 1));
        assertThat(merge(other, new Operation("workflow/1/step/1", 1))).isNotEqualTo(commit);
    }

    @Test
    void anOldAttemptCannotSaveItsChange() {
        datasets.openOperation("grid", attempt(1));
        var branch = branch("a");
        assertThat(datasets.openOperation("grid", attempt(3))).isEmpty();
        assertCode(() -> merge(branch, attempt(1)), Code.OLD_ATTEMPT);
        assertCode(() -> datasets.openOperation("grid", attempt(2)), Code.OLD_ATTEMPT);
        assertCode(() -> datasets.get("grid").commit("main", null, VersionStore.NewCommit.DEFAULT, INFO, attempt(1), state -> change("b")), Code.OLD_ATTEMPT);
        assertThat(datasets.get("grid").state(Selector.DEFAULT).size()).isZero();
        assertThat(datasets.get("grid").commit("main", null, VersionStore.NewCommit.DEFAULT, INFO, attempt(3), state -> change("b"))).isPresent();
    }

    /** With a mandatory rule set, the branch moves to a commit beside it. Then only the move has the operation. */
    @Test
    void aMoveOfABranchAlsoCompletesTheOperation() {
        var store = datasets.get("grid");
        datasets.openOperation("grid", attempt(1));
        var head = store.branches().get("main");
        var beside = store.commit("main", head, new VersionStore.NewCommit(null, null, true), INFO, state -> change("a")).orElseThrow();
        assertThat(store.merge("main", new Selector(null, beside.id(), null, null), head, INFO, attempt(1)).result()).isEqualTo(VersionStore.MergeResult.MOVED_BRANCH);
        assertThat(datasets.openOperation("grid", attempt(1))).contains(beside.id());
        assertCode(() -> store.commit("main", null, new VersionStore.NewCommit(null, null, true), INFO, attempt(1), state -> change("b")), Code.INVALID);
        var temporary = branch("b");
        assertCode(() -> store.commit(temporary, null, VersionStore.NewCommit.DEFAULT, INFO, attempt(1), state -> change("c")), Code.INVALID);
    }

    @Test
    void aMergeWithoutAChangeMakesNoCommit() {
        datasets.openOperation("grid", attempt(1));
        var store = datasets.get("grid");
        assertThat(store.merge("main", Selector.DEFAULT, null, INFO, attempt(1)).result()).isEqualTo(VersionStore.MergeResult.NOTHING_TO_DO);
        assertThat(datasets.openOperation("grid", attempt(1))).isEmpty();
    }

    @Test
    void makesADatasetOnlyOneTime() {
        assertCode(() -> datasets.create("copy", attempt(1)), Code.OLD_ATTEMPT);
        datasets.openOperation("Copy", attempt(1));
        datasets.create("copy", attempt(1));
        var store = datasets.get("copy");
        datasets.create("COPY", attempt(1));
        // The same store stays, with its temporary branches.
        assertThat(datasets.get("copy")).isSameAs(store);
        server(logs).create("copy", attempt(1));
        datasets.openOperation("copy", attempt(2));
        assertCode(() -> datasets.create("copy", attempt(1)), Code.OLD_ATTEMPT);
        datasets.create("copy", attempt(2));

        var commit = datasets.get("grid").commit("main", null, INFO, state -> change("a")).orElseThrow();
        var copies = new GraphCopies(List.of(new GraphCopies.Source("grid", Map.of(G, commit.id()))), new Changes());
        var copied = datasets.copy("copy", "main", null, null, INFO, attempt(2), copies);
        assertThat(datasets.openOperation("copy", attempt(3))).contains(copied.id());
        assertCode(() -> datasets.create("copy", attempt(3)), Code.OLD_ATTEMPT);

        // A dataset of somebody else is not a success.
        datasets.openOperation("grid", attempt(1));
        assertCode(() -> datasets.create("grid", attempt(1)), Code.EXISTS);
    }

    @Test
    void anOldAttemptMakesNoDataset() {
        datasets.openOperation("copy", attempt(1));
        // A cancel can come before the dataset exists.
        datasets.openOperation("copy", attempt(2));
        assertCode(() -> datasets.create("copy", attempt(1)), Code.OLD_ATTEMPT);
        assertThat(datasets.names()).containsExactly("Grid");
        datasets.create("copy", attempt(2));
        datasets.delete("copy");
        datasets.openOperation("copy", attempt(3));
        assertCode(() -> datasets.create("copy", attempt(2)), Code.OLD_ATTEMPT);
        assertThat(datasets.names()).containsExactly("Grid");
        // Somebody else made a dataset with this name after the deletion.
        datasets.create("copy");
        assertCode(() -> datasets.create("copy", attempt(3)), Code.EXISTS);
    }

    /** The name of a dataset does not tell who made it. */
    @Test
    void knowsTheOperationOfTheDataset() {
        assertThat(datasets.isMadeBy("copy", attempt(1).name())).isFalse();
        datasets.openOperation("copy", attempt(1));
        assertThat(datasets.isMadeBy("copy", attempt(1).name())).isFalse();
        datasets.create("copy", attempt(1));
        datasets.openOperation("copy", attempt(2));
        assertThat(datasets.isMadeBy("COPY", attempt(1).name())).isTrue();
        assertThat(datasets.isMadeBy("copy", "different")).isFalse();
        assertThat(datasets.isMadeBy("grid", attempt(1).name())).isFalse();
        datasets.delete("copy");
        assertThat(datasets.isMadeBy("copy", attempt(1).name())).isFalse();
        datasets.create("copy");
        assertThat(datasets.isMadeBy("copy", attempt(1).name())).isFalse();
    }

    @Test
    void deletesOnlyOldOperations() {
        datasets.openOperation("grid", attempt(2));
        assertThat(logs.deleteOperations(Instant.now().minusSeconds(3600))).isZero();
        assertCode(() -> datasets.openOperation("grid", attempt(1)), Code.OLD_ATTEMPT);
        assertThat(logs.deleteOperations(Instant.now().plusSeconds(3600))).isEqualTo(1);
    }

    @Test
    void readsTheHeader() {
        assertThat(Operation.parse(attempt(3).header())).isEqualTo(attempt(3));
        assertThat(Operation.parse(null)).isNull();
        for (var text : new String[] {"", "a", "a;attempt=", "a;attempt=0", "a;attempt=-1", "a;attempt=9999999999", "a b;attempt=1", ";attempt=1", "a;attempt=1;attempt=2"}) {
            assertCode(() -> Operation.parse(text), Code.INVALID);
        }
    }
}
