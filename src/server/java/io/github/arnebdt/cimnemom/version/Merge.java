package io.github.arnebdt.cimnemom.version;

import io.github.arnebdt.cimnemom.version.VersionException.Conflict;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;

/** The three-way merge of two changes that have the same base. */
// [impl->dsn~three-way-merge~2]
final class Merge {

    private Merge() {
    }

    /**
     * Find the changes that bring "theirs" into "ours". Conflicts go into the list.
     *
     * <p>If only one side changed a graph, the result contains the graph of this side, also with its model header.
     */
    static Changes merge(DatasetState base, DatasetState ours, DatasetState theirs, List<Conflict> conflicts) {
        var ourChanges = base.changesTo(ours).graphs();
        var result = new Changes();
        base.changesTo(theirs).graphs().forEach((graph, their) -> {
            var our = ourChanges.get(graph);
            if (our == null) {
                result.graphs().put(graph, their);
            } else if (!our.equals(their)) {
                if (ours.contains(graph) && theirs.contains(graph) || !isModelPart(graph, base, ours, theirs)) {
                    mergeGraph(graph, base, ours, theirs, our, their, result.in(graph), conflicts);
                } else {
                    // One side deleted the graph, and the other side changed it.
                    conflicts.add(new Conflict(graph.toString(), null, null));
                }
            }
        });
        return result;
    }

    private static boolean isModelPart(Node graph, DatasetState... states) {
        return Stream.of(states).anyMatch(state -> ModelHeaders.model(state.graph(graph)).isPresent());
    }

    private static void mergeGraph(Node graph, DatasetState base, DatasetState ours, DatasetState theirs,
                                   GraphChange our, GraphChange their, GraphChange result, List<Conflict> conflicts) {
        var ourModel = ModelHeaders.model(ours.graph(graph)).orElse(null);
        var theirModel = ModelHeaders.model(theirs.graph(graph)).orElse(null);
        if (ourModel != null && theirModel != null) {
            // Each side gave a new IRI to the model. Compare the headers as if they had the same IRI.
            var baseModel = ModelHeaders.model(base.graph(graph)).orElse(null);
            our = ModelHeaders.rename(our, baseModel, ourModel, ourModel);
            their = ModelHeaders.rename(their, baseModel, theirModel, ourModel);
        }
        findConflicts(graph, our, their, conflicts);
        var ourChange = our;
        their.additions().stream().filter(t -> !ourChange.additions().contains(t)).forEach(result::add);
        their.deletions().stream().filter(t -> !ourChange.deletions().contains(t)).forEach(result::delete);
    }

    /**
     * Combine the results of merges with different bases. Two versions can have more than one newest common commit
     * after merges in the two directions. A property is a conflict if its value depends on the selected base.
     */
    static Changes combine(DatasetState ours, Changes one, Changes other, List<Conflict> conflicts) {
        var result = new Changes();
        var graphs = new HashSet<>(one.graphs().keySet());
        graphs.addAll(other.graphs().keySet());
        for (var graph : graphs) {
            var ourModel = ModelHeaders.model(ours.graph(graph)).orElse(null);
            // The header can have a different IRI for each base. Compare the headers as if they had the same IRI.
            var first = ModelHeaders.rename(one.in(graph), ourModel, newModel(one.in(graph)), ourModel);
            var second = ModelHeaders.rename(other.in(graph), ourModel, newModel(other.in(graph)), ourModel);
            var difference = new HashSet<Triple>();
            addDifference(first.additions(), second.additions(), difference);
            addDifference(first.deletions(), second.deletions(), difference);
            difference.stream().map(t -> new Property(t.getSubject(), t.getPredicate())).distinct()
                    .map(p -> new Conflict(graph.toString(), p.subject().toString(), p.predicate().toString()))
                    .forEach(conflicts::add);
            // If the two sides changed the graph for one of the bases, the commit must make a new header.
            result.graphs().put(graph, newModel(one.in(graph)) == null ? one.in(graph) : other.in(graph));
        }
        return result;
    }

    private static Node newModel(GraphChange change) {
        return change.additions().stream().filter(ModelHeaders::isFullModel).map(Triple::getSubject).findFirst().orElse(null);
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
