package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.triplestore.api.PropertyBag;
import com.powsybl.triplestore.api.PropertyBags;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.regex.Pattern;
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
// [impl->dsn~powsybl-updates~1]
final class ChangedRows {

    /** A property that some objects have now, but not before, or the opposite, or with more than one value. */
    private final Set<Node> unsafe = new HashSet<>();
    /** The new values: property, object, value. */
    private final Map<Node, Map<Node, Node>> values = new HashMap<>();

    private ChangedRows() {
    }

    static ChangedRows between(Set<Triple> before, Set<Triple> after) {
        var result = new ChangedRows();
        var old = new HashMap<Node, Map<Node, Integer>>();
        before.stream().filter(triple -> !after.contains(triple))
                .forEach(triple -> old.computeIfAbsent(triple.getPredicate(), key -> new HashMap<>()).merge(triple.getSubject(), 1, Integer::sum));
        after.stream().filter(triple -> !before.contains(triple)).forEach(triple -> {
            var known = old.getOrDefault(triple.getPredicate(), Map.of()).get(triple.getSubject());
            var previous = result.values.computeIfAbsent(triple.getPredicate(), key -> new HashMap<>()).put(triple.getSubject(), triple.getObject());
            if (known == null || known > 1 || previous != null) {
                result.unsafe.add(triple.getPredicate());
            }
        });
        old.forEach((property, objects) -> {
            if (!result.values.getOrDefault(property, Map.of()).keySet().containsAll(objects.keySet())) {
                result.unsafe.add(property);
            }
        });
        // One of two values of a property can change, and the other one stays.
        var seen = new HashSet<List<Node>>();
        after.stream().filter(triple -> result.values.containsKey(triple.getPredicate()))
                .filter(triple -> !seen.add(List.of(triple.getSubject(), triple.getPredicate()))).forEach(triple -> result.unsafe.add(triple.getPredicate()));
        return result;
    }

    boolean contain(String property) {
        var node = NodeFactory.createURI(property);
        return values.containsKey(node) || unsafe.contains(node);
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
        if (!parsed.isSelectType() || parsed.hasAggregators() || parsed.hasLimit()) {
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
