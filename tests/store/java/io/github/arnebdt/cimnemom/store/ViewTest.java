package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.store.query.Parameters;
import io.github.arnebdt.cimnemom.store.query.SparqlQuery;
import io.github.arnebdt.cimnemom.store.query.SparqlUpdate;
import io.github.arnebdt.cimnemom.store.query.View;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.ViewHeader;
import io.github.arnebdt.cimnemom.web.ViewHeader.Part;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.resultset.ResultSetLang;
import org.apache.jena.sparql.core.Quad;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

// [utest->dsn~views~1]
class ViewTest {

    private static final Duration LIMIT = Duration.ofSeconds(10);
    private static final UUID EARLIER = UUID.fromString("01a2a9c4-1532-7a47-8959-6c5662db97ce");

    private final DatasetState old = change(DatasetState.EMPTY, View.NONE, "INSERT DATA { GRAPH <urn:b:EQ:1> { <urn:s> <urn:p> 0 } }");
    private DatasetState state = change(DatasetState.EMPTY, View.NONE, """
            INSERT DATA {
              GRAPH <urn:b:EQ:1> { <urn:s> <urn:p> 1, 2 } GRAPH <urn:b:EQ:2> { <urn:s> <urn:p> 2, 3 }
              GRAPH <urn:b:TP:1> { <urn:s> <urn:p> 4 } GRAPH <urn:g> { <urn:s> <urn:p> 5 } <urn:s> <urn:p> 6
            }""");
    private final View view = View.of(ViewHeader.encode(new ViewHeader.Content(
            Map.of("urn:b:EQ", List.of(new Part("urn:b:EQ:1", null), new Part("urn:b:EQ:2", null)), "urn:b:TP", List.of(new Part("urn:b:TP:1", null)),
                    "urn:b:OLD", List.of(new Part("urn:b:EQ:1", EARLIER))),
            List.of("urn:b:"), "<urn:s> <urn:p> \"7\" <urn:context> .\n")), Access.ALL, id -> id.equals(EARLIER) ? old : null);

    private static DatasetState change(DatasetState state, View view, String update) {
        return state.with(new SparqlUpdate(update, "urn:base:", List.of(), List.of(), Parameters.NONE).changes(state, view, LIMIT));
    }

    private String select(String query, String... defaultGraphs) throws IOException {
        var out = new ByteArrayOutputStream();
        new SparqlQuery(query, "urn:base:", List.of(defaultGraphs), List.of(), Parameters.NONE).execute(view.dataset(state), ResultSetLang.RS_CSV, LIMIT, out);
        return out.toString(StandardCharsets.UTF_8).replace("\r\n", " ").strip();
    }

    /** The store keeps similar graphs as differences from one graph. An update must not compare all of them, because a grid has many hours. */
    // [utest->dsn~sparql-update~1]
    @Test
    void aSmallUpdateDoesNotReadTheOtherGraphs() {
        var hours = IntStream.range(0, 30).mapToObj("cgmes:model:SSH:north:20300101T%02d3000Z"::formatted).toList();
        var similar = DatasetState.EMPTY;
        for (var hour : hours) {
            var changes = new Changes();
            IntStream.range(0, 20_000).forEach(i -> changes.in(NodeFactory.createURI(hour)).add(Triple.create(NodeFactory.createURI("urn:s" + i), NodeFactory.createURI("urn:p"),
                    NodeFactory.createLiteralString(i == 0 ? hour : "same"))));
            similar = similar.with(changes);
        }
        var before = similar;
        // Different objects for the same graph show that the store keeps it as a difference.
        var last = NodeFactory.createURI(hours.getLast());
        assertThat(before.graph(last)).isNotSameAs(before.graph(last));
        var update = "INSERT DATA { GRAPH <%s> { <urn:s1> <urn:p> 'new' } }".formatted(last.getURI());
        change(before, View.NONE, update);
        var start = System.nanoTime();
        for (int i = 0; i < 40; i++) {
            assertThat(change(before, View.NONE, update).size(last)).isEqualTo(20_001);
        }
        // With a comparison of all graphs, this needs many seconds.
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));

        // These operations exchange complete graphs.
        var moved = change(before, View.NONE, "MOVE <%s> TO <%s>".formatted(hours.get(3), last.getURI()));
        assertThat(moved.contains(NodeFactory.createURI(hours.get(3)))).isFalse();
        assertThat(moved.graph(last).isIsomorphicWith(before.graph(NodeFactory.createURI(hours.get(3))))).isTrue();
        var again = change(before, View.NONE, "DROP GRAPH <%1$s> ; INSERT DATA { GRAPH <%1$s> { <urn:s1> <urn:p> 'same' } }".formatted(last.getURI()));
        assertThat(again.size(last)).isEqualTo(1);
    }

    @Test
    void aNameShowsAllItsGraphsAsOneGraph() throws IOException {
        // The two graphs contain the statement with 2. The view contains it one time.
        assertThat(select("SELECT ?o { GRAPH <urn:b:EQ> { ?s ?p ?o } } ORDER BY ?o")).isEqualTo("o 1 2 3");
        assertThat(select("SELECT (COUNT(*) AS ?n) { GRAPH <urn:b:EQ> { <urn:s> <urn:p> 2 } }")).isEqualTo("n 1");
        assertThat(select("SELECT ?o FROM <urn:b:EQ> { ?s ?p ?o } ORDER BY ?o")).isEqualTo("o 1 2 3");
        assertThat(select("SELECT ?o FROM <urn:b:EQ> FROM <urn:b:TP> { ?s ?p ?o } ORDER BY ?o")).isEqualTo("o 1 2 3 4");
        assertThat(select("SELECT ?g ?o FROM NAMED <urn:b:EQ> { GRAPH ?g { ?s ?p ?o } } ORDER BY ?o")).isEqualTo("g,o urn:b:EQ,1 urn:b:EQ,2 urn:b:EQ,3");
        assertThat(select("SELECT ?o { ?s ?p ?o } ORDER BY ?o", "urn:b:EQ")).isEqualTo("o 1 2 3");
        assertThat(select("SELECT ?o { GRAPH <urn:b:XX> { ?s ?p ?o } }")).isEqualTo("o");
    }

    @Test
    void aNameCanShowAnEarlierCommitAndDataOfTheRequest() throws IOException {
        assertThat(select("SELECT ?o { GRAPH <urn:b:OLD> { ?s ?p ?o } }")).isEqualTo("o 0");
        assertThat(select("SELECT ?o { GRAPH <urn:context> { ?s ?p ?o } }")).isEqualTo("o 7");
        // One query can compare the two versions.
        assertThat(select("SELECT ?a ?b { GRAPH <urn:b:OLD> { ?s ?p ?a } GRAPH <urn:b:TP> { ?s ?p ?b } }")).isEqualTo("a,b 0,4");
    }

    @Test
    void aListOfTheGraphsContainsTheNamesAndNotTheHiddenGraphs() throws IOException {
        assertThat(select("SELECT ?g (COUNT(*) AS ?n) { GRAPH ?g { ?s ?p ?o } } GROUP BY ?g ORDER BY ?g"))
                .isEqualTo("g,n urn:b:EQ,3 urn:b:OLD,1 urn:b:TP,1 urn:context,1 urn:g,1");
        assertThat(select("SELECT ?g ?o { VALUES ?g { <urn:b:EQ> <urn:g> } GRAPH ?g { ?s ?p ?o } } ORDER BY ?o")).isEqualTo("g,o urn:b:EQ,1 urn:b:EQ,2 urn:b:EQ,3 urn:g,5");
        // A client that knows the name of a stored graph can read it.
        assertThat(select("SELECT ?o { GRAPH <urn:b:EQ:2> { ?s ?p ?o } } ORDER BY ?o")).isEqualTo("o 2 3");
    }

    private void assertNotWritable(String update, String graph) {
        assertThatThrownBy(() -> change(state, view, update)).isInstanceOf(VersionException.class).hasMessageContaining(graph);
    }

    @Test
    void anUpdateChangesTheStoredGraphs() throws IOException {
        state = change(state, view, "DELETE WHERE { GRAPH <urn:b:EQ> { ?s ?p 2 } }");
        assertThat(select("SELECT ?o { GRAPH <urn:b:EQ> { ?s ?p ?o } } ORDER BY ?o")).isEqualTo("o 1 3");
        // The name shows exactly one stored graph. Thus the place of the new statement is clear.
        state = change(state, view, "INSERT DATA { GRAPH <urn:b:TP> { <urn:s> <urn:p> 8 } } ; INSERT { GRAPH <urn:g> { ?s ?p ?o } } WHERE { GRAPH <urn:b:TP> { ?s ?p ?o } }");
        assertThat(select("SELECT ?o { GRAPH <urn:g> { ?s ?p ?o } } ORDER BY ?o")).isEqualTo("o 4 5 8");
        assertThat(state.graphNames()).extracting(Object::toString).containsExactlyInAnyOrder("urn:b:EQ:1", "urn:b:EQ:2", "urn:b:TP:1", "urn:g");
        state = change(state, view, "INSERT DATA { <urn:s> <urn:p> 9 }");
        assertThat(select("SELECT ?o { ?s ?p ?o } ORDER BY ?o")).isEqualTo("o 6 9");
        assertThat(view.target(Quad.defaultGraphIRI)).isEqualTo(Quad.defaultGraphIRI);
        state = change(state, view, "DROP GRAPH <urn:b:EQ>");
        assertThat(state.graphNames()).extracting(Object::toString).containsExactlyInAnyOrder("urn:b:TP:1", "urn:g");
    }

    @Test
    void anUpdateCannotChangeWhatHasNoClearPlace() {
        assertNotWritable("INSERT DATA { GRAPH <urn:b:EQ> { <urn:s> <urn:p> 9 } }", "urn:b:EQ");
        assertNotWritable("INSERT DATA { GRAPH <urn:b:OLD> { <urn:s> <urn:p> 9 } }", "urn:b:OLD");
        assertNotWritable("DELETE WHERE { GRAPH <urn:b:OLD> { ?s ?p ?o } }", "urn:b:OLD");
        assertNotWritable("DROP GRAPH <urn:b:OLD>", "urn:b:OLD");
        assertNotWritable("INSERT DATA { GRAPH <urn:context> { <urn:s> <urn:p> 9 } }", "urn:context");
    }

    @Test
    void rejectsAnIncorrectHeader() {
        for (var header : List.of("x", "eA==", ViewHeader.encode(new ViewHeader.Content(null, null, "no quads")))) {
            assertThatThrownBy(() -> View.of(header, Access.ALL, id -> old)).isInstanceOf(VersionException.class);
        }
        assertThat(View.of(null, Access.ALL, id -> old)).isSameAs(View.NONE);
    }

    /** The interface for complete graphs uses the same names as a query. */
    // [utest->dsn~graph-store-interface~3]
    @Test
    void aNameReplacesOrDeletesTheGraphsThatItShows() {
        var empty = GraphMemFactory.empty();
        var tp = NodeFactory.createURI("urn:b:TP");
        var eq = NodeFactory.createURI("urn:b:EQ");
        assertThat(view.replace(state, tp, empty).graphs().keySet()).extracting(Object::toString).containsExactly("urn:b:TP:1");
        assertThat(state.with(view.delete(state, eq)).graphNames()).extracting(Object::toString).containsExactlyInAnyOrder("urn:b:TP:1", "urn:g");
        for (var name : List.of("urn:b:EQ", "urn:b:OLD", "urn:context")) {
            assertThatThrownBy(() -> view.replace(state, NodeFactory.createURI(name), empty)).isInstanceOf(VersionException.class).hasMessageContaining(name);
        }
        for (var name : List.of("urn:b:OLD", "urn:context")) {
            assertThatThrownBy(() -> view.delete(state, NodeFactory.createURI(name))).isInstanceOf(VersionException.class).hasMessageContaining(name);
        }
    }

    /** Jena loses the graphs of an update when it replaces a variable. The update would then change a different graph. */
    // [utest->dsn~sparql-parameters~1]
    @Test
    void aParameterDoesNotChangeTheGraphsOfAnUpdate() {
        var update = "WITH <urn:g> DELETE { ?s ?p ?o } INSERT { ?s ?p $new } USING <urn:b:TP:1> USING NAMED <urn:b:EQ:2> WHERE { ?s ?p ?o FILTER (?o = 4) GRAPH ?g { ?s ?p 3 } }";
        var parameters = Parameters.of(Map.of("$new", new String[] {"44"}));
        var next = state.with(new SparqlUpdate(update, "urn:base:", List.of(), List.of(), parameters).changes(state, View.NONE, LIMIT));
        assertThat(next.graph(NodeFactory.createURI("urn:g")).stream().map(triple -> triple.getObject().getLiteralLexicalForm())).containsExactlyInAnyOrder("5", "44");
        assertThat(next.size(NodeFactory.createURI("urn:b:TP:1"))).isEqualTo(1);
        assertThat(next.size(Quad.defaultGraphIRI)).isEqualTo(1);
    }

    /** Without an error, such an update would change too much, because it does not contain the filter that the client wants. */
    // [utest->dsn~sparql-parameters~1]
    @ParameterizedTest
    @ValueSource(strings = {
            "DELETE { GRAPH <urn:g> { ?s ?p ?o } } WHERE { GRAPH <urn:g> { ?s ?p ?o } }",
            "WITH <urn:g> DELETE { ?s ?p ?o } WHERE { ?s ?p ?o }",
            "DELETE { GRAPH <urn:g> { ?s ?p ?o } } USING <urn:g> WHERE { ?s ?p ?o }",
            "DELETE { GRAPH <urn:g> { ?s ?p ?o } } USING NAMED <urn:g> WHERE { GRAPH ?g { ?s ?p ?o } }"})
    void rejectsAParameterThatTheUpdateDoesNotContain(String update) {
        var parameters = Parameters.of(Map.of("$old", new String[] {"4"}));
        assertThatThrownBy(() -> new SparqlUpdate(update, "urn:base:", List.of(), List.of(), parameters)).isInstanceOf(VersionException.class)
                .hasMessage("The query does not contain the variable ?old.");
    }

    // [utest->dsn~sparql-parameters~1]
    @Test
    void aBlockAtTheEndOfAQueryGetsItsValues() throws IOException {
        var text = "SELECT ?o { GRAPH ?g { ?s ?p ?o } FILTER (?o != $not) } ORDER BY ?o VALUES ?o { }";
        for (var entry : Map.of("o 1 4", Map.of("$o", new String[] {"1", "4", "5"}, "$not", new String[] {"5"}), "o", Map.of("$not", new String[] {"5"})).entrySet()) {
            var out = new ByteArrayOutputStream();
            new SparqlQuery(text, "urn:base:", List.of(), List.of(), Parameters.of(entry.getValue())).execute(state.asDataset(), ResultSetLang.RS_CSV, LIMIT, out);
            assertThat(out.toString(StandardCharsets.UTF_8).replace("\r\n", " ").strip()).isEqualTo(entry.getKey());
        }
    }
}
