package io.github.arnebdt.cimnemom.store.query;

import java.util.function.Predicate;
import org.apache.jena.graph.Node;
import org.apache.jena.rdf.model.impl.Util;
import org.apache.jena.sparql.algebra.Op;
import org.apache.jena.sparql.algebra.TransformCopy;
import org.apache.jena.sparql.algebra.op.OpFilter;
import org.apache.jena.sparql.algebra.optimize.TransformFilterEquality;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.expr.E_Equals;
import org.apache.jena.sparql.expr.E_SameTerm;
import org.apache.jena.sparql.expr.Expr;
import org.apache.jena.sparql.expr.ExprFunction2;
import org.apache.jena.sparql.expr.ExprList;

/**
 * Replaces the variable of FILTER(?a = constant) with the constant, as Jena does it. But Jena also does this if the variable does not always have a
 * value. Then the filter must delete the row, and Jena gives the constant to the variable. In an EXISTS, the query fails if the variable also has a value
 * outside. This class keeps such a filter.
 */
// [impl->dsn~filters-with-constants~1]
// JENA-WORKAROUND filter-constant
final class FiltersWithConstants extends TransformFilterEquality {

    private final Predicate<Var> isOutside;

    /** @param isOutside tests if a variable has a value outside of the present pattern in an EXISTS */
    FiltersWithConstants(Predicate<Var> isOutside) {
        this.isOutside = isOutside;
    }

    /** A comparison of a variable with a constant. */
    record Comparison(Var variable, Node constant) {

        /** @return null for a different expression */
        static Comparison of(Expr expression) {
            if (!(expression instanceof ExprFunction2 pair) || !(pair instanceof E_Equals || pair instanceof E_SameTerm)) {
                return null;
            }
            var a = pair.getArg1();
            var b = pair.getArg2();
            if (a.isVariable() && b.isConstant()) {
                return new Comparison(a.asVar(), b.getConstant().asNode());
            }
            return b.isVariable() && a.isConstant() ? new Comparison(b.asVar(), a.getConstant().asNode()) : null;
        }
    }

    static boolean isSafe(Comparison comparison, Op pattern, Predicate<Var> isOutside) {
        // In a join, Jena compares the constant as a number and not as a term. Thus 1 and 1.0 would agree.
        return (!comparison.constant.isLiteral() || Util.isSimpleString(comparison.constant)) && !isOutside.test(comparison.variable)
                && PatternVariables.isReplaceable(comparison.variable, pattern);
    }

    @Override
    public Op transform(OpFilter filter, Op pattern) {
        var safe = new ExprList();
        var others = new ExprList();
        for (var expression : filter.getExprs()) {
            var comparison = Comparison.of(expression);
            (comparison == null || isSafe(comparison, pattern, isOutside) ? safe : others).add(expression);
        }
        if (others.isEmpty()) {
            return super.transform(filter, pattern);
        }
        var result = safe.isEmpty() ? filter : super.transform(OpFilter.filterDirect(safe, pattern), pattern);
        return result instanceof OpFilter same && same.getSubOp() == pattern ? new TransformCopy().transform(filter, pattern) : OpFilter.filterDirect(others, result);
    }
}
