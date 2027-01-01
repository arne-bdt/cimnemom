package io.github.arnebdt.cimnemom.core.store;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/** Compares the values of one property in two graphs by their meaning: 10 equals 10.0, and a blank node equals one with the same content. */
final class EqualValues {

    private record Pair(Node one, Node other) {
    }

    private final Graph one;
    private final Graph other;
    /** The blank nodes that a comparison already started with. A circle of blank nodes thus ends. */
    private final Set<Pair> known = new HashSet<>();

    EqualValues(Graph one, Graph other) {
        this.one = one;
        this.other = other;
    }

    boolean test(Node subject, Node predicate) {
        return test(subject, subject, predicate);
    }

    private boolean test(Node subject, Node otherSubject, Node predicate) {
        var values = values(one, subject, predicate);
        var open = new ArrayList<>(values(other, otherSubject, predicate));
        if (values.size() != open.size()) {
            return false;
        }
        // Equal terms are usual and fast. They must go first, because 10 can also be equal to 10.0.
        values.removeIf(value -> !value.isBlank() && open.remove(value));
        for (var value : values) {
            var equal = open.stream().filter(candidate -> isEqual(value, candidate)).findFirst();
            if (equal.isEmpty()) {
                return false;
            }
            open.remove(equal.get());
        }
        return true;
    }

    private boolean isEqual(Node value, Node candidate) {
        if (!value.isBlank() || !candidate.isBlank()) {
            return value.isLiteral() && candidate.isLiteral() && isEqualLiteral(value, candidate);
        }
        var pair = new Pair(value, candidate);
        if (!known.add(pair)) {
            return true;
        }
        var predicates = predicates(one, value);
        boolean isEqual = predicates.equals(predicates(other, candidate)) && predicates.stream().allMatch(predicate -> test(value, candidate, predicate));
        if (!isEqual) {
            known.remove(pair);
        }
        return isEqual;
    }

    /** Numbers are equal if all their digits are equal. Java compares a "float" only with approximately 7 digits, and a change would then disappear. */
    private static boolean isEqualLiteral(Node value, Node candidate) {
        if (value.getLiteralValue() instanceof Number && candidate.getLiteralValue() instanceof Number) {
            try {
                return new BigDecimal(value.getLiteralLexicalForm()).compareTo(new BigDecimal(candidate.getLiteralLexicalForm())) == 0;
            } catch (NumberFormatException e) {
                // For example INF. Java compares it correctly.
            }
        }
        return value.sameValueAs(candidate);
    }

    private static Set<Node> values(Graph graph, Node subject, Node predicate) {
        return graph.find(subject, predicate, Node.ANY).mapWith(Triple::getObject).toSet();
    }

    private static Set<Node> predicates(Graph graph, Node subject) {
        return graph.find(subject, Node.ANY, Node.ANY).mapWith(Triple::getPredicate).toSet();
    }
}
