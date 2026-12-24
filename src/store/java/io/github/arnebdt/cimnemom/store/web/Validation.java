package io.github.arnebdt.cimnemom.store.web;

import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.store.VersionStore;
import io.github.arnebdt.cimnemom.store.query.UnionGraphs;
import io.github.arnebdt.cimnemom.version.Changes;
import java.time.Duration;
import java.util.List;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.shacl.ShaclException;
import org.apache.jena.shacl.ShaclValidator;
import org.apache.jena.shacl.ValidationReport;
import org.apache.jena.shacl.validation.ReportEntry;
import org.apache.jena.shacl.validation.Severity;
import org.apache.jena.shacl.vocabulary.SHACL;
import org.apache.jena.sparql.core.Quad;

/** Validates graphs with SHACL. */
final class Validation {

    private static final Node TRUE = NodeFactory.createLiteralByValue(true);
    private static final int MAX_RESULTS = 100;

    /** One violation, in the error message of a change. */
    record Violation(String object, String path, String shape, String message) {
        static Violation of(ReportEntry entry) {
            return new Violation(text(entry.focusNode()), entry.resultPath() == null ? null : entry.resultPath().toString(),
                    text(entry.source()), entry.message());
        }

        private static String text(Node node) {
            return node == null ? null : node.toString();
        }
    }

    /** The change would make data that violates the shapes. */
    static final class ViolationException extends RuntimeException {
        private final transient List<Violation> violations;
        private final int count;

        ViolationException(List<ReportEntry> entries) {
            super("The change has no effect, because the data violates the shapes. The number of violations is " + entries.size() + ".");
            count = entries.size();
            violations = entries.stream().limit(MAX_RESULTS).map(Violation::of).toList();
        }

        List<Violation> violations() {
            return violations;
        }

        int count() {
            return count;
        }
    }

    private Validation() {
    }

    /**
     * Validate a graph.
     *
     * @param disabled the IRIs of the shapes that the validator must ignore
     */
    static ValidationReport validate(Graph rules, List<String> disabled, Graph data, Duration limit) {
        try {
            var shapes = ShaclValidator.get().parse(disabled == null || disabled.isEmpty() ? rules : disable(rules, disabled));
            // Without shapes, each dataset conforms. This is not the answer that the client expects.
            if (shapes.isEmpty()) {
                throw new VersionException(Code.INVALID, "There are no shapes. Send them in the request, or use the parameter shapes.");
            }
            return ShaclValidator.get().validate(shapes, new TimeLimitedGraph(data, limit));
        } catch (ShaclException e) {
            throw new VersionException(Code.INVALID, "The shapes are not correct: " + e.getMessage());
        }
    }

    // [impl->dsn~disabled-shapes~1]
    private static Graph disable(Graph rules, List<String> disabled) {
        var result = GraphMemFactory.createDefaultGraphSameTerm();
        rules.find().forEach(result::add);
        for (var iri : disabled) {
            var shape = NodeFactory.createURI(iri);
            // An incorrect name must not have the result that the rule stays active without a message.
            if (!rules.contains(shape, Node.ANY, Node.ANY)) {
                throw new VersionException(Code.INVALID, "There is no shape " + iri);
            }
            result.remove(shape, SHACL.deactivated, Node.ANY);
            result.add(Triple.create(shape, SHACL.deactivated, TRUE));
        }
        return result;
    }

    /** Stop the change if the new state has violations. Warnings and information have no effect. */
    // [impl->dsn~import-validation~2]
    static void requireNoViolation(DatasetState state, Changes changes, String shapes, List<String> graphs, List<String> disabled,
                                   UnionGraphs unions, Duration limit) {
        var next = state.with(changes);
        var violations = validate(named(next, List.of(shapes), unions), disabled, named(next, graphs, unions), limit).getEntries().stream()
                .filter(entry -> entry.severity().equals(Severity.Violation)).toList();
        if (!violations.isEmpty()) {
            throw new ViolationException(List.copyOf(violations));
        }
    }

    /** The triples of the graphs together. The word "default" selects the default graph. */
    static Graph named(DatasetState state, List<String> names, UnionGraphs unions) {
        if (names == null || names.isEmpty()) {
            // An empty default graph would conform to all shapes.
            throw new VersionException(Code.INVALID, "Select the graphs for the validation with the parameter graph.");
        }
        return state.union(names.stream().distinct().flatMap(name -> {
            var graph = name.equals("default") ? Quad.defaultGraphIRI : VersionStore.graphName(name);
            var parts = unions.parts(state, graph);
            if (parts.isEmpty() || !state.contains(parts.getFirst())) {
                throw new VersionException(Code.NOT_FOUND, "There is no graph " + graph);
            }
            return parts.stream();
        }).distinct().toList());
    }
}
