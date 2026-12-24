package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.store.VersionStore;
import io.github.arnebdt.cimnemom.store.VersionStore.MergeResult;
import io.github.arnebdt.cimnemom.store.VersionStore.MergeTrial;
import io.github.arnebdt.cimnemom.store.log.MemoryEventLogs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.Test;

/** Tests the headers with a store in the same process. The methods do the same steps as {@link ModelChanges}. */
class ModelHeadersTest {

    private static final String MAIN = Selector.MAIN;
    private static final Commit.Info INFO = new Commit.Info("Ada", "test");
    private static final Part PART = new Part("EQ");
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
                + "PREFIX dcterms: <http://purl.org/dc/terms/> PREFIX : <http://example.org/> "
                + turtle, Lang.TURTLE).toGraph();
    }

    private Commit commit(String branch, Function<DatasetState, Changes> edit) {
        var trial = store.attempt(branch, null, edit);
        ModelHeaders.update(store.state(trial.head().id()), trial.changes(), Instant.now());
        return store.commit(branch, trial.head().id(), INFO, state -> trial.changes()).orElseThrow();
    }

    private void complete(String branch, MergeTrial trial, UUID merged) {
        ModelHeaders.merge(trial.bases().stream().map(store::state).toList(), store.state(trial.head().id()),
                store.state(trial.from().id()), trial.changes());
        ModelHeaders.update(store.state(trial.head().id()), trial.changes(), Instant.now());
        store.commit(branch, trial.head().id(), merged, INFO, state -> trial.changes());
    }

    private void merge(String into, Selector from) {
        var trial = store.attemptMerge(into, from, null, Part.HEADERS);
        if (trial.result() == MergeResult.NEW_COMMIT) {
            complete(into, trial, trial.from().id());
        } else {
            store.merge(into, from, null, INFO);
        }
    }

    private void revert(String branch, UUID commit) {
        complete(branch, store.attemptRevert(branch, commit, null, Part.HEADERS), null);
    }

    private Commit putModel(String branch, String model, String header, String content) {
        return commit(branch, state -> {
            var changes = Changes.replace(state, PART.model(), graph(content));
            changes.graphs().putAll(Changes.replace(state, PART.header(),
                    graph(model + " a md:FullModel ; md:Model.version '1' ; " + header)).graphs());
            return changes;
        });
    }

    private void deleteModel(String branch) {
        commit(branch, state -> Changes.replace(state, PART.model(), GraphMemFactory.empty()));
        assertThat(store.state(branch(branch)).graphNames()).isEmpty();
    }

    private static Changes addition(String turtle) {
        var changes = new Changes();
        graph(turtle).find().forEach(changes.in(PART.model())::add);
        return changes;
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, Code code) {
        assertThatThrownBy(action).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    // [utest->dsn~model-header-update~4]
    @Test
    void aChangedModelGetsANewIri() {
        putModel(MAIN, ":m1", "md:Model.profile 'P' ; md:Model.Supersedes :m0 .", ":a :p 1");
        var version = new Changes();
        version.in(PART.header()).delete(Triple.create(node("m1"), ModelHeaders.VERSION, NodeFactory.createLiteralString("1")));
        version.in(PART.header()).add(Triple.create(node("m1"), ModelHeaders.VERSION, NodeFactory.createLiteralString("007")));
        commit(MAIN, state -> version);
        commit(MAIN, state -> addition(":b :p 1"));
        var header = store.state(Selector.DEFAULT).graph(PART.header());
        var model = ModelHeaders.model(header).orElseThrow();
        assertThat(model.getURI()).startsWith("urn:uuid:");
        assertThat(header.find(model, ModelHeaders.SUPERSEDES, Node.ANY).toList()).hasSize(1);
        assertThat(header.contains(model, ModelHeaders.VERSION, NodeFactory.createLiteralString("008"))).isTrue();
        assertThat(header.contains(model, ModelHeaders.PROFILE, NodeFactory.createLiteralString("P"))).isTrue();
        assertThat(header.find().toList()).extracting(Triple::getSubject).containsOnly(model);

        // Each branch gives the model a different IRI. This is not a conflict.
        store.createBranch("work", Selector.DEFAULT, "Ada");
        commit(MAIN, state -> addition(":c :p 1"));
        commit("work", state -> addition(":d :p 1"));
        merge(MAIN, branch("work"));
        assertThat(store.state(Selector.DEFAULT).graph(PART.header()).find(Node.ANY, ModelHeaders.VERSION, Node.ANY).toList())
                .singleElement().extracting(t -> t.getObject().getLiteralLexicalForm()).isEqualTo("010");
    }

    // [utest->dsn~model-header-update~4]
    @Test
    void aGraphHasOnlyOneModel() {
        putModel(MAIN, ":m1", "md:Model.description 'old' .", ":a :p 1");
        var changes = new Changes();
        graph(":m9 a md:FullModel").find().forEach(changes.in(PART.header())::add);
        assertCode(() -> commit(MAIN, state -> changes), Code.INVALID);
    }

    // [utest->dsn~header-merge~2]
    @Test
    void aMergeKeepsOtherStatementsOfTheHeader() {
        putModel(MAIN, ":m1", "md:Model.description 'd' . :old :says 1 .", ":a :p 1");
        store.createBranch("work", Selector.DEFAULT, "Ada");
        putModel("work", ":m2", "md:Model.description 'd' . :note :says 1 .", ":a :p 1");
        commit(MAIN, state -> addition(":b :p 1"));
        merge(MAIN, branch("work"));
        var header = store.state(Selector.DEFAULT).graph(PART.header());
        assertThat(header.contains(node("note"), Node.ANY, Node.ANY)).isTrue();
        assertThat(header.contains(node("old"), Node.ANY, Node.ANY)).isFalse();
    }

    // [utest->dsn~header-merge~2]
    @Test
    void aMergeTakesAHeaderPropertyOfTheOtherSide() {
        putModel(MAIN, ":m1", "md:Model.description 'd' .", ":a :p 1");
        store.createBranch("work", Selector.DEFAULT, "Ada");
        putModel("work", ":m2", "md:Model.description 'e' .", ":a :p 1");
        commit(MAIN, state -> addition(":b :p 1"));
        merge(MAIN, branch("work"));
        assertThat(store.state(Selector.DEFAULT).graph(PART.header()).find(Node.ANY, ModelHeaders.DESCRIPTION, Node.ANY).toList())
                .singleElement().extracting(t -> t.getObject().getLiteralLexicalForm()).isEqualTo("e");
    }

    // [utest->dsn~header-merge~2]
    @Test
    void aDeletedGraphAndAChangeOfThisGraphAreAConflict() {
        putModel(MAIN, ":m1", "md:Model.description 'd' .", ":a :p 1");
        store.createBranch("work", Selector.DEFAULT, "Ada");
        deleteModel("work");
        putModel(MAIN, ":m2", "md:Model.description 'd' .", ":a :p 2");
        assertCode(() -> merge(MAIN, branch("work")), Code.MERGE_CONFLICT);
        assertCode(() -> merge("work", branch(MAIN)), Code.MERGE_CONFLICT);
    }

    // [utest->dsn~header-merge~2]
    @Test
    void twoSidesThatAddTheSamePartGiveOneModel() {
        store.createBranch("work", Selector.DEFAULT, "Ada");
        putModel("work", ":m2", "md:Model.description 'd' .", ":b :p 1");
        putModel(MAIN, ":m1", "md:Model.description 'd' .", ":a :p 1");
        merge(MAIN, branch("work"));
        var result = store.state(Selector.DEFAULT).graph(PART.model());
        var header = store.state(Selector.DEFAULT).graph(PART.header());
        assertThat(header.find(Node.ANY, ModelHeaders.VERSION, Node.ANY).toList()).hasSize(1);
        assertThat(header.contains(ModelHeaders.model(header).orElseThrow(), ModelHeaders.SUPERSEDES, NodeFactory.createURI("http://example.org/m1"))).isTrue();
        assertThat(graph(":a :p 1 . :b :p 1").stream().allMatch(result::contains)).isTrue();
    }

    // [utest->dsn~header-merge~2]
    @Test
    void differentChangesOfAHeaderPropertyAreAConflict() {
        putModel(MAIN, ":m1", "md:Model.description 'd' .", ":a :p 1");
        store.createBranch("work", Selector.DEFAULT, "Ada");
        putModel("work", ":m2", "md:Model.description 'e' .", ":a :p 1");
        putModel(MAIN, ":m3", "md:Model.description 'f' .", ":a :p 1");
        assertCode(() -> merge(MAIN, branch("work")), Code.MERGE_CONFLICT);
    }

    @Test
    void aRevertOfAnImportRestoresTheOldModel() {
        var first = putModel(MAIN, ":m1", "md:Model.description 'd' .", ":a :p 1");
        var before = store.state(Selector.DEFAULT);
        var second = putModel(MAIN, ":m2", "md:Model.description 'd' .", ":a :p 2");
        revert(MAIN, second.id());
        assertThat(before.changesTo(store.state(Selector.DEFAULT)).isEmpty()).isTrue();
        revert(MAIN, first.id());
        assertThat(store.state(Selector.DEFAULT).graphNames()).isEmpty();
    }

    // [utest->dsn~header-merge~2]
    @Test
    void aSecondBaseGivesNoConflictInTheHeader() {
        putModel(MAIN, ":m1", "md:Model.description 'd' .", ":a :p 1");
        store.createBranch("feature", Selector.DEFAULT, "Ada");
        commit(MAIN, state -> Changes.replace(state, H, graph(":h :p 1")));
        store.createBranch("release", Selector.DEFAULT, "Ada");
        commit("feature", state -> addition(":a :q 1"));
        merge(MAIN, branch("feature"));
        merge("release", branch("feature"));
        commit("release", state -> addition(":c :p 1"));
        merge(MAIN, branch("release"));
        var result = store.state(Selector.DEFAULT).graph(PART.model());
        var header = store.state(Selector.DEFAULT).graph(PART.header());
        assertThat(graph(":a :p 1 ; :q 1 . :c :p 1").stream().allMatch(result::contains)).isTrue();
        assertThat(header.find(Node.ANY, ModelHeaders.VERSION, Node.ANY).toList()).hasSize(1);
        assertThat(ModelHeaders.model(header)).isPresent();
    }

    private Commit putDataset(String branch, String model, String header, String content) {
        return commit(branch, state -> {
            var changes = Changes.replace(state, PART.model(), graph(content));
            changes.graphs().putAll(Changes.replace(state, PART.header(), graph(model + " a dcat:Dataset ; " + header)).graphs());
            return changes;
        });
    }

    // [utest->dsn~model-header-update~4]
    // [utest->dsn~header-forms~1]
    @Test
    void aChangedDatasetGetsANewIri() {
        putDataset(MAIN, ":m1", "dcat:version '1.0.9' ; dcterms:identifier 'm1' ; dcat:keyword 'BD' ; dcat:previousVersion :m0 ; dcat:nextVersion :m2 .", ":a :p 1");
        commit(MAIN, state -> addition(":b :p 1"));
        var header = store.state(Selector.DEFAULT).graph(PART.header());
        var model = ModelHeaders.model(header).orElseThrow();
        assertThat(model.getURI()).startsWith("urn:uuid:");
        assertThat(header.find(model, Node.ANY, Node.ANY).toList()).hasSize(header.size()).hasSize(6);
        assertThat(header.contains(model, HeaderForm.DATASET.version, NodeFactory.createLiteralString("1.0.10"))).isTrue();
        assertThat(header.contains(model, HeaderForm.DATASET.previous, node("m1"))).isTrue();
        assertThat(header.contains(model, HeaderForm.KEYWORD, NodeFactory.createLiteralString("BD"))).isTrue();
        assertThat(header.contains(model, HeaderForm.IDENTIFIER, NodeFactory.createLiteralString(model.getURI().substring(9)))).isTrue();
        assertThat(header.contains(model, HeaderForm.DATASET.created, Node.ANY)).isTrue();

        store.createBranch("work", Selector.DEFAULT, "Ada");
        commit(MAIN, state -> addition(":c :p 1"));
        commit("work", state -> addition(":d :p 1"));
        merge(MAIN, branch("work"));
        assertThat(store.state(Selector.DEFAULT).graph(PART.header()).find(Node.ANY, HeaderForm.IDENTIFIER, Node.ANY).toList()).hasSize(1);
    }

    // [utest->dsn~header-merge~2]
    @Test
    void aMergeKeepsTheNewFormOfAHeader() {
        putModel(MAIN, ":m1", "md:Model.description 'd' .", ":a :p 1");
        for (var name : List.of("dataset", "same", "changed")) {
            store.createBranch(name, Selector.DEFAULT, "Ada");
        }
        putDataset("dataset", ":m2", "dcat:version '1' .", ":a :p 1");
        // In each direction, the side with the changed header wins.
        commit("same", state -> Changes.replace(state, H, graph(":h :p 1")));
        store.createBranch("other", branch("dataset"), "Ada");
        merge("same", branch("dataset"));
        assertThat(HeaderForm.of(store.state(branch("same")).graph(PART.header()))).contains(HeaderForm.DATASET);
        assertThat(store.state(branch("same")).graph(PART.header()).size()).isEqualTo(2);
        commit(MAIN, state -> Changes.replace(state, H, graph(":h :p 2")));
        merge("other", branch(MAIN));
        assertThat(store.state(branch("other")).graph(PART.header()).size()).isEqualTo(2);
        commit("changed", state -> addition(":b :p 1"));
        assertCode(() -> merge("changed", branch("dataset")), Code.MERGE_CONFLICT);
    }
}
