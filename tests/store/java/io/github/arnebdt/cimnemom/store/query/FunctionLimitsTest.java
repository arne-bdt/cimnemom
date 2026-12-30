package io.github.arnebdt.cimnemom.store.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.apache.jena.query.ARQ;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.exec.QueryExec;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The limit is small here, thus no test needs much memory. */
// [utest->dsn~function-limits~1]
class FunctionLimitsTest {

    private static final String PREFIXES = "PREFIX fn: <http://www.w3.org/2005/xpath-functions#> PREFIX afn: <http://jena.apache.org/ARQ/function#> "
            + "PREFIX apf: <http://jena.apache.org/ARQ/property#> ";
    /** 100 characters */
    private static final String TEXT = "(\"" + "ab-/ü".repeat(20) + "\" AS ?t)";

    private static final QueryWatch WATCH = new QueryWatch(Runtime.getRuntime().maxMemory());

    @BeforeAll
    static void install() {
        ARQ.init();
        Functions.restrict();
        CorrectOptimizer.install();
        QueryLimits.configure(new QueryLimits(1000, 50));
    }

    @AfterAll
    static void reset() {
        WATCH.close();
        QueryLimits.configure(new QueryLimits(16 << 20, 10_000));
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
            "afn:sprintf('%1001s', ?t)",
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
