package io.github.arnebdt.cimnemom.store.query;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.query.ARQ;
import org.apache.jena.query.Query;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.out.NodeFmtLib;
import org.apache.jena.shacl.ShaclValidator;
import org.apache.jena.sparql.algebra.Algebra;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.engine.binding.BindingFactory;
import org.apache.jena.sparql.engine.ref.QueryEngineRef;
import org.apache.jena.sparql.exec.QueryExec;
import org.apache.jena.sparql.exec.UpdateExec;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Compares the results with an engine that obeys the specification literally. */
// [utest->dsn~correct-filters~1]
// [utest->dsn~exists-values~1]
// [utest->dsn~filters-with-constants~1]
// [utest->dsn~inner-query-filters~2]
// [utest->dsn~index-joins~2]
class CorrectOptimizerTest {

    /** Some objects have no value for :v. Two numbers are equal, but they are different terms. */
    private static final DatasetGraph DATA = RDFParser.fromString("""
            PREFIX : <urn:x:>
            :s1 a :T ; :v :o1 . :s2 a :T . :s3 a :T ; :v 1 .
            :a1 a :A ; :k :o1 . :a2 a :A ; :k :o2 . :a3 a :A ; :k 1.0 .
            :b1 a :B ; :k :o1 . :b2 a :B ; :k :o2 . :b3 a :B ; :k :o3 . :b4 a :B ; :k 01 .
            :o1 a :T ; :v :s1 ; :k :s2 . :o2 a :B ; :v :o2 .
            :g1 { :s1 :k :a1 . :g1 :v :s1 . :o1 :k 1 }
            :g2 { :g1 :k :g2 . :s2 :v :o1 }
            """, Lang.TRIG).toDatasetGraph();

    @BeforeAll
    static void install() {
        CorrectOptimizer.install();
    }

    private static String text(Binding row) {
        var values = new HashMap<Var, Node>();
        row.forEach(values::put);
        return text(values);
    }

    private static String text(Map<Var, Node> row) {
        var values = new TreeMap<String, Node>();
        row.forEach((variable, value) -> values.put(variable.getName(), value));
        return values.toString();
    }

    private static Query parse(String query) {
        return QueryFactory.create("PREFIX : <urn:x:> " + query);
    }

    private static List<String> rows(String query) {
        var rows = new ArrayList<String>();
        try (var execution = QueryExec.dataset(DATA).query(parse(query)).build()) {
            execution.select().forEachRemaining(row -> rows.add(text(row)));
        }
        return rows.stream().sorted().toList();
    }

    private static List<String> reference(String query) {
        return new LiteralEngine(DATA).select(parse(query)).stream().map(CorrectOptimizerTest::text).sorted().toList();
    }

    /** The slow engine of Jena without an optimizer. For an EXISTS, it uses the usual engine. */
    private static List<String> referenceOfJena(String query) {
        var rows = new ArrayList<String>();
        QueryEngineRef.getFactory().create(parse(query), DATA, BindingFactory.empty(), ARQ.getContext().copy()).iterator().forEachRemaining(row -> rows.add(text(row)));
        return rows.stream().sorted().toList();
    }

    /** :s2 has no value for ?v. Thus the comparison is an error, and no object agrees. Jena returned all of them. */
    @Test
    void aFilterInAnOptionalPartNeedsBothValues() {
        var query = """
                SELECT * { ?s a :T OPTIONAL { ?s :v ?v }
                  OPTIONAL { ?ka :k ?x FILTER(?ka = ?v) } OPTIONAL { ?kb :k ?y FILTER(?kb = ?v) } }""";
        assertThat(rows(query)).isEqualTo(reference(query)).contains("{s=urn:x:s2}").hasSize(4);
    }

    /** Each row has a value for only one of the variables. */
    @Test
    void aFilterAfterAUnionNeedsBothValues() {
        assertThat(rows("SELECT * { { ?a :v ?x } UNION { ?b :k ?y } FILTER(?a = ?b) GRAPH ?g { } }")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        // VALUES can contain a variable without a value.
        "SELECT * { VALUES (?a ?b) { (:s1 UNDEF) (:s1 :s1) } ?a a :T FILTER(?a = ?b) }",
        // The limit applies before the filter.
        "SELECT * { { SELECT * { ?a :v ?x . ?b :k ?y } ORDER BY ?a ?b LIMIT 1 } FILTER(?a = ?b) }",
        "SELECT * { { SELECT ?a ?b { ?a a :T OPTIONAL { ?a :v ?b } } } FILTER(sameTerm(?a, ?b)) }",
        "SELECT * { ?s :v ?a . ?t :k ?b FILTER(?a = ?b) }",
        "SELECT * { { ?a :v ?x . ?s :k ?b } UNION { ?s :v ?a . ?t :k ?b } FILTER(?a = ?b) }",
        "SELECT * { ?a :v ?x . ?b :v ?y OPTIONAL { ?a :k ?z FILTER(?b = ?x) } FILTER(?a = ?b) }",
        // Jena does not replace the variable in the filter inside.
        "SELECT * { ?d :v ?a OPTIONAL { ?c :v ?d FILTER(?a = ?d) } FILTER(?a = ?d) }",
        "SELECT * { ?c :k ?d . ?a :k ?d { ?d :v ?d OPTIONAL { ?b :v ?c . ?a :k ?d } } UNION { ?a :k ?c } FILTER(sameTerm(?c, ?a)) }",
        // Jena puts the value of ?a into the pattern, and after the step of the optimizer the pattern also calculates it. Then the query failed.
        "SELECT * { ?a :v ?c OPTIONAL { ?b :v ?a FILTER NOT EXISTS { ?a :k ?x . ?b :k ?y FILTER(?a = ?b) } } }",
        "SELECT * { ?a :v ?c OPTIONAL { ?a :k ?b FILTER NOT EXISTS { ?a :k ?x . ?z :v ?q FILTER(?a = ?z) } } }",
        "SELECT * { ?a :v ?c OPTIONAL { ?b :v ?a FILTER EXISTS { ?b :k ?y OPTIONAL { ?a :k ?x FILTER(?a = ?b) } } } }",
        "SELECT * { ?s a :T FILTER EXISTS { ?t :k ?b OPTIONAL { ?s :v ?a } FILTER(?a = ?b) } }"
    })
    void aFilterAgreesWithTheReference(String query) {
        assertThat(rows(query)).isEqualTo(query.contains("EXISTS") ? reference(query) : referenceOfJena(query));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        // A filter in a part that Jena calculates separately uses a value from outside.
        "SELECT * { ?a :v ?b FILTER NOT EXISTS { ?a :v ?c { ?d :k ?c FILTER(?a = ?c) } UNION { ?c :v ?a } FILTER(?a = ?c) } }",
        "SELECT * { ?a :v ?b FILTER EXISTS { ?c :v ?a { ?d :v ?a FILTER(?b = ?a) } } }",
        "SELECT * { ?a :v ?b FILTER EXISTS { ?c :v ?a OPTIONAL { ?c :k ?d OPTIONAL { ?a :k ?d FILTER(?b = ?a) } } FILTER(?b = ?a) } }",
        "SELECT * { ?a :v ?b FILTER NOT EXISTS { ?b :k ?c { SELECT ?a { ?d :v ?d FILTER(?a = ?a) } } } }",
        // An OPTIONAL in such a part uses the value.
        "SELECT * { ?s :v ?b FILTER EXISTS { ?x :k ?y { ?y a :B OPTIONAL { ?y :v ?b } } UNION { ?x a :A FILTER(?s = ?x) } } }",
        // A BIND, a filter with a constant or sameTerm gives the value outside.
        "SELECT * { ?s :v ?o BIND(?o AS ?z) FILTER EXISTS { ?q a :T { ?a :k ?x FILTER(?x = ?z || ?a = ?q) } } }",
        "SELECT * { ?s :v ?o FILTER EXISTS { ?q a :T { ?a :k ?x FILTER(?x = ?o) } } FILTER(?o = :o1) }",
        "SELECT * { ?s :v ?o . ?t :k ?u FILTER(sameTerm(?o, ?u)) FILTER EXISTS { ?q a :T { ?a :k ?x FILTER(?x = ?o && ?a != ?t) } } }",
        // An EXISTS in an EXISTS
        "SELECT * { ?a :v ?b FILTER EXISTS { ?c :k ?d { ?c a ?t FILTER NOT EXISTS { ?x :v ?y FILTER(?x = ?b) } } } }"
    })
    void allPartsOfAnExistsKnowTheValuesFromOutside(String query) {
        assertThat(rows(query)).isEqualTo(reference(query));
    }

    /** The literal engine does not know these forms, because the specification is not clear for some of their queries. */
    // [utest->dsn~exists-values~1]
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            SELECT ?s { ?s :v ?o FILTER NOT EXISTS { ?s a ?t MINUS { ?x a ?t ; :k ?o } } }                                       | o2
            SELECT ?s { ?s :v ?o FILTER NOT EXISTS { ?s a ?t MINUS { ?x a ?t FILTER(?x = ?o) } } }                               | s1 o1 o2
            SELECT ?s { ?s :v ?o FILTER NOT EXISTS { ?a :k :o1 MINUS { ?a :k ?x FILTER(?x = ?o) } } FILTER(?o = :o1) }           | s1
            SELECT ?s { ?s a :T BIND(:o1 AS ?z) FILTER NOT EXISTS { ?a :k :o1 MINUS { ?a :k ?x FILTER(?x = ?z) } } }             | s1 s2 s3 o1
            SELECT ?s { ?s :v ?o FILTER EXISTS { ?s a :T MINUS { ?s :k ?x } } }                                                  | s1 s3
            SELECT ?s { ?s :v ?o FILTER EXISTS { ?t a :T { SELECT ?o { ?x :k ?o } ORDER BY DESC(STR(?o)) LIMIT 1 } } }           | s1 o2
            SELECT ?s { ?s :v ?o FILTER EXISTS { ?t a :T { ?x :k ?y BIND(?o AS ?z) FILTER(?z = ?y) } } }                         | s1 s3 o2
            SELECT ?s { ?s :v ?o FILTER EXISTS { ?t a :T { ?x :k+ ?y FILTER(?o = ?y) } } }                                       | s1 s3 o2
            SELECT ?s { ?s :v ?o FILTER EXISTS { ?t a :T { GRAPH ?g { } FILTER(?g = ?s) } } }                                    |
            SELECT ?s { ?s :v ?o FILTER EXISTS { ?t a :T { GRAPH ?g { ?s :k ?x } FILTER(?g != ?o) } } }                          | s1 o1
            SELECT ?s { ?s :v ?o FILTER EXISTS { ?t a :T { VALUES ?x { :o1 :o2 } FILTER(?x = ?o) } } }                           | s1 o2
            SELECT ?s { ?s :v ?o FILTER EXISTS { ?t a :T { { SELECT (COUNT(*) AS ?n) { ?x :k ?y } } FILTER(?n > 3 && ?o = :o1) } } } | s1
            """)
    void allPartsOfAnExistsKnowTheValuesAlsoInOtherForms(String query, String expected) {
        assertThat(names(rows(query))).containsExactlyInAnyOrderElementsOf(expected == null ? List.of() : List.of(expected.split(" ")));
    }

    /** An EXISTS must agree with a query of its own in which each value of the outer row is a constant. This also applies to the forms that only Jena has. */
    // [utest->dsn~exists-values~1]
    @ParameterizedTest
    @ValueSource(strings = {
        "?s a ?t { ?x :k+ ?y FILTER(?y = ?o && ?x != ?s) }",
        "?s a ?t { ?x :v/:k ?y FILTER(?y = ?o && ?x != ?s) }",
        "?s a ?t { ?x :k|^:v ?y FILTER(?y = ?o && ?x != ?s) }",
        "?s a ?t { ?x (^:k)/:v* ?y FILTER(?y = ?s && ?x != ?s) }",
        "?s a ?t { ?x :k ?y SEMIJOIN { ?x a ?u } FILTER(?y = ?o && ?x != ?s) }",
        "?s a ?t { ?x :k ?y ANTIJOIN { ?x a :A } FILTER(?y = ?o && ?x != ?s) }",
        "?s a ?t { GRAPH ?g { } FILTER(?g != ?s && ?o != :s1) }",
        "?s a ?t { GRAPH ?g { ?x :v ?o } FILTER(?g != ?s) }",
        "?x a ?t { GRAPH ?s { } FILTER(?o = :s1) } UNION { ?x :v ?s FILTER(?o = :o1) }",
        "?s a ?t { ?m <http://jena.apache.org/ARQ/property#strSplit> ('o1 o2' ' ') FILTER(STRENDS(STR(?o), ?m) && ?s != :o1) }",
        "?s a ?t { ?x :k ?y MINUS { ?x a :A } FILTER(?y = ?o && ?x != ?s) }",
        "?s a ?t { SELECT DISTINCT ?x { ?x :k ?y FILTER(?x != :b1) } } { ?x a :A FILTER(?o = :o1 && ?s != ?x) }",
        "?s a ?t { { SELECT ?y { ?x :k ?y } OFFSET 100 } FILTER(?y = ?o && ?s != ?y) }",
        "?s a ?t { { SELECT ?y { ?x :k ?y } ORDER BY STR(?y) LIMIT 4 } FILTER(?y = ?o && ?s != ?y) }",
        "?s a ?t { { SELECT ?y { ?x :k ?y } ORDER BY STR(?y) } FILTER(?y = ?o && ?s != ?y) }",
        "?s a ?t { { SELECT ?y (MAX(STR(?x)) AS ?n) { ?x :k ?y } GROUP BY ?y } FILTER(?y = ?o && STR(?s) != ?n) }",
        "?x a :B SEMIJOIN { ?x :k ?y FILTER(?y = ?o && ?x != ?s) }",
        "?x :k :o1 ANTIJOIN { ?x :k ?y FILTER(?y = ?o && ?x != ?s) }",
        "?s a ?t { ?x :k ?y LATERAL { ?z :k ?y FILTER(?z != ?x) } FILTER(?y = ?o && ?x != ?s) }",
        "?s a ?t { ?x :k ?y FILTER(?y = ?o && ?x != ?s) FILTER NOT EXISTS { ?x a ?u { ?z :v ?w FILTER(?z = ?s && ?w = ?x) } } }",
        "?s a ?t { ?x :k ?y FILTER(?y = ?o && ?x != ?s) FILTER EXISTS { ?x a ?u { ?z :v ?w FILTER(?w = ?o && ?z != ?x) } } }"
    })
    void anExistsAgreesWithAQueryThatContainsTheValues(String pattern) {
        var outer = new ArrayList<Binding>();
        try (var execution = QueryExec.dataset(DATA).query(parse("SELECT * { ?s :v ?o }")).build()) {
            execution.select().forEachRemaining(outer::add);
        }
        var expected = outer.stream().filter(row -> {
            var values = pattern.replaceAll("\\?s\\b", term(row, "s")).replaceAll("\\?o\\b", term(row, "o"));
            try (var execution = QueryExec.dataset(DATA).query(parse("ASK { " + values + " }")).build()) {
                return execution.ask();
            }
        }).map(CorrectOptimizerTest::text).sorted().toList();
        var query = "SELECT * { ?s :v ?o FILTER EXISTS { " + pattern + " } }";
        assertThat(rows(query)).isEqualTo(expected);
        assertThat(rows("SELECT * { ?s :v ?o FILTER NOT EXISTS { " + pattern + " } }")).hasSize(outer.size() - expected.size());
    }

    private static String term(Binding row, String name) {
        return NodeFmtLib.strNT(row.get(Var.alloc(name)));
    }

    // [utest->dsn~exists-values~1]
    @Test
    void aPlanShowsThePatternThatGetsValues() {
        var query = "SELECT * { ?s :v ?o FILTER EXISTS { ?s a ?t { ?x :k ?y FILTER(?y = ?o && ?x != ?s) } } }";
        var plan = Algebra.optimize(Algebra.compile(parse(query)));
        assertThat(plan.toString()).contains("(values", "(join");
        var other = Algebra.optimize(Algebra.compile(parse(query)));
        assertThat(plan).isEqualTo(other).hasSameHashCodeAs(other).isNotEqualTo(Algebra.optimize(Algebra.compile(parse(query.replace("?x != ?s", "?x = ?s")))));
    }

    /** Jena makes a different step from ORDER BY with LIMIT. */
    // [utest->dsn~exists-values~1]
    @Test
    void anExistsInTheOrderAlsoKnowsTheValuesWithALimit() {
        var query = "SELECT ?s { ?s :v ?o } ORDER BY (EXISTS { ?a :k :o1 MINUS { ?a :k ?x FILTER(?x = ?o) } }) STR(?s)";
        assertThat(ordered(query)).isEqualTo(List.of("s1", "o1", "o2", "s3"));
        assertThat(ordered(query + " LIMIT 1")).isEqualTo(List.of("s1"));
        assertThat(ordered(query + " LIMIT 3")).isEqualTo(List.of("s1", "o1", "o2"));
        // The order is a part of a pattern that gets the values.
        assertThat(names(rows("SELECT ?s { ?s :v ?o FILTER EXISTS { ?s a ?t { SELECT ?x ?o { ?x :k ?y } ORDER BY (?y != ?o) STR(?x) LIMIT 1 } { ?x :k ?o } } }")))
                .containsExactlyInAnyOrder("s1", "o2");
    }

    private static List<String> ordered(String query) {
        var result = new ArrayList<String>();
        try (var execution = QueryExec.dataset(DATA).query(parse(query)).build()) {
            execution.select().forEachRemaining(row -> result.add(row.get(Var.alloc("s")).getLocalName()));
        }
        return result;
    }

    private static List<String> names(List<String> rows) {
        return rows.stream().map(row -> row.replaceAll("\\{.*=urn:x:|}", "")).toList();
    }

    // [utest->dsn~exists-values~1]
    @Test
    void anUpdateAndAShapeAlsoUseTheCorrectSteps() {
        var pattern = "?s :v ?o FILTER NOT EXISTS { ?s a ?t MINUS { ?x a ?t FILTER(?x = ?o) } }";
        var data = DatasetGraphFactory.cloneStructure(DATA);
        UpdateExec.dataset(data).update("PREFIX : <urn:x:> INSERT { ?s :found true } WHERE { " + pattern + " }").execute();
        assertThat(data.getDefaultGraph().stream(Node.ANY, NodeFactory.createURI("urn:x:found"), Node.ANY)).hasSize(3);

        var shapes = RDFParser.fromString("""
                PREFIX : <urn:x:> PREFIX sh: <http://www.w3.org/ns/shacl#>
                :shape a sh:NodeShape ; sh:targetSubjectsOf :v ; sh:sparql [ sh:select \"""SELECT $this { $this <urn:x:v> ?o
                  FILTER NOT EXISTS { $this a ?t MINUS { ?x a ?t FILTER(?x = ?o) } } }\""" ] .
                """, Lang.TURTLE).toGraph();
        var report = ShaclValidator.get().validate(shapes, DATA.getDefaultGraph());
        assertThat(report.getEntries()).extracting(entry -> entry.focusNode().getURI()).containsExactlyInAnyOrder("urn:x:s1", "urn:x:o1", "urn:x:o2");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        // The query inside only names ?c. A filter in it does not know the value from outside.
        "SELECT * { ?b :k ?c { SELECT ?b ?c { ?b :k ?a OPTIONAL { ?a :v ?c . ?d :k ?d } } } FILTER(?c = ?c) }",
        "SELECT * { ?b :v ?c { SELECT ?b ?c { ?b :v ?a FILTER(?b = ?a) } } FILTER(?b = ?c) }",
        "SELECT * { { SELECT ?a ?c { ?a a :T OPTIONAL { ?a :k ?c } } } OPTIONAL { ?a :v ?c } FILTER(!BOUND(?c)) }",
        "SELECT * { ?d :v ?a { SELECT ?a ?d { ?c :v ?a FILTER EXISTS { ?a :v ?d } } } FILTER(?d = ?d) }",
        // A BIND outside gives the value.
        "SELECT * { { ?s :v ?q BIND(?q AS ?o) } { SELECT ?s ?o { ?s a :T OPTIONAL { ?s :k ?o } } } ?a a :A FILTER(BOUND(?o)) }",
        // The BIND has no result, and a different part gives the value.
        "SELECT * { ?a :v ?b BIND(?z AS ?d) { ?d :v ?a } FILTER(sameTerm(?d, ?b)) }"
    })
    void aFilterAfterAQueryInsideKnowsAllValues(String query) {
        assertThat(rows(query)).isEqualTo(reference(query));
    }

    /** The query inside always has a value, or no other part contains the variable. Then the filter is in the query inside. */
    @ParameterizedTest
    @ValueSource(strings = {
        "SELECT * { ?b :v ?c { SELECT ?b { ?b :k ?a } } FILTER(STR(?b) > 'urn:x:c') }",
        "SELECT * { ?b :v ?c { SELECT ?b ?n { ?b a :T OPTIONAL { ?b :k ?n } } } FILTER(STR(?n) > 'urn:x:c') }",
        "SELECT * { ?b :v ?c { SELECT ?c (COUNT(*) AS ?n) { ?a :k ?c } GROUP BY ?c } FILTER(?n > 1) }",
        "SELECT * { ?b :v ?c BIND(STR(?c) AS ?n) OPTIONAL { ?b :k ?d } FILTER(?n > 'urn:x:c') }"
    })
    void aFilterGoesIntoAQueryInsideIfThisIsCorrect(String query) {
        assertThat(Algebra.optimize(Algebra.compile(parse(query))).toString()).doesNotStartWith("(filter").contains("(filter");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        // With the value from outside, the OPTIONAL finds nothing. Without it, it finds a different value.
        "SELECT * { ?a :v ?b { ?x a :A OPTIONAL { ?x :k ?b } ?z :k ?b } }",
        "SELECT * { ?a :v ?b { SELECT ?b { ?x a :A OPTIONAL { ?x :k ?b } ?z :k ?b } } }",
        "SELECT * { ?a :v ?b OPTIONAL { ?a a :T OPTIONAL { ?r :k ?o OPTIONAL { ?r :v ?a } } } }",
        "SELECT * { ?s :v ?o { ?a a :A OPTIONAL { ?a :k ?x BIND(?x AS ?o) } ?b :k ?o } }",
        // The numbers 1 and 1.0 are equal, but they do not agree in a join.
        "SELECT * { ?s :v ?o OPTIONAL { ?a :k ?x BIND(?x AS ?o) } }"
    })
    void aJoinDoesNotChangeAnOptionalPart(String query) {
        assertThat(rows(query)).isEqualTo(reference(query));
    }

    @Test
    void aJoinDoesNotChangeTheRowsOfALimit() {
        assertThat(rows("SELECT ?a { ?a :v ?b { { SELECT ?b { ?x :k ?b } ORDER BY DESC(STR(?b)) LIMIT 1 } ?z :k ?b } }")).isEmpty();
        assertThat(rows("SELECT ?a { ?a :v ?b { { SELECT ?b { ?x :k ?b } OFFSET 6 } ?z :k ?b } }")).hasSameSizeAs(rows("SELECT ?a { { { SELECT ?b { ?x :k ?b } OFFSET 6 } ?z :k ?b } ?a :v ?b }"));
    }

    /** A filter and a BIND in the right part must not know the value from the left part, and a group must have the same rows. */
    @ParameterizedTest
    @ValueSource(strings = {
        "SELECT * { ?s a :T OPTIONAL { ?q :v ?q { SELECT ?s (COUNT(*) AS ?n) { ?a :k ?b FILTER(!BOUND(?s)) } GROUP BY ?s } } }",
        "SELECT * { ?s a :T OPTIONAL { ?q :v ?q { SELECT ?s (COUNT(*) AS ?n) { ?a a :T OPTIONAL { ?s :v ?a } } GROUP BY ?s } } }",
        "SELECT * { ?s :v ?o OPTIONAL { ?q :v ?q { SELECT ?q (COUNT(?s) AS ?n) { ?q :k ?x } GROUP BY ?q } } }",
        "SELECT * { ?s :v ?o OPTIONAL { ?a :k ?x { ?a a :A BIND(BOUND(?o) AS ?z) } } }"
    })
    void aJoinDoesNotGiveAValueToAnExpression(String query) {
        assertThat(rows(query)).isEqualTo(referenceOfJena(query)).isNotEmpty();
    }

    /** A property function needs the values from the left part. */
    @Test
    void aJoinGivesTheValuesToAPropertyFunction() {
        assertThat(rows("SELECT ?m { BIND('a b' AS ?t) ?m <http://jena.apache.org/ARQ/property#strSplit> (?t ' ') }")).containsExactly("{m=\"a\"}", "{m=\"b\"}");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        // Only one side of the UNION has a value for ?c. Jena gave the constant to the rows of the other side.
        "SELECT * { ?s a :B { ?c :v ?x } UNION { ?b :k ?s } FILTER(?c = :s1) }",
        "SELECT * { ?s a :B { ?c :v ?x } UNION { ?b :k ?s } FILTER(:s1 = ?c && ?x = ?x) }",
        "SELECT * { ?s a :B { ?c :v ?x } UNION { ?b :k ?s } FILTER(?c = :s1 && ?s = :b1) }",
        // The query failed, because ?s also has a value outside.
        "SELECT * { ?s a :T OPTIONAL { ?s :v ?o FILTER NOT EXISTS { ?s :k ?y FILTER(?s = :s1) } } }",
        "SELECT * { ?s a :T OPTIONAL { ?s :v ?o FILTER NOT EXISTS { ?s :k ?y FILTER(?s IN (:s1, :o1)) } } }",
        // The filter in the group does not know ?s.
        "SELECT * { ?s :v ?o { ?a :k ?x FILTER(?s = ?s) } UNION { ?a :v ?x } FILTER(?s IN (:s1, :o1)) }",
        // The filter of the OPTIONAL uses the same variable.
        "SELECT * { ?a :v ?d OPTIONAL { ?a :k ?c FILTER(sameTerm(?d, :s1)) } FILTER(?d IN (:g1, :s1)) }",
        // The numbers 1 and 01 are equal, but they do not agree in a join.
        "SELECT * { ?s :v ?d OPTIONAL { ?x :k ?d FILTER(sameTerm(?d, 01)) } }",
        // Two or more comparisons are true for the same row.
        "SELECT * { ?s :v ?o FILTER(?s = :s1 || ?o = :o1) }",
        "SELECT * { ?s :v ?o FILTER(?s = :s1 || ?o = :o1 || ?s = :o2 || ?o != :s1) }",
        "SELECT * { ?s :v ?o FILTER(?s IN (:s1, :s1, :o1)) }",
        "SELECT * { ?s :k ?o FILTER(sameTerm(?o, 01) || ?o = 01) }",
        "SELECT * { ?s :v ?o FILTER(?s = :s1 || ?o = :o1) FILTER(?s != :o2) FILTER(?o = :o1 || ?s = :o1) }"
    })
    void aFilterWithAConstantAgreesWithTheReference(String query) {
        assertThat(rows(query)).isEqualTo(reference(query)).isNotEmpty();
    }

    /** The rows of an OPTIONAL at the start and of a LIMIT also stay the same. */
    @ParameterizedTest
    @ValueSource(strings = {
        "SELECT * { OPTIONAL { ?s :v ?o } OPTIONAL { ?s :k ?p } FILTER(?s = :a1) }",
        "SELECT * { { SELECT * { ?s :v ?o } ORDER BY STR(?s) LIMIT 1 } FILTER(?s = :s1) }"
    })
    void aConstantDoesNotAddRows(String query) {
        assertThat(rows(query)).isEqualTo(referenceOfJena(query)).isEmpty();
    }

    /** With the constants in the pattern, the index finds the rows. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            SELECT * { ?s a :T ; :v ?o FILTER(?s = :s1) }                                | (assign ((?s <urn:x:s1>))
            SELECT * { ?s a :T OPTIONAL { ?s :v ?o FILTER(?o != ?s) } FILTER(?s = :s1) } | (assign ((?s <urn:x:s1>))
            SELECT * { ?s :v ?o FILTER(?s IN (:s1, :o1)) }                               | (assign ((?s <urn:x:o1>))
            'SELECT * { ?s :v ?o FILTER(?s = :s1 || ?o = :o1) }'                         | (assign ((?o <urn:x:o1>))
            """)
    void aFilterWithAConstantUsesTheIndex(String query, String step) {
        assertThat(Algebra.optimize(Algebra.compile(parse(query))).toString()).contains(step);
    }

    /** Without this step, the server compares each object with each other one. */
    @ParameterizedTest
    @ValueSource(strings = {
        "SELECT * { ?a :v ?x . ?s :k ?b FILTER(?a = ?b) }",
        "SELECT * { ?s :v ?v OPTIONAL { ?a :k ?x FILTER(?a = ?v) } }",
        "SELECT * { ?s a :T FILTER EXISTS { ?a :v ?x . ?t :k ?b FILTER(?a = ?b) } }"
    })
    void theOptimizerKeepsTheCorrectSteps(String query) {
        assertThat(Algebra.optimize(Algebra.compile(parse(query))).toString()).doesNotContain("(= ");
        assertThat(rows(query)).isEqualTo(reference(query)).isNotEmpty();
    }

    /**
     * Makes patterns with a random structure.
     *
     * @param level the number of EXISTS that contain the pattern. In each of them, BIND gives a value to a variable of its own, because the specification
     *              does not tell what occurs if the variable has a value outside.
     */
    private record Patterns(Random random, int level) {

        private String variable() {
            return "?" + "abcdabcdef".charAt(random.nextInt(level == 0 ? 4 : 8 + level));
        }

        private String constant() {
            return List.of(":s1", ":o1", ":a1", ":b1", ":g1", "1", "01", "'x'").get(random.nextInt(8));
        }

        private String comparison() {
            return switch (random.nextInt(4)) {
                case 0 -> "sameTerm(" + variable() + ", " + constant() + ")";
                case 1 -> variable() + " = " + variable();
                default -> variable() + " = " + constant();
            };
        }

        private String filter() {
            var a = variable();
            var b = variable();
            return switch (random.nextInt(9)) {
                case 0, 1 -> " FILTER(sameTerm(" + a + ", " + b + "))";
                case 2 -> " FILTER(" + a + " = " + b + " && " + variable() + " = " + variable() + ")";
                case 3, 4 -> " FILTER(" + comparison() + ")";
                case 5 -> " FILTER(" + comparison() + " || " + comparison() + ")";
                case 6 -> " FILTER(" + a + " IN (" + constant() + ", " + constant() + ", " + constant() + "))";
                default -> " FILTER(" + a + " = " + b + ")";
            };
        }

        private String triples() {
            var result = new StringBuilder();
            for (int i = random.nextInt(2); i >= 0; i--) {
                result.append(variable()).append(random.nextBoolean() ? " :k " : " :v ").append(variable()).append(" . ");
            }
            return result.toString();
        }

        private String bind(String before) {
            var variable = level == 0 ? variable() : level == 1 ? "?e" : "?f";
            return random.nextInt(5) > 0 || before.contains(variable) ? "" : " BIND(" + (random.nextInt(3) > 0 ? variable() : constant()) + " AS " + variable + ")";
        }

        private String group(int depth) {
            var result = new StringBuilder(triples());
            result.append(bind(result.toString()));
            for (int i = random.nextInt(3); depth > 0 && i > 0; i--) {
                result.append(switch (random.nextInt(8)) {
                    case 0, 1, 2 -> " OPTIONAL { " + group(depth - 1) + " }";
                    case 5 -> " FILTER " + (random.nextBoolean() ? "NOT " : "") + "EXISTS { " + new Patterns(random, level + 1).group(depth - 1) + " }";
                    case 3 -> " { " + group(depth - 1) + " } UNION { " + group(depth - 1) + " }";
                    case 6 -> " { SELECT " + variable() + " " + variable() + " { " + group(depth - 1) + " } }";
                    case 7 -> " { " + group(depth - 1) + " }";
                    default -> " GRAPH ?" + "abg".charAt(random.nextInt(3)) + " { " + group(depth - 1) + " }";
                });
            }
            return result + (random.nextInt(3) > 0 ? filter() : "");
        }
    }

    @Test
    @Tag("long")
    void randomQueriesAgreeWithTheReference() {
        var patterns = new Patterns(new Random(4499), 0);
        var queries = Stream.generate(() -> "SELECT * { " + patterns.group(2) + " }").limit(Integer.getInteger("queries", 5000)).toList();
        assertThat(queries.parallelStream().filter(query -> !rows(query).equals(reference(query)))).isEmpty();
        // This examines our own engine.
        assertThat(queries.parallelStream().filter(query -> !query.contains("EXISTS") && !reference(query).equals(referenceOfJena(query)))).isEmpty();
    }
}
