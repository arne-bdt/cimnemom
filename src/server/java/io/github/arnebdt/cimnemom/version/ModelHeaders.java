package io.github.arnebdt.cimnemom.version;

import de.soptim.opencgmes.cimxml.CimHeaderVocabulary;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;

/** The header of a CIM model. A graph that contains a model part also contains the header of the model. */
public final class ModelHeaders {

    public static final Node CREATED = md("Model.created");
    public static final Node SCENARIO_TIME = md("Model.scenarioTime");
    public static final Node VERSION = md("Model.version");
    public static final Node DESCRIPTION = md("Model.description");
    public static final Node AUTHORITY = md("Model.modelingAuthoritySet");
    public static final Node PROFILE = CimHeaderVocabulary.PREDICATE_PROFILE;
    public static final Node SUPERSEDES = CimHeaderVocabulary.PREDICATE_SUPERSEDES;
    public static final Node DEPENDENT_ON = CimHeaderVocabulary.PREDICATE_DEPENDENT_ON;

    private ModelHeaders() {
    }

    private static Node md(String name) {
        return NodeFactory.createURI(CimHeaderVocabulary.NS_MD + name);
    }

    /** Find the IRI of the full model in a graph. */
    public static Optional<Node> model(Graph graph) {
        var models = graph.find(Node.ANY, RDF.type.asNode(), CimHeaderVocabulary.TYPE_FULL_MODEL);
        try {
            return models.hasNext() ? Optional.of(models.next().getSubject()) : Optional.empty();
        } finally {
            models.close();
        }
    }

    /**
     * Give a new model IRI to each model that the changes make different.
     *
     * <p>A model IRI identifies one version of a model. If a client changes only the content, the old IRI is wrong.
     */
    // [impl->dsn~model-header-update~1]
    static void update(DatasetState state, Changes changes, Instant time) {
        changes.graphs().forEach((name, change) -> {
            var graph = state.graph(name);
            var model = model(graph).orElse(null);
            boolean clientChangedHeader = model == null
                    || change.deletions().stream().anyMatch(t -> t.getSubject().equals(model))
                    || change.additions().stream().anyMatch(ModelHeaders::isFullModel);
            if (clientChangedHeader || change.isEmpty()) {
                return;
            }
            var next = NodeFactory.createURI("urn:uuid:" + Uuid7.create(time));
            graph.find(model, Node.ANY, Node.ANY).toList().forEach(triple -> {
                change.delete(triple);
                var predicate = triple.getPredicate();
                if (!predicate.equals(SUPERSEDES) && !predicate.equals(CREATED)) {
                    var object = predicate.equals(VERSION) ? nextVersion(triple.getObject()) : triple.getObject();
                    change.add(Triple.create(next, predicate, object));
                }
            });
            change.add(Triple.create(next, SUPERSEDES, model));
            change.add(Triple.create(next, CREATED, dateTime(time)));
        });
    }

    /** Remove the header from the changes. A merge makes its own header. */
    static void remove(DatasetState before, DatasetState after, Changes changes) {
        changes.graphs().forEach((name, change) -> {
            model(before.graph(name)).ifPresent(model -> removeSubject(change, model));
            model(after.graph(name)).ifPresent(model -> {
                if (model(before.graph(name)).isPresent()) {
                    removeSubject(change, model);
                }
            });
        });
    }

    private static void removeSubject(GraphChange change, Node subject) {
        change.additions().removeIf(t -> t.getSubject().equals(subject));
        change.deletions().removeIf(t -> t.getSubject().equals(subject));
    }

    private static boolean isFullModel(Triple triple) {
        return triple.getPredicate().equals(RDF.type.asNode())
                && triple.getObject().equals(CimHeaderVocabulary.TYPE_FULL_MODEL);
    }

    public static Node dateTime(Instant time) {
        return NodeFactory.createLiteralDT(time.truncatedTo(ChronoUnit.SECONDS).toString(), XSDDatatype.XSDdateTime);
    }

    private static Node nextVersion(Node version) {
        try {
            // Some rules require leading zeros, for example 001.
            var old = version.getLiteralLexicalForm();
            var next = String.format("%0" + Math.max(old.length(), 1) + "d", Long.parseLong(old) + 1);
            return NodeFactory.createLiteralDT(next, version.getLiteralDatatype());
        } catch (NumberFormatException e) {
            return version;
        }
    }
}
