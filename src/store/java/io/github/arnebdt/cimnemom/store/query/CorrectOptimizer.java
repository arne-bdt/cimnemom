package io.github.arnebdt.cimnemom.store.query;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.algebra.Op;
import org.apache.jena.sparql.algebra.OpVars;
import org.apache.jena.sparql.algebra.TransformCopy;
import org.apache.jena.sparql.algebra.op.OpBGP;
import org.apache.jena.sparql.algebra.op.OpConditional;
import org.apache.jena.sparql.algebra.op.OpFilter;
import org.apache.jena.sparql.algebra.op.OpGraph;
import org.apache.jena.sparql.algebra.op.OpJoin;
import org.apache.jena.sparql.algebra.op.OpLeftJoin;
import org.apache.jena.sparql.algebra.op.OpQuadPattern;
import org.apache.jena.sparql.algebra.op.OpSequence;
import org.apache.jena.sparql.algebra.op.OpUnion;
import org.apache.jena.sparql.algebra.optimize.Optimize;
import org.apache.jena.sparql.algebra.optimize.OptimizerStd;
import org.apache.jena.sparql.algebra.optimize.TransformFilterImplicitJoin;
import org.apache.jena.sparql.algebra.optimize.TransformImplicitLeftJoin;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.expr.E_Equals;
import org.apache.jena.sparql.expr.E_SameTerm;
import org.apache.jena.sparql.expr.Expr;
import org.apache.jena.sparql.expr.ExprFunction2;
import org.apache.jena.sparql.expr.ExprList;
import org.apache.jena.sparql.expr.ExprVars;
import org.apache.jena.sparql.util.Context;

/**
 * The optimizer of Jena without two errors. Jena replaces FILTER(?a = ?b) with a join, also if one of the variables has no value. Then the result
 * contains rows that the filter must remove. This class permits the step only if the two variables always have a value.
 *
 * @see <a href="https://github.com/apache/jena/issues/4499">The report for Jena</a>
 */
// [impl->dsn~correct-filters~1]
public final class CorrectOptimizer extends OptimizerStd {

    private CorrectOptimizer(Context context) {
        super(context);
    }

    /** Use this optimizer for all queries, updates and shapes of this process. */
    public static void install() {
        Optimize.setFactory(CorrectOptimizer::new);
    }

    @Override
    protected Op transformFilterImplicitJoin(Op op) {
        return apply(new Joins(), op);
    }

    @Override
    protected Op transformFilterImplicitLeftJoin(Op op) {
        return apply(new LeftJoins(), op);
    }

    /**
     * The variables that have a value in each solution of a pattern.
     *
     * @param all       these variables
     * @param resources the ones that never are a literal. Two literals can be equal, although they are different terms, for example 1 and 1.0.
     * @param unsafe    the variables that Jena cannot replace: the ones in a filter inside the pattern, and the ones that only an optional part uses
     */
    private record Values(Set<Var> all, Set<Var> resources, Set<Var> unsafe) {

        private Values() {
            this(new HashSet<>(), new HashSet<>(), new HashSet<>());
        }

        /** @return null if the pattern contains a part that this class does not know, for example a query inside */
        static Values of(Op op) {
            return switch (op) {
                case OpBGP pattern -> new Values().with(pattern.getPattern().getList());
                case OpQuadPattern pattern -> new Values().with(pattern.getBasicPattern().getList()).withResource(pattern.getGraphNode());
                case OpGraph graph -> {
                    var values = of(graph.getSubOp());
                    yield values == null ? null : values.withResource(graph.getNode());
                }
                case OpFilter filter -> {
                    var values = of(filter.getSubOp());
                    yield values == null ? null : values.withFilters(filter.getExprs());
                }
                case OpJoin join -> together(List.of(join.getLeft(), join.getRight()));
                case OpSequence sequence -> together(sequence.getElements());
                case OpLeftJoin join -> {
                    var values = optional(join.getLeft(), join.getRight());
                    yield values == null || join.getExprs() == null ? values : values.withFilters(join.getExprs());
                }
                case OpConditional join -> optional(join.getLeft(), join.getRight());
                case OpUnion union -> {
                    var left = of(union.getLeft());
                    var right = of(union.getRight());
                    if (left == null || right == null) {
                        yield null;
                    }
                    left.all.retainAll(right.all);
                    left.resources.retainAll(right.resources);
                    left.unsafe.addAll(right.unsafe);
                    yield left;
                }
                default -> null;
            };
        }

        private static Values together(List<Op> parts) {
            var result = new Values();
            for (var part : parts) {
                var values = of(part);
                if (values == null) {
                    return null;
                }
                result.add(values);
            }
            return result;
        }

        private static Values optional(Op left, Op right) {
            var values = of(left);
            var others = of(right);
            if (values == null || others == null) {
                return null;
            }
            values.unsafe.addAll(others.unsafe);
            // With a different variable, the optional part could have no solution. Then a row stays that must not be in the result.
            OpVars.mentionedVars(right).stream().filter(variable -> !values.all.contains(variable)).forEach(values.unsafe::add);
            return values;
        }

        private void add(Values other) {
            all.addAll(other.all);
            resources.addAll(other.resources);
            unsafe.addAll(other.unsafe);
        }

        private Values withFilters(ExprList expressions) {
            unsafe.addAll(ExprVars.getVarsMentioned(expressions));
            return this;
        }

        private Values with(List<Triple> triples) {
            for (var triple : triples) {
                withResource(triple.getSubject()).withResource(triple.getPredicate());
                if (Var.isVar(triple.getObject())) {
                    all.add(Var.alloc(triple.getObject()));
                }
            }
            return this;
        }

        private Values withResource(Node node) {
            if (Var.isVar(node)) {
                all.add(Var.alloc(node));
                resources.add(Var.alloc(node));
            }
            return this;
        }
    }

    /** Test if an expression compares two different variables. */
    private static boolean isJoin(Expr expression) {
        return (expression instanceof E_Equals || expression instanceof E_SameTerm) && expression instanceof ExprFunction2 pair
                && pair.getArg1().isVariable() && pair.getArg2().isVariable() && !pair.getArg1().equals(pair.getArg2());
    }

    /** Test if a join has the same result as the comparison. */
    private static boolean isSafe(ExprFunction2 pair, Values values) {
        var a = pair.getArg1().asVar();
        var b = pair.getArg2().asVar();
        return values.all.contains(a) && values.all.contains(b) && !values.unsafe.contains(a) && !values.unsafe.contains(b) && (pair instanceof E_SameTerm || values.resources.contains(a) || values.resources.contains(b));
    }

    private static final class Joins extends TransformFilterImplicitJoin {
        @Override
        public Op transform(OpFilter filter, Op pattern) {
            if (filter.getExprs().getList().stream().noneMatch(CorrectOptimizer::isJoin)) {
                return super.transform(filter, pattern);
            }
            var values = Values.of(pattern);
            var safe = new ExprList();
            var others = new ExprList();
            for (var expression : filter.getExprs()) {
                (values != null && isJoin(expression) && isSafe((ExprFunction2) expression, values) ? safe : others).add(expression);
            }
            if (safe.isEmpty()) {
                return new TransformCopy().transform(filter, pattern);
            }
            var joined = super.transform((OpFilter) OpFilter.filterBy(safe, pattern), pattern);
            return others.isEmpty() ? joined : OpFilter.filterBy(others, joined);
        }
    }

    private static final class LeftJoins extends TransformImplicitLeftJoin {
        @Override
        public Op transform(OpLeftJoin join, Op left, Op right) {
            return join.getExprs() == null || isSafe(join.getExprs(), left, right) ? super.transform(join, left, right) : new TransformCopy().transform(join, left, right);
        }

        /** Each comparison must connect the two sides, and each variable must be in one comparison only. */
        private static boolean isSafe(ExprList expressions, Op left, Op right) {
            var joins = ExprList.splitConjunction(expressions).getList().stream().filter(CorrectOptimizer::isJoin).map(ExprFunction2.class::cast).toList();
            if (joins.isEmpty()) {
                return true;
            }
            var outside = Values.of(left);
            var inside = Values.of(right);
            if (outside == null || inside == null) {
                return false;
            }
            var both = Values.together(List.of(left, right));
            var used = new HashSet<Var>();
            return joins.stream().allMatch(pair -> {
                var a = pair.getArg1().asVar();
                var b = pair.getArg2().asVar();
                return outside.all.contains(a) != outside.all.contains(b) && inside.all.contains(a) != inside.all.contains(b)
                        && CorrectOptimizer.isSafe(pair, both) && used.add(a) && used.add(b);
            });
        }
    }
}
