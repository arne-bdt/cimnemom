package io.github.arnebdt.cimnemom.version;

import de.soptim.opencgmes.cimxml.CimHeaderVocabulary;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Optional;
import java.util.Set;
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

    private static final Set<Node> DIFFERENT_IN_EACH_VERSION = Set.of(RDF.type.asNode(), CREATED, VERSION, SUPERSEDES);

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
    // [impl->dsn~model-header-update~2]
    static void update(DatasetState state, Changes changes, Instant time) {
        changes.graphs().forEach((name, change) -> updateGraph(state.graph(name), change, time));
    }

    private static void updateGraph(Graph graph, GraphChange change, Instant time) {
        var model = model(graph).orElse(null);
        boolean modelStays = model != null
                && change.deletions().stream().noneMatch(t -> isFullModel(t) && t.getSubject().equals(model));
        long newModels = change.additions().stream().filter(ModelHeaders::isFullModel).count();
        if (newModels + (modelStays ? 1 : 0) > 1) {
            throw new VersionException(Code.INVALID, "A graph can contain only one md:FullModel.");
        }
        if (!modelStays || change.isEmpty()) {
            return;
        }
        // The client possibly changed properties of the header. Move them to the new header.
        var newProperties = change.additions().stream().filter(t -> t.getSubject().equals(model)).toList();
        boolean newVersion = newProperties.stream().anyMatch(t -> t.getPredicate().equals(VERSION));
        var header = graph.find(model, Node.ANY, Node.ANY).toList();
        var properties = new ArrayList<>(newProperties);
        header.stream().filter(t -> !change.deletions().contains(t)).forEach(properties::add);
        newProperties.forEach(change.additions()::remove);
        header.forEach(change::delete);
        var next = NodeFactory.createURI("urn:uuid:" + Uuid7.create(time));
        for (var triple : properties) {
            var predicate = triple.getPredicate();
            if (!predicate.equals(SUPERSEDES) && !predicate.equals(CREATED)) {
                boolean count = predicate.equals(VERSION) && !newVersion;
                change.add(Triple.create(next, predicate, count ? nextVersion(triple.getObject()) : triple.getObject()));
            }
        }
        change.add(Triple.create(next, SUPERSEDES, model));
        change.add(Triple.create(next, CREATED, dateTime(time)));
    }

    /**
     * Give the same IRI to the models before and after a change. Properties that are different in each version
     * go away. Thus only the properties stay that a client changed.
     */
    static GraphChange rename(GraphChange change, Node before, Node after, Node name) {
        var result = new GraphChange();
        change.deletions().forEach(t -> rename(t, before, after, name).ifPresent(result.deletions()::add));
        change.additions().forEach(t -> rename(t, before, after, name).ifPresent(triple -> {
            if (!result.deletions().remove(triple)) {
                result.additions().add(triple);
            }
        }));
        return result;
    }

    private static Optional<Triple> rename(Triple triple, Node before, Node after, Node name) {
        if (name == null || !triple.getSubject().equals(before) && !triple.getSubject().equals(after)) {
            return Optional.of(triple);
        }
        return DIFFERENT_IN_EACH_VERSION.contains(triple.getPredicate()) ? Optional.empty()
                : Optional.of(Triple.create(name, triple.getPredicate(), triple.getObject()));
    }

    static boolean isFullModel(Triple triple) {
        return triple.getPredicate().equals(RDF.type.asNode())
                && triple.getObject().equals(CimHeaderVocabulary.TYPE_FULL_MODEL);
    }

    public static Node dateTime(Instant time) {
        return NodeFactory.createLiteralDT(time.truncatedTo(ChronoUnit.SECONDS).toString(), XSDDatatype.XSDdateTime);
    }

    private static Node nextVersion(Node version) {
        if (!version.isLiteral()) {
            return version;
        }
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
