package io.github.arnebdt.cimnemom.store.query;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.ARQ;
import org.apache.jena.query.Query;
import org.apache.jena.sparql.algebra.Algebra;
import org.apache.jena.sparql.algebra.Op;
import org.apache.jena.sparql.algebra.op.OpBGP;
import org.apache.jena.sparql.algebra.op.OpExtend;
import org.apache.jena.sparql.algebra.op.OpFilter;
import org.apache.jena.sparql.algebra.op.OpGraph;
import org.apache.jena.sparql.algebra.op.OpJoin;
import org.apache.jena.sparql.algebra.op.OpLeftJoin;
import org.apache.jena.sparql.algebra.op.OpProject;
import org.apache.jena.sparql.algebra.op.OpUnion;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.engine.ExecutionContext;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.engine.binding.BindingFactory;
import org.apache.jena.sparql.expr.E_Exists;
import org.apache.jena.sparql.expr.E_NotExists;
import org.apache.jena.sparql.expr.Expr;
import org.apache.jena.sparql.expr.ExprLib;

/**
 * Calculates the result of a query exactly as the specification of SPARQL describes it, with no regard to the time. The reference engine of Jena is
 * not sufficient: it calculates the pattern of an EXISTS with the usual engine, and thus with the same error.
 *
 * @param data the dataset
 */
record LiteralEngine(DatasetGraph data) {

    List<Map<Var, Node>> select(Query query) {
        return solutions(Algebra.compile(query), data.getDefaultGraph(), Map.of());
    }

    /** @param outside the values that the specification writes into the pattern of an EXISTS. The solutions do not contain them. */
    private List<Map<Var, Node>> solutions(Op op, Graph graph, Map<Var, Node> outside) {
        var result = new ArrayList<Map<Var, Node>>();
        switch (op) {
            case OpBGP pattern -> {
                result.add(Map.of());
                for (var triple : pattern.getPattern()) {
                    var before = List.copyOf(result);
                    result.clear();
                    before.forEach(solution -> addMatches(triple, graph, outside, solution, result));
                }
            }
            case OpGraph pattern -> {
                var name = value(pattern.getNode(), outside);
                for (var names = data.listGraphNodes(); names.hasNext();) {
                    var next = names.next();
                    if (name.isVariable() || name.equals(next)) {
                        for (var solution : solutions(pattern.getSubOp(), data.getGraph(next), outside)) {
                            add(result, solution, name.isVariable() ? Map.of(Var.alloc(name), next) : Map.of());
                        }
                    }
                }
            }
            case OpJoin join -> {
                var others = solutions(join.getRight(), graph, outside);
                solutions(join.getLeft(), graph, outside).forEach(solution -> others.forEach(other -> add(result, solution, other)));
            }
            case OpLeftJoin join -> {
                var others = solutions(join.getRight(), graph, outside);
                for (var solution : solutions(join.getLeft(), graph, outside)) {
                    var found = new ArrayList<Map<Var, Node>>();
                    others.forEach(other -> add(found, solution, other));
                    found.removeIf(both -> join.getExprs() != null && !agrees(join.getExprs(), both, graph, outside));
                    result.addAll(found.isEmpty() ? List.of(solution) : found);
                }
            }
            case OpUnion union -> {
                result.addAll(solutions(union.getLeft(), graph, outside));
                result.addAll(solutions(union.getRight(), graph, outside));
            }
            case OpFilter filter -> {
                result.addAll(solutions(filter.getSubOp(), graph, outside));
                result.removeIf(solution -> !agrees(filter.getExprs(), solution, graph, outside));
            }
            case OpExtend extend -> {
                for (var solution : solutions(extend.getSubOp(), graph, outside)) {
                    var both = new HashMap<>(solution);
                    var row = row(solution, outside);
                    extend.getVarExprList().forEachVarExpr((variable, value) -> {
                        var next = ExprLib.evalOrNull(value, row, ExecutionContext.create(data, ARQ.getContext()));
                        if (next != null) {
                            both.put(variable, next.asNode());
                        }
                    });
                    result.add(both);
                }
            }
            case OpProject query -> solutions(query.getSubOp(), graph, only(outside, Set.copyOf(query.getVars())))
                    .forEach(solution -> result.add(only(solution, Set.copyOf(query.getVars()))));
            default -> throw new IllegalArgumentException("This engine does not know " + op.getName());
        }
        return result;
    }

    private boolean agrees(Iterable<Expr> expressions, Map<Var, Node> solution, Graph graph, Map<Var, Node> outside) {
        var all = new HashMap<>(outside);
        all.putAll(solution);
        var values = row(solution, outside);
        for (var expression : expressions) {
            var agrees = switch (expression) {
                case E_Exists exists -> !solutions(exists.getGraphPattern(), graph, all).isEmpty();
                case E_NotExists exists -> solutions(exists.getGraphPattern(), graph, all).isEmpty();
                default -> expression.isSatisfied(values, ExecutionContext.create(data, ARQ.getContext()));
            };
            if (!agrees) {
                return false;
            }
        }
        return true;
    }

    private static Binding row(Map<Var, Node> solution, Map<Var, Node> outside) {
        var all = new HashMap<>(outside);
        all.putAll(solution);
        var row = BindingFactory.builder();
        all.forEach(row::add);
        return row.build();
    }

    private static void addMatches(Triple pattern, Graph graph, Map<Var, Node> outside, Map<Var, Node> solution, List<Map<Var, Node>> result) {
        graph.find().forEachRemaining(triple -> {
            var both = new HashMap<>(solution);
            if (agrees(value(pattern.getSubject(), outside), triple.getSubject(), both) && agrees(value(pattern.getPredicate(), outside), triple.getPredicate(), both)
                    && agrees(value(pattern.getObject(), outside), triple.getObject(), both)) {
                result.add(both);
            }
        });
    }

    private static boolean agrees(Node pattern, Node value, Map<Var, Node> solution) {
        if (!pattern.isVariable()) {
            return pattern.equals(value);
        }
        var before = solution.putIfAbsent(Var.alloc(pattern), value);
        return before == null || before.equals(value);
    }

    /** Add the union of two solutions if they have no different values. */
    private static void add(List<Map<Var, Node>> result, Map<Var, Node> a, Map<Var, Node> b) {
        if (b.entrySet().stream().allMatch(entry -> entry.getValue().equals(a.getOrDefault(entry.getKey(), entry.getValue())))) {
            var both = new HashMap<>(a);
            both.putAll(b);
            result.add(both);
        }
    }

    private static Node value(Node node, Map<Var, Node> outside) {
        return node.isVariable() ? outside.getOrDefault(Var.alloc(node), node) : node;
    }

    /** A variable in a query inside is a different one, if the query does not return it. */
    private static Map<Var, Node> only(Map<Var, Node> solution, Set<Var> variables) {
        var result = new HashMap<>(solution);
        result.keySet().retainAll(variables);
        return result;
    }
}
