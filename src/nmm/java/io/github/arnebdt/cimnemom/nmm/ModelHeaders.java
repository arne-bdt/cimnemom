package io.github.arnebdt.cimnemom.nmm;

import de.soptim.opencgmes.cimxml.CimHeaderVocabulary;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException.Conflict;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/** Keeps the {@link WorkingData information} about the working data correct after changes and merges. */
final class ModelHeaders {

    static final Node PROFILE = CimHeaderVocabulary.PREDICATE_PROFILE;
    static final Node AUTHORITY = HeaderForm.FULL_MODEL.identity;

    private ModelHeaders() {
    }

    /** Find the IRI of the full model in a header graph. */
    static Optional<Node> model(Graph header) {
        return HeaderForm.of(header).flatMap(form -> form.model(header));
    }

    /**
     * Give a new revision to all working data that the changes make different.
     *
     * @param commit    the identifier of the commit that will contain the changes
     * @param unchanged working data that comes from a different commit without a change. It keeps its revision.
     */
    // [impl->dsn~revision-update~1]
    static void update(State state, Changes changes, UUID commit, Collection<Part> unchanged) {
        var parts = new HashSet<Part>();
        changes.graphs().forEach((graph, change) -> {
            if (!change.isEmpty()) {
                if (Part.isContextName(graph.toString())) {
                    throw new VersionException(Code.INVALID, "The context contains no data for the graph " + graph + ". Import a model first.");
                }
                Part.of(graph).ifPresent(parts::add);
            }
        });
        for (var part : parts) {
            if (!unchanged.contains(part)) {
                update(state, part, parts, changes, commit);
            }
        }
    }

    private static void update(State state, Part part, Set<Part> changed, Changes changes, UUID commit) {
        if (size(state, part.model(), changes) == 0) {
            // The client deleted the content. The information without the data has no meaning.
            changes.graphs().putAll(Changes.replace(state, part.info(), GraphMemFactory.empty()).graphs());
            return;
        }
        var subject = part.model();
        var next = GraphMemFactory.createDefaultGraphSameTerm();
        after(state, part.info(), changes).forEach(next::add);
        if (HeaderForm.of(next, subject).isEmpty()) {
            throw new VersionException(Code.INVALID, "The graph " + part.info() + " does not describe the data in " + subject
                    + ". Import a model, or add a description with the class md:FullModel or dcat:Dataset.");
        }
        var info = GraphMemFactory.createDefaultGraphSameTerm();
        // The received header is not correct for the changed data.
        WorkingData.describe(next, subject).find().filterDrop(t -> t.getPredicate().equals(WorkingData.REVISION) || t.getPredicate().equals(WorkingData.USES))
                .forEach(info::add);
        info.add(subject, WorkingData.REVISION, WorkingData.commit(commit));
        next.find(subject, WorkingData.USES, Node.ANY).mapWith(t -> WorkingData.Link.of(t.getObject())).toList().forEach(link -> {
            var target = link.part();
            var revision = changed.contains(target) && size(state, target.model(), changes) > 0 ? Optional.of(commit)
                    : WorkingData.in(state, target).map(WorkingData::revision);
            if (revision.isEmpty() && link.revision() == null) {
                throw new VersionException(Code.NOT_FOUND, "There is no working data " + link.graph() + " for the link from " + subject);
            }
            info.add(subject, WorkingData.USES, new WorkingData.Link(link.graph(), revision.orElse(link.revision())).node());
        });
        changes.graphs().putAll(Changes.replace(state, part.info(), info).graphs());
    }

    private static long size(State state, Node graph, Changes changes) {
        var change = changes.graphs().get(graph);
        return state.size(graph) + (change == null ? 0 : change.additions().size() - change.deletions().size());
    }

    private static List<Triple> after(State state, Node graph, Changes changes) {
        var change = changes.graphs().get(graph);
        var triples = new ArrayList<Triple>();
        state.graph(graph).find().filterDrop(t -> change != null && change.deletions().contains(t)).forEach(triples::add);
        if (change != null) {
            triples.addAll(change.additions());
        }
        return triples;
    }

    /**
     * Merge the information that both sides changed. The store kept the information of the branch and merged only the content.
     *
     * @param changes the changes of the store. This method adds the merged information.
     * @return the working data that comes from the other side without a change
     */
    // [impl->dsn~info-merge~1]
    static Set<Part> merge(List<? extends State> bases, State ours, State theirs, Changes changes) {
        var unchanged = new HashSet<Part>();
        var conflicts = new ArrayList<Conflict>();
        for (var part : parts(theirs)) {
            if (changes.graphs().containsKey(part.info())) {
                unchanged.add(part);
            } else if (ours.contains(part.info())) {
                merge(part, bases, ours, theirs, changes, conflicts);
            }
        }
        for (var base : bases) {
            for (var part : parts(base)) {
                // One side deleted the data, and the other side changed it.
                boolean weHaveIt = ours.contains(part.info());
                boolean theyHaveIt = theirs.contains(part.info());
                if (weHaveIt != theyHaveIt && !revision(weHaveIt ? ours : theirs, part).equals(revision(base, part))) {
                    conflicts.add(new Conflict(part.model().toString(), null, null));
                }
            }
        }
        if (!conflicts.isEmpty()) {
            throw new VersionException(Code.MERGE_CONFLICT, "The two versions changed the same model in different ways.",
                    conflicts.stream().distinct().toList());
        }
        return unchanged;
    }

    /** All working data of a state, in the sequence of the names. */
    static List<Part> parts(State state) {
        return state.graphNames().stream().filter(name -> Part.INFOS.stream().anyMatch(name.toString()::startsWith))
                .sorted(Comparator.comparing(Node::toString)).flatMap(name -> Part.of(name).stream()).toList();
    }

    private static Optional<UUID> revision(State state, Part part) {
        return WorkingData.in(state, part).map(WorkingData::revision);
    }

    private static void merge(Part part, List<? extends State> bases, State ours, State theirs, Changes changes, List<Conflict> conflicts) {
        var our = properties(ours, part);
        var their = properties(theirs, part);
        if (our.equals(their)) {
            return;
        }
        var ourForm = WorkingData.in(ours, part).map(WorkingData::form);
        var theirForm = WorkingData.in(theirs, part).map(WorkingData::form);
        if (!ourForm.equals(theirForm)) {
            // The properties of the two forms are different, thus one side must be unchanged.
            boolean weChanged = bases.stream().anyMatch(base -> !revision(base, part).equals(revision(ours, part)));
            boolean theyChanged = bases.stream().anyMatch(base -> !revision(base, part).equals(revision(theirs, part)));
            if (weChanged && theyChanged) {
                conflicts.add(new Conflict(part.info().toString(), null, null));
            } else if (theyChanged) {
                changes.graphs().putAll(Changes.replace(ours, part.info(), theirs.graph(part.info())).graphs());
            }
            return;
        }
        var info = GraphMemFactory.createDefaultGraphSameTerm();
        ours.graph(part.info()).find().forEach(info::add);
        var names = new HashSet<>(our.keySet());
        names.addAll(their.keySet());
        for (var name : names) {
            var ourValue = our.getOrDefault(name, Set.of());
            var theirValue = their.getOrDefault(name, Set.of());
            if (ourValue.equals(theirValue)) {
                continue;
            }
            var results = new HashSet<Set<Object>>();
            for (var base : bases) {
                var baseValue = properties(base, part).getOrDefault(name, Set.of());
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
                conflicts.add(new Conflict(part.info().toString(), part.model().toString(), name.toString()));
            } else if (results.contains(theirValue)) {
                info.remove(part.model(), name, Node.ANY);
                var source = theirs.graph(part.info());
                source.find(part.model(), name, Node.ANY).forEach(t -> {
                    info.add(t);
                    WorkingData.describe(source, t.getObject()).find().filterKeep(nested -> nested.getSubject().isBlank()).forEach(info::add);
                });
            }
        }
        changes.graphs().putAll(Changes.replace(ours, part.info(), info).graphs());
    }

    /** The properties that a person can change. The commits of the links are different on each side, thus they are not here. */
    private static Map<Node, Set<Object>> properties(State state, Part part) {
        var graph = state.graph(part.info());
        var properties = new HashMap<Node, Set<Object>>();
        graph.find(part.model(), Node.ANY, Node.ANY)
                .filterDrop(t -> Set.of(WorkingData.REVISION, WorkingData.IMPORTED, WorkingData.IMPORTED_VERSION).contains(t.getPredicate()))
                .forEach(t -> properties.computeIfAbsent(t.getPredicate(), p -> new HashSet<>()).add(comparable(graph, t)));
        return properties;
    }

    private static Object comparable(Graph graph, Triple triple) {
        if (triple.getPredicate().equals(WorkingData.USES)) {
            return WorkingData.Link.of(triple.getObject()).graph();
        }
        // A copy of a blank node is not a change of a person.
        return !triple.getObject().isBlank() ? triple.getObject() : WorkingData.describe(graph, triple.getObject()).stream()
                .map(t -> t.getPredicate() + " " + (t.getObject().isBlank() ? "_" : t.getObject())).collect(Collectors.toSet());
    }

    /** The next version for an export. */
    static String nextVersion(String version) {
        // Some rules require leading zeros, for example 001. A dataset can have a version such as 1.0.0.
        var start = version.matches("(\\d+[.])+\\d+") ? version.substring(0, version.lastIndexOf('.') + 1) : "";
        var old = version.substring(start.length());
        try {
            return start + String.format("%0" + Math.max(old.length(), 1) + "d", Long.parseLong(old) + 1);
        } catch (NumberFormatException e) {
            return version + ".1";
        }
    }

    /** Compare two versions by their numbers. The result is 0 if one of them is unknown or is not a number. */
    static int compareVersions(String one, String other) {
        if (one == null || other == null || !one.matches("\\d{1,18}([.]\\d{1,18})*") || !other.matches("\\d{1,18}([.]\\d{1,18})*")) {
            return 0;
        }
        var first = one.split("[.]");
        var second = other.split("[.]");
        for (int i = 0; i < Math.max(first.length, second.length); i++) {
            int result = Long.compare(i < first.length ? Long.parseLong(first[i]) : 0, i < second.length ? Long.parseLong(second[i]) : 0);
            if (result != 0) {
                return result;
            }
        }
        return 0;
    }
}
