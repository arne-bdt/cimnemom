package io.github.arnebdt.cimnemom.store.query;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.apache.jena.atlas.io.IndentedWriter;
import org.apache.jena.sparql.algebra.Op;
import org.apache.jena.sparql.algebra.OpVars;
import org.apache.jena.sparql.algebra.OpVisitor;
import org.apache.jena.sparql.algebra.Transform;
import org.apache.jena.sparql.algebra.TransformCopy;
import org.apache.jena.sparql.algebra.Transformer;
import org.apache.jena.sparql.algebra.op.OpAntiJoin;
import org.apache.jena.sparql.algebra.op.OpBGP;
import org.apache.jena.sparql.algebra.op.OpExt;
import org.apache.jena.sparql.algebra.op.OpExtend;
import org.apache.jena.sparql.algebra.op.OpGraph;
import org.apache.jena.sparql.algebra.op.OpJoin;
import org.apache.jena.sparql.algebra.op.OpLeftJoin;
import org.apache.jena.sparql.algebra.op.OpMinus;
import org.apache.jena.sparql.algebra.op.OpPath;
import org.apache.jena.sparql.algebra.op.OpPropFunc;
import org.apache.jena.sparql.algebra.op.OpSemiJoin;
import org.apache.jena.sparql.algebra.op.OpSlice;
import org.apache.jena.sparql.algebra.op.OpTopN;
import org.apache.jena.sparql.algebra.op.OpTriple;
import org.apache.jena.sparql.core.Substitute;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.core.VarExprList;
import org.apache.jena.sparql.engine.ExecutionContext;
import org.apache.jena.sparql.engine.QueryIterator;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.engine.iterator.QueryIterRepeatApply;
import org.apache.jena.sparql.engine.main.QC;
import org.apache.jena.sparql.expr.E_Exists;
import org.apache.jena.sparql.expr.E_NotExists;
import org.apache.jena.sparql.expr.Expr;
import org.apache.jena.sparql.expr.ExprFunctionOp;
import org.apache.jena.sparql.expr.ExprList;
import org.apache.jena.sparql.expr.ExprTransformCopy;
import org.apache.jena.sparql.expr.ExprVar;
import org.apache.jena.sparql.expr.NodeValue;
import org.apache.jena.sparql.pfunction.PropFuncArg;
import org.apache.jena.sparql.serializer.SerializationContext;
import org.apache.jena.sparql.syntax.ElementGroup;
import org.apache.jena.sparql.util.NodeIsomorphismMap;

/**
 * Gives the values of a row to all parts of the pattern in an EXISTS. Jena gives them only to the parts that it calculates one after the other. It
 * calculates the right side of some joins, and the pattern of a MINUS, separately and without these values. Then a filter there does not know the
 * variable, and an OPTIONAL there finds too much.
 *
 * <p>This class finds the patterns with such a part. For each row, it writes the values into a copy of the pattern. All other patterns stay the same.
 */
// [impl->dsn~exists-values~1]
// JENA-WORKAROUND exists-values
final class ExistsValues {

    private ExistsValues() {
    }

    /** @param query the query after all steps of the optimizer */
    static Op correct(Op query) {
        var outside = PatternVariables.outside(query);
        if (outside.entrySet().stream().noneMatch(pattern -> isIncomplete(pattern.getKey(), pattern.getValue()))) {
            return query;
        }
        return Transformer.transform(new TransformCopy(), new ExprTransformCopy() {
            @Override
            public Expr transform(ExprFunctionOp exists, ExprList arguments, Op pattern) {
                var original = exists.getGraphPattern();
                return isIncomplete(original, outside.get(original)) ? copy(exists, new WithValues(pattern)) : super.transform(exists, arguments, pattern);
            }
        }, query);
    }

    /** Jena would make the text of the pattern again for each row, only for error messages, and it cannot do this for our own part. Thus the text is empty. */
    private static Expr copy(ExprFunctionOp exists, Op pattern) {
        return switch (exists) {
            case E_Exists _ -> new E_Exists(new ElementGroup(), pattern);
            case E_NotExists _ -> new E_NotExists(new ElementGroup(), pattern);
            default -> throw new IllegalStateException("Unknown function with a pattern: " + exists.getClass());
        };
    }

    /** Test if a part of the pattern needs a value from outside, but Jena does not give it. */
    private static boolean isIncomplete(Op pattern, Set<Var> outside) {
        return switch (pattern) {
            case OpMinus minus -> needsValue(minus.getRight(), outside)
                    || PatternVariables.mentioned(minus.getRight()).stream().anyMatch(variable -> outside.contains(variable) && !OpVars.visibleVars(minus.getLeft()).contains(variable))
                    || isIncomplete(minus.getLeft(), outside);
            case OpJoin join -> needsValue(join.getRight(), outside) || isIncomplete(join.getLeft(), outside);
            case OpLeftJoin join -> needsValue(join.getRight(), outside) || isIncomplete(join.getLeft(), outside);
            case OpSemiJoin join -> needsValue(join.getRight(), outside) || isIncomplete(join.getLeft(), outside);
            case OpAntiJoin join -> needsValue(join.getRight(), outside) || isIncomplete(join.getLeft(), outside);
            default -> PatternVariables.parts(pattern).stream().anyMatch(part -> isIncomplete(part, outside));
        };
    }

    /** Test if the separate calculation of a part has a different result without the values from outside. A join removes the rows with a different value later. */
    private static boolean needsValue(Op part, Set<Var> outside) {
        var used = PatternVariables.mentioned(part);
        used.retainAll(outside);
        return !used.isEmpty() && (!PatternVariables.certain(part).containsAll(used) || isUsedEarly(part, used));
    }

    private static boolean isUsedEarly(Op part, Set<Var> used) {
        if (part instanceof OpSlice || part instanceof OpTopN) {
            return true;
        }
        var early = PatternVariables.expressions(part);
        early.retainAll(used);
        if (!early.isEmpty()) {
            for (var inside : PatternVariables.parts(part)) {
                early.removeAll(PatternVariables.certain(inside));
            }
        }
        return !early.isEmpty() || part instanceof OpMinus && isIncomplete(part, used) || PatternVariables.parts(part).stream().anyMatch(inside -> isUsedEarly(inside, used));
    }

    /** A pattern that gets the values of the present row before its execution. */
    private static final class WithValues extends OpExt {
        private final Op pattern;

        WithValues(Op pattern) {
            super("values");
            this.pattern = pattern;
        }

        @Override
        public Op effectiveOp() {
            return pattern;
        }

        @Override
        public QueryIterator eval(QueryIterator input, ExecutionContext context) {
            return new QueryIterRepeatApply(input, context) {
                @Override
                protected QueryIterator nextStage(Binding row) {
                    return QC.execute(new Values(row).in(pattern), row, getExecContext());
                }
            };
        }

        /** Jena also writes values into a pattern. This is not necessary here, because the row contains the same values. */
        @Override
        public Op apply(Transform transform) {
            return this;
        }

        @Override
        public Op apply(Transform transform, OpVisitor before, OpVisitor after) {
            return this;
        }

        @Override
        public void outputArgs(IndentedWriter out, SerializationContext context) {
            out.println();
            pattern.output(out, context);
        }

        @Override
        public int hashCode() {
            return pattern.hashCode() ^ 1;
        }

        @Override
        public boolean equalTo(Op other, NodeIsomorphismMap names) {
            return other instanceof WithValues values && pattern.equalTo(values.pattern, names);
        }
    }

    /**
     * Writes the values of a row into a pattern. The variables stay in the solutions, because the two sides of a MINUS must have the same variables as
     * before. The services do not use the form of the algebra with quads, thus this class does not know it.
     */
    private static final class Values extends TransformCopy {
        private final Binding row;

        Values(Binding row) {
            this.row = row;
        }

        Op in(Op pattern) {
            return Transformer.transform(this, new ExprTransformCopy() {
                @Override
                public Expr transform(ExprVar variable) {
                    var value = row.get(variable.asVar());
                    return value == null ? variable : NodeValue.makeNode(value);
                }
            }, pattern);
        }

        private Op with(Op pattern, Collection<Var> variables) {
            var values = new VarExprList();
            variables.stream().filter(row::contains).forEach(variable -> values.add(variable, NodeValue.makeNode(row.get(variable))));
            return values.isEmpty() ? pattern : OpExtend.create(Substitute.substitute(pattern, row), values);
        }

        private Op with(Op pattern) {
            return with(pattern, OpVars.visibleVars(pattern));
        }

        @Override
        public Op transform(OpBGP pattern) {
            return with(pattern);
        }

        @Override
        public Op transform(OpTriple pattern) {
            return with(pattern);
        }

        @Override
        public Op transform(OpPath pattern) {
            return with(pattern);
        }

        @Override
        public Op transform(OpGraph graph, Op part) {
            return Var.isVar(graph.getNode()) ? with(new OpGraph(graph.getNode(), part), List.of(Var.alloc(graph.getNode()))) : super.transform(graph, part);
        }

        @Override
        public Op transform(OpPropFunc function, Op part) {
            var variables = new HashSet<Var>();
            PropFuncArg.addVars(variables, function.getSubjectArgs());
            PropFuncArg.addVars(variables, function.getObjectArgs());
            return with(super.transform(function, part), variables);
        }

        @Override
        public Op transform(OpExt pattern) {
            return pattern instanceof WithValues inside ? new WithValues(in(inside.pattern)) : pattern;
        }
    }
}
