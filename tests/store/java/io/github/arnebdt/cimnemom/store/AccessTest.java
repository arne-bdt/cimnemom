package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.store.query.Parameters;
import io.github.arnebdt.cimnemom.store.query.SparqlQuery;
import io.github.arnebdt.cimnemom.store.query.SparqlUpdate;
import io.github.arnebdt.cimnemom.store.query.View;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Conflict;
import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.Access.Operation;
import io.github.arnebdt.cimnemom.web.Access.Rule;
import io.github.arnebdt.cimnemom.web.ViewHeader;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.resultset.ResultSetLang;
import org.junit.jupiter.api.Test;

// [utest->dsn~graph-permissions~1]
class AccessTest {

    private static final Duration LIMIT = Duration.ofSeconds(10);
    private static final Set<Operation> ALL = EnumSet.allOf(Operation.class);

    private final DatasetState state = DatasetState.EMPTY.with(changes(DatasetState.EMPTY, Access.ALL, """
            INSERT DATA { GRAPH <c:m:EQ:a> { <urn:x> <urn:p> 1, 2 } GRAPH <c:m:EQ:b> { <urn:x> <urn:p> 3 } GRAPH <c:m:SEC:a> { <urn:x> <urn:p> 4 } <urn:x> <urn:p> 5 }"""));

    private static Access access(Rule... rules) {
        // The store always gets the header.
        return Access.decode(new Access(List.of(rules)).encode());
    }

    private static Rule rule(String graph, Operation... operations) {
        return new Rule(graph, List.of(), operations.length == 0 ? ALL : Set.of(operations));
    }

    private static Changes changes(DatasetState state, Access access, String update) {
        var changes = new SparqlUpdate(update, "urn:base:", List.of(), List.of(), Parameters.NONE).changes(state, View.of(null, access, id -> state), LIMIT);
        access.check(state, changes);
        return changes;
    }

    private String select(Access access, String query) throws Exception {
        var out = new ByteArrayOutputStream();
        new SparqlQuery(query, "urn:base:", List.of(), List.of(), Parameters.NONE).execute(View.of(null, access, id -> state).dataset(state), ResultSetLang.RS_CSV, LIMIT, out);
        return out.toString(StandardCharsets.UTF_8).replace("\r\n", " ").strip();
    }

    private void assertDenied(Access access, String update) {
        assertThatThrownBy(() -> changes(state, access, update), update).isInstanceOfSatisfying(VersionException.class,
                e -> assertThat(e.code()).isEqualTo(VersionException.Code.FORBIDDEN));
    }

    @Test
    void comparesNamesWithPatterns() {
        assertThat(access(rule("c:m:*:a")).canRead("c:m:EQ:a")).isTrue();
        assertThat(access(rule("c:m:*:a")).canRead("c:m:EQ:a:2026")).isFalse();
        assertThat(access(rule("c:m:*:a")).canRead("c:m:EQ:b:a")).isFalse();
        assertThat(access(rule("c:**")).canRead("c:m:EQ:a:2026")).isTrue();
        assertThat(access(rule("c:m")).canRead("c:m2")).isFalse();
        var others = access(new Rule("c:m:*:*", List.of("c:m:SEC:**"), ALL));
        assertThat(others.canRead("c:m:EQ:a")).isTrue();
        assertThat(others.canRead("c:m:SEC:a")).isFalse();
        assertThat(others.canReadSome("c:m:EQ")).isTrue();
        assertThat(others.canReadSome("c:m:SEC")).isFalse();
        assertThat(access(rule("c:m:SEC:b")).canReadSome("c:m:SEC")).isTrue();
        assertThat(Access.NONE.canRead("c:m:EQ:a")).isFalse();
    }

    @Test
    void aQueryDoesNotSeeOtherGraphs() throws Exception {
        var access = access(rule("c:m:EQ:a", Operation.READ));
        assertThat(select(access, "SELECT ?o { GRAPH ?g { ?s ?p ?o } } ORDER BY ?o")).isEqualTo("o 1 2");
        assertThat(select(access, "SELECT ?o { { ?s ?p ?o } UNION { GRAPH <c:m:SEC:a> { ?s ?p ?o } } }")).isEqualTo("o");
        assertThat(select(access, "SELECT ?o FROM <c:m:SEC:a> FROM NAMED <c:m:SEC:a> { { ?s ?p ?o } UNION { GRAPH ?g { ?s ?p ?o } } }")).isEqualTo("o");
        assertThat(select(access, "SELECT ?o { GRAPH <urn:x-arq:UnionGraph> { ?s ?p ?o } }")).doesNotContain("3", "4", "5");
        assertThat(select(access, "SELECT ?o { GRAPH <urn:x-arq:DefaultGraph> { ?s ?p ?o } }")).isEqualTo("o");
        assertThat(select(access, "SELECT (EXISTS { GRAPH <c:m:SEC:a> { ?s ?p ?o } } AS ?e) {}")).isEqualTo("e false");
    }

    @Test
    void aViewCannotShowOtherGraphs() {
        var header = ViewHeader.encode(new ViewHeader.Content(Map.of("urn:name", List.of(new ViewHeader.Part("c:m:SEC:a", null))), null, null));
        var view = View.of(header, access(rule("c:m:EQ:a")), id -> state);
        assertThatThrownBy(() -> view.graphs(state, NodeFactory.createURI("urn:name"))).isInstanceOf(VersionException.class);
        assertThatThrownBy(() -> view.graphs(state, NodeFactory.createURI("c:m:SEC:a"))).isInstanceOf(VersionException.class);
        // A graph that does not exist gives the same answer.
        assertThatThrownBy(() -> view.graphs(state, NodeFactory.createURI("c:m:SEC:z"))).isInstanceOf(VersionException.class);
    }

    @Test
    void anUpdateCannotTouchOtherGraphs() {
        var access = access(rule("c:m:EQ:a"));
        for (var update : List.of("INSERT DATA { GRAPH <c:m:SEC:a> { <urn:x> <urn:p> 4 } }", "INSERT DATA { GRAPH <c:m:SEC:a> { <urn:x> <urn:p> 9 } }",
                "DELETE DATA { GRAPH <c:m:SEC:a> { <urn:x> <urn:p> 4 } }", "DELETE DATA { GRAPH <c:m:SEC:a> { <urn:x> <urn:p> 9 } }",
                "COPY <c:m:EQ:a> TO <c:m:SEC:a>", "MOVE <c:m:EQ:a> TO <c:m:NEW:a>", "INSERT DATA { <urn:x> <urn:p> 5 }")) {
            assertDenied(access, update);
        }
        // The graphs that the user cannot see do not change.
        assertThat(changes(state, access, "DELETE { GRAPH ?g { ?s ?p ?o } } WHERE { GRAPH ?g { ?s ?p ?o } }").graphs().keySet()).extracting(Object::toString)
                .allMatch(name -> name.equals("c:m:EQ:a") || name.startsWith("urn:x-arq"));
        assertThat(changes(state, access, "DROP ALL").deletions()).isEqualTo(2);
        // For SPARQL, this graph does not exist.
        assertThat(changes(state, access, "DROP SILENT GRAPH <c:m:SEC:a>").isEmpty()).isTrue();
    }

    @Test
    void eachOperationNeedsItsPermission() {
        var create = "INSERT DATA { GRAPH <c:m:EQ:a> { <urn:new> <urn:p> 1 } }";
        var update = "DELETE DATA { GRAPH <c:m:EQ:a> { <urn:x> <urn:p> 1 } }";
        var replace = "DELETE WHERE { GRAPH <c:m:EQ:a> { <urn:x> ?p ?o } } ; INSERT DATA { GRAPH <c:m:EQ:a> { <urn:x> <urn:p> 7 } }";
        var delete = "DELETE WHERE { GRAPH <c:m:EQ:a> { <urn:x> ?p ?o } }";
        for (var permitted : List.of(Operation.CREATE, Operation.UPDATE, Operation.DELETE)) {
            var access = access(rule("c:m:EQ:a", Operation.READ, permitted));
            Map.of(create, Operation.CREATE, update, Operation.UPDATE, replace, Operation.UPDATE, delete, Operation.DELETE).forEach((text, needed) -> {
                if (needed == permitted) {
                    assertThatCode(() -> changes(state, access, text)).as(text).doesNotThrowAnyException();
                } else {
                    assertDenied(access, text);
                }
            });
        }
    }

    // [utest->dsn~commit-summary~1]
    @Test
    void hidesNamesInCommitsAndConflicts() {
        var access = access(rule("c:m:EQ:a"));
        var commit = new Commit(UUID.randomUUID(), List.of(), Instant.EPOCH, "a", "m", List.of("c:m:EQ:a", "c:m:SEC:a", "default"), 1L, 1L,
                List.of(new Commit.ObjectCount("c:m:EQ:a", "urn:t", 1, 0, 0), new Commit.ObjectCount("c:m:SEC:a", "urn:t", 0, 1, 0)), null);
        assertThat(access.visible(commit).graphs()).containsExactly("c:m:EQ:a");
        assertThat(access.visible(commit).objects()).extracting(Commit.ObjectCount::graph).containsExactly("c:m:EQ:a");
        var error = access.visible(new VersionException(VersionException.Code.MERGE_CONFLICT, "c:m:SEC:a",
                List.of(new Conflict("c:m:EQ:a", "urn:x", "urn:p"), new Conflict("c:m:SEC:a", "urn:x", "urn:p"))));
        assertThat(error.conflicts()).hasSize(1);
        assertThat(error.getMessage()).doesNotContain("SEC");
    }

    @Test
    void anIncompleteHeaderGivesNoPermission() {
        assertThat(Access.decode(new Access(null).encode()).canRead("c:m:EQ:a")).isFalse();
        assertThatThrownBy(() -> Access.decode("x")).isInstanceOf(VersionException.class);
    }
}
