package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.triplestore.api.PropertyBag;
import com.powsybl.triplestore.api.PropertyBags;
import java.util.List;
import org.apache.jena.graph.Graph;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** A row that is not correct gives an incorrect power flow, and nobody sees it. Thus the class must refuse each query that it does not understand. */
// [utest->dsn~powsybl-updates~5]
class ChangedRowsTest {

    private static final String POWER = "SELECT ?load ?p ?name { ?load <urn:p> ?p ; <urn:name> ?name }";

    private static Graph graph(String turtle) {
        return RDFParser.fromString(turtle, Lang.TURTLE).toGraph();
    }

    /** @param stays the statements that did not change */
    private static ChangedRows change(String before, String after, String stays) {
        return ChangedRows.of(graph(before).find().toList(), graph(after).find().toList(), graph(after + " " + stays));
    }

    private static final ChangedRows ONE = change("<urn:a> <urn:p> 1 .", "<urn:a> <urn:p> 2 .", "<urn:b> <urn:p> 5 .");

    private static PropertyBags rows(String... values) {
        var rows = new PropertyBags();
        for (var text : values) {
            var parts = text.split(" ");
            var row = new PropertyBag(List.of("load", "p", "name"), true, true);
            row.put("load", parts[0]);
            row.put("name", "n");
            if (parts.length > 1) {
                row.put("p", parts[1]);
            }
            rows.add(row);
        }
        return rows;
    }

    private static List<String> powers(ChangedRows changes, String query, PropertyBags rows) {
        return changes.apply(query, rows, (name, node) -> node.isLiteral() ? node.getLiteralLexicalForm() : node.toString()).map(all -> all.stream().map(row -> row.get("p")).toList()).orElse(null);
    }

    @Test
    void aRowGetsTheNewValueOfItsObject() {
        var rows = rows("urn:a 1", "urn:b 5");
        assertThat(powers(ONE, POWER, rows)).containsExactly("2", "5");
        // The network of the earlier commit still uses its rows.
        assertThat(rows.getFirst().get("p")).isEqualTo("1");
        var other = "SELECT ?load ?name { ?load <urn:name> ?name }";
        assertThat(ONE.apply(other, rows, (name, node) -> "")).containsSame(rows);
        assertThat(ONE.contain("urn:p")).isTrue();
        assertThat(ONE.contain("urn:name")).isFalse();
    }

    @Test
    void theServiceAnswersAgainIfTheQueryUsesTheValue() {
        for (var query : List.of("SELECT ?load ?p { ?load <urn:p> ?p FILTER(?p > 1) }", "SELECT ?load { ?load <urn:p> ?p }", "SELECT ?p { ?load <urn:p> ?p }",
                "SELECT ?load { ?load <urn:p> 1 }", "SELECT ?load ?p { ?load ?any ?p }", "SELECT ?load ?p { ?load <urn:x>/<urn:p> ?p }", "SELECT ?load ?p { ?load <urn:p> ?p } LIMIT 1",
                "SELECT ?load (SUM(?p) AS ?sum) { ?load <urn:p> ?p } GROUP BY ?load", "SELECT ?load ?p { ?load <urn:p> ?p } ORDER BY ?p", "ASK { ?load <urn:p> ?p }",
                "SELECT ?load ?p ?name { ?load <urn:name> ?name { SELECT ?load ?p { ?load <urn:p> ?p } } }", "SELECT ?load ?p { ?load <urn:p> ?p . ?other <urn:q> ?p }",
                "SELECT ?load ?name { ?load <urn:name> ?name FILTER EXISTS { ?load <urn:p> 1 } }", "SELECT ?load ?name { ?load <urn:name> ?name FILTER(NOT EXISTS { ?load <urn:p> ?p }) }",
                "SELECT ?load ?name { ?load <urn:name> ?name MINUS { ?load <urn:p> 1 } }")) {
            assertThat(powers(ONE, query, rows("urn:a 1"))).as(query).isNull();
        }
        assertThat(powers(ONE, "SELECT * { ?load <urn:p> ?p }", rows("urn:a 1"))).containsExactly("2");
    }

    @Test
    void anObjectNeedsOneOldAndOneNewValue() {
        var rows = rows("urn:a 1", "urn:b 5");
        // The value is new, it disappeared, or there is more than one of them.
        for (var changes : List.of(change("", "<urn:a> <urn:p> 2 .", ""), change("<urn:a> <urn:p> 1 .", "", ""), change("<urn:a> <urn:p> 1 , 3 .", "<urn:a> <urn:p> 2 .", ""),
                change("<urn:a> <urn:p> 1 .", "<urn:a> <urn:p> 2 , 3 .", ""), change("<urn:a> <urn:p> 1 .", "<urn:a> <urn:p> 2 .", "<urn:a> <urn:p> 4 ."))) {
            assertThat(powers(changes, POWER, rows)).isNull();
        }
        // An optional part of the query had no result for the object.
        assertThat(powers(ONE, "SELECT ?load ?p { ?load <urn:name> ?name OPTIONAL { ?load <urn:p> ?p } }", rows("urn:a", "urn:b 5"))).isNull();
        assertThat(change("<urn:a> <urn:p> 1 .", "", "").loseValuesExcept("urn:p")).isFalse();
        assertThat(change("<urn:a> <urn:p> 1 .", "", "").loseValuesExcept("urn:q")).isTrue();
        assertThat(ONE.loseValuesExcept("urn:q")).isFalse();
    }
}
