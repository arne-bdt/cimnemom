package io.github.arnebdt.cimnemom.store.query;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.query.ARQ;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.algebra.Algebra;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.engine.binding.BindingFactory;
import org.apache.jena.sparql.engine.ref.QueryEngineRef;
import org.apache.jena.sparql.exec.QueryExec;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Compares the results with the reference engine of Jena. It is slow, but it obeys the specification literally and has no optimizer. */
// [utest->dsn~correct-filters~1]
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
        var values = new TreeMap<String, Node>();
        row.forEach((variable, value) -> values.put(variable.getName(), value));
        return values.toString();
    }

    private static List<String> rows(String query) {
        var rows = new ArrayList<String>();
        try (var execution = QueryExec.dataset(DATA).query("PREFIX : <urn:x:> " + query).build()) {
            execution.select().forEachRemaining(row -> rows.add(text(row)));
        }
        return rows.stream().sorted().toList();
    }

    private static List<String> reference(String query) {
        var rows = new ArrayList<String>();
        var plan = QueryEngineRef.getFactory().create(QueryFactory.create("PREFIX : <urn:x:> " + query), DATA, BindingFactory.empty(), ARQ.getContext().copy());
        plan.iterator().forEachRemaining(row -> rows.add(text(row)));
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
        assertThat(rows(query)).isEqualTo(reference(query));
    }

    /** Without this step, the server compares each object with each other one. */
    @ParameterizedTest
    @ValueSource(strings = {
        "SELECT * { ?a :v ?x . ?s :k ?b FILTER(?a = ?b) }",
        "SELECT * { ?s :v ?v OPTIONAL { ?a :k ?x FILTER(?a = ?v) } }",
        "SELECT * { ?s a :T FILTER EXISTS { ?a :v ?x . ?t :k ?b FILTER(?a = ?b) } }"
    })
    void theOptimizerKeepsTheCorrectSteps(String query) {
        assertThat(Algebra.optimize(Algebra.compile(QueryFactory.create("PREFIX : <urn:x:> " + query))).toString()).doesNotContain("(= ");
        assertThat(rows(query)).isEqualTo(reference(query)).isNotEmpty();
    }

    /** Makes patterns with a random structure. They contain no queries inside: Jena has a different error if such a query returns no value for a variable. */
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
                result.append(switch (random.nextInt(6)) {
                    case 0, 1, 2 -> " OPTIONAL { " + group(depth - 1) + " }";
                    case 5 -> " FILTER " + (random.nextBoolean() ? "NOT " : "") + "EXISTS { " + group(depth - 1) + " }";
                    case 3 -> " { " + group(depth - 1) + " } UNION { " + group(depth - 1) + " }";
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
        var different = Stream.generate(() -> "SELECT * { " + patterns.group(2) + " }").limit(Integer.getInteger("queries", 5000))
                .filter(query -> !rows(query).equals(reference(query))).toList();
        assertThat(different).isEmpty();
    }
}
