package io.github.arnebdt.cimnemom.nmm.project;

import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges.Content;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Roles;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.project.Finding.Kind;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.Since;
import io.github.arnebdt.cimnemom.nmm.store.ObjectReader;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.text.RequestTexts;
import io.github.arnebdt.cimnemom.text.WorkTime;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException.Conflict;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Instant;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;
import org.springframework.stereotype.Component;

/**
 * Calculates the changes of a project for a different version of the grid. The two sides change the same graphs, because master data has no times.
 *
 * <p>The calculation reads only the objects that the project changes, and not the complete graphs. Values are equal as {@link EqualValues} tells.
 */
// [impl->dsn~project-transfer~5]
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

        /** @throws VersionException if a person must decide about a conflict */
        Content requireNoConflict() {
            if (!conflicts().isEmpty()) {
                throw new VersionException(Code.MERGE_CONFLICT, "The two sides changed the same data in different ways. Use the newest data of the parent in the project, and select a side for each conflict. In a different branch, change the data there.",
                        conflicts().stream().map(finding -> new Conflict(finding.graph(), finding.subject(), finding.predicate())).toList());
            }
            return content;
        }
    }

    private final StoreClient store;
    private final WorkingDataCache workingData;
    private final Register register;
    private final Roles roles;
    /** A project that imports a complete model refers to very many objects. */
    private final int maxReferences;

    Transfer(StoreClient store, WorkingDataCache workingData, Register register, Roles roles, NmmSettings settings) {
        this.register = register;
        this.maxReferences = settings.projectReferences();
        this.store = store;
        this.workingData = workingData;
        this.roles = roles;
    }

    /**
     * The changes that the project gets on top of a newer version of its parent. Data that only the project changed stays exactly the same.
     *
     * @param target the version that gets the changes
     */
    public Result update(String dataset, Since project, UUID target, Collection<Choice> choices) {
        return calculate(dataset, project, target, workingData.of(dataset, target), choices, false);
    }

    /**
     * The changes that the parent gets from the project. The parent keeps its last exchanged model, because the receivers of its exports know this model, and
     * because the scenario time of a planned model must not decide about later imports into the parent.
     *
     * @param now all working data of the target. A caller with many projects does not read it again for each of them.
     */
    // [impl->dsn~master-data-projects~3]
    Result merge(String dataset, Since project, UUID target, Map<Node, WorkingData> now) {
        return calculate(dataset, project, target, now, List.of(), true);
    }

    private Result calculate(String dataset, Since project, UUID target, Map<Node, WorkingData> now, Collection<Choice> choices, boolean isMerge) {
        try (var request = new RequestTexts("The comparison of a project")) {
            return new Calculation(dataset, project, target, now, choices, isMerge, request).result();
        }
    }

    private List<Triple> construct(String dataset, UUID commit, Collection<Node> objects, String query) {
        return new ObjectReader(store, dataset, commit).construct(objects, query);
    }

    /** Some objects of one version, together with their blank nodes. */
    private record Objects(Graph graph) {

        static Objects of(Collection<Triple> triples) {
            var graph = GraphMemFactory.createDefaultGraphSameTerm();
            triples.forEach(graph::add);
            return new Objects(graph);
        }

        Objects after(GraphChange change) {
            return of(Stream.concat(graph.stream().filter(triple -> !change.deletions().contains(triple)), change.additions().stream()).toList());
        }

        Set<Node> values(Node subject, Node predicate) {
            return graph.find(subject, predicate, Node.ANY).mapWith(Triple::getObject).toSet();
        }

        Set<Node> predicates(Node subject) {
            return graph.find(subject, Node.ANY, Node.ANY).mapWith(Triple::getPredicate).toSet();
        }

        /** The statements with these properties, and the content of their blank nodes. */
        Set<Triple> statements(Node subject, Collection<Node> predicates) {
            var result = new HashSet<Triple>();
            predicates.forEach(predicate -> graph.find(subject, predicate, Node.ANY).forEach(triple -> EqualValues.add(result, triple, graph)));
            return result;
        }
    }

    /** The information about one graph at the common commit and in the project. */
    private record Versions(WorkingData before, WorkingData own) {
    }

    /**
     * Some changed objects of one graph.
     *
     * @param change the changes of these objects, or null if the service must read the content in the project, because there are blank nodes
     */
    private record Batch(Part part, List<Node> objects, GraphChange change) {
    }

    /** The content of some objects in the three versions. */
    private record Contents(Objects old, Objects mine, Objects current) {
    }

    /** One calculation. Each graph, and each part of a large graph, is the work of one thread. */
    private final class Calculation {
        private final String dataset;
        private final Since project;
        private final UUID target;
        private final boolean isMerge;
        private final RequestTexts request;
        /** The changes of the project without the values that only have a different form. */
        private final Changes real;
        private final Map<List<String>, Side> choices = new HashMap<>();
        private final Map<Node, WorkingData> now;
        private final Map<Part, Versions> versions = new ConcurrentHashMap<>();
        private final Changes changes = new Changes();
        private final Set<Part> unchanged = new HashSet<>();
        private final List<Finding> findings = new ArrayList<>();
        private final Set<Node> deleted = new HashSet<>();

        Calculation(String dataset, Since project, UUID target, Map<Node, WorkingData> now, Collection<Choice> choices, boolean isMerge, RequestTexts request) {
            this.now = now;
            this.dataset = dataset;
            this.project = project;
            this.target = target;
            this.isMerge = isMerge;
            this.request = request;
            this.real = EqualValues.withoutEqual(project.changes());
            choices.forEach(choice -> this.choices.put(key(choice.graph(), choice.subject(), choice.predicate()), choice.use()));
        }

        private static List<String> key(String graph, String subject, String predicate) {
            return Arrays.asList(graph, subject, predicate);
        }

        Result result() {
            var graphs = project.changes().graphs().entrySet().stream().filter(entry -> !entry.getValue().isEmpty()).map(Map.Entry::getKey).toList();
            var parts = graphs.stream().flatMap(graph -> Part.of(graph).stream()).distinct().toList();
            work(work -> graphs.stream().filter(graph -> Part.of(graph).isEmpty()).forEach(work::other));
            GraphTasks.forEach(parts, part -> new Versions(workingData.of(dataset, project.base(), part.model()), workingData.of(dataset, project.version(), part.model())), versions::put);
            var shared = new ConcurrentLinkedQueue<Part>();
            GraphTasks.forEach(parts, part -> work(work -> {
                if (!work.isInBoth(part)) {
                    return;
                }
                if (!isSame(part)) {
                    shared.add(part);
                } else if (isMerge) {
                    work.copy(real, part.model());
                } else {
                    work.copy(part);
                    return;
                }
                work.mergeInfo(part);
            }));
            merge(shared.stream().filter(part -> real.graphs().containsKey(part.model()) && !real.graphs().get(part.model()).isEmpty()).toList());
            if (!isMerge) {
                findReferences();
            }
            changes.graphs().values().removeIf(GraphChange::isEmpty);
            return new Result(new Content(changes, unchanged), findings.stream().distinct()
                    .sorted(Comparator.comparing(Finding::kind).thenComparing(f -> f.graph() + " " + f.subject() + " " + f.predicate())).toList());
        }

        private boolean isSame(Part part) {
            var old = versions.get(part).before();
            var current = now.get(part.model());
            return old != null && current != null && old.revision() != null && old.revision().equals(current.revision());
        }

        private static Set<Node> deletedObjects(GraphChange change) {
            var result = change.deletions().stream().filter(t -> t.getPredicate().equals(TYPE)).map(Triple::getSubject).collect(Collectors.toSet());
            change.additions().stream().filter(t -> t.getPredicate().equals(TYPE)).map(Triple::getSubject).forEach(result::remove);
            return result;
        }

        /** Merge the changes of some graphs with the changes of the target. A complete model can change each object of a large graph. */
        // [impl->dsn~master-data-projects~3]
        private void merge(List<Part> parts) {
            var batches = new ConcurrentLinkedQueue<Batch>();
            GraphTasks.forEach(parts, part -> owners(part.model(), real.graphs().get(part.model())), (part, objects) -> batches.addAll(batches(part, objects)));
            GraphTasks.forEach(batches, batch -> {
                var old = objects(project.base(), batch);
                return new Contents(old, batch.change() == null ? objects(project.version(), batch) : old.after(batch.change()), objects(target, batch));
            }, (batch, found) -> work(work -> batch.objects().forEach(object -> work.merge(batch.part().model(), object, found.old(), found.mine(), found.current()))));
        }

        private List<Batch> batches(Part part, Set<Node> objects) {
            var change = real.graphs().get(part.model());
            boolean hasBlank = Stream.of(change.additions(), change.deletions()).flatMap(Set::stream).anyMatch(t -> t.getSubject().isBlank() || t.getObject().isBlank());
            var batches = ObjectReader.batches(objects).stream().map(batch -> new Batch(part, batch, hasBlank ? null : new GraphChange())).toList();
            if (!hasBlank) {
                var batchOf = new HashMap<Node, GraphChange>();
                batches.forEach(batch -> batch.objects().forEach(object -> batchOf.put(object, batch.change())));
                change.additions().forEach(t -> batchOf.get(t.getSubject()).add(t));
                change.deletions().forEach(t -> batchOf.get(t.getSubject()).delete(t));
            }
            return batches;
        }

        private Objects objects(UUID commit, Batch batch) {
            return Objects.of(new ObjectReader(store, dataset, commit).complete(batch.part().model(), batch.objects()));
        }

        /** The changed objects. A blank node is a part of the object that refers to it. */
        private Set<Node> owners(Node graph, GraphChange change) {
            var subjects = Stream.of(change.additions(), change.deletions()).flatMap(Set::stream).map(Triple::getSubject).collect(Collectors.toSet());
            if (subjects.stream().noneMatch(Node::isBlank)) {
                return subjects;
            }
            var users = new HashMap<Node, Node>();
            for (var commit : List.of(project.base(), project.version())) {
                store.construct(dataset, commit, "CONSTRUCT { ?s ?p ?o } { GRAPH <" + graph.getURI() + "> { ?s ?p ?o FILTER(isBlank(?o)) } }").find()
                        .forEach(t -> users.put(t.getObject(), t.getSubject()));
            }
            return subjects.stream().map(subject -> owner(subject, users)).collect(Collectors.toSet());
        }

        private static Node owner(Node subject, Map<Node, Node> users) {
            var done = new HashSet<Node>();
            var owner = subject;
            while (owner.isBlank() && users.containsKey(owner) && done.add(owner)) {
                owner = users.get(owner);
            }
            return owner;
        }

        private void work(Consumer<Work> action) {
            var work = new Work();
            action.accept(work);
            synchronized (this) {
                work.changes.graphs().forEach((graph, change) -> {
                    var known = changes.graphs().putIfAbsent(graph, change);
                    if (known != null) {
                        change.deletions().forEach(known::delete);
                        change.additions().forEach(known::add);
                    }
                });
                unchanged.addAll(work.unchanged);
                findings.addAll(work.findings);
                deleted.addAll(work.deleted);
            }
        }

        /** The work of one thread, and its results. */
        private final class Work {
            private final EqualValues values = new EqualValues(new WorkTime(request));
            private final Changes changes = new Changes();
            private final Set<Part> unchanged = new HashSet<>();
            private final List<Finding> findings = new ArrayList<>();
            private final Set<Node> deleted = new HashSet<>();

            /** If the project made the data, or if one side deleted it, there is nothing to compare. Then this method takes one side, or it adds a conflict. */
            private boolean isInBoth(Part part) {
                var old = versions.get(part).before();
                var mine = versions.get(part).own();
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

            /** Only the project changed this data. */
            private void copy(Part part) {
                copy(project.changes(), part.model());
                copy(project.changes(), part.info());
                if (!isMerge || isExchangedForNow(versions.get(part).own())) {
                    unchanged.add(part);
                } else {
                    changes.in(part.info()).additions().removeIf(t -> WorkingData.IMPORT.contains(t.getPredicate()));
                }
            }

            /**
             * Test if the data has a last imported model that is not for a later time. Then the parent gets exactly this model. A planned model must not decide
             * about the deliveries before its time.
             */
            // [impl->dsn~master-data-projects~3]
            private boolean isExchangedForNow(WorkingData data) {
                var entry = data == null || data.imported() == null ? null : register.models(dataset, List.of(data.imported())).get(data.imported());
                return entry != null && !entry.isLater(Instant.now());
            }

            private void copy(Changes source, Node graph) {
                var change = source.graphs().get(graph);
                if (change != null) {
                    change.additions().forEach(changes.in(graph)::add);
                    change.deletions().forEach(changes.in(graph)::delete);
                    deleted.addAll(deletedObjects(change));
                }
            }

            /** Graphs that are not working data, for example shapes. They can contain blank nodes, thus the service compares only the complete graphs. */
            private void other(Node graph) {
                var last = store.lastChange(dataset, target, graph);
                if (last.equals(store.lastChange(dataset, project.base(), graph))) {
                    copy(project.changes(), graph);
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

            private void merge(Node graph, Node subject, Objects old, Objects mine, Objects current) {
                var changed = Stream.concat(old.predicates(subject).stream(), mine.predicates(subject).stream()).distinct().filter(predicate -> !isEqual(subject, predicate, old, mine)).toList();
                if (changed.isEmpty()) {
                    return;
                }
                var theirs = current.predicates(subject);
                boolean wasObject = !old.values(subject, TYPE).isEmpty();
                if (wasObject && mine.values(subject, TYPE).isEmpty()) {
                    boolean isFree = Stream.concat(theirs.stream(), old.predicates(subject).stream()).distinct().allMatch(predicate -> isEqual(subject, predicate, old, current));
                    if (!theirs.isEmpty() && (isFree || decide(Kind.DELETED_IN_PROJECT, graph, subject, TYPE, old.values(subject, TYPE), Set.of(), current.values(subject, TYPE)))) {
                        replace(graph, current.statements(subject, theirs), Set.of());
                        deleted.add(subject);
                    }
                } else if (wasObject && theirs.isEmpty()) {
                    if (decide(Kind.DELETED_IN_PARENT, graph, subject, TYPE, old.values(subject, TYPE), mine.values(subject, TYPE), Set.of())) {
                        replace(graph, Set.of(), mine.statements(subject, mine.predicates(subject)));
                    }
                } else {
                    changed.forEach(predicate -> mergeValues(graph, subject, predicate, old, mine, current));
                }
            }

            private boolean isEqual(Node subject, Node predicate, Objects one, Objects other) {
                return values.isEqual(one.values(subject, predicate), one.graph(), other.values(subject, predicate), other.graph());
            }

            private void mergeValues(Node graph, Node subject, Node predicate, Objects old, Objects mine, Objects current) {
                if (!isEqual(subject, predicate, mine, current) && !isEqual(subject, predicate, mine, old) && (isEqual(subject, predicate, current, old)
                        || decide(Kind.VALUE, graph, subject, predicate, old.values(subject, predicate), mine.values(subject, predicate), current.values(subject, predicate)))) {
                    replace(graph, current.statements(subject, Set.of(predicate)), mine.statements(subject, Set.of(predicate)));
                }
            }

            private void replace(Node graph, Set<Triple> old, Set<Triple> next) {
                var change = changes.in(graph);
                old.stream().filter(triple -> !next.contains(triple)).forEach(change::delete);
                next.stream().filter(triple -> !old.contains(triple)).forEach(change::add);
            }

            /** Test if the project wins. Without a decision, the conflict is a finding and the target does not change. */
            private boolean decide(Kind kind, Node graph, Node subject, Node predicate, Set<Node> old, Set<Node> mine, Set<Node> theirs) {
                var choice = choices.get(key(graph.toString(), subject.toString(), predicate.toString()));
                if (choice == null) {
                    findings.add(new Finding(kind, graph.toString(), subject.toString(), predicate.toString(), Finding.Value.of(old), Finding.Value.of(mine), Finding.Value.of(theirs), null));
                }
                return choice == Side.PROJECT;
            }

            /** The description of the data. The service calculates its own properties later, and the target keeps its last exchanged model. */
            private void mergeInfo(Part part) {
                if (!project.changes().graphs().containsKey(part.info())) {
                    return;
                }
                var subject = part.model();
                var old = new Objects(versions.get(part).before().info());
                var mine = new Objects(versions.get(part).own().info());
                var current = new Objects(now.get(subject).info());
                Stream.concat(old.predicates(subject).stream(), mine.predicates(subject).stream()).distinct().filter(predicate -> !predicate.getURI().startsWith(WorkingData.NS))
                        .forEach(predicate -> mergeValues(part.info(), subject, predicate, old, mine, current));
                // Only the import of a new version of the data changes the unknown models. Thus nobody can decide about them.
                if (isEqual(subject, WorkingData.MISSING, old, current)) {
                    mergeValues(part.info(), subject, WorkingData.MISSING, old, mine, current);
                }
                // The commits in the links come later.
                var links = links(now.get(subject));
                var before = links(versions.get(part).before());
                var own = links(versions.get(part).own());
                own.forEach((graph, link) -> {
                    if (!links.containsKey(graph) && !before.containsKey(graph)) {
                        changes.in(part.info()).add(Triple.create(subject, WorkingData.USES, link));
                    }
                });
                links.forEach((graph, link) -> {
                    if (before.containsKey(graph) && !own.containsKey(graph)) {
                        changes.in(part.info()).delete(Triple.create(subject, WorkingData.USES, link));
                    }
                });
            }

            private static Map<Node, Node> links(WorkingData data) {
                return data.links().stream().collect(Collectors.toMap(WorkingData.Link::graph, WorkingData.Link::node, (one, other) -> one));
            }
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
