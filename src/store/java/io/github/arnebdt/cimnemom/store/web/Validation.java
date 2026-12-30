package io.github.arnebdt.cimnemom.store.web;

import io.github.arnebdt.cimnemom.store.query.QueryWatch;
import io.github.arnebdt.cimnemom.store.query.WatchedGraph;
import io.github.arnebdt.cimnemom.text.SparqlTexts;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.store.VersionStore;
import io.github.arnebdt.cimnemom.store.query.View;
import io.github.arnebdt.cimnemom.version.Changes;
import java.util.List;
import java.util.Objects;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.shacl.ShaclException;
import org.apache.jena.shacl.ShaclValidator;
import org.apache.jena.shacl.Shapes;
import org.apache.jena.shacl.ValidationReport;
import org.apache.jena.shacl.engine.ValidationContext;
import org.apache.jena.shacl.lib.ShLib;
import org.apache.jena.shacl.validation.ReportEntry;
import org.apache.jena.shacl.validation.Severity;
import org.apache.jena.shacl.validation.VLib;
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
    static ValidationReport validate(Graph rules, List<String> disabled, Graph data) {
        try {
            examineQueries(rules);
            var shapes = ShaclValidator.get().parse(disabled == null || disabled.isEmpty() ? rules : disable(rules, disabled));
            // Without shapes, each dataset conforms. This is not the answer that the client expects.
            if (shapes.isEmpty()) {
                throw new VersionException(Code.INVALID, "There are no shapes. Send them in the request, or use the parameter shapes.");
            }
            ShapePatterns.limit(shapes);
            return validate(shapes, new WatchedGraph(data));
        } catch (ShaclException e) {
            throw new VersionException(Code.INVALID, "The shapes are not correct: " + e.getMessage());
        }
    }

    /** Jena reads the queries in the shapes without the limit for their names. */
    // [impl->dsn~name-growth~1]
    private static void examineQueries(Graph rules) {
        for (var kind : List.of(SHACL.select, SHACL.ask)) {
            rules.find(Node.ANY, kind, Node.ANY).filterKeep(query -> query.getObject().isLiteral()).forEachRemaining(query ->
                    SparqlTexts.examine(Objects.toString(ShLib.prefixes(rules, query.getSubject()), "") + "\n" + query.getObject().getLiteralLexicalForm()));
        }
    }

    /** The same steps as in Jena, but Jena tells the watch about each step. Some steps repeat many times without a read access to the data. */
    // [impl->dsn~shacl-time-limit~2]
    private static ValidationReport validate(Shapes shapes, Graph data) {
        var work = QueryWatch.work();
        work.hides();
        var context = ValidationContext.create(shapes, data, event -> work.check());
        for (var shape : shapes.getTargetShapes()) {
            for (var node : VLib.focusNodes(data, shape)) {
                VLib.validateShape(context, data, shape, node);
            }
        }
        return context.generateReport();
    }

    // [impl->dsn~disabled-shapes~2]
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
    // [impl->dsn~import-validation~3]
    static void requireNoViolation(DatasetState state, Changes changes, String shapes, List<String> graphs, List<String> disabled,
                                   View view) {
        var next = state.with(changes);
        var violations = validate(named(next, List.of(shapes), view), disabled, named(next, graphs, view)).getEntries().stream()
                .filter(entry -> entry.severity().equals(Severity.Violation)).toList();
        if (!violations.isEmpty()) {
            throw new ViolationException(List.copyOf(violations));
        }
    }

    /** The triples of the graphs together. The word "default" selects the default graph. */
    static Graph named(DatasetState state, List<String> names, View view) {
        if (names == null || names.isEmpty()) {
            // An empty default graph would conform to all shapes.
            throw new VersionException(Code.INVALID, "Select the graphs for the validation with the parameter graph.");
        }
        return View.union(names.stream().distinct().flatMap(name -> {
            var graph = name.equals("default") ? Quad.defaultGraphIRI : VersionStore.graphName(name);
            var parts = view.graphs(state, graph);
            if (parts.stream().allMatch(Graph::isEmpty)) {
                throw new VersionException(Code.NOT_FOUND, "There is no graph " + graph);
            }
            return parts.stream();
        }).toList());
    }
}
