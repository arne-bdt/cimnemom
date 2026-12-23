package io.github.arnebdt.cimnemom.version;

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
// [impl->dsn~three-way-merge~1]
final class Merge {

    private Merge() {
    }

    /** Return the changes of "theirs" that "ours" does not contain. Conflicts go into the list. */
    static Changes merge(Changes ours, Changes theirs, List<Conflict> conflicts) {
        var result = new Changes();
        theirs.graphs().forEach((graph, their) -> {
            var our = ours.graphs().getOrDefault(graph, new GraphChange());
            findConflicts(graph, our, their, conflicts);
            their.additions().stream().filter(t -> !our.additions().contains(t)).forEach(result.in(graph)::add);
            their.deletions().stream().filter(t -> !our.deletions().contains(t)).forEach(result.in(graph)::delete);
        });
        return result;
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
