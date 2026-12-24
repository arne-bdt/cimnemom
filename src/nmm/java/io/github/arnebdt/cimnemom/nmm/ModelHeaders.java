package io.github.arnebdt.cimnemom.nmm;

import de.soptim.opencgmes.cimxml.CimHeaderVocabulary;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException.Conflict;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

/** Keeps the headers of the models correct. The header of each part is in its own graph. */
final class ModelHeaders {

    static final Node CREATED = md("Model.created");
    static final Node SCENARIO_TIME = md("Model.scenarioTime");
    static final Node VERSION = md("Model.version");
    static final Node DESCRIPTION = md("Model.description");
    static final Node AUTHORITY = md("Model.modelingAuthoritySet");
    static final Node PROFILE = CimHeaderVocabulary.PREDICATE_PROFILE;
    static final Node SUPERSEDES = CimHeaderVocabulary.PREDICATE_SUPERSEDES;
    static final Node DEPENDENT_ON = CimHeaderVocabulary.PREDICATE_DEPENDENT_ON;

    private ModelHeaders() {
    }

    private static Node md(String name) {
        return NodeFactory.createURI(CimHeaderVocabulary.NS_MD + name);
    }

    /** Find the IRI of the full model in a header graph. */
    static Optional<Node> model(Graph header) {
        return HeaderForm.of(header).flatMap(form -> form.model(header));
    }

    /**
     * Give a new model IRI to each model that the changes make different.
     *
     * <p>A model IRI identifies one version of a model. If a client changes only the content, the old IRI is wrong.
     */
    // [impl->dsn~model-header-update~4]
    static void update(State state, Changes changes, Instant time) {
        var parts = new HashSet<Part>();
        changes.graphs().forEach((graph, change) -> {
            if (!change.isEmpty()) {
                Part.of(graph).ifPresent(parts::add);
            }
        });
        for (var part : parts) {
            update(state, part, changes, time);
            if (changes.in(part.header()).isEmpty()) {
                changes.graphs().remove(part.header());
            }
        }
    }

    private static void update(State state, Part part, Changes changes, Instant time) {
        var graph = state.graph(part.header());
        var change = changes.in(part.header());
        var model = model(graph).orElse(null);
        boolean modelStays = model != null
                && change.deletions().stream().noneMatch(t -> HeaderForm.isModel(t) && t.getSubject().equals(model));
        long newModels = change.additions().stream().filter(HeaderForm::isModel).count();
        if (newModels + (modelStays ? 1 : 0) > 1) {
            throw new VersionException(Code.INVALID, "A graph can contain only one md:FullModel or dcat:Dataset.");
        }
        if (!modelStays) {
            return;
        }
        var content = changes.graphs().getOrDefault(part.model(), new GraphChange());
        if (content.additions().isEmpty() && !content.deletions().isEmpty()
                && state.size(part.model()) == content.deletions().size()) {
            // The client deleted the content. A header without a model has no meaning.
            change.additions().clear();
            graph.find().forEach(change::delete);
            return;
        }
        var form = HeaderForm.of(graph).orElseThrow();
        // The client possibly changed properties of the header. Move them to the new header.
        var newProperties = change.additions().stream().filter(t -> t.getSubject().equals(model)).toList();
        boolean newVersion = newProperties.stream().anyMatch(t -> t.getPredicate().equals(form.version));
        var header = graph.find(model, Node.ANY, Node.ANY).toList();
        var properties = new ArrayList<>(newProperties);
        header.stream().filter(t -> !change.deletions().contains(t)).forEach(properties::add);
        newProperties.forEach(change.additions()::remove);
        header.forEach(change::delete);
        var identifier = Uuid7.create(time).toString();
        var next = NodeFactory.createURI("urn:uuid:" + identifier);
        for (var triple : properties) {
            var predicate = triple.getPredicate();
            if (form.isCalculated(predicate)) {
                continue;
            }
            var value = triple.getObject();
            if (predicate.equals(form.version) && !newVersion) {
                value = nextVersion(value);
            } else if (predicate.equals(HeaderForm.IDENTIFIER)) {
                value = NodeFactory.createLiteralString(identifier);
            }
            change.add(Triple.create(next, predicate, value));
        }
        change.add(Triple.create(next, form.previous, model));
        change.add(Triple.create(next, form.created, form.createdAt(time.truncatedTo(ChronoUnit.SECONDS).toString())));
    }

    /**
     * Merge the headers that both sides changed. The store kept the header of the branch and merged only the content.
     *
     * <p>Each side gave a new IRI to the model. Thus this method compares the properties and not the triples.
     *
     * @param changes the changes of the store. This method adds the new properties to the header of the branch.
     */
    // [impl->dsn~header-merge~2]
    static void merge(List<? extends State> bases, State ours, State theirs, Changes changes) {
        var conflicts = new ArrayList<Conflict>();
        for (var part : Part.all(theirs)) {
            if (!changes.graphs().containsKey(part.header()) && ours.contains(part.header())) {
                if (mergeForms(part, bases, ours, theirs, changes, conflicts)) {
                    continue;
                }
                merge(part, bases, ours, theirs, changes, conflicts);
                mergeOthers(part, bases, ours, theirs, changes, conflicts);
            }
        }
        for (var base : bases) {
            for (var part : Part.all(base)) {
                // One side deleted the part, and the other side changed it.
                boolean weHaveIt = ours.contains(part.header());
                boolean theyHaveIt = theirs.contains(part.header());
                var changed = weHaveIt ? ours : theirs;
                if (weHaveIt != theyHaveIt && !model(changed.graph(part.header())).equals(model(base.graph(part.header())))) {
                    conflicts.add(new Conflict(part.model().toString(), null, null));
                }
            }
        }
        if (!conflicts.isEmpty()) {
            throw new VersionException(Code.MERGE_CONFLICT, "The two versions changed the same model in different ways.",
                    conflicts.stream().distinct().toList());
        }
    }

    /**
     * Merge two headers with different forms. Their properties are different, thus one of the headers must be unchanged.
     *
     * @return false if the two headers have the same form
     */
    private static boolean mergeForms(Part part, List<? extends State> bases, State ours, State theirs, Changes changes,
                                      List<Conflict> conflicts) {
        var our = ours.graph(part.header());
        var their = theirs.graph(part.header());
        if (HeaderForm.of(our).equals(HeaderForm.of(their))) {
            return false;
        }
        if (bases.stream().allMatch(base -> model(base.graph(part.header())).equals(model(our)))) {
            var change = changes.in(part.header());
            our.find().forEach(change::delete);
            their.find().forEach(change::add);
        } else if (!bases.stream().allMatch(base -> model(base.graph(part.header())).equals(model(their)))) {
            conflicts.add(new Conflict(part.header().toString(), null, null));
        }
        return true;
    }

    private static void merge(Part part, List<? extends State> bases, State ours, State theirs, Changes changes,
                              List<Conflict> conflicts) {
        var our = properties(ours.graph(part.header()));
        var their = properties(theirs.graph(part.header()));
        var model = model(ours.graph(part.header())).orElse(null);
        if (model == null) {
            return;
        }
        var names = new HashSet<>(our.keySet());
        names.addAll(their.keySet());
        for (var name : names) {
            var ourValue = our.getOrDefault(name, Set.of());
            var theirValue = their.getOrDefault(name, Set.of());
            if (ourValue.equals(theirValue)) {
                continue;
            }
            var results = new HashSet<Set<Node>>();
            for (var base : bases) {
                var baseValue = properties(base.graph(part.header())).getOrDefault(name, Set.of());
                if (baseValue.equals(theirValue)) {
                    results.add(ourValue);
                } else if (baseValue.equals(ourValue)) {
                    results.add(theirValue);
                } else {
                    results.add(ourValue);
                    results.add(theirValue);
                }
            }
            if (results.size() > 1) {
                conflicts.add(new Conflict(part.header().toString(), model.toString(), name.toString()));
            } else if (results.contains(theirValue)) {
                var change = changes.in(part.header());
                ourValue.forEach(value -> change.delete(Triple.create(model, name, value)));
                theirValue.forEach(value -> change.add(Triple.create(model, name, value)));
            }
        }
    }

    /** Merge the statements of a header graph that do not describe the model. */
    private static void mergeOthers(Part part, List<? extends State> bases, State ours, State theirs, Changes changes,
                                    List<Conflict> conflicts) {
        var our = others(ours.graph(part.header()));
        var their = others(theirs.graph(part.header()));
        var results = new HashSet<Set<Triple>>();
        for (var state : bases) {
            var base = others(state.graph(part.header()));
            var result = new HashSet<>(our);
            base.stream().filter(t -> !their.contains(t)).forEach(result::remove);
            their.stream().filter(t -> !base.contains(t)).forEach(result::add);
            results.add(result);
        }
        if (results.size() > 1) {
            conflicts.add(new Conflict(part.header().toString(), null, null));
            return;
        }
        var result = results.iterator().next();
        if (!result.equals(our)) {
            var change = changes.in(part.header());
            our.stream().filter(t -> !result.contains(t)).forEach(change::delete);
            result.stream().filter(t -> !our.contains(t)).forEach(change::add);
        }
    }

    private static Set<Triple> others(Graph header) {
        var model = model(header).orElse(null);
        return header.find().filterDrop(t -> t.getSubject().equals(model)).toSet();
    }

    /** The properties of a header that a person can change. */
    private static Map<Node, Set<Node>> properties(Graph header) {
        var properties = new HashMap<Node, Set<Node>>();
        HeaderForm.of(header).ifPresent(form -> header.find(form.model(header).orElseThrow(), Node.ANY, Node.ANY)
                .filterDrop(t -> form.isDifferentInEachVersion(t.getPredicate()) || HeaderForm.isModel(t))
                .forEach(t -> properties.computeIfAbsent(t.getPredicate(), p -> new HashSet<>()).add(t.getObject())));
        return properties;
    }

    private static Node nextVersion(Node version) {
        if (!version.isLiteral()) {
            return version;
        }
        try {
            // Some rules require leading zeros, for example 001. A dataset can have a version such as 1.0.0.
            var text = version.getLiteralLexicalForm();
            var start = text.matches("(\\d+[.])+\\d+") ? text.substring(0, text.lastIndexOf('.') + 1) : "";
            var old = text.substring(start.length());
            var next = String.format("%0" + Math.max(old.length(), 1) + "d", Long.parseLong(old) + 1);
            return NodeFactory.createLiteralDT(start + next, version.getLiteralDatatype());
        } catch (NumberFormatException e) {
            return version;
        }
    }
}
