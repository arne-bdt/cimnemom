package io.github.arnebdt.cimnemom.nmm.validation;

import io.github.arnebdt.cimnemom.nmm.model.ProfileCatalog;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Level;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.RuleSet;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Severity;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Rule;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.vocabulary.RDF;

/** Reads, compares and stores the results of a validation. */
public final class ValidationResults {

    /** The set of shapes that gave a result. */
    static final Node SHAPES = WorkingData.property("shapes");

    private static final Node OWN_SEVERITY = WorkingData.property("ownSeverity");

    private ValidationResults() {
    }

    private static Node sh(String name) {
        return NodeFactory.createURI("http://www.w3.org/ns/shacl#" + name);
    }

    /** All results of a report. */
    static List<Node> nodes(Graph results) {
        return results.find(Node.ANY, RDF.type.asNode(), sh("ValidationResult")).mapWith(t -> t.getSubject()).toList();
    }

    /** The results that the rule set selects, after its own severities. */
    private static Stream<Node> selected(Graph results, RuleSet rule) {
        var levels = rule.levels();
        return nodes(results).stream().filter(node -> level(results, node, levels).isAtLeast(rule.severity()));
    }

    /** The results that can stop an action. Two results are equal if they tell the same about the same object. */
    static Set<List<String>> blocking(Graph results, RuleSet rule) {
        var found = new HashSet<List<String>>();
        selected(results, rule).forEach(node -> found.add(key(results, node)));
        return found;
    }

    /** The severity in the rule set. A rule without an IRI has only a published severity, because its blank node is different in each report. */
    // [impl->dsn~own-severities~1]
    private static Level level(Graph results, Node node, Map<String, Level> levels) {
        var shape = one(results, node, "sourceShape");
        var published = Level.of(severity(results, node));
        return shape == null ? published : levels.getOrDefault(shape.toString(), published);
    }

    /** The rules with results, by the set of shapes and the IRI. The method Report.judge adds the own severities. */
    static List<Rule> rules(Graph results) {
        var counts = new HashMap<Rule, Integer>();
        for (var node : nodes(results)) {
            var set = WorkingData.value(results, node, SHAPES);
            var shape = one(results, node, "sourceShape");
            var published = severity(results, node);
            counts.merge(new Rule(set == null ? null : set.replaceFirst("^" + ProfileCatalog.SHAPES, ""), shape == null ? null : shape.toString(), published, Level.of(published), 0),
                    1, Integer::sum);
        }
        return counts.entrySet().stream().map(entry -> new Rule(entry.getKey().shapes(), entry.getKey().shape(), entry.getKey().published(), entry.getKey().severity(), entry.getValue()))
                .sorted(Comparator.comparing((Rule rule) -> String.valueOf(rule.shapes())).thenComparing(rule -> String.valueOf(rule.shape())).thenComparing(Rule::published)).toList();
    }

    /** One statement with the own severity of each rule whose own severity is different, as N-Triples. */
    // [impl->dsn~validation-interface~2]
    static String own(List<Rule> rules) {
        return rules.stream().filter(rule -> rule.shape() != null && rule.severity() != Level.of(rule.published())).map(rule -> {
            var name = rule.severity().name().charAt(0) + rule.severity().name().substring(1).toLowerCase(Locale.ROOT);
            return "<" + rule.shape() + "> <" + OWN_SEVERITY.getURI() + "> <" + (rule.severity() == Level.OFF ? WorkingData.property(name) : sh(name)).getURI() + "> .\n";
        }).distinct().collect(Collectors.joining());
    }

    /**
     * One result for a person.
     *
     * @param key   a number that is equal for two results that tell the same about the same object
     * @param value the incorrect value, or null
     */
    public record Result(long key, Node object, Node path, Node value, String message) {
    }

    /** The results that the severity of the rule set selects. */
    static List<Result> list(Graph results, RuleSet rule) {
        return selected(results, rule)
                .map(node -> new Result(hash(key(results, node)), one(results, node, "focusNode"), one(results, node, "resultPath"), one(results, node, "value"),
                        WorkingData.value(results, node, sh("resultMessage")))).toList();
    }

    private static Node one(Graph results, Node node, String property) {
        return results.find(node, sh(property), Node.ANY).mapWith(t -> t.getObject()).filterDrop(Node::isBlank).nextOptional().orElse(null);
    }

    private static long hash(List<String> key) {
        try {
            return ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(key.toString().getBytes(StandardCharsets.UTF_8))).getLong();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> key(Graph results, Node node) {
        var key = new ArrayList<String>();
        for (var property : List.of(sh("focusNode"), sh("resultPath"), sh("value"), sh("sourceShape"), sh("resultMessage"), SHAPES)) {
            key.add(results.find(node, property, Node.ANY).mapWith(t -> t.getObject().isBlank() ? "" : t.getObject().toString()).toList().stream().sorted().toList().toString());
        }
        return key;
    }

    /** The published severity. */
    private static Severity severity(Graph results, Node node) {
        var value = WorkingData.value(results, node, sh("resultSeverity"));
        return value == null || value.endsWith("Violation") ? Severity.VIOLATION : value.endsWith("Warning") ? Severity.WARNING : Severity.INFO;
    }

    /** Compress the results for the database. */
    static byte[] write(Graph graph) {
        var out = new ByteArrayOutputStream();
        try (var zip = new GZIPOutputStream(out)) {
            RDFWriter.source(graph).lang(Lang.NTRIPLES).output(zip);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    static Graph read(byte[] bytes) {
        var graph = GraphMemFactory.createDefaultGraph();
        if (bytes.length > 0) {
            RDFParser.source(new ByteArrayInputStream(text(bytes))).lang(Lang.NTRIPLES).parse(graph);
        }
        return graph;
    }

    /** The results as N-Triples. */
    static byte[] text(byte[] bytes) {
        if (bytes.length == 0) {
            return bytes;
        }
        try (var in = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
