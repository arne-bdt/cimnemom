package io.github.arnebdt.cimnemom.store.query;

import static io.github.arnebdt.cimnemom.store.query.JenaGraphTests.byStreams;
import static io.github.arnebdt.cimnemom.store.query.JenaGraphTests.onlyStreams;
import static io.github.arnebdt.cimnemom.store.query.JenaGraphTests.pack;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.soptim.opencgmes.cimxml.graph.FastDeltaGraph;
import io.github.arnebdt.cimnemom.version.GraphContent;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.GraphState;
import io.github.arnebdt.cimnemom.version.ReadOnlyDataset;
import io.github.arnebdt.cimnemom.web.Access;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.shared.AddDeniedException;
import org.apache.jena.shared.ClosedException;
import org.apache.jena.sparql.core.DatasetGraphMapLink;
import org.apache.jena.sparql.core.Quad;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/** All graphs for reading must give the same results as the graphs of Jena. */
// [utest->dsn~packed-graphs~1]
// [utest->dsn~graph-streams~1]
class GraphTest {

    private static final Node NAME = NodeFactory.createURI("urn:g");
    private static final Triple OTHER = triple("urn:other", "urn:p", "urn:o");

    private static Triple triple(String subject, String predicate, String object) {
        return Triple.create(NodeFactory.createURI(subject), NodeFactory.createURI(predicate), NodeFactory.createURI(object));
    }

    private static Graph part(Graph graph, Predicate<Triple> filter) {
        var part = GraphState.newGraph();
        graph.find().filterKeep(filter).forEachRemaining(part::add);
        return part;
    }

    private static Graph lazy(Graph graph) {
        return GraphContent.inFile(NAME, graph.size(), () -> pack(graph)).view();
    }

    /** Some triples are only in the file, some are new, and the file contains one that is deleted. */
    private static Graph delta(Graph graph) {
        var base = part(graph, triple -> triple.hashCode() % 2 == 0);
        base.add(OTHER);
        var deletions = GraphState.newGraph();
        deletions.add(OTHER);
        return new FastDeltaGraph(lazy(base), part(graph, triple -> triple.hashCode() % 2 != 0), deletions);
    }

    /** Many triples are in more than one part. */
    private static UnionGraph union(Graph graph) {
        return new UnionGraph(NAME, List.of(GraphState.newGraph(), lazy(part(graph, triple -> triple.hashCode() % 3 != 0)),
                part(graph, triple -> triple.hashCode() % 3 != 1)), null);
    }

    @TestFactory
    Stream<DynamicTest> packedGraph() {
        return JenaGraphTests.ofReadOnly(JenaGraphTests::pack);
    }

    @TestFactory
    Stream<DynamicTest> packedGraphByStreams() {
        return JenaGraphTests.ofReadOnly(graph -> byStreams(pack(graph)));
    }

    @TestFactory
    Stream<DynamicTest> lazyGraph() {
        return JenaGraphTests.ofReadOnly(GraphTest::lazy);
    }

    @TestFactory
    Stream<DynamicTest> differences() {
        return JenaGraphTests.ofReadOnly(GraphTest::delta);
    }

    @TestFactory
    Stream<DynamicTest> differencesByStreams() {
        return JenaGraphTests.ofReadOnly(graph -> byStreams(delta(graph)));
    }

    @TestFactory
    Stream<DynamicTest> changedDifferences() {
        return JenaGraphTests.of(() -> new FastDeltaGraph(pack(GraphState.newGraph())));
    }

    @TestFactory
    Stream<DynamicTest> unionGraph() {
        return JenaGraphTests.ofReadOnly(GraphTest::union);
    }

    @TestFactory
    Stream<DynamicTest> unionGraphByStreams() {
        return JenaGraphTests.ofReadOnly(graph -> byStreams(union(graph)));
    }

    @TestFactory
    Stream<DynamicTest> changedUnionGraph() {
        return JenaGraphTests.of(() -> {
            var parts = List.<Graph>of(new FastDeltaGraph(pack(GraphState.newGraph())));
            return new UnionGraph(NAME, parts, parts);
        });
    }

    /** The parts give an error if a graph makes its stream from an iterator. */
    @Test
    void theStreamsComeFromTheStreamsOfTheParts() {
        var content = GraphState.newGraph();
        content.add(OTHER);
        content.add(triple("urn:s", "urn:p", "urn:o"));
        var part = onlyStreams(content);
        var second = GraphState.newGraph();
        second.add(OTHER);
        var dataset = new DatasetGraphMapLink(part);
        dataset.addGraph(NAME, part);
        var view = new ReadOnlyDataset(dataset);
        for (var graph : List.of(GraphContent.inFile(NAME, 2, () -> part).view(), new UnionGraph(NAME, List.of(part, onlyStreams(second)), null),
                new FastDeltaGraph(part), view.getGraph(NAME), view.getDefaultGraph(), view.getGraph(Quad.defaultGraphIRI))) {
            assertThatThrownBy(() -> graph.find().toList()).isInstanceOf(IllegalStateException.class);
            assertThat(graph.stream()).containsExactlyInAnyOrderElementsOf(content.find().toList());
            assertThat(graph.stream(OTHER.getSubject(), null, null)).containsExactly(OTHER);
        }
    }

    @Test
    void theDatasetsForQueriesHaveTheStreamsOfTheirGraphs() {
        var content = GraphState.newGraph();
        content.add(OTHER);
        var named = DatasetState.EMPTY.with(Changes.replace(DatasetState.EMPTY, NAME, content));
        var state = named.with(Changes.replace(named, Quad.defaultGraphIRI, content));
        var access = new Access(List.of(new Access.Rule("**", List.of(), Set.of(Access.Operation.READ))));
        for (var dataset : List.of(state.asDataset(), View.of(null, access, id -> state).dataset(state))) {
            assertThat(dataset).isInstanceOf(ReadOnlyDataset.class);
            assertThat(dataset.getGraph(NAME).stream()).containsExactly(OTHER);
            assertThat(dataset.getDefaultGraph().stream()).containsExactly(OTHER);
            assertThatThrownBy(() -> dataset.getGraph(NAME).add(OTHER)).isInstanceOf(AddDeniedException.class);
            assertThatThrownBy(() -> dataset.getDefaultGraph().add(OTHER)).isInstanceOf(AddDeniedException.class);
        }
    }

    @Test
    void aUnionOfManyGraphsShowsEachTripleOneTime() {
        // Each triple is in 2 of the 2,000 graphs.
        var parts = IntStream.range(0, 2000).mapToObj(i -> {
            var graph = GraphState.newGraph();
            graph.add(triple("urn:s" + i, "urn:p", "urn:o"));
            graph.add(triple("urn:s" + (i + 1) % 2000, "urn:p", "urn:o"));
            return i % 2 == 0 ? graph : lazy(graph);
        }).toList();
        var union = new UnionGraph(NAME, parts, null);
        var found = union.stream().toList();
        assertThat(found).hasSize(2000);
        assertThat(new HashSet<>(found)).isEqualTo(new HashSet<>(union.find().toList())).isEqualTo(new HashSet<>(union.stream().parallel().toList()));
        assertThat(union.size()).isEqualTo(2000);
        assertThat(union.stream(NodeFactory.createURI("urn:s7"), null, null)).hasSize(1);
        assertThat(union.stream(NodeFactory.createURI("urn:unknown"), null, null)).isEmpty();
    }

    /** TestFindLiterals of Jena always uses a graph of Jena that compares values. Our graphs compare terms, as the usual graph of Jena. */
    @Test
    void literalsWithEqualValuesAreDifferent() {
        var literals = List.of(NodeFactory.createLiteralString("1"), NodeFactory.createLiteralDT("1", XSDDatatype.XSDstring),
                NodeFactory.createLiteralDT("1", XSDDatatype.XSDinteger), NodeFactory.createLiteralDT("01", XSDDatatype.XSDinteger),
                NodeFactory.createLiteralDT("1", XSDDatatype.XSDint), NodeFactory.createLiteralDT("1", XSDDatatype.XSDshort),
                NodeFactory.createLiteralDT("1", XSDDatatype.XSDfloat), NodeFactory.createLiteralDT("1.0", XSDDatatype.XSDfloat),
                NodeFactory.createLiteralDT("1", XSDDatatype.XSDdouble), NodeFactory.createLiteralLang("1", "en"), NodeFactory.createLiteralLang("1", "EN"),
                NodeFactory.createLiteralLang("1", "en-GB"), NodeFactory.createLiteralLang("1", "en-gb"), NodeFactory.createLiteralLang("1", ""));
        for (var literal : literals) {
            var jena = GraphState.newGraph();
            jena.add(Triple.create(NAME, NAME, literal));
            for (var graph : List.of(pack(jena), lazy(jena), delta(jena), union(jena))) {
                for (var other : literals) {
                    assertThat(graph.stream(null, null, other).toList()).isEqualTo(jena.stream(null, null, other).toList());
                    assertThat(graph.find(NAME, NAME, other).toList()).isEqualTo(jena.find(NAME, NAME, other).toList());
                }
            }
        }
    }

    @Test
    void aDeniedGraphIsEmpty() {
        var graph = new DeniedGraph(NAME);
        assertThat(graph.stream()).isEmpty();
        assertThat(graph.stream(Node.ANY, Node.ANY, Node.ANY)).isEmpty();
        assertThat(graph.find().hasNext()).isFalse();
        assertThat(graph.contains(Triple.ANY)).isFalse();
        assertThat(graph.isEmpty()).isTrue();
        assertThat(graph.size()).isZero();
    }

    @Test
    void aClosedGraphGivesAnError() {
        var content = GraphState.newGraph();
        content.add(OTHER);
        for (var graph : List.of(pack(content), lazy(content), union(content), new DeniedGraph(NAME))) {
            graph.close();
            assertThatThrownBy(graph::stream).isInstanceOf(ClosedException.class);
            assertThatThrownBy(() -> graph.stream(null, null, null)).isInstanceOf(ClosedException.class);
            assertThatThrownBy(graph::find).isInstanceOf(ClosedException.class);
            assertThatThrownBy(graph::size).isInstanceOf(ClosedException.class);
            assertThatThrownBy(graph::isEmpty).isInstanceOf(ClosedException.class);
            assertThatThrownBy(() -> graph.contains(OTHER)).isInstanceOf(ClosedException.class);
        }
    }
}
