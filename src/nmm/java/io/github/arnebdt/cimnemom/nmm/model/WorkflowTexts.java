package io.github.arnebdt.cimnemom.nmm.model;

import io.github.arnebdt.cimnemom.version.GraphChange;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.vocabulary.RDF;

/** The definitions of the workflows of a dataset by their names. Each one is one JSON text, thus a merge never mixes two versions. */
// [impl->dsn~workflow-definitions~3]
public record WorkflowTexts(Map<String, Text> texts) {

    /**
     * One definition.
     *
     * @param version a new identifier for each change. A workflow that somebody deletes and makes again thus gets a different one, also with
     *                an equal text. It is empty for a definition from before this function.
     */
    public record Text(String definition, String version) {

        public static Text of(String definition) {
            return new Text(definition, UUID.randomUUID().toString());
        }

        /** An approval applies only to this name, this text and this version. */
        // [impl->dsn~workflow-approval~1]
        public String hash(String name) {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(String.join("\0", name, version, definition).getBytes(StandardCharsets.UTF_8)));
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    public static final Node GRAPH = NodeFactory.createURI("cgmes:workflows");
    private static final String START = "cgmes:workflow:";
    private static final Node TYPE = WorkingData.property("Workflow");
    private static final Node DEFINITION = WorkingData.property("definition");
    private static final Node VERSION = WorkingData.property("definitionVersion");

    public static WorkflowTexts of(Graph graph) {
        var versions = values(graph, VERSION);
        var texts = new TreeMap<String, Text>();
        values(graph, DEFINITION).forEach((name, text) -> texts.put(name, new Text(text, versions.getOrDefault(name, ""))));
        return new WorkflowTexts(texts);
    }

    private static Map<String, String> values(Graph graph, Node property) {
        var values = new TreeMap<String, String>();
        graph.find(Node.ANY, property, Node.ANY).forEach(t -> {
            // Two branches can each change the same definition. Without a decision about the conflict, the sequence must at least not change.
            var text = t.getObject().isLiteral() ? t.getObject().getLiteralLexicalForm() : t.getObject().toString();
            values.merge(t.getSubject().toString().replaceFirst("^" + START, ""), text, (a, b) -> a.compareTo(b) < 0 ? a : b);
        });
        return values;
    }

    /**
     * "Undo" can bring back an old definition. This gives it a new version, thus its old approval does not apply again.
     *
     * @param revert the change that brings the old statements back
     */
    // [impl->dsn~workflow-approval~1]
    public static GraphChange withNewVersions(GraphChange revert) {
        var result = new GraphChange(new HashSet<>(revert.additions()), revert.deletions());
        result.additions().removeIf(triple -> triple.getPredicate().equals(VERSION));
        revert.additions().stream().filter(triple -> triple.getPredicate().equals(DEFINITION)).map(Triple::getSubject).distinct()
                .forEach(node -> result.additions().add(Triple.create(node, VERSION, NodeFactory.createLiteralString(UUID.randomUUID().toString()))));
        return result;
    }

    public Graph graph() {
        var graph = GraphFactory.createDefaultGraph();
        texts.forEach((name, text) -> {
            var node = NodeFactory.createURI(START + name);
            graph.add(node, RDF.type.asNode(), TYPE);
            graph.add(node, DEFINITION, NodeFactory.createLiteralString(text.definition()));
            if (!text.version().isEmpty()) {
                graph.add(node, VERSION, NodeFactory.createLiteralString(text.version()));
            }
        });
        return graph;
    }
}
