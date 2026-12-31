package io.github.arnebdt.cimnemom.store.query;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.ARQConstants;
import org.apache.jena.sparql.algebra.optimize.Optimize;
import org.apache.jena.sparql.algebra.optimize.RewriteFactory;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.exec.QueryExec;
import org.apache.jena.sparql.modify.request.UpdateWithUsing;
import org.apache.jena.sparql.syntax.syntaxtransform.UpdateTransformOps;
import org.apache.jena.update.UpdateFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Shows that Jena still has the errors for which this module has a workaround. If a test fails after an update of Jena, Jena corrected the error, and
 * somebody can remove the workaround. The table in docs/jena-workarounds.md tells how.
 */
class JenaErrorsTest {

    private static final DatasetGraph DATA = RDFParser.fromString("""
            PREFIX : <http://example.org/>
            :s1 a :T ; :v :o1 . :s2 a :T .
            :a1 a :A ; :k :o1 . :a2 a :A ; :k :o2 .
            """, Lang.TURTLE).toDatasetGraph();

    /** @param correct the number of rows of the specification */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            filter-join        | 2 | SELECT * { ?s a :T OPTIONAL { ?s :v ?v } OPTIONAL { ?a :k ?x FILTER(?a = ?v) } OPTIONAL { ?b :k ?y FILTER(?b = ?v) } }
            filter-constant    | 2 | SELECT * { ?s a :A { ?c :v ?x } UNION { ?s :k ?y } FILTER(?c = :s1) }
            filter-or          | 1 | 'SELECT * { ?s :v ?o FILTER(?s = :s1 || ?o = :o1) }'
            exists-values      | 1 | SELECT * { ?s :v ?o FILTER EXISTS { ?s a :T { ?a :k ?x FILTER(?x = ?o && ?a != ?s) } } }
            inner-query-filter | 2 | SELECT * { ?s :v ?o { SELECT ?s ?o { ?s a :T OPTIONAL { ?s :k ?o } } } ?a a :A FILTER(BOUND(?o)) }
            index-join         | 1 | SELECT * { ?s :v ?o { ?a a :A OPTIONAL { ?a :k ?o } ?b :k ?o } }
            """)
    void theOptimizerOfJenaStillGivesAnIncorrectResult(String workaround, int correct, String query) {
        CorrectOptimizer.install();
        assertThat(rows(query, Optimize.getFactory())).isEqualTo(correct);
        assertThat(rows(query, Optimize.stdOptimizationFactory)).as(isCorrected(workaround)).isNotEqualTo(correct);
    }

    private static int rows(String query, RewriteFactory optimizer) {
        int rows = 0;
        try (var execution = QueryExec.dataset(DATA).query("PREFIX : <http://example.org/> " + query).set(ARQConstants.sysOptimizerFactory, optimizer).build()) {
            for (var results = execution.select(); results.hasNext(); results.next()) {
                rows++;
            }
        }
        return rows;
    }

    @Test
    void aTransformationStillLosesTheGraphsOfAnUpdate() {
        var update = UpdateFactory.create("WITH <urn:ex:g> DELETE { ?s ?p ?o } USING <urn:ex:h> WHERE { ?s ?p ?o }");
        var result = (UpdateWithUsing) UpdateTransformOps.transform(update, Map.of(Var.alloc("o"), NodeFactory.createURI("urn:ex:o"))).getOperations().getFirst();
        assertThat(result.getWithIRI() != null && !result.getUsing().isEmpty()).as(isCorrected("update-graphs")).isFalse();
    }

    private static String isCorrected(String workaround) {
        return "Jena corrected the error. Remove the workaround \"" + workaround + "\", as docs/jena-workarounds.md describes it";
    }
}
