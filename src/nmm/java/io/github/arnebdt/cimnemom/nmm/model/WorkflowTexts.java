package io.github.arnebdt.cimnemom.nmm.model;

import java.util.Map;
import java.util.TreeMap;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.vocabulary.RDF;

/** The definitions of the workflows of a dataset by their names. Each one is one JSON text, thus a merge never mixes two versions. */
// [impl->dsn~workflow-definitions~1]
public record WorkflowTexts(Map<String, String> texts) {

    public static final Node GRAPH = NodeFactory.createURI("cgmes:workflows");
    private static final String START = "cgmes:workflow:";
    private static final Node TYPE = WorkingData.property("Workflow");
    private static final Node DEFINITION = WorkingData.property("definition");

    public static WorkflowTexts of(Graph graph) {
        var texts = new TreeMap<String, String>();
        graph.find(Node.ANY, DEFINITION, Node.ANY).forEach(t -> {
            // Two branches can each change the same definition. Without a decision about the conflict, the sequence must at least not change.
            var text = t.getObject().isLiteral() ? t.getObject().getLiteralLexicalForm() : t.getObject().toString();
            texts.merge(t.getSubject().toString().replaceFirst("^" + START, ""), text, (a, b) -> a.compareTo(b) < 0 ? a : b);
        });
        return new WorkflowTexts(texts);
    }

    public Graph graph() {
        var graph = GraphFactory.createDefaultGraph();
        texts.forEach((name, text) -> {
            var node = NodeFactory.createURI(START + name);
            graph.add(node, RDF.type.asNode(), TYPE);
            graph.add(node, DEFINITION, NodeFactory.createLiteralString(text));
        });
        return graph;
    }
}
