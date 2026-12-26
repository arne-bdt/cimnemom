package io.github.arnebdt.cimnemom.nmm.model;

import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import io.github.arnebdt.cimnemom.store.VersionStore.MergeResult;
import io.github.arnebdt.cimnemom.store.VersionStore.MergeTrial;
import io.github.arnebdt.cimnemom.store.VersionStore.NewCommit;
import io.github.arnebdt.cimnemom.store.VersionStore;
import io.github.arnebdt.cimnemom.store.log.MemoryEventLogs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Tests the information about the working data with a store in the same process. The methods do the same steps as {@link ModelChanges}. */
class ModelHeadersTest {

    private static final String MAIN = Selector.MAIN;
    private static final Commit.Info INFO = new Commit.Info("Ada", "test");
    private static final Part PART = new Part(Part.Kind.GRID, "EQ", "north", "");
    private static final Node DESCRIPTION = NodeFactory.createURI("http://iec.ch/TC57/61970-552/ModelDescription/1#Model.description");
    private static final Node H = NodeFactory.createURI("http://example.org/h");

    private final VersionStore store = new VersionStore(new MemoryEventLogs().create("test"), Clock.systemUTC());

    private static Selector branch(String name) {
        return new Selector(name, null, null, null);
    }

    private static Node node(String name) {
        return NodeFactory.createURI("http://example.org/" + name);
    }

    private static Graph graph(String turtle) {
        return RDFParser.fromString("PREFIX md: <http://iec.ch/TC57/61970-552/ModelDescription/1#> PREFIX dcat: <http://www.w3.org/ns/dcat#> "
                + "PREFIX cim: <" + WorkingData.NS + "> PREFIX : <http://example.org/> "
                + turtle, Lang.TURTLE).toGraph();
    }

    private Commit commit(String branch, Function<DatasetState, Changes> edit) {
        var trial = store.attempt(branch, null, edit);
        var id = Uuid7.create(Instant.now());
        ModelHeaders.update(store.state(trial.head().id()), trial.changes(), id, Set.of());
        return store.commit(branch, trial.head().id(), new NewCommit(id, null, false), INFO, state -> trial.changes()).orElseThrow();
    }

    private void complete(String branch, MergeTrial trial, UUID merged) {
        var id = Uuid7.create(Instant.now());
        var unchanged = ModelHeaders.merge(trial.bases().stream().map(store::state).toList(), store.state(trial.head().id()),
                store.state(trial.from().id()), trial.changes());
        ModelHeaders.update(store.state(trial.head().id()), trial.changes(), id, unchanged);
        store.commit(branch, trial.head().id(), new NewCommit(id, merged, false), INFO, state -> trial.changes());
    }

    private void merge(String into, Selector from) {
        var trial = store.attemptMerge(into, from, null, Part.INFOS);
        if (trial.result() == MergeResult.NEW_COMMIT) {
            complete(into, trial, trial.from().id());
        } else {
            store.merge(into, from, null, INFO);
        }
    }

    private void revert(String branch, UUID commit) {
        complete(branch, store.attemptRevert(branch, commit, null, Part.INFOS), null);
    }

    /** Replace the data and its information. */
    private Commit put(String branch, Part part, String info, String content) {
        return commit(branch, state -> {
            var changes = Changes.replace(state, part.model(), graph(content));
            changes.graphs().putAll(Changes.replace(state, part.info(), graph("<" + part.model() + "> a md:FullModel ; " + info)).graphs());
            return changes;
        });
    }

    private Commit putModel(String branch, String description, String content) {
        return put(branch, PART, "md:Model.description '" + description + "' .", content);
    }

    /** Import the model m1 with one statement. The importer makes the information itself. */
    private void importModel(String branch) {
        var id = Uuid7.create(Instant.now());
        var header = graph(":m1 a md:FullModel ; md:Model.description 'd' ; md:Model.version '1' .");
        store.commit(branch, null, new NewCommit(id, null, false), INFO, state -> {
            var changes = Changes.replace(state, PART.model(), graph(":a :p 1"));
            changes.graphs().putAll(Changes.replace(state, PART.info(), WorkingData.create(PART, header, node("m1"), true, null, id, List.of(), List.of(), List.of())).graphs());
            return changes;
        });
    }

    private WorkingData data(String branch, Part part) {
        return WorkingData.in(store.state(branch(branch)), part).orElseThrow();
    }

    private String description(String branch) {
        return WorkingData.value(data(branch, PART).info(), PART.model(), DESCRIPTION);
    }

    private static Changes addition(String turtle) {
        var changes = new Changes();
        graph(turtle).find().forEach(changes.in(PART.model())::add);
        return changes;
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, Code code) {
        assertThatThrownBy(action).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    // [utest->dsn~revision-update~2]
    // [utest->dsn~working-data~1]
    @Test
    void aChangeGivesTheDataANewRevisionAndNoIdentifier() {
        importModel(MAIN);
        assertThat(data(MAIN, PART).receivedHeader()).isPresent();
        var edit = commit(MAIN, state -> addition(":b :p 1"));
        var data = data(MAIN, PART);
        assertThat(data.revision()).isEqualTo(edit.id());
        assertThat(data.receivedHeader()).isEmpty();
        assertThat(description(MAIN)).isEqualTo("d");
        // The origin of the data stays known.
        assertThat(data.imported()).isEqualTo("http://example.org/m1");
        assertThat(data.importedVersion()).isEqualTo("1");
        // A change of other data does not change the revision.
        commit(MAIN, state -> Changes.replace(state, H, graph(":h :p 1")));
        assertThat(data(MAIN, PART).revision()).isEqualTo(edit.id());
    }

    // [utest->dsn~revision-update~2]
    @Test
    void aChangedLinkRefersToTheNewestCommit() {
        var one = putModel(MAIN, "d", ":a :p 1");
        var ssh = new Part(Part.Kind.GRID, "SSH", "north", "20260101T000000Z");
        var link = "cim:uses <" + PART.model() + "> .";
        put(MAIN, ssh, link, ":a :q 1");
        assertThat(data(MAIN, ssh).links()).containsExactly(new WorkingData.Link(PART.model(), one.id()));
        // The SSH stays connected with the content that it was made for.
        var two = commit(MAIN, state -> addition(":b :p 1"));
        assertThat(data(MAIN, ssh).links()).containsExactly(new WorkingData.Link(PART.model(), one.id()));
        put(MAIN, ssh, link, ":a :q 2");
        assertThat(data(MAIN, ssh).links()).containsExactly(new WorkingData.Link(PART.model(), two.id()));
        assertCode(() -> put(MAIN, ssh, "cim:uses <cgmes:model:EQ:none> .", ":a :q 3"), Code.NOT_FOUND);
        assertCode(() -> put(MAIN, ssh, "cim:uses :x .", ":a :q 3"), Code.INVALID);
    }

    // [utest->dsn~revision-update~2]
    @Test
    void dataNeedsADescription() {
        assertCode(() -> commit(MAIN, state -> addition(":a :p 1")), Code.INVALID);
        var changes = new Changes();
        graph(":a :p 1").find().forEach(changes.in(PART.modelInContext())::add);
        assertCode(() -> commit(MAIN, state -> changes), Code.INVALID);
        putModel(MAIN, "d", ":a :p 1");
        commit(MAIN, state -> Changes.replace(state, PART.model(), GraphMemFactory.empty()));
        assertThat(store.state(Selector.DEFAULT).graphNames()).isEmpty();
    }

    // [utest->dsn~info-merge~1]
    @Test
    void aMergeOfTwoChangesGetsItsOwnRevision() {
        importModel(MAIN);
        store.createBranch("work", Selector.DEFAULT, "Ada");
        var ours = commit(MAIN, state -> addition(":b :p 1"));
        var theirs = commit("work", state -> addition(":c :p 1"));
        merge(MAIN, branch("work"));
        assertThat(data(MAIN, PART).revision()).isNotIn(ours.id(), theirs.id()).isEqualTo(store.branches().get(MAIN));
        assertThat(graph(":a :p 1 . :b :p 1 . :c :p 1").isIsomorphicWith(store.state(Selector.DEFAULT).graph(PART.model()))).isTrue();
    }

    // [utest->dsn~info-merge~1]
    @Test
    void dataOfTheOtherSideKeepsItsRevision() {
        commit(MAIN, state -> Changes.replace(state, H, graph(":h :p 1")));
        store.createBranch("work", Selector.DEFAULT, "Ada");
        var theirs = putModel("work", "d", ":a :p 1");
        commit(MAIN, state -> Changes.replace(state, H, graph(":h :p 2")));
        merge(MAIN, branch("work"));
        // The register connects this commit with the exchanged model.
        assertThat(data(MAIN, PART).revision()).isEqualTo(theirs.id());
    }

    // [utest->dsn~info-merge~1]
    @Test
    void aMergeTakesAPropertyOfTheOtherSide() {
        putModel(MAIN, "d", ":a :p 1");
        store.createBranch("work", Selector.DEFAULT, "Ada");
        putModel("work", "e", ":a :p 2");
        commit(MAIN, state -> addition(":b :p 1"));
        merge(MAIN, branch("work"));
        assertThat(description(MAIN)).isEqualTo("e");
    }

    // [utest->dsn~info-merge~1]
    @Test
    void aDeletedGraphAndAChangeOfThisGraphAreAConflict() {
        putModel(MAIN, "d", ":a :p 1");
        store.createBranch("work", Selector.DEFAULT, "Ada");
        commit("work", state -> Changes.replace(state, PART.model(), GraphMemFactory.empty()));
        putModel(MAIN, "d", ":a :p 2");
        assertCode(() -> merge(MAIN, branch("work")), Code.MERGE_CONFLICT);
        assertCode(() -> merge("work", branch(MAIN)), Code.MERGE_CONFLICT);
    }

    // [utest->dsn~info-merge~1]
    @Test
    void twoSidesThatAddTheSameDataGiveOneDescription() {
        store.createBranch("work", Selector.DEFAULT, "Ada");
        putModel("work", "d", ":b :p 1");
        putModel(MAIN, "d", ":a :p 1");
        merge(MAIN, branch("work"));
        assertThat(graph(":a :p 1 . :b :p 1").isIsomorphicWith(store.state(Selector.DEFAULT).graph(PART.model()))).isTrue();
        assertThat(WorkingData.values(data(MAIN, PART).info(), PART.model(), WorkingData.REVISION)).hasSize(1);
    }

    // [utest->dsn~info-merge~1]
    @Test
    void differentChangesOfAPropertyAreAConflict() {
        putModel(MAIN, "d", ":a :p 1");
        store.createBranch("work", Selector.DEFAULT, "Ada");
        putModel("work", "e", ":a :p 2");
        putModel(MAIN, "f", ":a :p 2");
        assertCode(() -> merge(MAIN, branch("work")), Code.MERGE_CONFLICT);
    }

    // [utest->dsn~info-merge~1]
    @Test
    void aRevertOfAChangeRestoresTheOldContent() {
        var first = putModel(MAIN, "d", ":a :p 1");
        var second = putModel(MAIN, "e", ":a :p 2");
        revert(MAIN, second.id());
        assertThat(description(MAIN)).isEqualTo("d");
        assertThat(graph(":a :p 1").isIsomorphicWith(store.state(Selector.DEFAULT).graph(PART.model()))).isTrue();
        revert(MAIN, first.id());
        assertThat(store.state(Selector.DEFAULT).graphNames()).isEmpty();
    }

    // [utest->dsn~info-merge~1]
    @Test
    void aSecondBaseGivesNoConflict() {
        putModel(MAIN, "d", ":a :p 1");
        store.createBranch("feature", Selector.DEFAULT, "Ada");
        commit(MAIN, state -> Changes.replace(state, H, graph(":h :p 1")));
        store.createBranch("release", Selector.DEFAULT, "Ada");
        commit("feature", state -> addition(":a :q 1"));
        merge(MAIN, branch("feature"));
        merge("release", branch("feature"));
        commit("release", state -> addition(":c :p 1"));
        merge(MAIN, branch("release"));
        assertThat(graph(":a :p 1 ; :q 1 . :c :p 1").isIsomorphicWith(store.state(Selector.DEFAULT).graph(PART.model()))).isTrue();
        assertThat(description(MAIN)).isEqualTo("d");
    }

    // [utest->dsn~info-merge~1]
    // [utest->dsn~header-forms~1]
    @Test
    void aMergeKeepsTheNewFormOfAHeader() {
        putModel(MAIN, "d", ":a :p 1");
        for (var name : List.of("dataset", "changed")) {
            store.createBranch(name, Selector.DEFAULT, "Ada");
        }
        commit("dataset", state -> {
            var changes = Changes.replace(state, PART.model(), graph(":a :p 2"));
            changes.graphs().putAll(Changes.replace(state, PART.info(), graph("<" + PART.model() + "> a dcat:Dataset .")).graphs());
            return changes;
        });
        commit(MAIN, state -> Changes.replace(state, H, graph(":h :p 1")));
        store.createBranch("other", branch("dataset"), "Ada");
        merge(MAIN, branch("dataset"));
        assertThat(data(MAIN, PART).form()).isEqualTo(CimHeaderForm.DATASET);
        commit("changed", state -> addition(":b :p 1"));
        assertCode(() -> merge("changed", branch("dataset")), Code.MERGE_CONFLICT);
        commit("other", state -> Changes.replace(state, H, graph(":h :p 2")));
        assertThat(data("other", PART).form()).isEqualTo(CimHeaderForm.DATASET);
    }

    // [utest->dsn~model-export~2]
    @Test
    void countsAndComparesVersions() {
        assertThat(List.of("1", "007", "1.0.9", "x")).extracting(ModelHeaders::nextVersion).containsExactly("2", "008", "1.0.10", "x.1");
        assertThat(ModelHeaders.compareVersions("10", "9")).isPositive();
        assertThat(ModelHeaders.compareVersions("1.0.9", "1.0.10")).isNegative();
        assertThat(ModelHeaders.compareVersions("1", "1.0")).isZero();
        assertThat(ModelHeaders.compareVersions("x", "1")).isZero();
        assertThat(ModelHeaders.compareVersions(null, "1")).isZero();
    }
}
