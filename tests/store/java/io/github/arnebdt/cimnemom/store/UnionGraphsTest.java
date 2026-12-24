package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.store.query.SparqlQuery;
import io.github.arnebdt.cimnemom.store.query.SparqlUpdate;
import io.github.arnebdt.cimnemom.store.query.UnionGraphs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.resultset.ResultSetLang;
import org.junit.jupiter.api.Test;

// [utest->dsn~union-graphs~1]
class UnionGraphsTest {

    private static final UnionGraphs UNIONS = new UnionGraphs(List.of("urn:b:"));
    private static final Duration LIMIT = Duration.ofSeconds(10);

    private DatasetState state = change(DatasetState.EMPTY, """
            INSERT DATA {
              GRAPH <urn:b:EQ:1> { <urn:s> <urn:p> 1, 2 } GRAPH <urn:b:EQ:2> { <urn:s> <urn:p> 2, 3 }
              GRAPH <urn:b:TP:1> { <urn:s> <urn:p> 4 } GRAPH <urn:g> { <urn:s> <urn:p> 5 } <urn:s> <urn:p> 6
            }""");

    private static DatasetState change(DatasetState state, String update) {
        return state.with(new SparqlUpdate(update, "urn:base:", List.of(), List.of()).changes(state, UNIONS, LIMIT));
    }

    private String select(String query, String... defaultGraphs) throws IOException {
        var out = new ByteArrayOutputStream();
        new SparqlQuery(query, "urn:base:", List.of(defaultGraphs), List.of()).execute(UNIONS.dataset(state), ResultSetLang.RS_CSV, LIMIT, out);
        return out.toString(StandardCharsets.UTF_8).replace("\r\n", " ").strip();
    }

    @Test
    void aQueryReadsAllPartsAsOneGraph() throws IOException {
        // The two parts contain the statement with 2. The union contains it one time.
        assertThat(select("SELECT ?o { GRAPH <urn:b:EQ> { ?s ?p ?o } } ORDER BY ?o")).isEqualTo("o 1 2 3");
        assertThat(select("SELECT (COUNT(*) AS ?n) { GRAPH <urn:b:EQ> { <urn:s> <urn:p> 2 } }")).isEqualTo("n 1");
        assertThat(select("SELECT ?o FROM <urn:b:EQ> { ?s ?p ?o } ORDER BY ?o")).isEqualTo("o 1 2 3");
        assertThat(select("SELECT ?o FROM <urn:b:EQ> FROM <urn:b:TP> { ?s ?p ?o } ORDER BY ?o")).isEqualTo("o 1 2 3 4");
        assertThat(select("SELECT ?g ?o FROM NAMED <urn:b:EQ> { GRAPH ?g { ?s ?p ?o } } ORDER BY ?o")).isEqualTo("g,o urn:b:EQ,1 urn:b:EQ,2 urn:b:EQ,3");
        assertThat(select("SELECT ?o { ?s ?p ?o } ORDER BY ?o", "urn:b:EQ")).isEqualTo("o 1 2 3");
        assertThat(select("SELECT ?o { GRAPH <urn:b:XX> { ?s ?p ?o } }")).isEqualTo("o");
    }

    @Test
    void aListOfTheGraphsContainsTheUnionAndNotItsParts() throws IOException {
        assertThat(select("SELECT ?g (COUNT(*) AS ?n) { GRAPH ?g { ?s ?p ?o } } GROUP BY ?g ORDER BY ?g")).isEqualTo("g,n urn:b:EQ,3 urn:b:TP,1 urn:g,1");
        assertThat(select("SELECT ?g ?o { VALUES ?g { <urn:b:EQ> <urn:g> } GRAPH ?g { ?s ?p ?o } } ORDER BY ?o")).isEqualTo("g,o urn:b:EQ,1 urn:b:EQ,2 urn:b:EQ,3 urn:g,5");
        // A client that knows the name of a part can read it.
        assertThat(select("SELECT ?o { GRAPH <urn:b:EQ:2> { ?s ?p ?o } } ORDER BY ?o")).isEqualTo("o 2 3");
    }

    @Test
    void anUpdateDeletesFromAllPartsButCannotAddToTheUnion() throws IOException {
        state = change(state, "DELETE WHERE { GRAPH <urn:b:EQ> { ?s ?p 2 } }");
        assertThat(select("SELECT ?o { GRAPH <urn:b:EQ> { ?s ?p ?o } } ORDER BY ?o")).isEqualTo("o 1 3");
        assertThatThrownBy(() -> change(state, "INSERT DATA { GRAPH <urn:b:EQ> { <urn:s> <urn:p> 9 } }"))
                .isInstanceOf(VersionException.class).hasMessageContaining("urn:b:EQ");
        // The second operation sees the result of the first.
        state = change(state, "INSERT DATA { GRAPH <urn:b:EQ:3> { <urn:s> <urn:p> 7 } } ; "
                + "INSERT { GRAPH <urn:g> { ?s ?p ?o } } WHERE { GRAPH <urn:b:EQ> { ?s ?p ?o } }");
        assertThat(select("SELECT ?o { GRAPH <urn:g> { ?s ?p ?o } } ORDER BY ?o")).isEqualTo("o 1 3 5 7");
        assertThat(state.graphNames()).extracting(Object::toString).containsExactlyInAnyOrder("urn:b:EQ:1", "urn:b:EQ:2", "urn:b:EQ:3", "urn:b:TP:1", "urn:g");
        state = change(state, "DROP GRAPH <urn:b:EQ>");
        assertThat(state.graphNames()).extracting(Object::toString).containsExactlyInAnyOrder("urn:b:TP:1", "urn:g");
        assertThat(change(state, "DROP ALL").graphNames()).isEmpty();
    }

    @Test
    void aPatchCannotAddToTheUnion() {
        var changes = new Changes();
        var node = NodeFactory.createURI("urn:x");
        changes.in(NodeFactory.createURI("urn:b:EQ:1")).add(Triple.create(node, node, node));
        assertThat(UNIONS.checked(changes)).isSameAs(changes);
        changes.in(NodeFactory.createURI("urn:b:EQ")).add(Triple.create(node, node, node));
        assertThatThrownBy(() -> UNIONS.checked(changes)).isInstanceOf(VersionException.class);
        assertThat(UnionGraphs.NONE.checked(changes)).isSameAs(changes);
    }
}
