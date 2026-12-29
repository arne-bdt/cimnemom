package io.github.arnebdt.cimnemom.nmm.project;

import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges.Content;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Roles;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.project.Finding.Kind;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.Since;
import io.github.arnebdt.cimnemom.nmm.project.CompleteModels.Prepared;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.GraphChange;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;
import org.springframework.stereotype.Component;

/**
 * Calculates the changes of a project for a different version of the grid. If that version has a newer model of the same authority and
 * profile, the changes go into the newer model.
 *
 * <p>The calculation reads only the objects that the project changes, and not the complete graphs.
 */
// [impl->dsn~project-transfer~3]
@Component
public class Transfer {

    private static final Node TYPE = RDF.type.asNode();
    private static final int OBJECTS_IN_QUERY = 1000;

    /** The side that a person selected for a conflict. */
    public enum Side {
        PROJECT, PARENT
    }

    /** A decision about one property, about one object with the predicate rdf:type, or about one graph. */
    public record Choice(String graph, String subject, String predicate, Side use) {
    }

    /**
     * The changes of a project for a different version.
     *
     * @param content  the changes. They do not contain the properties with a conflict.
     * @param findings what a planner must know
     */
    public record Result(Content content, List<Finding> findings) {

        List<Finding> conflicts() {
            return findings.stream().filter(finding -> finding.severity() == Finding.Severity.CONFLICT).toList();
        }
    }

    private final StoreClient store;
    private final WorkingDataCache workingData;
    private final CompleteModels models;
    private final Roles roles;
    /** A project that imports a complete model refers to very many objects. */
    private final int maxReferences;

    Transfer(StoreClient store, WorkingDataCache workingData, CompleteModels models, Roles roles, NmmSettings settings) {
        this.maxReferences = settings.projectReferences();
        this.models = models;
        this.store = store;
        this.workingData = workingData;
        this.roles = roles;
    }

    /** @param target the version that gets the changes */
    public Result calculate(String dataset, Since project, UUID target, Collection<Choice> choices) {
        return calculate(dataset, prepare(dataset, project), target, workingData.of(dataset, target), choices);
    }

    /** Find the changes in the complete models of the project. */
    Prepared prepare(String dataset, Since project) {
        return models.prepare(dataset, project);
    }

    /** @param now all working data of the target. A caller with many projects does not read it again for each of them. */
    Result calculate(String dataset, Prepared project, UUID target, Map<Node, WorkingData> now, Collection<Choice> choices) {
        return new Calculation(dataset, project, target, now, choices).result();
    }

    /**
     * Tell if the target has newer data that a usual merge does not combine with the project: a newer model, or changes in a model that a
     * complete model of the project replaces.
     */
    boolean needsNewerModel(String dataset, Since since, UUID target) {
        var now = workingData.of(dataset, target);
        var prepared = prepare(dataset, since);
        var project = prepared.since();
        return models.isOutdated(dataset, prepared, target) || project.changes().graphs().entrySet().stream().filter(entry -> !entry.getValue().isEmpty()).flatMap(entry -> Part.of(entry.getKey()).stream())
                .anyMatch(part -> {
                    var old = workingData.of(dataset, project.base(), part.model());
                    return old != null && newest(now, part).filter(data -> isLater(data, old)).isPresent();
                });
    }

    private static Optional<WorkingData> newest(Map<Node, WorkingData> all, Part part) {
        return all.values().stream().filter(data -> data.part().series().equals(part.series())).max(Comparator.comparing(CompleteModels::start));
    }

    private static boolean isLater(WorkingData one, WorkingData other) {
        return CompleteModels.start(one).isAfter(CompleteModels.start(other));
    }

    /** The values of each property of each object. */
    private static Map<Node, Map<Node, Set<Node>>> index(Iterable<Triple> triples) {
        var objects = new HashMap<Node, Map<Node, Set<Node>>>();
        triples.forEach(t -> objects.computeIfAbsent(t.getSubject(), s -> new HashMap<>()).computeIfAbsent(t.getPredicate(), p -> new HashSet<>()).add(t.getObject()));
        return objects;
    }

    private static String values(Collection<Node> nodes) {
        return nodes.stream().map(node -> "<" + node.getURI() + ">").collect(Collectors.joining(" "));
    }

    /** Identifiers come from imported files. Only a correct IRI can be in a query. */
    static boolean isSafe(Node node) {
        return node.isURI() && node.getURI().chars().noneMatch(c -> c <= ' ' || "<>\"{}|^`\\".indexOf(c) >= 0);
    }

    /** Reads some objects of one version. */
    record Reader(StoreClient store, String dataset, UUID commit) {

        /** Execute a query for many objects in parts. The text %s stands for the objects. */
        List<Triple> construct(Collection<Node> objects, String query) {
            var found = new ArrayList<Triple>();
            var list = objects.stream().filter(Transfer::isSafe).distinct().toList();
            for (int i = 0; i < list.size(); i += OBJECTS_IN_QUERY) {
                store.construct(dataset, commit, query.replace("%s", values(list.subList(i, Math.min(list.size(), i + OBJECTS_IN_QUERY))))).find().forEach(found::add);
            }
            return found;
        }

        /**
         * The statements about some objects. The result of a query gives new names to blank nodes, and a query cannot contain each identifier.
         * In these cases, the service reads the complete graph. Otherwise, a value that the project deleted would stay.
         */
        List<Triple> objects(Node graph, Collection<Node> subjects) {
            if (subjects.stream().allMatch(Transfer::isSafe)) {
                var found = construct(subjects, "CONSTRUCT { ?s ?p ?o } { GRAPH <" + graph.getURI() + "> { VALUES ?s { %s } ?s ?p ?o } }");
                if (found.stream().noneMatch(t -> t.getObject().isBlank())) {
                    return found;
                }
            }
            var wanted = Set.copyOf(subjects);
            return store.graphOrEmpty(dataset, commit, graph).find().filterKeep(t -> wanted.contains(t.getSubject())).toList();
        }
    }

    private List<Triple> construct(String dataset, UUID commit, Collection<Node> objects, String query) {
        return new Reader(store, dataset, commit).construct(objects, query);
    }

    private Map<Node, Map<Node, Set<Node>>> objects(String dataset, UUID commit, Node graph, Collection<Node> subjects) {
        return index(new Reader(store, dataset, commit).objects(graph, subjects));
    }

    /** One calculation. */
    private final class Calculation {
        private final String dataset;
        private final Since project;
        private final Prepared prepared;
        private final UUID target;
        private final Map<List<String>, Side> choices = new HashMap<>();
        private final Map<Node, WorkingData> now;
        private final Changes changes = new Changes();
        private final Set<Part> unchanged = new HashSet<>();
        private final List<Finding> findings = new ArrayList<>();
        private final Set<Node> deleted = new HashSet<>();

        Calculation(String dataset, Prepared prepared, UUID target, Map<Node, WorkingData> now, Collection<Choice> choices) {
            this.now = now;
            this.dataset = dataset;
            this.prepared = prepared;
            this.project = prepared.since();
            this.target = target;
            choices.forEach(choice -> this.choices.put(key(choice.graph(), choice.subject(), choice.predicate()), choice.use()));
        }

        /** The information about one graph. A dataset can have some thousand graphs, and a project changes only few of them. */
        private WorkingData before(Node graph) {
            return workingData.of(dataset, project.base(), graph);
        }

        private WorkingData own(Node graph) {
            return workingData.of(dataset, project.version(), graph);
        }

        private static List<String> key(String graph, String subject, String predicate) {
            return Arrays.asList(graph, subject, predicate);
        }

        Result result() {
            var parts = new HashSet<Part>();
            project.changes().graphs().forEach((graph, change) -> {
                if (!change.isEmpty()) {
                    Part.of(graph).ifPresentOrElse(parts::add, () -> other(graph));
                }
            });
            // The newest change of a property is first, thus it applies.
            var sources = new LinkedHashMap<Part, List<Part>>();
            parts.stream().sorted(Comparator.comparing(Part::key).reversed()).forEach(part -> {
                var to = target(part);
                if (to != null) {
                    sources.computeIfAbsent(to, p -> new ArrayList<>()).add(part);
                }
            });
            findCompleteModels();
            sources.forEach((to, from) -> {
                if (from.equals(List.of(to)) && isSame(to)) {
                    copy(to);
                } else {
                    var done = new HashSet<List<Node>>();
                    from.forEach(part -> merge(part, to, done));
                }
            });
            moveLinks(sources);
            findReferences();
            changes.graphs().values().removeIf(GraphChange::isEmpty);
            return new Result(new Content(changes, unchanged), findings.stream().distinct()
                    .sorted(Comparator.comparing(Finding::kind).thenComparing(f -> f.graph() + " " + f.subject() + " " + f.predicate())).toList());
        }

        // [impl->dsn~project-complete-models~2]
        private void findCompleteModels() {
            prepared.replaced().forEach((model, old) -> {
                var part = Part.of(old).orElseThrow();
                // A newer model has a finding of its own.
                boolean isNew = newest(now, part).filter(data -> isLater(data, before(old))).isPresent();
                findings.add(Finding.ofGraph(isNew || isSame(part) ? Kind.COMPLETE_MODEL : Kind.COMPLETE_MODEL_OLD, old, model, null));
            });
            prepared.different().forEach((model, old) -> findings.add(Finding.ofGraph(Kind.DIFFERENT_MODEL, old, model, null)));
        }

        /** Other data of the project can refer to a complete model that is not in the result. */
        private void moveLinks(Map<Part, List<Part>> sources) {
            var moved = new HashMap<Node, Node>();
            prepared.replaced().forEach((model, old) -> moved.put(model, sources.entrySet().stream()
                    .filter(entry -> entry.getValue().stream().anyMatch(part -> part.model().equals(old))).map(entry -> entry.getKey().model()).findFirst().orElse(old)));
            changes.graphs().forEach((graph, change) -> {
                for (var t : List.copyOf(change.additions())) {
                    var next = t.getPredicate().equals(WorkingData.USES) ? moved.get(WorkingData.Link.of(t.getObject()).graph()) : null;
                    if (next != null) {
                        change.additions().remove(t);
                        change.add(Triple.create(t.getSubject(), t.getPredicate(), new WorkingData.Link(next, project.base()).node()));
                        // The service finds the commit for the link when it makes the revision.
                        Part.of(graph).ifPresent(unchanged::remove);
                    }
                }
            });
        }

        /** The working data that gets the changes. The result is null if there is nothing to compare. */
        private Part target(Part part) {
            var old = before(part.model());
            var mine = own(part.model());
            var current = now.get(part.model());
            if (old == null || mine == null) {
                // The project made the data or deleted it.
                boolean isFree = old == null ? current == null : current != null && isSame(part);
                if (isFree) {
                    copy(part);
                } else if (old == null ? mine != null && !mine.revision().equals(current.revision()) : current != null) {
                    graphConflict(part.model(), List.of(part.model(), part.info()));
                }
                return null;
            }
            var newer = newest(now, part).filter(data -> isLater(data, old));
            if (newer.isPresent()) {
                findings.add(Finding.ofGraph(Kind.NEWER_MODEL, newer.get().part().model(), part.model(), null));
                return newer.get().part();
            }
            if (current == null) {
                graphConflict(part.model(), List.of(part.model(), part.info()));
                return null;
            }
            return part;
        }

        private boolean isSame(Part part) {
            var old = before(part.model());
            var current = now.get(part.model());
            return old != null && current != null && old.revision() != null && old.revision().equals(current.revision());
        }

        /** Only the project changed this data. */
        private void copy(Part part) {
            for (var graph : List.of(part.model(), part.info())) {
                copy(graph);
            }
            unchanged.add(part);
        }

        private void copy(Node graph) {
            var change = project.changes().graphs().get(graph);
            if (change != null) {
                change.additions().forEach(changes.in(graph)::add);
                change.deletions().forEach(changes.in(graph)::delete);
                deleted.addAll(deletedObjects(change));
            }
        }

        private static Set<Node> deletedObjects(GraphChange change) {
            var result = change.deletions().stream().filter(t -> t.getPredicate().equals(TYPE)).map(Triple::getSubject).collect(Collectors.toSet());
            change.additions().stream().filter(t -> t.getPredicate().equals(TYPE)).map(Triple::getSubject).forEach(result::remove);
            return result;
        }

        /** Graphs that are not working data, for example shapes. They can contain blank nodes, thus the service compares only the complete graphs. */
        private void other(Node graph) {
            var last = store.lastChange(dataset, target, graph);
            if (last.equals(store.lastChange(dataset, project.base(), graph))) {
                copy(graph);
            } else if (!last.equals(store.lastChange(dataset, project.version(), graph))) {
                graphConflict(graph, List.of(graph));
            }
        }

        private void graphConflict(Node name, List<Node> graphs) {
            var choice = choices.get(key(name.toString(), null, null));
            if (choice == null) {
                findings.add(Finding.ofGraph(Kind.GRAPH, name, null, null));
            } else if (choice == Side.PROJECT) {
                for (var graph : graphs) {
                    var mine = store.graphOrEmpty(dataset, project.version(), graph);
                    var theirs = store.graphOrEmpty(dataset, target, graph);
                    theirs.find().filterDrop(mine::contains).forEach(changes.in(graph)::delete);
                    mine.find().filterDrop(theirs::contains).forEach(changes.in(graph)::add);
                }
            }
        }

        /**
         * Merge the changes of one graph into a graph of the target.
         *
         * @param done the properties that a newer model of the project changed
         */
        private void merge(Part from, Part to, Set<List<Node>> done) {
            var graph = to.model();
            var change = project.changes().graphs().get(from.model());
            if (change != null) {
                var added = index(change.additions());
                var removed = index(change.deletions());
                var subjects = new HashSet<>(added.keySet());
                subjects.addAll(removed.keySet());
                var old = objects(dataset, project.base(), from.model(), subjects);
                var current = objects(dataset, target, graph, subjects);
                for (var subject : subjects) {
                    merge(from, to, subject, old.getOrDefault(subject, Map.of()), current.getOrDefault(subject, Map.of()),
                            added.getOrDefault(subject, Map.of()), removed.getOrDefault(subject, Map.of()), done);
                }
            }
            if (from.equals(to)) {
                mergeInfo(to);
            }
        }

        private void merge(Part from, Part to, Node subject, Map<Node, Set<Node>> old, Map<Node, Set<Node>> current, Map<Node, Set<Node>> added,
                           Map<Node, Set<Node>> removed, Set<List<Node>> done) {
            boolean isDeleted = old.containsKey(TYPE) && !added.containsKey(TYPE) && removed.getOrDefault(TYPE, Set.of()).containsAll(old.get(TYPE));
            var object = List.of(subject);
            if (isDeleted) {
                if (!done.add(object) || current.isEmpty()) {
                    return;
                }
                if (current.equals(old) || decide(Kind.DELETED_IN_PROJECT, from, to, subject, TYPE, old, Map.of(), current)) {
                    replace(to.model(), subject, current, Map.of());
                    deleted.add(subject);
                }
                return;
            }
            if (done.contains(object)) {
                return;
            }
            if (old.containsKey(TYPE) && current.isEmpty()) {
                var mine = new HashMap<Node, Set<Node>>();
                old.forEach((predicate, values) -> mine.put(predicate, after(values, added.get(predicate), removed.get(predicate))));
                added.forEach(mine::putIfAbsent);
                if (decide(Kind.DELETED_IN_PARENT, from, to, subject, TYPE, old, mine, current)) {
                    replace(to.model(), subject, Map.of(), mine);
                }
                return;
            }
            var predicates = new HashSet<>(added.keySet());
            predicates.addAll(removed.keySet());
            for (var predicate : predicates) {
                if (done.add(List.of(subject, predicate))) {
                    var values = old.getOrDefault(predicate, Set.of());
                    var mine = after(values, added.get(predicate), removed.get(predicate));
                    var theirs = current.getOrDefault(predicate, Set.of());
                    if (!theirs.equals(mine) && (theirs.equals(values)
                            || decide(Kind.VALUE, from, to, subject, predicate, old, Map.of(predicate, mine), current))) {
                        replace(to.model(), subject, Map.of(predicate, theirs), Map.of(predicate, mine));
                    }
                }
            }
        }

        private static Set<Node> after(Set<Node> values, Set<Node> added, Set<Node> removed) {
            var result = new HashSet<>(values);
            result.removeAll(removed == null ? Set.of() : removed);
            result.addAll(added == null ? Set.of() : added);
            return result;
        }

        private void replace(Node graph, Node subject, Map<Node, Set<Node>> old, Map<Node, Set<Node>> next) {
            var change = changes.in(graph);
            old.forEach((predicate, values) -> values.forEach(value -> change.delete(Triple.create(subject, predicate, value))));
            next.forEach((predicate, values) -> values.forEach(value -> {
                var triple = Triple.create(subject, predicate, value);
                if (old.getOrDefault(predicate, Set.of()).contains(value)) {
                    change.deletions().remove(triple);
                } else {
                    change.add(triple);
                }
            }));
        }

        /** Test if the project wins. Without a decision, the conflict is a finding and the target does not change. */
        private boolean decide(Kind kind, Part from, Part to, Node subject, Node predicate, Map<Node, Set<Node>> old, Map<Node, Set<Node>> mine,
                               Map<Node, Set<Node>> theirs) {
            var choice = choices.get(key(to.model().toString(), subject.toString(), predicate.toString()));
            if (choice == null) {
                findings.add(new Finding(kind, to.model().toString(), from.equals(to) ? null : from.model().toString(), subject.toString(), predicate.toString(),
                        Finding.Value.of(old.getOrDefault(predicate, Set.of())), Finding.Value.of(mine.getOrDefault(predicate, Set.of())),
                        Finding.Value.of(theirs.getOrDefault(predicate, Set.of())), null));
            }
            return choice == Side.PROJECT;
        }

        /** The description of the data. The service calculates its own properties later. */
        private void mergeInfo(Part part) {
            var change = project.changes().graphs().get(part.info());
            if (change == null) {
                return;
            }
            var subject = part.model();
            var predicates = new HashSet<Node>();
            List.of(change.additions(), change.deletions()).forEach(triples -> triples.stream().filter(t -> t.getSubject().equals(subject))
                    .map(Triple::getPredicate).filter(predicate -> !predicate.getURI().startsWith(WorkingData.NS)).forEach(predicates::add));
            for (var predicate : predicates) {
                var old = simpleValues(before(subject).info(), subject, predicate);
                var mine = simpleValues(own(subject).info(), subject, predicate);
                var theirs = simpleValues(now.get(subject).info(), subject, predicate);
                if (old == null || mine == null || theirs == null || mine.equals(old) || mine.equals(theirs)) {
                    continue;
                }
                var choice = choices.get(key(part.info().toString(), subject.toString(), predicate.toString()));
                if (theirs.equals(old) || choice == Side.PROJECT) {
                    replace(part.info(), subject, Map.of(predicate, theirs), Map.of(predicate, mine));
                } else if (choice == null) {
                    findings.add(new Finding(Kind.VALUE, part.info().toString(), null, subject.toString(), predicate.toString(), Finding.Value.of(old),
                            Finding.Value.of(mine), Finding.Value.of(theirs), null));
                }
            }
            // A new link of the project to other data. The commit in the link comes later.
            var links = now.get(subject).links().stream().map(WorkingData.Link::graph).collect(Collectors.toSet());
            var old = before(subject).links().stream().map(WorkingData.Link::graph).collect(Collectors.toSet());
            own(subject).links().stream().filter(link -> !links.contains(link.graph()) && !old.contains(link.graph()))
                    .forEach(link -> changes.in(part.info()).add(Triple.create(subject, WorkingData.USES, link.node())));
        }

        /** The values of a property, or null if it has a blank node. */
        private static Set<Node> simpleValues(Graph graph, Node subject, Node predicate) {
            var values = graph.find(subject, predicate, Node.ANY).mapWith(Triple::getObject).toSet();
            return values.stream().anyMatch(Node::isBlank) ? null : values;
        }

        /** The newest input of each authority and each profile. Results refer to very many objects, and a calculation makes them again. */
        private List<Node> graphs(UUID commit, Map<Node, WorkingData> data) {
            return data.values().stream()
                    .collect(Collectors.toMap(item -> item.part().series(), item -> item, (a, b) -> isLater(b, a) ? b : a))
                    .values().stream().filter(item -> !roles.isResult(dataset, commit, item)).map(item -> item.part().model()).filter(Transfer::isSafe).toList();
        }

        private void findReferences() {
            var made = new HashSet<Node>();
            var uses = new HashMap<Node, List<Triple>>();
            var graphOf = new HashMap<Triple, Node>();
            changes.graphs().forEach((graph, change) -> {
                if (Part.of(graph).filter(part -> part.model().equals(graph)).isPresent()) {
                    change.additions().forEach(t -> {
                        if (t.getPredicate().equals(TYPE)) {
                            made.add(t.getSubject());
                        } else if (t.getObject().isURI()) {
                            uses.computeIfAbsent(t.getObject(), o -> new ArrayList<>()).add(t);
                            graphOf.put(t, graph);
                        }
                    });
                }
            });
            uses.keySet().removeAll(made);
            if (uses.size() > maxReferences) {
                // Without this finding, a planner thinks that all objects exist.
                findings.add(Finding.ofProject(Kind.MISSING_NOT_EXAMINED));
            } else if (!uses.isEmpty()) {
                var missing = new HashSet<>(uses.keySet());
                missing.removeAll(existing(target, graphs(target, now), uses.keySet()));
                // An enumeration value was never an object of the grid.
                for (var object : missing.isEmpty() ? Set.<Node>of() : existing(project.base(), graphs(project.base(), workingData.of(dataset, project.base())), missing)) {
                    uses.get(object).forEach(t -> findings.add(Finding.ofObject(Kind.MISSING_OBJECT, graphOf.get(t), t.getSubject(), t.getPredicate(),
                            List.of(object), null, null)));
                }
            }
            if (deleted.size() > maxReferences) {
                findings.add(Finding.ofProject(Kind.USED_NOT_EXAMINED));
            } else if (!deleted.isEmpty()) {
                var known = new HashSet<>(references(project.base(), graphs(project.base(), workingData.of(dataset, project.base()))).keySet());
                references(target, graphs(target, now)).forEach((t, graph) -> {
                    boolean isGone = changes.graphs().containsKey(graph) && changes.in(graph).deletions().contains(t);
                    if (!known.contains(t) && !isGone && !deleted.contains(t.getSubject())) {
                        findings.add(Finding.ofObject(Kind.STILL_USED, graph, t.getObject(), t.getPredicate(), null, List.of(t.getSubject()), null));
                    }
                });
            }
        }

        private Set<Node> existing(UUID commit, List<Node> graphs, Collection<Node> objects) {
            return graphs.isEmpty() || objects.isEmpty() ? Set.of() : construct(dataset, commit, objects, "CONSTRUCT { ?s a ?t } { VALUES ?g { " + values(graphs)
                    + " } GRAPH ?g { VALUES ?s { %s } ?s a ?t } }").stream().map(Triple::getSubject).collect(Collectors.toSet());
        }

        /** The statements that refer to an object that the project deletes, and their graphs. */
        private Map<Triple, Node> references(UUID commit, List<Node> graphs) {
            var found = new HashMap<Triple, Node>();
            for (var graph : graphs) {
                construct(dataset, commit, deleted, "CONSTRUCT { ?s ?p ?o } { GRAPH <" + graph.getURI() + "> { VALUES ?o { %s } ?s ?p ?o } }")
                        .forEach(t -> found.put(t, graph));
            }
            return found;
        }
    }
}
