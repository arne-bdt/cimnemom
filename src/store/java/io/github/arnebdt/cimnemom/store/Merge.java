package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.RevertChoice;
import io.github.arnebdt.cimnemom.version.RevertChoice.Keep;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException.Conflict;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.core.Quad;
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
        var theirChanges = base.changesTo(theirs);
        theirChanges.graphs().forEach((graph, their) -> {
            var our = ourChanges.get(graph);
            if (our == null) {
                result.changes().take(graph, theirChanges);
            } else if (our.equals(their)) {
                return;
            } else if (keep.stream().anyMatch(graph.toString()::startsWith)) {
                result.kept().add(graph);
            } else {
                sorted(conflicts(our, their).stream().map(property -> property.conflict(graph))).forEach(conflicts::add);
                add(our, their, result.changes().in(graph));
            }
        });
        return new Result(ours.effective(result.changes()), result.kept());
    }

    /** Add the changes of the other side that our side does not have. */
    private static void add(GraphChange our, GraphChange their, GraphChange result) {
        their.additions().stream().filter(t -> !our.additions().contains(t)).forEach(result::add);
        their.deletions().stream().filter(t -> !our.deletions().contains(t)).forEach(result::delete);
    }

    /**
     * Merge the state before a commit into the present state. The base is the state of this commit.
     *
     * @param choices the decisions of the client. They apply first, and the merge applies to all other data.
     */
    // [impl->dsn~revert-choices~1]
    static Result revert(DatasetState base, DatasetState ours, DatasetState theirs, List<String> keep, List<RevertChoice> choices,
                         List<Conflict> conflicts) {
        var ourChanges = base.changesTo(ours).graphs();
        var theirChanges = base.changesTo(theirs);
        var states = List.of(base, ours, theirs);
        var open = choices.stream().collect(Collectors.groupingBy(choice -> choice.graph().equals(Commit.DEFAULT_GRAPH) ? Quad.defaultGraphIRI.toString() : choice.graph()));
        var result = new Result(new Changes(), new HashSet<>());
        theirChanges.graphs().forEach((graph, their) -> {
            var our = ourChanges.getOrDefault(graph, new GraphChange());
            var chosen = open.remove(graph.toString());
            boolean isPart = isSame(states, state -> state.contains(graph));
            if (chosen == null) {
                if (our.isEmpty()) {
                    result.changes().take(graph, theirChanges);
                    return;
                }
                if (our.equals(their)) {
                    return;
                }
                if (keep.stream().anyMatch(graph.toString()::startsWith)) {
                    result.kept().add(graph);
                    return;
                }
            }
            var scope = Scope.of(chosen == null ? List.of() : chosen, their, isPart, subject -> isPart(states, graph, subject));
            if (scope.graph() != null) {
                if (scope.graph() == Keep.BEFORE) {
                    result.changes().graphs().putAll(ours.changesTo(theirs, graph::equals).graphs());
                }
                return;
            }
            var ourRest = scope.without(our);
            var theirRest = scope.without(their);
            var found = conflicts(ourRest, theirRest);
            // Each conflict must be a possible choice. Thus it cannot name a property that the commit did not change.
            var possible = found.isEmpty() ? Set.<Property>of() : byProperty(theirRest).keySet();
            sorted(found.stream().map(property -> !isPart ? new Conflict(graph.toString(), null, null)
                    : possible.contains(property) && isPart(states, graph, property.subject()) ? property.conflict(graph) : new Conflict(graph.toString(), property.subject().toString(), null))
                    .distinct()).forEach(conflicts::add);
            var change = result.changes().in(graph);
            add(ourRest, theirRest, change);
            scope.before().forEach(property -> restore(ours.graph(graph), theirs.graph(graph), property, change));
        });
        if (!open.isEmpty()) {
            throw notChanged(open.values().iterator().next().getFirst());
        }
        return new Result(ours.effective(result.changes()), result.kept());
    }

    private static VersionException notChanged(RevertChoice choice) {
        return new VersionException(Code.INVALID, "The commit did not change the data of this choice: " + choice.name());
    }

    private static boolean isSame(List<DatasetState> states, Predicate<DatasetState> test) {
        return states.stream().map(test::test).distinct().count() == 1;
    }

    /** Tell if a client can decide about a part of the object. If one side made or deleted the object, a part of it could stay. */
    private static boolean isPart(List<DatasetState> states, Node graph, Node subject) {
        return isSame(states, state -> state.graph(graph).contains(subject, Node.ANY, Node.ANY))
                && isSame(states, state -> state.graph(graph).contains(subject, RDF.type.asNode(), Node.ANY));
    }

    /** Make the data of an object or a property the same as before. */
    private static void restore(Graph now, Graph before, Property property, GraphChange change) {
        var predicate = property.predicate() == null ? Node.ANY : property.predicate();
        now.stream(property.subject(), predicate, Node.ANY).filter(t -> !before.contains(t)).forEach(change::delete);
        before.stream(property.subject(), predicate, Node.ANY).filter(t -> !now.contains(t)).forEach(change::add);
    }

    /**
     * The choices for one graph.
     *
     * @param graph   the choice for the complete graph, or null
     * @param objects the choices for objects and properties. The predicate of an object is null.
     */
    private record Scope(Keep graph, Map<Property, Keep> objects) {

        private static Scope of(List<RevertChoice> choices, GraphChange their, boolean permitsParts, Predicate<Node> isPart) {
            if (choices.stream().anyMatch(RevertChoice::isForGraph)) {
                if (choices.size() > 1) {
                    throw twice(choices.stream().filter(RevertChoice::isForGraph).findFirst().orElseThrow());
                }
                return new Scope(choices.getFirst().keep(), Map.of());
            }
            if (choices.isEmpty()) {
                return new Scope(null, Map.of());
            }
            if (!permitsParts) {
                throw new VersionException(Code.INVALID, "One side made or deleted the complete graph. Make a choice for the graph, and not for a part of it: "
                        + choices.getFirst().name());
            }
            var names = new HashMap<String, Property>();
            Stream.concat(their.additions().stream(), their.deletions().stream()).forEach(t -> {
                names.putIfAbsent(key(t.getSubject().toString(), null), new Property(t.getSubject(), null));
                names.putIfAbsent(key(t.getSubject().toString(), t.getPredicate().toString()), new Property(t.getSubject(), t.getPredicate()));
            });
            var objects = new HashMap<Property, Keep>();
            for (var choice : choices) {
                var property = names.get(key(choice.subject(), choice.predicate()));
                if (property == null) {
                    throw notChanged(choice);
                }
                if (property.predicate() != null && !isPart.test(property.subject())) {
                    throw new VersionException(Code.INVALID, "One side made or deleted the complete object. Make a choice for the object, and not for a property: " + choice.name());
                }
                if (objects.put(property, choice.keep()) != null) {
                    throw twice(choice);
                }
            }
            for (var choice : choices) {
                if (choice.predicate() != null && objects.containsKey(names.get(key(choice.subject(), null)))) {
                    throw twice(choice);
                }
            }
            return new Scope(null, objects);
        }

        private static String key(String subject, String predicate) {
            return predicate == null ? subject : subject + "\n" + predicate;
        }

        private static VersionException twice(RevertChoice choice) {
            return new VersionException(Code.INVALID, "There is more than one choice for the same data: " + choice.name());
        }

        private boolean contains(Triple t) {
            return objects.containsKey(new Property(t.getSubject(), null)) || objects.containsKey(new Property(t.getSubject(), t.getPredicate()));
        }

        /** The changes that no choice applies to. */
        private GraphChange without(GraphChange change) {
            return objects.isEmpty() ? change : new GraphChange(change.additions().stream().filter(t -> !contains(t)).collect(Collectors.toSet()),
                    change.deletions().stream().filter(t -> !contains(t)).collect(Collectors.toSet()));
        }

        private Stream<Property> before() {
            return objects.entrySet().stream().filter(entry -> entry.getValue() == Keep.BEFORE).map(Map.Entry::getKey);
        }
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
                    .map(property -> property.conflict(graph))
                    .forEach(conflicts::add);
            result.changes().take(graph, one.changes());
        }
        return result;
    }

    private static void addDifference(Set<Triple> one, Set<Triple> other, Set<Triple> difference) {
        one.stream().filter(t -> !other.contains(t)).forEach(difference::add);
        other.stream().filter(t -> !one.contains(t)).forEach(difference::add);
    }

    private record Property(Node subject, Node predicate) {

        private Conflict conflict(Node graph) {
            return new Conflict(graph.toString(), subject.toString(), predicate.toString());
        }
    }

    private static Stream<Conflict> sorted(Stream<Conflict> conflicts) {
        return conflicts.sorted(Comparator.comparing(Conflict::toString));
    }

    private static Set<Property> conflicts(GraphChange our, GraphChange their) {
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
        return found;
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
