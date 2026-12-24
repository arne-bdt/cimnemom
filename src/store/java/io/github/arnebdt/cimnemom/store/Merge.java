package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.VersionException.Conflict;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;

/** The three-way merge of two changes that have the same base. */
// [impl->dsn~three-way-merge~3]
final class Merge {

    private Merge() {
    }

    /**
     * The changes that bring "theirs" into "ours".
     *
     * @param kept the graphs that both sides changed, and that the client merges
     */
    record Result(Changes changes, Set<Node> kept) {
    }

    /** Merge the changes. If only one side changed a graph, the result contains the graph of this side. */
    static Result merge(DatasetState base, DatasetState ours, DatasetState theirs, List<String> keep, List<Conflict> conflicts) {
        var ourChanges = base.changesTo(ours).graphs();
        var result = new Result(new Changes(), new HashSet<>());
        base.changesTo(theirs).graphs().forEach((graph, their) -> {
            var our = ourChanges.get(graph);
            if (our == null) {
                result.changes().graphs().put(graph, their);
            } else if (our.equals(their)) {
                return;
            } else if (keep.stream().anyMatch(graph.toString()::startsWith)) {
                result.kept().add(graph);
            } else {
                findConflicts(graph, our, their, conflicts);
                var change = result.changes().in(graph);
                their.additions().stream().filter(t -> !our.additions().contains(t)).forEach(change::add);
                their.deletions().stream().filter(t -> !our.deletions().contains(t)).forEach(change::delete);
            }
        });
        return new Result(ours.effective(result.changes()), result.kept());
    }

    /**
     * Combine the results of merges with different bases. Two versions can have more than one newest common commit
     * after merges in the two directions. A property is a conflict if its value depends on the selected base.
     */
    static Result combine(Result one, Result other, List<Conflict> conflicts) {
        var result = new Result(new Changes(), new HashSet<>(one.kept()));
        result.kept().addAll(other.kept());
        var graphs = new HashSet<>(one.changes().graphs().keySet());
        graphs.addAll(other.changes().graphs().keySet());
        graphs.removeAll(result.kept());
        for (var graph : graphs) {
            var first = one.changes().in(graph);
            var second = other.changes().in(graph);
            var difference = new HashSet<Triple>();
            addDifference(first.additions(), second.additions(), difference);
            addDifference(first.deletions(), second.deletions(), difference);
            difference.stream().map(t -> new Property(t.getSubject(), t.getPredicate())).distinct()
                    .map(p -> new Conflict(graph.toString(), p.subject().toString(), p.predicate().toString()))
                    .forEach(conflicts::add);
            result.changes().graphs().put(graph, first);
        }
        return result;
    }

    private static void addDifference(Set<Triple> one, Set<Triple> other, Set<Triple> difference) {
        one.stream().filter(t -> !other.contains(t)).forEach(difference::add);
        other.stream().filter(t -> !one.contains(t)).forEach(difference::add);
    }

    private record Property(Node subject, Node predicate) {
    }

    private static void findConflicts(Node graph, GraphChange our, GraphChange their, List<Conflict> conflicts) {
        var ourProperties = byProperty(our);
        var theirProperties = byProperty(their);
        var found = new HashSet<Property>();
        theirProperties.forEach((property, change) -> {
            var ourChange = ourProperties.get(property);
            // The same property has a different new value, or only one side deletes it.
            if (ourChange != null && !ourChange.equals(change)) {
                found.add(property);
            }
        });
        findChangesOfDeletedObjects(our, theirProperties.keySet(), their, found);
        findChangesOfDeletedObjects(their, ourProperties.keySet(), our, found);
        found.stream()
                .map(p -> new Conflict(graph.toString(), p.subject().toString(), p.predicate().toString()))
                .sorted((a, b) -> a.toString().compareTo(b.toString()))
                .forEach(conflicts::add);
    }

    /** One side deletes an object, and the other side adds a value to the same object. */
    private static void findChangesOfDeletedObjects(GraphChange deleting, Set<Property> changed, GraphChange other,
                                                    Set<Property> found) {
        var deleted = new HashSet<Node>();
        deleting.deletions().stream().filter(Merge::isType).map(Triple::getSubject).forEach(deleted::add);
        deleting.additions().stream().filter(Merge::isType).map(Triple::getSubject).forEach(deleted::remove);
        if (deleted.isEmpty()) {
            return;
        }
        other.additions().stream()
                .filter(t -> deleted.contains(t.getSubject()))
                .map(t -> new Property(t.getSubject(), t.getPredicate()))
                .filter(changed::contains)
                .forEach(found::add);
    }

    private static boolean isType(Triple triple) {
        return triple.getPredicate().equals(RDF.type.asNode());
    }

    private static Map<Property, GraphChange> byProperty(GraphChange change) {
        var properties = new HashMap<Property, GraphChange>();
        change.additions().forEach(t -> get(properties, t).additions().add(t));
        change.deletions().forEach(t -> get(properties, t).deletions().add(t));
        return properties;
    }

    private static GraphChange get(Map<Property, GraphChange> properties, Triple t) {
        return properties.computeIfAbsent(new Property(t.getSubject(), t.getPredicate()), p -> new GraphChange());
    }

}
