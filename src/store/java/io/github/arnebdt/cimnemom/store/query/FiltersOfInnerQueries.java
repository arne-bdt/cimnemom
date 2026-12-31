package io.github.arnebdt.cimnemom.store.query;

import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;
import org.apache.jena.sparql.algebra.Op;
import org.apache.jena.sparql.algebra.OpVars;
import org.apache.jena.sparql.algebra.OpVisitorBase;
import org.apache.jena.sparql.algebra.OpWalker;
import org.apache.jena.sparql.algebra.TransformCopy;
import org.apache.jena.sparql.algebra.Transformer;
import org.apache.jena.sparql.algebra.op.Op1;
import org.apache.jena.sparql.algebra.op.OpExtend;
import org.apache.jena.sparql.algebra.op.OpFilter;
import org.apache.jena.sparql.algebra.op.OpProject;
import org.apache.jena.sparql.algebra.op.OpTable;
import org.apache.jena.sparql.algebra.optimize.TransformFilterPlacement;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.expr.ExprList;

/**
 * Moves the filters to the place where their variables get a value, as Jena does it. But Jena also moves a filter into a query inside if this query
 * only names the variable, and gives no value to it. The same occurs for the variable of a BIND that has no result. A part outside can give the value later. Then the filter removes a correct row or keeps an
 * incorrect one. This class does not move such a filter.
 */
// [impl->dsn~inner-query-filters~2]
// JENA-WORKAROUND inner-query-filter
final class FiltersOfInnerQueries extends TransformFilterPlacement {

    FiltersOfInnerQueries(boolean canDividePatterns) {
        super(canDividePatterns);
    }

    @Override
    public Op transform(OpFilter filter, Op pattern) {
        var unclear = unclear(pattern);
        var fixed = new ExprList();
        var movable = new ExprList();
        for (var expression : filter.getExprs()) {
            (PatternVariables.mentioned(expression).stream().anyMatch(unclear::contains) ? fixed : movable).add(expression);
        }
        if (fixed.isEmpty()) {
            return super.transform(filter, pattern);
        }
        return OpFilter.filterDirect(fixed, movable.isEmpty() ? pattern : super.transform(OpFilter.filterDirect(movable, pattern), pattern));
    }

    /** @return the variables that a query inside or a BIND does not always give a value to, and that can get a value from a different part */
    private static Set<Var> unclear(Op pattern) {
        var named = new IdentityHashMap<Op1, Collection<Var>>();
        OpWalker.walk(pattern, new OpVisitorBase() {
            @Override
            public void visit(OpProject query) {
                named.put(query, query.getVars());
            }

            @Override
            public void visit(OpExtend bind) {
                named.put(bind, bind.getVarExprList().getVars());
            }
        });
        var result = new HashSet<Var>();
        named.forEach((part, names) -> {
            var variables = new HashSet<>(names);
            variables.removeAll(PatternVariables.certain(part));
            if (!variables.isEmpty()) {
                variables.retainAll(OpVars.visibleVars(without(part, pattern)));
                result.addAll(variables);
            }
        });
        return result;
    }

    /** Jena can make a copy of a BIND before it calls the transformation. The copy contains the same pattern. */
    private static Op without(Op1 part, Op pattern) {
        return Transformer.transform(new TransformCopy() {
            @Override
            public Op transform(OpProject query, Op inside) {
                return query.getSubOp() == part.getSubOp() ? OpTable.unit() : super.transform(query, inside);
            }

            @Override
            public Op transform(OpExtend bind, Op inside) {
                return bind.getSubOp() == part.getSubOp() ? OpTable.unit() : super.transform(bind, inside);
            }
        }, pattern);
    }
}
