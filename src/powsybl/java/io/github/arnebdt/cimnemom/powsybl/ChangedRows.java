package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.triplestore.api.PropertyBag;
import com.powsybl.triplestore.api.PropertyBags;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.regex.Pattern;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.sparql.syntax.ElementPathBlock;
import org.apache.jena.sparql.syntax.ElementSubQuery;
import org.apache.jena.sparql.syntax.ElementTriplesBlock;
import org.apache.jena.sparql.syntax.ElementVisitorBase;
import org.apache.jena.sparql.syntax.ElementWalker;

/**
 * Puts changed values into the rows of an earlier query. This is possible if the query only shows the value and does not use it for a different purpose.
 * In all other cases, there is no result, and the service must answer the query again.
 */
// [impl->dsn~powsybl-updates~5]
final class ChangedRows {

    private static final Pattern EXISTS = Pattern.compile("\\bEXISTS\\b", Pattern.CASE_INSENSITIVE);

    /** A property that some objects have now, but not before, or the opposite, or with more than one value. */
    private final Set<Node> unsafe = new HashSet<>();
    /** The new values: property, object, value. */
    private final Map<Node, Map<Node, Node>> values = new HashMap<>();
    /** The properties that at least one object lost. */
    private final Set<Node> lost = new HashSet<>();

    private ChangedRows() {
    }

    /** @param after all statements after the change */
    static ChangedRows of(Collection<Triple> deletions, Collection<Triple> additions, Graph after) {
        var result = new ChangedRows();
        var old = new HashSet<List<Node>>();
        for (var triple : deletions) {
            if (!old.add(List.of(triple.getSubject(), triple.getPredicate()))) {
                result.unsafe.add(triple.getPredicate());
            }
        }
        for (var triple : additions) {
            var property = triple.getPredicate();
            result.values.computeIfAbsent(property, key -> new HashMap<>()).put(triple.getSubject(), triple.getObject());
            // One of two values of a property can change, and the other one stays.
            if (!old.remove(List.of(triple.getSubject(), property)) || after.find(triple.getSubject(), property, Node.ANY).toList().size() != 1) {
                result.unsafe.add(property);
            }
        }
        // Statements that disappeared without a new value
        old.forEach(key -> result.lost.add(key.getLast()));
        result.unsafe.addAll(result.lost);
        return result;
    }

    boolean contain(String property) {
        var node = NodeFactory.createURI(property);
        return values.containsKey(node) || unsafe.contains(node);
    }

    /** For an absent value, PowSyBl keeps the previous one. But a new network then gets a default value. */
    boolean loseValuesExcept(String property) {
        return lost.stream().anyMatch(item -> !item.getURI().equals(property));
    }

    private record Use(String object, Node property, String value) {
    }

    /**
     * The rows after the change.
     *
     * @param text the text of a node in the given column
     * @return nothing if the service must answer the query again
     */
    Optional<PropertyBags> apply(String query, PropertyBags rows, BiFunction<String, Node, String> text) {
        var uses = new ArrayList<Use>();
        if (!find(query, uses)) {
            return Optional.empty();
        }
        if (uses.isEmpty()) {
            return Optional.of(rows);
        }
        var result = new PropertyBags(rows.stream().map(bag -> (PropertyBag) bag.clone()).toList());
        for (var use : uses) {
            var changed = new HashMap<String, String>();
            values.get(use.property()).forEach((object, value) -> changed.put(text.apply(use.object(), object), text.apply(use.value(), value)));
            for (var bag : result) {
                var value = changed.get(bag.get(use.object()));
                if (value != null) {
                    // An optional part of the query can have no result for this object.
                    if (!bag.containsKey(use.value())) {
                        return Optional.empty();
                    }
                    bag.put(use.value(), value);
                }
            }
        }
        return Optional.of(result);
    }

    /** Find the places that use a changed property. The result is false if one of them does more than to show the value. */
    private boolean find(String query, List<Use> uses) {
        var parsed = QueryFactory.create(query);
        // The walk below does not see the pattern of an EXISTS, because it is in an expression.
        if (!parsed.isSelectType() || parsed.hasAggregators() || parsed.hasLimit() || EXISTS.matcher(query).find()) {
            return false;
        }
        var isSafe = new boolean[] {true};
        ElementWalker.walk(parsed.getQueryPattern(), new ElementVisitorBase() {
            @Override
            public void visit(ElementPathBlock block) {
                block.patternElts().forEachRemaining(path -> {
                    if (path.isTriple()) {
                        check(path.asTriple());
                    } else {
                        isSafe[0] = false;
                    }
                });
            }

            @Override
            public void visit(ElementTriplesBlock block) {
                block.patternElts().forEachRemaining(this::check);
            }

            @Override
            public void visit(ElementSubQuery part) {
                // The columns of a subquery are not always columns of the result.
                var inner = new ArrayList<Use>();
                isSafe[0] &= find(part.getQuery().serialize(), inner) && inner.isEmpty();
            }

            private void check(Triple triple) {
                var property = triple.getPredicate();
                if (property.isVariable()) {
                    isSafe[0] = false;
                } else if (values.containsKey(property) || unsafe.contains(property)) {
                    var isShown = !unsafe.contains(property) && triple.getSubject().isVariable() && triple.getObject().isVariable()
                            && parsed.getResultVars().contains(triple.getSubject().getName()) && parsed.getResultVars().contains(triple.getObject().getName())
                            && count(query, triple.getObject().getName()) == (parsed.isQueryResultStar() ? 1 : 2);
                    isSafe[0] &= isShown;
                    if (isShown) {
                        uses.add(new Use(triple.getSubject().getName(), property, triple.getObject().getName()));
                    }
                }
            }
        });
        return isSafe[0];
    }

    private static long count(String query, String variable) {
        return Pattern.compile("[?$]" + Pattern.quote(variable) + "\\b").matcher(query).results().count();
    }
}
