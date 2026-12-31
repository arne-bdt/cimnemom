package io.github.arnebdt.cimnemom.store.query;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.jena.query.SortCondition;
import org.apache.jena.sparql.algebra.Op;
import org.apache.jena.sparql.algebra.OpVars;
import org.apache.jena.sparql.algebra.OpVisitorBase;
import org.apache.jena.sparql.algebra.Transform;
import org.apache.jena.sparql.algebra.TransformCopy;
import org.apache.jena.sparql.algebra.TransformWrapper;
import org.apache.jena.sparql.algebra.Transformer;
import org.apache.jena.sparql.algebra.op.Op1;
import org.apache.jena.sparql.algebra.op.Op2;
import org.apache.jena.sparql.algebra.op.OpAntiJoin;
import org.apache.jena.sparql.algebra.op.OpAssign;
import org.apache.jena.sparql.algebra.op.OpBGP;
import org.apache.jena.sparql.algebra.op.OpConditional;
import org.apache.jena.sparql.algebra.op.OpDisjunction;
import org.apache.jena.sparql.algebra.op.OpDistinctReduced;
import org.apache.jena.sparql.algebra.op.OpExt;
import org.apache.jena.sparql.algebra.op.OpExtend;
import org.apache.jena.sparql.algebra.op.OpFilter;
import org.apache.jena.sparql.algebra.op.OpGraph;
import org.apache.jena.sparql.algebra.op.OpGroup;
import org.apache.jena.sparql.algebra.op.OpJoin;
import org.apache.jena.sparql.algebra.op.OpLeftJoin;
import org.apache.jena.sparql.algebra.op.OpMinus;
import org.apache.jena.sparql.algebra.op.OpN;
import org.apache.jena.sparql.algebra.op.OpOrder;
import org.apache.jena.sparql.algebra.op.OpPath;
import org.apache.jena.sparql.algebra.op.OpProject;
import org.apache.jena.sparql.algebra.op.OpQuadPattern;
import org.apache.jena.sparql.algebra.op.OpSemiJoin;
import org.apache.jena.sparql.algebra.op.OpSequence;
import org.apache.jena.sparql.algebra.op.OpSlice;
import org.apache.jena.sparql.algebra.op.OpTable;
import org.apache.jena.sparql.algebra.op.OpTopN;
import org.apache.jena.sparql.algebra.op.OpTriple;
import org.apache.jena.sparql.algebra.op.OpUnion;
import org.apache.jena.sparql.algebra.walker.Walker;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.core.VarExprList;
import org.apache.jena.sparql.expr.E_Bound;
import org.apache.jena.sparql.expr.Expr;
import org.apache.jena.sparql.expr.ExprFunctionOp;
import org.apache.jena.sparql.expr.ExprList;
import org.apache.jena.sparql.expr.ExprTransform;
import org.apache.jena.sparql.expr.ExprTransformCopy;
import org.apache.jena.sparql.expr.ExprTripleTerm;
import org.apache.jena.sparql.expr.ExprVar;
import org.apache.jena.sparql.expr.ExprVars;
import org.apache.jena.sparql.expr.ExprVisitorBase;
import org.apache.jena.sparql.expr.NodeValue;
import org.apache.jena.sparql.expr.aggregate.AggCount;
import org.apache.jena.sparql.expr.aggregate.AggCountDistinct;
import org.apache.jena.sparql.expr.aggregate.AggCountVar;
import org.apache.jena.sparql.expr.aggregate.AggCountVarDistinct;

/** Finds the variables of a pattern. */
final class PatternVariables {

    private PatternVariables() {
    }

    /**
     * The variables that have a value in each solution of a pattern. If this class is not sure, the variable is not in the result. OpVars.fixedVars
     * of Jena also returns a variable that a query inside only names.
     */
    static Set<Var> certain(Op op) {
        return switch (op) {
            case OpBGP _, OpTriple _, OpQuadPattern _, OpPath _ -> OpVars.visibleVars(op);
            case OpGraph graph -> {
                var result = certain(graph.getSubOp());
                if (Var.isVar(graph.getNode())) {
                    result.add(Var.alloc(graph.getNode()));
                }
                yield result;
            }
            case OpJoin join -> all(List.of(join.getLeft(), join.getRight()));
            case OpSequence sequence -> all(sequence.getElements());
            case OpLeftJoin join -> certain(join.getLeft());
            case OpConditional join -> certain(join.getLeft());
            case OpMinus minus -> certain(minus.getLeft());
            case OpSemiJoin join -> certain(join.getLeft());
            case OpAntiJoin join -> certain(join.getLeft());
            case OpUnion union -> common(List.of(union.getLeft(), union.getRight()));
            case OpDisjunction union -> common(union.getElements());
            case OpFilter filter -> certain(filter.getSubOp());
            case OpDistinctReduced modifier -> certain(modifier.getSubOp());
            case OpOrder order -> certain(order.getSubOp());
            case OpTopN order -> certain(order.getSubOp());
            case OpSlice slice -> certain(slice.getSubOp());
            case OpProject project -> {
                var result = certain(project.getSubOp());
                result.retainAll(project.getVars());
                yield result;
            }
            case OpExtend extend -> with(certain(extend.getSubOp()), extend.getVarExprList());
            case OpAssign assign -> with(certain(assign.getSubOp()), assign.getVarExprList());
            case OpGroup group -> group(group);
            case OpTable table -> {
                var result = new HashSet<Var>(table.getTable().getVars());
                table.getTable().rows().forEachRemaining(row -> result.removeIf(variable -> !row.contains(variable)));
                yield result;
            }
            case OpExt extension -> certain(extension.effectiveOp());
            default -> new HashSet<>();
        };
    }

    private static Set<Var> all(Collection<Op> parts) {
        var result = new HashSet<Var>();
        parts.forEach(part -> result.addAll(certain(part)));
        return result;
    }

    private static Set<Var> common(List<Op> parts) {
        var result = parts.isEmpty() ? new HashSet<Var>() : certain(parts.getFirst());
        parts.stream().skip(1).forEach(part -> result.retainAll(certain(part)));
        return result;
    }

    /** A calculation can fail, and then the variable has no value. */
    private static Set<Var> with(Set<Var> variables, VarExprList values) {
        values.forEachVarExpr((variable, value) -> {
            if (value != null && isCertain(value, variables)) {
                variables.add(variable);
            }
        });
        return variables;
    }

    private static boolean isCertain(Expr value, Set<Var> variables) {
        return value.isConstant() || value instanceof E_Bound || value.isVariable() && variables.contains(value.asVar());
    }

    private static Set<Var> group(OpGroup group) {
        var inside = certain(group.getSubOp());
        var result = new HashSet<Var>();
        group.getGroupVars().forEachVarExpr((variable, value) -> {
            if (value == null ? inside.contains(variable) : isCertain(value, inside)) {
                result.add(variable);
            }
        });
        for (var calculation : group.getAggregators()) {
            // The other calculations have no value for an empty group or after an error.
            switch (calculation.getAggregator()) {
                case AggCount _, AggCountVar _, AggCountDistinct _, AggCountVarDistinct _ -> result.add(calculation.getVar());
                default -> { }
            }
        }
        return result;
    }

    /**
     * All variables in a pattern, also in its expressions and in each EXISTS. OpVars.mentionedVars of Jena leaves out some of them, for example the
     * variable that gets its value from BIND.
     */
    static Set<Var> mentioned(Op op) {
        var result = new HashSet<Var>();
        addMentioned(op, result);
        return result;
    }

    static Set<Var> mentioned(Expr expression) {
        var result = new HashSet<Var>();
        Walker.walk(expression, new Collector(result));
        return result;
    }

    private static void addMentioned(Op op, Set<Var> variables) {
        OpVars.mentionedVars(op, variables);
        Walker.walk(op, new OpVisitorBase() {
            @Override
            public void visit(OpExtend extend) {
                variables.addAll(extend.getVarExprList().getVars());
            }

            @Override
            public void visit(OpAssign assign) {
                variables.addAll(assign.getVarExprList().getVars());
            }

            @Override
            public void visit(OpTopN order) {
                addSorted(order, variables);
            }
        }, new Collector(variables));
    }

    private static void addSorted(OpTopN order, Set<Var> variables) {
        order.getConditions().forEach(condition -> Walker.walk(condition.getExpression(), new Collector(variables)));
    }

    private static final class Collector extends ExprVisitorBase {
        private final Set<Var> variables;

        Collector(Set<Var> variables) {
            this.variables = variables;
        }

        @Override
        public void visit(ExprVar variable) {
            variables.add(variable.asVar());
        }

        @Override
        public void visit(ExprTripleTerm term) {
            variables.addAll(ExprVars.getVarsMentioned(term));
        }

        @Override
        public void visit(ExprFunctionOp exists) {
            addMentioned(exists.getGraphPattern(), variables);
        }
    }

    /** The patterns directly in a pattern. */
    static List<Op> parts(Op op) {
        return switch (op) {
            case Op1 one -> one.getSubOp() == null ? List.of() : List.of(one.getSubOp());
            case Op2 two -> List.of(two.getLeft(), two.getRight());
            case OpN more -> more.getElements();
            default -> List.of();
        };
    }

    /** All variables in the expressions of this part, but not in the ones of the parts inside. */
    static Set<Var> expressions(Op op) {
        var result = new HashSet<Var>();
        switch (op) {
            case OpTopN order -> addSorted(order, result);
            case Op1 one -> Walker.walk(one.copy(OpTable.unit()), null, new Collector(result));
            case Op2 two -> Walker.walk(two.copy(OpTable.unit(), OpTable.unit()), null, new Collector(result));
            default -> { }
        }
        return result;
    }

    /** @return for each pattern in an EXISTS, the variables outside of it */
    static Map<Op, Set<Var>> outside(Op query) {
        var result = new IdentityHashMap<Op, Set<Var>>();
        find(query, Set.of(), result);
        return result;
    }

    private static void find(Op op, Set<Var> known, Map<Op, Set<Var>> result) {
        var patterns = new ArrayList<Op>();
        var plain = change(op, new TransformCopy(), new ExprTransformCopy() {
            @Override
            public Expr transform(ExprFunctionOp exists, ExprList arguments, Op pattern) {
                patterns.add(exists.getGraphPattern());
                return NodeValue.TRUE;
            }
        });
        if (patterns.isEmpty()) {
            return;
        }
        var variables = new HashSet<>(known);
        addMentioned(plain, variables);
        // The list also contains the patterns in other patterns. The search in the outer one then adds more variables to them.
        for (var pattern : patterns) {
            result.computeIfAbsent(pattern, key -> new HashSet<>()).addAll(variables);
            find(pattern, variables, result);
        }
    }

    /** Changes a pattern and its expressions. Jena alone leaves out the expressions in ORDER BY if the query also has a LIMIT. */
    static Op change(Op pattern, Transform patterns, ExprTransform expressions) {
        return Transformer.transform(new TransformWrapper(patterns) {
            @Override
            public Op transform(OpTopN order, Op part) {
                var conditions = new ArrayList<SortCondition>();
                boolean isChanged = false;
                for (var condition : order.getConditions()) {
                    var expression = Walker.transform(condition.getExpression(), this, expressions);
                    isChanged |= expression != condition.getExpression();
                    conditions.add(new SortCondition(expression, condition.getDirection()));
                }
                return super.transform(isChanged ? new OpTopN(order.getSubOp(), order.getLimit(), conditions) : order, part);
            }
        }, expressions, pattern);
    }

    /** Test if a constant can replace a variable everywhere in a pattern, and a filter for this constant is then not necessary. */
    static boolean isReplaceable(Var variable, Op pattern) {
        return certain(pattern).contains(variable) && isSameWithConstant(variable, pattern);
    }

    /** Test if a part that must not know the value, or does not always have it, is not in the pattern. */
    private static boolean isSameWithConstant(Var variable, Op pattern) {
        var isUnclear = switch (pattern) {
            case OpSlice _, OpTopN _ -> mentioned(pattern).contains(variable);
            // Jena writes no constant into the filter of an OPTIONAL.
            case OpLeftJoin join -> (certain(join.getLeft()).contains(variable) ? expressions(join) : mentioned(join)).contains(variable);
            case OpConditional join -> !certain(join.getLeft()).contains(variable) && mentioned(join).contains(variable);
            default -> uncertain(pattern).contains(variable);
        };
        return !isUnclear && parts(pattern).stream().allMatch(part -> isSameWithConstant(variable, part));
    }

    /** The variables in the expressions of this part that do not always have a value there. */
    static Set<Var> uncertain(Op op) {
        var result = expressions(op);
        if (op instanceof OpGroup group) {
            result.addAll(group.getGroupVars().getVars());
            group.getGroupVars().getExprs().keySet().forEach(result::remove);
        }
        if (!result.isEmpty()) {
            parts(op).forEach(part -> result.removeAll(certain(part)));
        }
        return result;
    }
}
