package io.github.arnebdt.cimnemom.store.query;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Predicate;
import org.apache.jena.sparql.algebra.Op;
import org.apache.jena.sparql.algebra.TransformCopy;
import org.apache.jena.sparql.algebra.op.OpAssign;
import org.apache.jena.sparql.algebra.op.OpDisjunction;
import org.apache.jena.sparql.algebra.op.OpFilter;
import org.apache.jena.sparql.algebra.optimize.TransformFilterEquality;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.expr.E_LogicalNot;
import org.apache.jena.sparql.expr.E_LogicalOr;
import org.apache.jena.sparql.expr.E_SameTerm;
import org.apache.jena.sparql.expr.Expr;
import org.apache.jena.sparql.expr.ExprList;
import org.apache.jena.sparql.expr.ExprVar;
import org.apache.jena.sparql.expr.NodeValue;

/**
 * Divides FILTER(?a = constant || ...) into one pattern for each comparison, as Jena does it. The index then finds the constants. But Jena returns a row
 * two times if two of the comparisons are true. Here, each pattern leaves out the rows of the patterns before it. If a variable does not always have a
 * value, its comparison stays a filter.
 */
// [impl->dsn~filters-with-constants~1]
// JENA-WORKAROUND filter-or
final class FiltersWithOr extends TransformCopy {

    private final Predicate<Var> isOutside;

    /** @param isOutside tests if a variable has a value outside of the present pattern in an EXISTS */
    FiltersWithOr(Predicate<Var> isOutside) {
        this.isOutside = isOutside;
    }

    @Override
    public Op transform(OpFilter filter, Op pattern) {
        var others = new ExprList();
        var result = pattern;
        for (var expression : filter.getExprs()) {
            var divided = expression instanceof E_LogicalOr ? divide(expression, result) : null;
            if (divided == null) {
                others.add(expression);
            } else {
                result = divided;
            }
        }
        if (result == pattern) {
            return super.transform(filter, pattern);
        }
        return others.isEmpty() ? result : OpFilter.filterDirect(others, result);
    }

    /** @return null if no comparison can use the index */
    private Op divide(Expr alternatives, Op pattern) {
        var done = new LinkedHashSet<FiltersWithConstants.Comparison>();
        Op result = null;
        Expr rest = null;
        for (var alternative : parts(alternatives, new ArrayList<>())) {
            var comparison = FiltersWithConstants.Comparison.of(alternative);
            var found = comparison != null && FiltersWithConstants.isSafe(comparison, pattern, isOutside)
                    ? new TransformFilterEquality().transform(OpFilter.filterDirect(alternative, pattern), pattern) : null;
            if (found instanceof OpAssign) {
                if (done.contains(comparison)) {
                    continue;
                }
                // A different constant for the same variable cannot find the same row.
                result = OpDisjunction.create(result, without(done.stream().filter(before -> !before.variable().equals(comparison.variable())).toList(), found));
                done.add(comparison);
            } else {
                rest = rest == null ? alternative : new E_LogicalOr(rest, alternative);
            }
        }
        return result == null || rest == null ? result : OpDisjunction.create(result, without(done, OpFilter.filterDirect(rest, pattern)));
    }

    private static List<Expr> parts(Expr expression, List<Expr> result) {
        if (expression instanceof E_LogicalOr or) {
            parts(or.getArg1(), result);
            parts(or.getArg2(), result);
        } else {
            result.add(expression);
        }
        return result;
    }

    /** All these variables have a value. Thus the expression has no error. */
    private static Op without(Iterable<FiltersWithConstants.Comparison> found, Op pattern) {
        var expressions = new ExprList();
        found.forEach(before -> expressions.add(new E_LogicalNot(new E_SameTerm(new ExprVar(before.variable()), NodeValue.makeNode(before.constant())))));
        return expressions.isEmpty() ? pattern : OpFilter.filterDirect(expressions, pattern);
    }
}
