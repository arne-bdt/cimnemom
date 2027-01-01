package io.github.arnebdt.cimnemom.store.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.query.ARQ;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.exec.QueryExec;
import org.apache.jena.sparql.expr.NodeValue;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The limit is small here, thus no test needs much memory. */
// [utest->dsn~function-limits~2]
class FunctionLimitsTest {

    private static final String PREFIXES = "PREFIX fn: <http://www.w3.org/2005/xpath-functions#> PREFIX afn: <http://jena.apache.org/ARQ/function#> "
            + "PREFIX apf: <http://jena.apache.org/ARQ/property#> ";
    /** 100 characters */
    private static final String TEXT = "(\"" + "ab-/ü".repeat(20) + "\" AS ?t)";

    private static final QueryWatch WATCH = new QueryWatch(Runtime.getRuntime().maxMemory(), Duration.ofSeconds(10));

    @BeforeAll
    static void install() {
        ARQ.init();
        Functions.restrict();
        CorrectOptimizer.install();
        QueryLimits.configure(new QueryLimits(1000, 50, 100));
    }

    @AfterAll
    static void reset() {
        WATCH.close();
        QueryLimits.configure(new QueryLimits(16 << 20, 10_000, 1 << 10));
    }

    private static List<String> values(String query) {
        return WATCH.run(Duration.ofMinutes(1), () -> read(query));
    }

    private static List<String> read(String query) {
        var result = new ArrayList<String>();
        try (var execution = QueryExec.dataset(DatasetGraphFactory.empty()).query(PREFIXES + query).build()) {
            execution.select().forEachRemaining(row -> result.add(row.vars().hasNext() ? row.get(row.vars().next()).getLiteralLexicalForm() : null));
        }
        return result;
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "CONCAT(?t, ?t, ?t, ?t, ?t, ?t, ?t, ?t, ?t, ?t, ?t)",
            "REPLACE(?t, 'a', 'cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc')",
            "REPLACE(?t, '^(.*)$', '$1$1$1$1$1$1$1$1$1$1$1', 's')",
            "ENCODE_FOR_URI(CONCAT(?t, ?t, ?t, ?t, ?t))",
            "fn:concat(?t, ?t, ?t, ?t, ?t, ?t, ?t, ?t, ?t, ?t, ?t)",
            "fn:replace(?t, 'a', 'cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc')",
            "fn:encode-for-uri(CONCAT(?t, ?t, ?t, ?t, ?t))",
            "afn:strjoin(?t, 'a', 'b', 'c', 'd', 'e', 'f', 'g', 'h', 'i', 'j', 'k', 'l')",
            "UCASE(CONCAT('\u00DF', REPLACE(CONCAT(?t, ?t, ?t, ?t, ?t, ?t), '.', '\u00DF')))",
            "fn:normalize-unicode(?t, 'NFKD')",
            "<http://jena.hpl.hp.com/ARQ/function#strjoin>(?t, 'a', 'b', 'c', 'd', 'e', 'f', 'g', 'h', 'i', 'j', 'k', 'l')",
            "CALL(afn:strjoin, ?t, 'a', 'b', 'c', 'd', 'e', 'f', 'g', 'h', 'i', 'j', 'k', 'l')",
            "afn:sprintf('%1001s', ?t)",
            "afn:sprintf('%.1001f', 1.5)",
            "afn:sprintf('%1$s%1$s%1$s%1$s%1$s%1$s%1$s%1$s%1$s%1$s%1$s', ?t)"})
    void endsAQueryThatMakesALongText(String expression) {
        assertThatThrownBy(() -> values("SELECT ?x { VALUES ?n { 1 } BIND" + TEXT + " BIND(" + expression + " AS ?x) }")).isInstanceOf(VersionException.class)
                .hasMessage("The query makes a text of more than 1000 characters. This is the limit of the server for one text. The operator can change it (store.max-text-size).");
        // The optimizer calculates constant parts before the start of the query.
        var constant = expression.replace("?t", TEXT.substring(1, TEXT.indexOf(" AS")));
        assertThatThrownBy(() -> values("SELECT (" + constant + " AS ?x) { }")).isInstanceOf(VersionException.class);
        assertThatThrownBy(() -> values("SELECT ?n { VALUES ?n { 1 } BIND" + TEXT + " FILTER NOT EXISTS { FILTER(STRLEN(" + expression + ") > 5) } }")).isInstanceOf(VersionException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GROUP_CONCAT(?t)", "GROUP_CONCAT(DISTINCT CONCAT(?t, STR(?n)); separator='--')"})
    void endsAGroupWithALongText(String group) {
        assertThatThrownBy(() -> values("SELECT (" + group + " AS ?x) { VALUES ?n { 1 2 3 4 5 6 7 8 9 10 } BIND" + TEXT + " }")).isInstanceOf(VersionException.class);
    }

    @Test
    void endsALongPropertyText() {
        assertThatThrownBy(() -> values("SELECT ?x { BIND" + TEXT + " ?x apf:concat (?t ?t ?t ?t ?t ?t ?t ?t ?t ?t ?t) }")).isInstanceOf(VersionException.class);
        assertThat(values("SELECT ?x { BIND(5 AS ?t) ?x apf:concat (?t <urn:a> 'b') }")).containsExactly("5urn:ab");
    }

    @ParameterizedTest
    @ValueSource(strings = {"?a * ?a * ?a * ?a * ?a * ?a", "?a * 1.1 * ?a * ?a * ?a * ?a * ?a"})
    void endsAQueryThatMakesALongNumber(String expression) {
        assertThatThrownBy(() -> values("SELECT ?x { VALUES ?a { 12345678901 } BIND(" + expression + " AS ?x) }")).isInstanceOf(VersionException.class)
                .hasMessageContaining("more than 50 digits").hasMessageContaining("store.max-digits");
    }

    /** Java needs very much time to read a long number. */
    @ParameterizedTest
    @ValueSource(strings = {"xsd:integer(?t)", "xsd:decimal(?t)", "xsd:int(?t)", "STRDT(?t, xsd:integer)", "STRDT(?t, xsd:nonNegativeInteger)"})
    void doesNotReadALongNumber(String expression) {
        assertThatThrownBy(() -> values("PREFIX xsd: <http://www.w3.org/2001/XMLSchema#> SELECT ?x { VALUES ?n { 1 } BIND(REPLACE(\"" + "a".repeat(51) + "\", 'a', '7') AS ?t) BIND(" + expression
                + " AS ?x) }")).isInstanceOf(VersionException.class).hasMessageContaining("store.max-digits");
    }

    /** Jena keeps the values that the functions used until the end of the process. */
    @Test
    void doesNotKeepLongTextsAfterTheirQuery() {
        var shortText = NodeFactory.createLiteralString("short text");
        assertThat(NodeValue.makeNode(shortText)).isSameAs(NodeValue.makeNode(shortText));
        for (var node : List.of(NodeFactory.createLiteralString("x".repeat(101)), NodeFactory.createURI("urn:" + "x".repeat(101)))) {
            assertThat(NodeValue.makeNode(node)).isEqualTo(NodeValue.makeNode(node)).isNotSameAs(NodeValue.makeNode(node));
        }
    }

    /** A short result can come from a long text. Then the memory for a long result is free for others. */
    @Test
    void releasesTheMemoryThatAFunctionDoesNotUse() {
        WATCH.run(Duration.ofMinutes(1), () -> {
            assertThat(read("SELECT (SUBSTR(?t, 1, 2) AS ?x) { VALUES ?t { '" + "a".repeat(500_000) + "' } }")).containsExactly("aa");
            assertThat(QueryWatch.work().reserved).isZero();
            return null;
        });
    }

    @Test
    void copiesTexts() {
        assertThat(values("SELECT (SUBSTR('abcd', 2) AS ?x) { }")).containsExactly("bcd");
        assertThat(values("SELECT (SUBSTR('abcd', 2, 2) AS ?x) { }")).containsExactly("bc");
        assertThat(values("SELECT (LANG(SUBSTR('abcd'@en, 2)) AS ?x) { }")).containsExactly("en");
        assertThat(values("SELECT (CONCAT(UCASE('ab'), LCASE('CD'), STRBEFORE('ef', 'f'), STRAFTER('gh', 'g')) AS ?x) { }")).containsExactly("ABcdeh");
        assertThat(values("SELECT (UCASE(5) AS ?x) { }")).hasSize(1).containsOnlyNulls();
        assertThat(values("SELECT (STRBEFORE('a'@en, 'a'@de) AS ?x) { }")).hasSize(1).containsOnlyNulls();
        assertThat(values("SELECT (STR(?i) AS ?x) { VALUES ?i { <urn:a> 1.50 'b' } }")).containsExactly("urn:a", "1.50", "b");
        assertThat(values("SELECT (STR(IRI('a')) AS ?x) { }").getFirst()).endsWith("/a");
        assertThat(values("BASE <http://b/c> SELECT (STR(IRI(?t)) AS ?x) { VALUES ?t { 'a' <urn:d> } }")).containsExactly("http://b/a", "urn:d");
        assertThat(values("SELECT (STR(IRI(<http://b/c>, 'a')) AS ?x) { }")).containsExactly("http://b/a");
        assertThat(values("SELECT (STR(STRDT('07', <http://www.w3.org/2001/XMLSchema#integer>) + 1) AS ?x) { }")).containsExactly("8");
        assertThat(values("SELECT (STR(STRDT('07', <urn:type>)) AS ?x) { }")).containsExactly("07");
        assertThat(values("SELECT (<http://www.w3.org/2001/XMLSchema#integer>('12') + 1 AS ?x) { }")).containsExactly("13");
        assertThat(values("SELECT (<http://www.w3.org/2001/XMLSchema#string>(12) AS ?x) { }")).containsExactly("12");
        assertThat(values("SELECT (fn:normalize-space(' a  b ') AS ?x) { }")).containsExactly("a b");
        // The number of a date is not the width of a column.
        assertThat(values("SELECT (afn:sprintf('import of 20261230: %1$-3s|%2$.2f', 7, 1.5) AS ?x) { }")).containsExactly("import of 20261230: 7  |1.50");
    }

    @Test
    void comparesTextsWithPatterns() {
        for (var function : List.of("REGEX(?t, ?p)", "fn:matches(?t, ?p)", "CALL(fn:matches, ?t, ?p)")) {
            assertThat(values("SELECT ?t { VALUES (?t ?p) { ('abc' 'b') ('abc' 'd') ('abc' 5) } FILTER(" + function + ") }")).as(function).containsExactly("abc");
        }
        for (var function : List.of("REGEX(?t, 'B', 'i')", "fn:matches(?t, 'B', 'i')", "CALL(fn:matches, ?t, 'B', 'i')")) {
            assertThat(values("SELECT ?t { VALUES ?t { 'abc' 'acc' } FILTER(" + function + ") }")).as(function).containsExactly("abc");
        }
        assertThat(values("SELECT ?t { VALUES ?t { 'abc' } FILTER(CALL(fn:matches, ?t)) }")).isEmpty();
        assertThat(values("SELECT ?t { ?t apf:strSplit ('a, b' ',') }")).containsExactly("a", "b");
        assertThat(values("SELECT ?t { VALUES ?t { 'a' 'c' } ?t apf:strSplit ('a, b' ',') }")).containsExactly("a");
        assertThat(values("SELECT ?t { ?t apf:strSplit (<urn:a> ',') }")).isEmpty();
    }

    /** With a watch, the server calculates groups in its own steps. */
    @ParameterizedTest
    @ValueSource(strings = {
            "?g { DATA } GROUP BY ?g",
            "?h { DATA } GROUP BY (STR(?g) AS ?h)",
            "?g { DATA FILTER(false) } GROUP BY ?g",
            "(1 AS ?x) { DATA } GROUP BY ?g ?n",
            "(COUNT(*) AS ?x) { DATA FILTER(false) }",
            "(COUNT(DISTINCT *) AS ?x) { DATA }",
            "(COUNT(DISTINCT *) AS ?x) { DATA } GROUP BY ?g",
            "(COUNT(DISTINCT ?n) AS ?x) { DATA } GROUP BY ?g",
            "(COUNT(DISTINCT (?n > 2)) AS ?x) { DATA } GROUP BY ?g",
            "(SUM(DISTINCT ?n) AS ?x) { DATA } GROUP BY ?g",
            "(AVG(?n) AS ?x) { DATA } GROUP BY ?g",
            "(MIN(?n) AS ?x) { DATA } GROUP BY ?g HAVING (MAX(?n) > 2)",
            "(SAMPLE(DISTINCT ?g) AS ?x) { DATA } GROUP BY ?g",
            "(MEDIAN(?n) AS ?x) { DATA } GROUP BY ?g",
            "(MODE(?n) AS ?x) { DATA FILTER(?g = 'a') } GROUP BY ?g"})
    void hasTheSameGroupsAsJena(String query) {
        var text = "SELECT " + query.replace("DATA", "VALUES (?g ?n) { ('a' 1) ('a' 1) ('a' 2) ('b' 3) ('b' 3.0) ('b' 4) (UNDEF 5) ('c' UNDEF) ('a' 1) ('d' 1) ('d' 2) ('d' 1) ('e' 7) ('e' 8) }");
        assertThat(values(text)).containsExactlyInAnyOrderElementsOf(read(text));
    }

    @Test
    void hasTheSameResultsAsBefore() {
        assertThat(values("SELECT (CONCAT('a', 'b', STR(1)) AS ?x) { }")).containsExactly("ab1");
        assertThat(values("SELECT (REPLACE('abab', 'b(a)?', '<$1>') AS ?x) { }")).containsExactly("a<a><>");
        assertThat(values("SELECT (REPLACE('aXbx', 'x', '-', 'i') AS ?x) { }")).containsExactly("a-b-");
        // The first estimate for this long text is too high, but its result is short.
        assertThat(values("SELECT (STRLEN(REPLACE(" + TEXT.substring(1, TEXT.indexOf(" AS")) + ", '^ab', '0123456789')) AS ?x) { }")).containsExactly("108");
        assertThat(values("SELECT (REPLACE(1, 'a', 'b') AS ?x) { }")).hasSize(1).containsOnlyNulls();
        assertThat(values("SELECT (ENCODE_FOR_URI('a ü') AS ?x) { }")).containsExactly("a%20%C3%BC");
        assertThat(values("SELECT (fn:concat('a', 1) AS ?x) { }")).containsExactly("a1");
        assertThat(values("SELECT (afn:strjoin('-', 'a', 'b') AS ?x) { }")).containsExactly("a-b");
        assertThat(values("SELECT (afn:sprintf('%05d', 7) AS ?x) { }")).containsExactly("00007");
        assertThat(values("SELECT (2 * 3.5 AS ?x) { }")).containsExactly("7.0");
        assertThat(values("SELECT (GROUP_CONCAT(?n; separator=',') AS ?x) { VALUES ?n { 1 2 2 } }")).containsExactly("1,2,2");
        assertThat(values("SELECT (GROUP_CONCAT(DISTINCT ?n) AS ?x) { VALUES ?n { 1 2 2 } }")).containsExactly("1 2");
        assertThat(values("SELECT (GROUP_CONCAT(?n) AS ?x) { VALUES (?n ?m) { (1 1) (UNDEF 2) } }")).hasSize(1);
        assertThat(values("SELECT (GROUP_CONCAT(?n) AS ?x) { VALUES ?n { } }")).containsExactly("");
    }

    @ParameterizedTest
    @ValueSource(strings = {"SELECT (FOLD(?n) AS ?x) { VALUES ?n { 1 } }", "SELECT (FOLD(?n, ?n) AS ?x) { VALUES ?n { 1 } }"})
    void doesNotCollectListsAndMaps(String query) {
        assertThatThrownBy(() -> values(query)).isInstanceOf(VersionException.class).hasMessageContaining("FOLD");
    }
}
