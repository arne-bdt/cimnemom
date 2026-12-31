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
// [utest->dsn~inner-query-filters~1]
// [utest->dsn~index-joins~1]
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
        "SELECT * { ?d :v ?a { SELECT ?a ?d { ?c :v ?a FILTER EXISTS { ?a :v ?d } } } FILTER(?d = ?d) }"
    })
    void aFilterAfterAQueryInsideKnowsAllValues(String query) {
        assertThat(rows(query)).isEqualTo(reference(query));
    }

    /** The query inside always has a value, or no other part contains the variable. Then the filter is in the query inside. */
    @ParameterizedTest
    @ValueSource(strings = {
        "SELECT * { ?b :v ?c { SELECT ?b { ?b :k ?a } } FILTER(STR(?b) > 'urn:x:c') }",
        "SELECT * { ?b :v ?c { SELECT ?b ?n { ?b a :T OPTIONAL { ?b :k ?n } } } FILTER(STR(?n) > 'urn:x:c') }",
        "SELECT * { ?b :v ?c { SELECT ?c (COUNT(*) AS ?n) { ?a :k ?c } GROUP BY ?c } FILTER(?n > 1) }"
    })
    void aFilterGoesIntoAQueryInsideIfThisIsCorrect(String query) {
        assertThat(Algebra.optimize(Algebra.compile(parse(query))).toString()).doesNotStartWith("(filter").contains("(filter");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        // With the value from outside, the OPTIONAL finds nothing. Without it, it finds a different value.
        "SELECT * { ?a :v ?b { ?x a :A OPTIONAL { ?x :k ?b } ?z :k ?b } }",
        "SELECT * { ?a :v ?b { SELECT ?b { ?x a :A OPTIONAL { ?x :k ?b } ?z :k ?b } } }",
        "SELECT * { ?a :v ?b OPTIONAL { ?a a :T OPTIONAL { ?r :k ?o OPTIONAL { ?r :v ?a } } } }"
    })
    void aJoinDoesNotChangeAnOptionalPart(String query) {
        assertThat(rows(query)).isEqualTo(reference(query));
    }

    @Test
    void aJoinDoesNotChangeTheRowsOfALimit() {
        assertThat(rows("SELECT ?a { ?a :v ?b { { SELECT ?b { ?x :k ?b } ORDER BY DESC(STR(?b)) LIMIT 1 } ?z :k ?b } }")).isEmpty();
        assertThat(rows("SELECT ?a { ?a :v ?b { { SELECT ?b { ?x :k ?b } OFFSET 6 } ?z :k ?b } }")).hasSameSizeAs(rows("SELECT ?a { { { SELECT ?b { ?x :k ?b } OFFSET 6 } ?z :k ?b } ?a :v ?b }"));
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

    /** Makes patterns with a random structure. */
    private record Patterns(Random random) {

        private String variable() {
            return "?" + "abcd".charAt(random.nextInt(4));
        }

        private String filter() {
            var a = variable();
            var b = variable();
            return switch (random.nextInt(4)) {
                case 0 -> " FILTER(sameTerm(" + a + ", " + b + "))";
                case 1 -> " FILTER(" + a + " = " + b + " && " + variable() + " = " + variable() + ")";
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

        private String group(int depth) {
            var result = new StringBuilder(triples());
            for (int i = random.nextInt(3); depth > 0 && i > 0; i--) {
                result.append(switch (random.nextInt(8)) {
                    case 0, 1, 2 -> " OPTIONAL { " + group(depth - 1) + " }";
                    case 5 -> " FILTER " + (random.nextBoolean() ? "NOT " : "") + "EXISTS { " + group(depth - 1) + " }";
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
        var patterns = new Patterns(new Random(4499));
        var queries = Stream.generate(() -> "SELECT * { " + patterns.group(2) + " }").limit(Integer.getInteger("queries", 5000)).toList();
        assertThat(queries.parallelStream().filter(query -> !rows(query).equals(reference(query)))).isEmpty();
        // This examines our own engine.
        assertThat(queries.parallelStream().filter(query -> !query.contains("EXISTS") && !reference(query).equals(referenceOfJena(query)))).isEmpty();
    }
}
