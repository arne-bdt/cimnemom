package io.github.arnebdt.cimnemom.store.query;

import java.util.Set;
import org.apache.jena.graph.Node;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.expr.Expr;
import org.apache.jena.sparql.expr.ExprFunction1;
import org.apache.jena.sparql.expr.ExprList;
import org.apache.jena.sparql.expr.NodeValue;
import org.apache.jena.sparql.expr.aggregate.Accumulator;
import org.apache.jena.sparql.expr.aggregate.AggCount;
import org.apache.jena.sparql.expr.aggregate.AggCountVar;
import org.apache.jena.sparql.expr.aggregate.AggGroupConcat;
import org.apache.jena.sparql.expr.aggregate.AggAvg;
import org.apache.jena.sparql.expr.aggregate.AggMax;
import org.apache.jena.sparql.expr.aggregate.AggMin;
import org.apache.jena.sparql.expr.aggregate.AggSample;
import org.apache.jena.sparql.expr.aggregate.AggSum;
import org.apache.jena.sparql.expr.aggregate.Aggregator;
import org.apache.jena.sparql.expr.aggregate.AggregatorBase;
import org.apache.jena.sparql.function.FunctionEnv;

/** Calculates a result for each group of a query, and tells the watch about the groups and about the values that the calculation keeps. */
// [impl->dsn~query-memory~2]
final class WatchedAggregator extends AggregatorBase {

    /** These calculations keep one value at most. {@link LimitedFunctions} tells the watch about the text of GROUP_CONCAT. */
    private static final Set<Class<?>> SMALL = Set.of(AggCount.class, AggCountVar.class, AggSum.class, AggAvg.class, AggMin.class, AggMax.class, AggSample.class);

    private final Aggregator original;
    private final QueryWatch.Work work;
    private final boolean keepsRows;

    WatchedAggregator(Aggregator original, QueryWatch.Work work) {
        super(original.getName(), false, original.getExprList());
        this.work = work;
        boolean isSmall = SMALL.contains(original.getClass()) || original instanceof AggGroupConcat;
        // Only COUNT(DISTINCT *) has no expression.
        keepsRows = !isSmall && original.getExprList() == null;
        this.original = isSmall || keepsRows ? original : original.copy(ExprList.create(original.getExprList().getList().stream().map(expression -> (Expr) new Kept(expression, work)).toList()));
    }

    @Override
    public Accumulator createAccumulator() {
        var accumulator = original.createAccumulator();
        work.keep(accumulator);
        if (!keepsRows) {
            return accumulator;
        }
        return new Accumulator() {
            @Override
            public void accumulate(Binding row, FunctionEnv environment) {
                work.keep(row);
                accumulator.accumulate(row, environment);
            }

            @Override
            public NodeValue getValue() {
                return accumulator.getValue();
            }
        };
    }

    @Override
    public Node getValueEmpty() {
        return original.getValueEmpty();
    }

    @Override
    public Aggregator copy(ExprList expressions) {
        return new WatchedAggregator(original.copy(expressions), work);
    }

    @Override
    public boolean equals(Aggregator other, boolean bySyntax) {
        return this == other;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }

    /** Tells the watch about the values of an expression. */
    private static final class Kept extends ExprFunction1 {
        private final QueryWatch.Work work;

        Kept(Expr expression, QueryWatch.Work work) {
            super(expression, "kept");
            this.work = work;
        }

        @Override
        public NodeValue eval(NodeValue value) {
            if (!work.isNextSample()) {
                return value;
            }
            // Many rows can have the same object as their value. With a copy, the watch does not count an object that Jena keeps for a different reason.
            var copy = NodeValues.copy(value);
            work.keepSample(copy, value.asNode());
            return copy;
        }

        @Override
        public Expr copy(Expr expression) {
            return new Kept(expression, work);
        }
    }
}
