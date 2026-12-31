package io.github.arnebdt.cimnemom.nmm.project;

import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Roles;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.store.ObjectReader;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.Since;
import io.github.arnebdt.cimnemom.text.RequestTexts;
import io.github.arnebdt.cimnemom.text.WorkTime;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.GraphChange;
import java.time.Instant;
import java.util.ArrayDeque;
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
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;
import org.springframework.stereotype.Component;

/**
 * A planner can change the grid in a different program and import the complete model into the project. Then the project contains a
 * new graph with a later scenario time, and this graph hides each later change of the parent. This class finds what the planner
 * changed: the differences between the new graph and the newest graph of the parent at the start of the project.
 */
// [impl->dsn~project-complete-models~3]
@Component
class CompleteModels {

    /**
     * The changes of a project without its complete models.
     *
     * @param since     the changes. The differences of a complete model are changes of the older graph.
     * @param replaced  the older graph for each complete model
     * @param different the older graph for each complete model that is too different. Its changes stay as they are.
     */
    record Prepared(Since since, Map<Node, Node> replaced, Map<Node, Node> different) {
    }

    /** With more differences, the two models probably do not use the same identifiers. */
    private final int maximum;
    private final StoreClient store;
    private final WorkingDataCache workingData;
    private final Roles roles;

    CompleteModels(StoreClient store, WorkingDataCache workingData, Roles roles, NmmSettings settings) {
        this.maximum = settings.projects().maxDifferences();
        this.store = store;
        this.workingData = workingData;
        this.roles = roles;
    }

    Prepared prepare(String dataset, Since project) {
        var series = new HashMap<String, Part>();
        for (var entry : project.changes().graphs().entrySet()) {
            var part = Part.of(entry.getKey()).filter(item -> item.model().equals(entry.getKey())).orElse(null);
            if (part != null && !entry.getValue().additions().isEmpty() && entry.getValue().deletions().isEmpty()
                    && workingData.of(dataset, project.base(), part.model()) == null) {
                // Only the newest one is visible.
                series.merge(part.series(), part, (a, b) -> a.time().compareTo(b.time()) > 0 ? a : b);
            }
        }
        if (series.isEmpty()) {
            return new Prepared(project, Map.of(), Map.of());
        }
        var before = workingData.of(dataset, project.base()).values();
        var slots = workingData.slots(dataset, project.version());
        var graphs = new HashMap<>(project.changes().graphs());
        var replaced = new HashMap<Node, Node>();
        var different = new HashMap<Node, Node>();
        for (var part : series.values()) {
            var own = workingData.of(dataset, project.version(), part.model());
            var old = before.stream().filter(data -> data.part().series().equals(part.series())).max(Comparator.comparing(CompleteModels::start)).orElse(null);
            if (own == null || old == null || !start(own).isAfter(start(old)) || !slots.isStructure(own) || roles.isResult(dataset, project.version(), own)
                    || workingData.of(dataset, project.version(), old.part().model()) == null) {
                continue;
            }
            var change = differences(dataset, project, old.part().model(), part.model());
            if (change == null) {
                different.put(part.model(), old.part().model());
                continue;
            }
            graphs.keySet().removeIf(graph -> Part.of(graph).filter(item -> item.series().equals(part.series())
                    && workingData.of(dataset, project.base(), item.model()) == null).isPresent());
            graphs.put(old.part().model(), change);
            replaced.put(part.model(), old.part().model());
        }
        var changes = new Changes();
        changes.graphs().putAll(graphs);
        return new Prepared(new Since(project.version(), project.base(), changes), replaced, different);
    }

    static Instant start(WorkingData data) {
        return data.start() == null ? Instant.MIN : data.start();
    }

    /** The changes that make the old graph at the start of the project equal to the new graph, or null if there are too many. */
    private GraphChange differences(String dataset, Since project, Node old, Node now) {
        var subjects = new HashSet<Node>();
        for (var pair : List.of(List.of(old, now), List.of(now, old))) {
            var found = store.construct(dataset, project.version(), "CONSTRUCT { ?s ?p ?o } { GRAPH <" + pair.get(0).getURI()
                    + "> { ?s ?p ?o } FILTER NOT EXISTS { GRAPH <" + pair.get(1).getURI() + "> { ?s ?p ?o } } } LIMIT " + (maximum + 1L));
            if (found.size() > maximum) {
                return null;
            }
            found.find().forEach(t -> subjects.add(t.getSubject()));
        }
        // The planner can also change the old graph in the project. Thus compare with its content at the start.
        var own = project.changes().graphs().get(old);
        if (own != null) {
            own.additions().forEach(t -> subjects.add(t.getSubject()));
            own.deletions().forEach(t -> subjects.add(t.getSubject()));
        }
        // A blank node belongs to the object that refers to it.
        subjects.removeIf(Node::isBlank);
        var before = objects(new ObjectReader(store, dataset, project.base()).objects(old, subjects));
        var after = objects(project.changes().graphs().get(now).additions().stream().filter(t -> subjects.contains(t.getSubject())).toList());
        boolean hasBlank = List.of(before, after).stream().flatMap(map -> map.values().stream()).flatMap(Set::stream).anyMatch(Node::isBlank);
        var oldGraph = hasBlank ? store.graphOrEmpty(dataset, project.base(), old) : GraphMemFactory.empty();
        var newGraph = GraphFactory.createDefaultGraph();
        if (hasBlank) {
            project.changes().graphs().get(now).additions().forEach(newGraph::add);
        }
        var change = new GraphChange();
        try (var request = new RequestTexts("The comparison of two complete models")) {
            var work = new WorkTime(request);
            after.forEach((key, values) -> values.stream().filter(value -> !hasEqual(oldGraph, before.getOrDefault(key, Set.of()), newGraph, value, work)).forEach(value -> {
                change.add(Triple.create(key.get(0), key.get(1), value));
                content(newGraph, value).find().forEach(change::add);
            }));
            before.forEach((key, values) -> values.stream().filter(value -> !hasEqual(newGraph, after.getOrDefault(key, Set.of()), oldGraph, value, work)).forEach(value -> {
                change.delete(Triple.create(key.get(0), key.get(1), value));
                content(oldGraph, value).find().forEach(change::delete);
            }));
        }
        return change;
    }

    /** The statements about a blank node and about the blank nodes in it, for example an address. For other nodes, the result is empty. */
    private static Graph content(Graph graph, Node node) {
        var result = GraphFactory.createDefaultGraph();
        var open = new ArrayDeque<>(List.of(node));
        var done = new HashSet<Node>();
        while (!open.isEmpty()) {
            var next = open.pop();
            if (next.isBlank() && done.add(next)) {
                graph.find(next, Node.ANY, Node.ANY).forEach(t -> {
                    result.add(t);
                    open.push(t.getObject());
                });
            }
        }
        return result;
    }

    private static Map<List<Node>, Set<Node>> objects(Collection<Triple> triples) {
        return triples.stream().collect(Collectors.groupingBy(t -> List.of(t.getSubject(), t.getPredicate()), Collectors.mapping(Triple::getObject, Collectors.toSet())));
    }

    /** Many programs write a number in a different form, for example 10.0 and not 10. Blank nodes are equal if their content is equal. */
    private static boolean hasEqual(Graph other, Set<Node> values, Graph own, Node value, WorkTime work) {
        if (value.isBlank()) {
            var content = content(own, value);
            return values.stream().filter(Node::isBlank).anyMatch(node -> CimXml.isEqual(content, content(other, node), work));
        }
        return values.contains(value) || value.isLiteral() && values.stream().anyMatch(value::sameValueAs);
    }

    /** Tell if the target changed a graph that a complete model of the project replaces. */
    boolean isOutdated(String dataset, Prepared project, UUID target) {
        return List.of(project.replaced(), project.different()).stream().flatMap(models -> models.values().stream()).anyMatch(old -> {
            var before = workingData.of(dataset, project.since().base(), old);
            var current = workingData.of(dataset, target, old);
            return before != null && current != null && before.revision() != null && !before.revision().equals(current.revision());
        });
    }
}
