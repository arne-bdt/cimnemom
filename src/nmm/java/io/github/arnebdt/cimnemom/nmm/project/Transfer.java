package io.github.arnebdt.cimnemom.nmm.project;

import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges.Content;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Roles;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.project.Finding.Kind;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.Since;
import io.github.arnebdt.cimnemom.nmm.store.ObjectReader;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.GraphChange;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;
import org.springframework.stereotype.Component;

/**
 * Calculates the changes of a project for a different version of the grid. The two sides change the same graphs, because master data has no times.
 *
 * <p>The calculation reads only the objects that the project changes, and not the complete graphs.
 */
// [impl->dsn~project-transfer~4]
@Component
public class Transfer {

    private static final Node TYPE = RDF.type.asNode();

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
    private final Roles roles;
    /** A project that imports a complete model refers to very many objects. */
    private final int maxReferences;

    Transfer(StoreClient store, WorkingDataCache workingData, Roles roles, NmmSettings settings) {
        this.maxReferences = settings.projectReferences();
        this.store = store;
        this.workingData = workingData;
        this.roles = roles;
    }

    /** @param target the version that gets the changes */
    public Result calculate(String dataset, Since project, UUID target, Collection<Choice> choices) {
        return calculate(dataset, project, target, workingData.of(dataset, target), choices);
    }

    /** @param now all working data of the target. A caller with many projects does not read it again for each of them. */
    Result calculate(String dataset, Since project, UUID target, Map<Node, WorkingData> now, Collection<Choice> choices) {
        return new Calculation(dataset, project, target, now, choices).result();
    }

    /** The values of each property of each object. */
    private static Map<Node, Map<Node, Set<Node>>> index(Iterable<Triple> triples) {
        var objects = new HashMap<Node, Map<Node, Set<Node>>>();
        triples.forEach(t -> objects.computeIfAbsent(t.getSubject(), s -> new HashMap<>()).computeIfAbsent(t.getPredicate(), p -> new HashSet<>()).add(t.getObject()));
        return objects;
    }

    private List<Triple> construct(String dataset, UUID commit, Collection<Node> objects, String query) {
        return new ObjectReader(store, dataset, commit).construct(objects, query);
    }

    private Map<Node, Map<Node, Set<Node>>> objects(String dataset, UUID commit, Node graph, Collection<Node> subjects) {
        return index(new ObjectReader(store, dataset, commit).objects(graph, subjects));
    }

    /** One calculation. */
    private final class Calculation {
        private final String dataset;
        private final Since project;
        private final UUID target;
        private final Map<List<String>, Side> choices = new HashMap<>();
        private final Map<Node, WorkingData> now;
        private final Changes changes = new Changes();
        private final Set<Part> unchanged = new HashSet<>();
        private final List<Finding> findings = new ArrayList<>();
        private final Set<Node> deleted = new HashSet<>();

        Calculation(String dataset, Since project, UUID target, Map<Node, WorkingData> now, Collection<Choice> choices) {
            this.now = now;
            this.dataset = dataset;
            this.project = project;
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
            parts.forEach(part -> {
                if (!isInBoth(part)) {
                    return;
                }
                if (isSame(part)) {
                    copy(part);
                } else {
                    merge(part);
                }
            });
            findReferences();
            changes.graphs().values().removeIf(GraphChange::isEmpty);
            return new Result(new Content(changes, unchanged), findings.stream().distinct()
                    .sorted(Comparator.comparing(Finding::kind).thenComparing(f -> f.graph() + " " + f.subject() + " " + f.predicate())).toList());
        }

        /** If the project made the data, or if one side deleted it, there is nothing to compare. Then this method takes one side, or it adds a conflict. */
        private boolean isInBoth(Part part) {
            var old = before(part.model());
            var mine = own(part.model());
            var current = now.get(part.model());
            if (old == null || mine == null) {
                boolean isFree = old == null ? current == null : current != null && isSame(part);
                if (isFree) {
                    copy(part);
                } else if (old == null ? mine != null && !mine.revision().equals(current.revision()) : current != null) {
                    graphConflict(part.model(), List.of(part.model(), part.info()));
                }
                return false;
            }
            if (current == null) {
                graphConflict(part.model(), List.of(part.model(), part.info()));
            }
            return current != null;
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
                findings.add(Finding.ofGraph(Kind.GRAPH, name, null));
            } else if (choice == Side.PROJECT) {
                for (var graph : graphs) {
                    var mine = store.graphOrEmpty(dataset, project.version(), graph);
                    var theirs = store.graphOrEmpty(dataset, target, graph);
                    theirs.find().filterDrop(mine::contains).forEach(changes.in(graph)::delete);
                    mine.find().filterDrop(theirs::contains).forEach(changes.in(graph)::add);
                }
            }
        }

        /** Merge the changes of one graph with the changes of the target. */
        private void merge(Part part) {
            var graph = part.model();
            var change = project.changes().graphs().get(graph);
            if (change != null) {
                var added = index(change.additions());
                var removed = index(change.deletions());
                var subjects = new HashSet<>(added.keySet());
                subjects.addAll(removed.keySet());
                var old = objects(dataset, project.base(), graph, subjects);
                var current = objects(dataset, target, graph, subjects);
                for (var subject : subjects) {
                    merge(graph, subject, old.getOrDefault(subject, Map.of()), current.getOrDefault(subject, Map.of()), added.getOrDefault(subject, Map.of()), removed.getOrDefault(subject, Map.of()));
                }
            }
            mergeInfo(part);
        }

        private void merge(Node graph, Node subject, Map<Node, Set<Node>> old, Map<Node, Set<Node>> current, Map<Node, Set<Node>> added, Map<Node, Set<Node>> removed) {
            boolean isDeleted = old.containsKey(TYPE) && !added.containsKey(TYPE) && removed.getOrDefault(TYPE, Set.of()).containsAll(old.get(TYPE));
            if (isDeleted) {
                if (current.isEmpty()) {
                    return;
                }
                if (current.equals(old) || decide(Kind.DELETED_IN_PROJECT, graph, subject, TYPE, old, Map.of(), current)) {
                    replace(graph, subject, current, Map.of());
                    deleted.add(subject);
                }
                return;
            }
            if (old.containsKey(TYPE) && current.isEmpty()) {
                var mine = new HashMap<Node, Set<Node>>();
                old.forEach((predicate, values) -> mine.put(predicate, after(values, added.get(predicate), removed.get(predicate))));
                added.forEach(mine::putIfAbsent);
                if (decide(Kind.DELETED_IN_PARENT, graph, subject, TYPE, old, mine, current)) {
                    replace(graph, subject, Map.of(), mine);
                }
                return;
            }
            var predicates = new HashSet<>(added.keySet());
            predicates.addAll(removed.keySet());
            for (var predicate : predicates) {
                var values = old.getOrDefault(predicate, Set.of());
                var mine = after(values, added.get(predicate), removed.get(predicate));
                var theirs = current.getOrDefault(predicate, Set.of());
                if (!isEqual(mine, theirs) && !isEqual(mine, values) && (theirs.equals(values) || decide(Kind.VALUE, graph, subject, predicate, old, Map.of(predicate, mine), current))) {
                    replace(graph, subject, Map.of(predicate, theirs), Map.of(predicate, mine));
                }
            }
        }

        /** Many programs write a number in a different form, for example 10.0 and not 10. This is not a change. */
        private static boolean isEqual(Set<Node> one, Set<Node> other) {
            return one.equals(other) || one.size() == other.size() && one.stream().allMatch(value -> other.contains(value) || value.isLiteral() && other.stream().anyMatch(value::sameValueAs));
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
        private boolean decide(Kind kind, Node graph, Node subject, Node predicate, Map<Node, Set<Node>> old, Map<Node, Set<Node>> mine,
                               Map<Node, Set<Node>> theirs) {
            var choice = choices.get(key(graph.toString(), subject.toString(), predicate.toString()));
            if (choice == null) {
                findings.add(new Finding(kind, graph.toString(), subject.toString(), predicate.toString(),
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
                    findings.add(new Finding(Kind.VALUE, part.info().toString(), subject.toString(), predicate.toString(), Finding.Value.of(old),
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

        /** The inputs. Results refer to very many objects, and a calculation makes them again. */
        private List<Node> graphs(UUID commit, Map<Node, WorkingData> data) {
            return data.values().stream().filter(item -> !roles.isResult(dataset, commit, item)).map(item -> item.part().model()).filter(ObjectReader::isSafe).toList();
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
            return graphs.isEmpty() || objects.isEmpty() ? Set.of() : construct(dataset, commit, objects, "CONSTRUCT { ?s a ?t } { VALUES ?g { " + ObjectReader.values(graphs)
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
