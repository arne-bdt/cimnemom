package io.github.arnebdt.cimnemom.store.query;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import org.apache.jena.sparql.algebra.Op;
import org.apache.jena.sparql.algebra.OpVars;
import org.apache.jena.sparql.algebra.OpVisitorBase;
import org.apache.jena.sparql.algebra.OpWalker;
import org.apache.jena.sparql.algebra.TransformCopy;
import org.apache.jena.sparql.algebra.Transformer;
import org.apache.jena.sparql.algebra.op.OpFilter;
import org.apache.jena.sparql.algebra.op.OpProject;
import org.apache.jena.sparql.algebra.op.OpTable;
import org.apache.jena.sparql.algebra.optimize.TransformFilterPlacement;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.expr.ExprList;

/**
 * Moves the filters to the place where their variables get a value, as Jena does it. But Jena also moves a filter into a query inside if this query
 * only names the variable, and gives no value to it. A part outside can give the value later. Then the filter removes a correct row or keeps an
 * incorrect one. This class does not move such a filter.
 */
// [impl->dsn~inner-query-filters~1]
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
        return OpFilter.filterBy(fixed, movable.isEmpty() ? pattern : super.transform((OpFilter) OpFilter.filterBy(movable, pattern), pattern));
    }

    /** @return the variables that a query inside does not always give a value to, and that a different part also contains */
    private static Set<Var> unclear(Op pattern) {
        var queries = new ArrayList<OpProject>();
        OpWalker.walk(pattern, new OpVisitorBase() {
            @Override
            public void visit(OpProject query) {
                queries.add(query);
            }
        });
        var result = new HashSet<Var>();
        for (var query : queries) {
            var variables = new HashSet<>(query.getVars());
            variables.removeAll(PatternVariables.certain(query));
            if (!variables.isEmpty()) {
                variables.retainAll(OpVars.mentionedVars(without(query, pattern)));
                result.addAll(variables);
            }
        }
        return result;
    }

    private static Op without(OpProject query, Op pattern) {
        return Transformer.transform(new TransformCopy() {
            @Override
            public Op transform(OpProject project, Op part) {
                return project == query ? OpTable.unit() : super.transform(project, part);
            }
        }, pattern);
    }
}
