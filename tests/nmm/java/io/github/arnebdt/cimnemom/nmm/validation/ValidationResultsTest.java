package io.github.arnebdt.cimnemom.nmm.validation;

import io.github.arnebdt.cimnemom.nmm.model.RuleSets.RuleSet;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Severity;
import java.util.List;
import org.apache.jena.graph.Graph;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Which results stop an action, and which ones a comparison of two reports finds again. */
// [utest->dsn~validation-gate~2]
class ValidationResultsTest {

    private static Graph results(String turtle) {
        return RDFParser.fromString("PREFIX sh: <http://www.w3.org/ns/shacl#> PREFIX : <urn:x:> " + turtle, Lang.TURTLE).toGraph();
    }

    private static RuleSet rule(Severity severity) {
        return new RuleSet("a", null, true, null, null, null, null, null, null, null, null, null, null, null, severity);
    }

    @Test
    void theSeverityOfTheRuleSetSelectsTheResults() {
        var results = results(":1 a sh:ValidationResult ; sh:focusNode :a . :2 a sh:ValidationResult ; sh:focusNode :b ; sh:resultSeverity sh:Violation . "
                + ":3 a sh:ValidationResult ; sh:focusNode :c ; sh:resultSeverity sh:Warning . :4 a sh:ValidationResult ; sh:focusNode :d ; sh:resultSeverity sh:Info .");
        // A result without a severity is a violation.
        assertThat(ValidationResults.list(results, rule(Severity.VIOLATION))).extracting(item -> item.object().getURI()).containsExactlyInAnyOrder("urn:x:a", "urn:x:b");
        assertThat(ValidationResults.blocking(results, rule(Severity.WARNING))).hasSize(3);
        assertThat(ValidationResults.blocking(results, rule(Severity.INFO))).hasSize(4);
    }

    @Test
    void theSameResultOfTwoValidationsIsEqual() {
        var text = "[] a sh:ValidationResult ; sh:focusNode :a ; sh:resultPath :p ; sh:value %s ; sh:resultMessage '%s' .";
        // The names of blank nodes are different in each report.
        var first = ValidationResults.read(ValidationResults.write(results(text.formatted("[]", "x"))));
        var second = ValidationResults.read(ValidationResults.write(results(text.formatted("[]", "x"))));
        var rule = rule(Severity.VIOLATION);
        assertThat(ValidationResults.blocking(first, rule)).isEqualTo(ValidationResults.blocking(second, rule));
        assertThat(ValidationResults.list(first, rule)).singleElement().satisfies(item -> {
            assertThat(item.key()).isEqualTo(ValidationResults.list(second, rule).getFirst().key());
            assertThat(item.value()).isNull();
            assertThat(item.message()).isEqualTo("x");
        });
        for (var other : List.of(text.formatted("1", "x"), text.formatted("[]", "y"))) {
            assertThat(ValidationResults.blocking(results(other), rule)).isNotEqualTo(ValidationResults.blocking(first, rule));
        }
        // A failed validation has no results.
        assertThat(ValidationResults.read(new byte[0]).isEmpty()).isTrue();
        assertThat(ValidationResults.text(new byte[0])).isEmpty();
    }
}
