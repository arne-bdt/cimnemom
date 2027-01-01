package io.github.arnebdt.cimnemom.core.store;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * Puts the changes from "base" to "mine" into the graph "now". It compares each property of each object. A blank node belongs to the object that
 * refers to it. An object exists if it has a statement.
 */
final class GraphMerge {

    /** Decides about a conflict. */
    interface Decisions {
        /** @return true if "mine" applies. Without a decision, the result is false */
        boolean isMine(Node subject, Node predicate, Set<Triple> base, Set<Triple> now, Set<Triple> mine);
    }

    private final Graph base;
    private final Graph now;
    private final Graph mine;
    private final Decisions decisions;
    private final Set<Triple> added = new HashSet<>();
    private final Set<Triple> removed = new HashSet<>();

    private GraphMerge(Graph base, Graph now, Graph mine, Decisions decisions) {
        this.base = base;
        this.now = now;
        this.mine = mine;
        this.decisions = decisions;
    }

    /** The difference from "now" to the result. */
    static Difference merge(Graph base, Graph now, Graph mine, Decisions decisions) {
        var merge = new GraphMerge(base, now, mine, decisions);
        var saved = changes(base, now);
        changes(base, mine).forEach((subject, predicates) -> merge.object(subject, predicates, saved.getOrDefault(subject, Set.of())));
        merge.keepShared();
        var result = new Difference(Difference.newGraph(), Difference.newGraph());
        merge.added.stream().filter(triple -> !merge.removed.contains(triple)).forEach(result.added()::add);
        merge.removed.stream().filter(triple -> !merge.added.contains(triple)).forEach(result.removed()::add);
        return result;
    }

    private void object(Node subject, Set<Node> changed, Set<Node> saved) {
        boolean isInNow = exists(now, subject);
        if (!saved.isEmpty() && exists(base, subject) && isInNow != exists(mine, subject)) {
            take(subject, null, true);
            return;
        }
        var equal = new EqualValues(now, mine);
        for (var predicate : changed) {
            if (!saved.contains(predicate)) {
                take(subject, predicate, false);
            } else if (!equal.test(subject, predicate)) {
                take(subject, predicate, true);
            }
        }
    }

    private void take(Node subject, Node predicate, boolean isConflict) {
        var old = statements(now, subject, predicate);
        var next = statements(mine, subject, predicate);
        if (!isConflict || decisions.isMine(subject, predicate, statements(base, subject, predicate), old, next)) {
            removed.addAll(old);
            added.addAll(next);
        }
    }

    /** The content of a blank node stays if a statement in the result still refers to it. Then the nodes in this content stay too. */
    private void keepShared() {
        while (removed.removeIf(triple -> triple.getSubject().isBlank() && now.stream(Node.ANY, Node.ANY, triple.getSubject()).anyMatch(reference -> !removed.contains(reference)))) {
            // Each round can find the next level.
        }
    }

    private static boolean exists(Graph graph, Node subject) {
        return graph.contains(subject, Node.ANY, Node.ANY);
    }

    /** The statements of a property or of a complete object, with the content of their blank nodes. */
    private static Set<Triple> statements(Graph graph, Node subject, Node predicate) {
        var found = new LinkedHashSet<Triple>(graph.find(subject, predicate == null ? Node.ANY : predicate, Node.ANY).toList());
        var open = new HashSet<>(found);
        while (!open.isEmpty()) {
            var next = new HashSet<Triple>();
            open.stream().map(Triple::getObject).filter(Node::isBlank).forEach(blank -> graph.find(blank, Node.ANY, Node.ANY).filterKeep(found::add).forEachRemaining(next::add));
            open = next;
        }
        return found;
    }

    /** The changed properties of each object, without the values that only have a different form. */
    private static Map<Node, Set<Node>> changes(Graph from, Graph to) {
        var difference = Difference.between(from, to);
        var changes = new HashMap<Node, Set<Node>>();
        add(difference.removed(), from, changes);
        add(difference.added(), to, changes);
        var equal = new EqualValues(from, to);
        changes.forEach((subject, predicates) -> predicates.removeIf(predicate -> equal.test(subject, predicate)));
        changes.values().removeIf(Set::isEmpty);
        return changes;
    }

    private static void add(Graph statements, Graph graph, Map<Node, Set<Node>> changes) {
        statements.find().forEachRemaining(triple -> {
            var property = owner(triple, graph);
            changes.computeIfAbsent(property.getSubject(), subject -> new HashSet<>()).add(property.getPredicate());
        });
    }

    /** The statement of an object that directly or indirectly refers to the blank node of this statement. */
    private static Triple owner(Triple statement, Graph graph) {
        var seen = new HashSet<Node>();
        var open = new ArrayDeque<>(List.of(statement));
        while (!open.isEmpty()) {
            var next = open.remove();
            if (!next.getSubject().isBlank()) {
                return next;
            }
            if (seen.add(next.getSubject())) {
                graph.find(Node.ANY, Node.ANY, next.getSubject()).forEachRemaining(open::add);
            }
        }
        return statement;
    }
}
