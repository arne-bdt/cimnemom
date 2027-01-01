package io.github.arnebdt.cimnemom.nmm.project;

import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.text.RequestTexts;
import io.github.arnebdt.cimnemom.text.WorkTime;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;

/**
 * Compares values by their meaning. Many programs write a number in a different form, for example 10.0 and not 10. Each import also gives new names to
 * the blank nodes. This is not a change of the grid.
 */
// [impl->dsn~master-data-projects~3]
final class EqualValues {

    /** The blank node whose content the comparison needs. */
    private static final Node ROOT = NodeFactory.createURI("urn:x-cimnemom:root");

    private final WorkTime work;

    EqualValues(WorkTime work) {
        this.work = work;
    }

    /** The statements with the same object and the same property. */
    private record Key(Node subject, Node predicate) {
    }

    /** The changes of the models without the values that only have a different form. All other graphs stay the same. */
    static Changes withoutEqual(Changes changes) {
        try (var request = new RequestTexts("The comparison of a project")) {
            var found = new ConcurrentHashMap<Node, GraphChange>();
            GraphTasks.forEach(changes.graphs().keySet(), graph -> {
                var change = changes.graphs().get(graph);
                found.put(graph, Part.of(graph).filter(part -> part.model().equals(graph)).isPresent() ? new EqualValues(new WorkTime(request)).withoutEqual(change) : change);
            });
            var result = new Changes();
            result.graphs().putAll(found);
            return result;
        }
    }

    private GraphChange withoutEqual(GraphChange change) {
        if (change.additions().isEmpty() || change.deletions().isEmpty()) {
            return change;
        }
        var deleted = new HashMap<Key, List<Node>>();
        change.deletions().forEach(t -> deleted.computeIfAbsent(new Key(t.getSubject(), t.getPredicate()), key -> new ArrayList<>()).add(t.getObject()));
        var before = blanks(change.deletions());
        var after = blanks(change.additions());
        var same = new HashSet<Triple>();
        for (var triple : change.additions()) {
            work.step();
            var values = deleted.getOrDefault(new Key(triple.getSubject(), triple.getPredicate()), List.of());
            var old = values.stream().filter(value -> isEqual(value, before, triple.getObject(), after)).findFirst();
            old.ifPresent(value -> {
                values.remove(value);
                add(same, Triple.create(triple.getSubject(), triple.getPredicate(), value), before);
                add(same, triple, after);
            });
        }
        return same.isEmpty() ? change : new GraphChange(without(change.additions(), same), without(change.deletions(), same));
    }

    private static Set<Triple> without(Set<Triple> triples, Set<Triple> others) {
        return triples.stream().filter(triple -> !others.contains(triple)).collect(Collectors.toCollection(HashSet::new));
    }

    /** The statements about blank nodes. */
    private static Graph blanks(Set<Triple> triples) {
        var graph = GraphMemFactory.createDefaultGraphSameTerm();
        triples.stream().filter(triple -> triple.getSubject().isBlank()).forEach(graph::add);
        return graph;
    }

    /** Add a statement together with the content of its blank node. */
    static void add(Set<Triple> result, Triple triple, Graph graph) {
        result.add(triple);
        if (triple.getObject().isBlank()) {
            WorkingData.describe(graph, triple.getObject()).find().forEach(result::add);
        }
    }

    /**
     * @param of    a graph with the content of the blank nodes in the first set
     * @param other the values to compare with, and the graph with their content
     */
    boolean isEqual(Set<Node> one, Graph of, Set<Node> other, Graph otherOf) {
        if (one.size() != other.size()) {
            return false;
        }
        var open = new HashSet<>(other);
        for (var value : one) {
            work.step();
            var found = !value.isBlank() && open.contains(value) ? value : open.stream().filter(item -> isEqual(value, of, item, otherOf)).findFirst().orElse(null);
            if (!open.remove(found)) {
                return false;
            }
        }
        return true;
    }

    private boolean isEqual(Node one, Graph of, Node other, Graph otherOf) {
        if (!one.isBlank() || !other.isBlank()) {
            return one.equals(other) || one.isLiteral() && one.sameValueAs(other);
        }
        var content = content(of, one);
        return !content.isEmpty() && CimXml.isEqual(content, content(otherOf, other), work);
    }

    /** The content of a blank node. Equal numbers have the same form in it. */
    private static Graph content(Graph graph, Node blank) {
        var result = GraphMemFactory.createDefaultGraphSameTerm();
        WorkingData.describe(graph, blank).find().forEach(t -> result.add(t.getSubject().equals(blank) ? ROOT : t.getSubject(), t.getPredicate(), plain(t.getObject())));
        return result;
    }

    private static Node plain(Node value) {
        if (!value.isLiteral() || !value.getLiteral().isWellFormed() || !(value.getLiteralValue() instanceof Number)) {
            return value;
        }
        var number = value.getIndexingValue();
        return NodeFactory.createLiteralString(number.getClass().getSimpleName() + " " + number);
    }
}
