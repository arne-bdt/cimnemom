package io.github.arnebdt.cimnemom.nmm.model;

import de.soptim.opencgmes.cimxml.CimHeaderVocabulary;
import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.RevertChoice;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException.Conflict;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.ArrayDeque;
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
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

/** Keeps the {@link WorkingData information} about the working data correct after changes and merges. */
public final class ModelHeaders {

    public static final Node PROFILE = CimHeaderVocabulary.PREDICATE_PROFILE;
    public static final Node AUTHORITY = CimHeaderForm.FULL_MODEL.identity();

    private static final Set<Node> CALCULATED = Set.of(WorkingData.REVISION, WorkingData.USES, WorkingData.INDIRECT);

    private ModelHeaders() {
    }

    /** Find the IRI of the full model in a header graph. */
    public static Optional<Node> model(Graph header) {
        return CimHeaderForm.of(header).flatMap(form -> form.fullModel(header));
    }

    /**
     * Give a new revision to all working data that the changes make different.
     *
     * @param commit    the identifier of the commit that will contain the changes
     * @param unchanged working data that comes from a different commit without a change. It keeps its revision.
     */
    // [impl->dsn~revision-update~3]
    public static void update(State state, Changes changes, UUID commit, Collection<Part> unchanged) {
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
                update(state, part, target -> revision(state, target, parts, changes, commit, unchanged), parts, changes, commit);
            }
        }
    }

    /**
     * Only an import tells which model is the last imported one. The sequence of the versions and the exports need this fact. But a client can undo a change or
     * merge a branch itself. Then an exchanged model of the same data comes back.
     *
     * @param state the state before the change. Usually, nobody needs it.
     * @param known finds the version and the graph of an exchanged model. Usually, nobody needs it.
     */
    // [impl->dsn~working-data~3]
    public static void requireSameImport(Supplier<State> state, Changes changes, Function<String, Exchanged> known) {
        changes.graphs().forEach((graph, change) -> Part.of(graph).filter(part -> part.info().equals(graph)).ifPresent(part -> {
            var added = change.additions().stream().filter(t -> WorkingData.IMPORT.contains(t.getPredicate())).toList();
            // A deletion of the complete data is possible.
            if (!added.isEmpty() ? !isExchanged(part, added, known) : change.deletions().stream().anyMatch(t -> WorkingData.IMPORT.contains(t.getPredicate())) && size(state.get(), part.model(), changes) > 0) {
                throw new VersionException(Code.INVALID, "The properties importedModel, importedVersion and exchangedInSource tell which model somebody exchanged last. Only the service can change them. Keep their values in the description of the data.");
            }
        }));
    }

    /** An exchanged model in the register. */
    public record Exchanged(String graph, String version) {
    }

    private static boolean isExchanged(Part part, Collection<Triple> added, Function<String, Exchanged> known) {
        var models = added.stream().filter(t -> !t.getPredicate().equals(WorkingData.IMPORTED_VERSION))
                .collect(Collectors.toMap(Triple::getPredicate, t -> Optional.ofNullable(known.apply(t.getObject().toString())), (one, other) -> Optional.empty()));
        var imported = models.getOrDefault(WorkingData.IMPORTED, Optional.empty());
        return models.values().stream().allMatch(model -> model.isPresent() && model.get().graph().equals(part.model().getURI()))
                && added.stream().filter(t -> t.getPredicate().equals(WorkingData.IMPORTED_VERSION)).allMatch(t -> t.getObject().isLiteral() && imported.isPresent()
                && t.getObject().getLiteralLexicalForm().equals(imported.get().version()));
    }

    /** Reject data of an independent profile that has a time, a period, a link or no authority of a grid. */
    // [impl->dsn~independent-profiles~1]
    public static void requireIndependent(State state, Changes changes, Schemas schemas) {
        for (var graph : changes.graphs().keySet()) {
            var part = Part.of(graph).filter(found -> found.info().equals(graph) && schemas.isIndependent(found.profile())).orElse(null);
            if (part == null) {
                continue;
            }
            var info = GraphMemFactory.createDefaultGraphSameTerm();
            after(state, graph, changes).forEach(info::add);
            WorkingData.of(part, info).ifPresent(data -> {
                var problem = part.kind() != Part.Kind.GRID ? "is a boundary or common data"
                        : data.authority() == null ? "has no authority"
                        : !part.time().isEmpty() || data.start() != null || data.end() != null ? "has a time or a period"
                        : !data.links().isEmpty() || !data.missing().isEmpty() ? "has a link to a different model" : null;
                if (problem != null) {
                    throw new VersionException(Code.INVALID, "The data " + part.model() + " " + problem + ". Data of the profile " + part.profile()
                            + " belongs to one authority of a grid. It has no scenario time, no period and no link to a different model.");
                }
            });
        }
    }

    /** The revision of some data after the changes. */
    private static Optional<UUID> revision(State state, Part part, Set<Part> changed, Changes changes, UUID commit, Collection<Part> unchanged) {
        if (!changed.contains(part)) {
            return revision(state, part);
        }
        if (size(state, part.model(), changes) == 0) {
            return Optional.empty();
        }
        if (!unchanged.contains(part)) {
            return Optional.of(commit);
        }
        var info = GraphMemFactory.createDefaultGraphSameTerm();
        after(state, part.info(), changes).forEach(info::add);
        return WorkingData.of(part, info).map(WorkingData::revision);
    }

    private static void update(State state, Part part, Function<Part, Optional<UUID>> revisions, Set<Part> changed, Changes changes, UUID commit) {
        if (size(state, part.model(), changes) == 0) {
            // The client deleted the content. The information without the data has no meaning.
            changes.graphs().putAll(Changes.replace(state, part.info(), GraphMemFactory.empty()).graphs());
            return;
        }
        var subject = part.model();
        var next = GraphMemFactory.createDefaultGraphSameTerm();
        after(state, part.info(), changes).forEach(next::add);
        if (CimHeaderForm.of(next, subject).isEmpty()) {
            throw new VersionException(Code.INVALID, "The graph " + part.info() + " does not describe the data in " + subject
                    + ". Import a model, or add a description with the class md:FullModel or dcat:Dataset.");
        }
        var info = GraphMemFactory.createDefaultGraphSameTerm();
        // The received header is not correct for the changed data.
        WorkingData.describe(next, subject).find().filterDrop(t -> CALCULATED.contains(t.getPredicate())).forEach(info::add);
        info.add(subject, WorkingData.REVISION, WorkingData.commit(commit));
        var used = new ArrayList<Part>();
        next.find(subject, WorkingData.USES, Node.ANY).mapWith(t -> WorkingData.Link.of(t.getObject())).toList().forEach(link -> {
            // The time selects a boundary, and not the link. The link tells for which content somebody made the data, thus an edit keeps it.
            var revision = link.revision() != null && isByTime(state, link.part()) ? Optional.of(link.revision()) : revisions.apply(link.part());
            if (revision.isEmpty() && link.revision() == null) {
                throw new VersionException(Code.NOT_FOUND, "There is no working data " + link.graph() + " for the link from " + subject);
            }
            info.add(subject, WorkingData.USES, new WorkingData.Link(link.graph(), revision.orElse(link.revision())).node());
            used.add(link.part());
        });
        indirect(state, used, revisions, changed).forEach(link -> info.add(subject, WorkingData.INDIRECT, link.node()));
        // An incorrect value must not enter the store, because then nobody could read this commit.
        WorkingData.of(part, info);
        changes.graphs().putAll(Changes.replace(state, part.info(), info).graphs());
    }

    /** Test if some data is a boundary or common data for all grids. */
    private static boolean isByTime(State state, Part part) {
        return part.kind() != Part.Kind.GRID && WorkingData.in(state, part).stream().flatMap(data -> data.links().stream()).noneMatch(link -> link.part().kind() == Part.Kind.GRID);
    }

    /**
     * A person who changes data sees the newest versions of all other data. The links of the other data can refer to older versions.
     * Find these cases.
     */
    // [impl->dsn~exact-dependencies~2]
    private static List<WorkingData.Link> indirect(State state, List<Part> used, Function<Part, Optional<UUID>> revisions, Set<Part> changed) {
        var result = new ArrayList<WorkingData.Link>();
        var done = new HashSet<Part>();
        var next = new ArrayDeque<>(used);
        while (!next.isEmpty()) {
            var part = next.pop();
            // The links of changed data are always new.
            if (done.add(part) && !changed.contains(part)) {
                WorkingData.in(state, part).ifPresent(data -> data.links().forEach(link -> {
                    revisions.apply(link.part()).filter(revision -> !revision.equals(link.revision()))
                            .ifPresent(revision -> result.add(new WorkingData.Link(link.graph(), revision)));
                    next.add(link.part());
                }));
            }
        }
        return result;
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
     * @param kept    the graphs that both sides changed, or null if the store did not tell them. A grid has some hundred models, thus this
     *                method does not read the others.
     * @return the working data that comes from the other side without a change
     */
    // [impl->dsn~info-merge~2]
    public static Set<Part> merge(List<? extends State> bases, State ours, State theirs, Changes changes, Set<Node> kept) {
        var unchanged = new HashSet<Part>();
        var conflicts = new ArrayList<Conflict>();
        for (var part : parts(theirs)) {
            if (changes.graphs().containsKey(part.info())) {
                unchanged.add(part);
            } else if (ours.contains(part.info()) && (kept == null || kept.contains(part.info()))) {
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

    /**
     * The information after a revert.
     *
     * @param unchanged working data that gets its earlier content and thus keeps its earlier revision
     * @param headers   working data whose header becomes different
     * @param kept      the number of the headers with a later change that stays
     */
    public record Reverted(Set<Part> unchanged, Set<Part> headers, int kept) {
    }

    /**
     * Bring back the information from before a commit. A later change of the same property stays, because a header describes the present data.
     *
     * @param graphs  the names of the graphs that the commit changed
     * @param base    the state of the commit
     * @param before  the state before the commit
     * @param changes the changes of the store. This method adds the information.
     * @param choices the decisions of the client
     */
    // [impl->dsn~managed-revert~1]
    public static Reverted revert(Collection<String> graphs, State base, State ours, State before, Changes changes, Collection<RevertChoice> choices) {
        var result = new Reverted(new HashSet<>(), new HashSet<>(), 0);
        var conflicts = new ArrayList<Conflict>();
        int kept = 0;
        for (var part : graphs.stream().flatMap(name -> Part.of(NodeFactory.createURI(name)).stream()).distinct().toList()) {
            var own = choices.stream().filter(choice -> choice.graph().equals(part.model().toString())).toList();
            var complete = own.stream().filter(RevertChoice::isForGraph).findFirst().map(RevertChoice::keep).orElse(null);
            boolean isKnown = ours.contains(part.info()) && before.contains(part.info());
            if (complete == RevertChoice.Keep.NOW) {
                changes.graphs().remove(part.info());
            } else if (complete == RevertChoice.Keep.BEFORE || changes.graphs().containsKey(part.info())) {
                // Only the commit changed this data, or the client wants the complete earlier data.
                changes.graphs().putAll(Changes.replace(ours, part.info(), before.graph(part.info())).graphs());
                if (isKnown && !properties(ours, part).equals(properties(before, part))) {
                    result.headers().add(part);
                }
                if (own.stream().noneMatch(choice -> choice.keep() == RevertChoice.Keep.NOW)) {
                    result.unchanged().add(part);
                }
            } else if (isKnown && base.contains(part.info())) {
                var found = new ArrayList<Conflict>();
                merge(part, List.of(base), ours, before, changes, found);
                kept += found.isEmpty() ? 0 : 1;
                if (changes.graphs().containsKey(part.info()) && !changes.graphs().get(part.info()).isEmpty()) {
                    result.headers().add(part);
                }
            } else if (!revision(ours, part).equals(revision(before, part))) {
                if (graphs.contains(part.model().toString())) {
                    // One side made or deleted the data, and the other side changed it.
                    conflicts.add(new Conflict(part.model().toString(), null, null));
                } else {
                    // The commit changed only the header. Thus there is no data to decide about, and the present header stays.
                    kept++;
                }
            }
        }
        if (!conflicts.isEmpty()) {
            throw new VersionException(Code.MERGE_CONFLICT, "Later commits changed the same data.", conflicts);
        }
        return new Reverted(result.unchanged(), result.headers(), kept);
    }

    /** All working data of a state, in the sequence of the names. */
    public static List<Part> parts(State state) {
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
                .filterDrop(t -> Set.of(WorkingData.REVISION, WorkingData.INDIRECT).contains(t.getPredicate()) || WorkingData.IMPORT.contains(t.getPredicate()))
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
    public static String nextVersion(String version) {
        // Some rules require leading zeros, for example 001. A dataset can have a version such as 1.0.0.
        var start = version.matches("(\\d+[.])+\\d+") ? version.substring(0, version.lastIndexOf('.') + 1) : "";
        var old = version.substring(start.length());
        try {
            return start + String.format("%0" + Math.max(old.length(), 1) + "d", Long.parseLong(old) + 1);
        } catch (NumberFormatException e) {
            return version + ".1";
        }
    }

    /** Test if a version consists of numbers, for example 1.0.0. */
    public static boolean isNumber(String version) {
        return version != null && version.matches("\\d{1,18}([.]\\d{1,18})*");
    }

    /** Compare two versions by their numbers. The result is 0 if one of them is unknown or is not a number. */
    public static int compareVersions(String one, String other) {
        if (!isNumber(one) || !isNumber(other)) {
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
