package io.github.arnebdt.cimnemom.store.query;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import org.apache.jena.sparql.algebra.Op;
import org.apache.jena.sparql.algebra.OpVars;
import org.apache.jena.sparql.algebra.TransformCopy;
import org.apache.jena.sparql.algebra.op.OpConditional;
import org.apache.jena.sparql.algebra.op.OpJoin;
import org.apache.jena.sparql.algebra.op.OpLeftJoin;
import org.apache.jena.sparql.algebra.op.OpSlice;
import org.apache.jena.sparql.algebra.op.OpTopN;
import org.apache.jena.sparql.algebra.optimize.TransformJoinStrategy;
import org.apache.jena.sparql.core.Var;

/**
 * Calculates the right side of a join with the values of each row from the left side, as Jena does it. This is much faster than a separate
 * calculation. But the result is different if an OPTIONAL or a LIMIT in the right side uses such a variable: the OPTIONAL then finds nothing and
 * keeps its row, and the LIMIT counts different rows. Jena examines this only at some places. This class finds the other ones, and calculates only
 * these joins separately.
 */
// [impl->dsn~index-joins~1]
// JENA-WORKAROUND index-join
final class IndexJoins extends TransformJoinStrategy {

    @Override
    public Op transform(OpJoin join, Op left, Op right) {
        return isSafe(join.getLeft(), join.getRight()) ? super.transform(join, left, right) : new TransformCopy().transform(join, left, right);
    }

    @Override
    public Op transform(OpLeftJoin join, Op left, Op right) {
        return isSafe(join.getLeft(), join.getRight()) ? super.transform(join, left, right) : new TransformCopy().transform(join, left, right);
    }

    private static boolean isSafe(Op left, Op right) {
        return !isDifferentWith(OpVars.visibleVars(left), right);
    }

    /** Test if values for these variables can change the result of a pattern more than a join does it. */
    private static boolean isDifferentWith(Set<Var> variables, Op pattern) {
        return switch (pattern) {
            case OpLeftJoin join when isOnlyOptional(variables, join.getLeft(), join.getRight()) -> true;
            case OpConditional join when isOnlyOptional(variables, join.getLeft(), join.getRight()) -> true;
            case OpSlice slice when uses(slice, variables) -> true;
            case OpTopN slice when uses(slice, variables) -> true;
            default -> PatternVariables.parts(pattern).stream().anyMatch(part -> isDifferentWith(variables, part));
        };
    }

    private static boolean isOnlyOptional(Set<Var> variables, Op left, Op right) {
        var optional = new HashSet<>(variables);
        optional.retainAll(OpVars.mentionedVars(right));
        optional.removeAll(PatternVariables.certain(left));
        return !optional.isEmpty();
    }

    private static boolean uses(Op pattern, Collection<Var> variables) {
        return OpVars.mentionedVars(pattern).stream().anyMatch(variables::contains);
    }
}
