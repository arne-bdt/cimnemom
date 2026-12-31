package io.github.arnebdt.cimnemom.store.query;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.algebra.Op;
import org.apache.jena.sparql.algebra.OpVars;
import org.apache.jena.sparql.algebra.OpVisitor;
import org.apache.jena.sparql.algebra.OpVisitorByType;
import org.apache.jena.sparql.algebra.Transform;
import org.apache.jena.sparql.algebra.TransformCopy;
import org.apache.jena.sparql.algebra.Transformer;
import org.apache.jena.sparql.algebra.op.Op0;
import org.apache.jena.sparql.algebra.op.Op1;
import org.apache.jena.sparql.algebra.op.Op2;
import org.apache.jena.sparql.algebra.op.OpBGP;
import org.apache.jena.sparql.algebra.op.OpConditional;
import org.apache.jena.sparql.algebra.op.OpFilter;
import org.apache.jena.sparql.algebra.op.OpGraph;
import org.apache.jena.sparql.algebra.op.OpJoin;
import org.apache.jena.sparql.algebra.op.OpLeftJoin;
import org.apache.jena.sparql.algebra.op.OpN;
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
import org.apache.jena.sparql.expr.ExprFunctionOp;
import org.apache.jena.sparql.expr.ExprList;
import org.apache.jena.sparql.expr.ExprTransformCopy;
import org.apache.jena.sparql.expr.ExprVars;
import org.apache.jena.sparql.expr.NodeValue;
import org.apache.jena.sparql.util.Context;

/**
 * The optimizer of Jena without two errors. Jena replaces FILTER(?a = ?b) with a join, also if one of the variables has no value. Then the result
 * contains rows that the filter must remove. This class permits the step only if the two variables always have a value, and in an EXISTS only if they
 * have no value outside.
 *
 * @see <a href="https://github.com/apache/jena/issues/4499">The report for Jena</a>
 *
 * <p>The class also gives a limit to the functions that make long texts.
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

    // [impl->dsn~function-limits~2]
    @Override
    public Op rewrite(Op query) {
        // Jena calculates constant parts during the optimization.
        return super.rewrite(LimitedFunctions.in(query));
    }

    @Override
    protected Op transformFilterImplicitJoin(Op op) {
        return new Patterns(op).transform(Joins::new);
    }

    @Override
    protected Op transformFilterImplicitLeftJoin(Op op) {
        return new Patterns(op).transform(LeftJoins::new);
    }

    /**
     * Jena executes the pattern of an EXISTS one time for each solution outside, and it puts the values of this solution into the pattern. After the
     * step of Jena, the pattern also calculates one of the two variables. If this variable has a value outside, the query fails or gives an
     * incorrect result. This class finds these variables.
     */
    private static final class Patterns {
        private final Op query;
        /** For each pattern in an EXISTS, the variables outside of it. */
        private final Map<Op, Set<Var>> outside = new IdentityHashMap<>();
        /** The patterns that contain the present part, from the inner one. */
        private final Deque<Op> open = new ArrayDeque<>();

        Patterns(Op query) {
            this.query = query;
            find(query, Set.of());
        }

        private void find(Op op, Set<Var> known) {
            var patterns = new ArrayList<Op>();
            var plain = Transformer.transform(new TransformCopy(), new ExprTransformCopy() {
                @Override
                public Expr transform(ExprFunctionOp exists, ExprList arguments, Op pattern) {
                    patterns.add(exists.getGraphPattern());
                    return NodeValue.TRUE;
                }
            }, op);
            var variables = new HashSet<>(known);
            OpVars.mentionedVars(plain, variables);
            // The list also contains the patterns in other patterns. The search in the outer one then adds more variables to them.
            for (var pattern : patterns) {
                outside.computeIfAbsent(pattern, key -> new HashSet<>()).addAll(variables);
                find(pattern, variables);
            }
        }

        /** @param step makes the step from a test if a variable has a value outside of the present pattern */
        Op transform(Function<Predicate<Var>, Transform> step) {
            var transform = step.apply(variable -> !open.isEmpty() && outside.get(open.element()).contains(variable));
            return Transformer.transformSkipService(transform, null, query, visitor(open::push), visitor(pattern -> open.pop()));
        }

        private OpVisitor visitor(Consumer<Op> action) {
            return new OpVisitorByType() {
                private void examine(Op op) {
                    if (outside.containsKey(op)) {
                        action.accept(op);
                    }
                }

                @Override
                protected void visitN(OpN op) {
                    examine(op);
                }

                @Override
                protected void visit2(Op2 op) {
                    examine(op);
                }

                @Override
                protected void visit1(Op1 op) {
                    examine(op);
                }

                @Override
                protected void visit0(Op0 op) {
                    examine(op);
                }

                @Override
                protected void visitFilter(OpFilter op) {
                    examine(op);
                }

                @Override
                protected void visitLeftJoin(OpLeftJoin op) {
                    examine(op);
                }
            };
        }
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
        return expression instanceof ExprFunction2 pair && (pair instanceof E_Equals || pair instanceof E_SameTerm)
                && pair.getArg1().isVariable() && pair.getArg2().isVariable() && !pair.getArg1().equals(pair.getArg2());
    }

    /** Test if a join has the same result as the comparison. */
    private static boolean isSafe(ExprFunction2 pair, Values values, Predicate<Var> isOutside) {
        var a = pair.getArg1().asVar();
        var b = pair.getArg2().asVar();
        return !isOutside.test(a) && !isOutside.test(b) && values.all.contains(a) && values.all.contains(b) && !values.unsafe.contains(a) && !values.unsafe.contains(b) && (pair instanceof E_SameTerm || values.resources.contains(a) || values.resources.contains(b));
    }

    private static final class Joins extends TransformFilterImplicitJoin {
        private final Predicate<Var> isOutside;

        Joins(Predicate<Var> isOutside) {
            this.isOutside = isOutside;
        }

        @Override
        public Op transform(OpFilter filter, Op pattern) {
            if (filter.getExprs().getList().stream().noneMatch(CorrectOptimizer::isJoin)) {
                return super.transform(filter, pattern);
            }
            var values = Values.of(pattern);
            var safe = new ExprList();
            var others = new ExprList();
            for (var expression : filter.getExprs()) {
                (values != null && isJoin(expression) && isSafe((ExprFunction2) expression, values, isOutside) ? safe : others).add(expression);
            }
            if (safe.isEmpty()) {
                return new TransformCopy().transform(filter, pattern);
            }
            var joined = super.transform((OpFilter) OpFilter.filterBy(safe, pattern), pattern);
            return others.isEmpty() ? joined : OpFilter.filterBy(others, joined);
        }
    }

    private static final class LeftJoins extends TransformImplicitLeftJoin {
        private final Predicate<Var> isOutside;

        LeftJoins(Predicate<Var> isOutside) {
            this.isOutside = isOutside;
        }

        @Override
        public Op transform(OpLeftJoin join, Op left, Op right) {
            return join.getExprs() == null || isSafe(join.getExprs(), left, right) ? super.transform(join, left, right) : new TransformCopy().transform(join, left, right);
        }

        /** Each comparison must connect the two sides, and each variable must be in one comparison only. */
        private boolean isSafe(ExprList expressions, Op left, Op right) {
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
                        && CorrectOptimizer.isSafe(pair, both, isOutside) && used.add(a) && used.add(b);
            });
        }
    }
}
