package io.github.arnebdt.cimnemom.store.query;

import java.util.Comparator;
import java.util.List;
import org.apache.jena.query.ARQ;
import org.apache.jena.query.SortCondition;
import org.apache.jena.sparql.algebra.Op;
import org.apache.jena.sparql.algebra.OpVars;
import org.apache.jena.sparql.algebra.op.OpDistinct;
import org.apache.jena.sparql.algebra.op.OpGroup;
import org.apache.jena.sparql.algebra.op.OpJoin;
import org.apache.jena.sparql.algebra.op.OpLeftJoin;
import org.apache.jena.sparql.algebra.op.OpMinus;
import org.apache.jena.sparql.algebra.op.OpOrder;
import org.apache.jena.sparql.algebra.op.OpPath;
import org.apache.jena.sparql.core.VarExprList;
import org.apache.jena.sparql.engine.ExecutionContext;
import org.apache.jena.sparql.engine.QueryIterator;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.engine.binding.BindingComparator;
import org.apache.jena.sparql.engine.iterator.QueryIterDistinct;
import org.apache.jena.sparql.engine.iterator.QueryIterGroup;
import org.apache.jena.sparql.engine.iterator.QueryIterMinus;
import org.apache.jena.sparql.engine.iterator.QueryIterPath;
import org.apache.jena.sparql.engine.iterator.QueryIterProcessBinding;
import org.apache.jena.sparql.engine.iterator.QueryIterSort;
import org.apache.jena.sparql.engine.iterator.QueryIteratorWrapper;
import org.apache.jena.sparql.engine.join.Join;
import org.apache.jena.sparql.engine.main.OpExecutor;
import org.apache.jena.sparql.engine.main.QC;
import org.apache.jena.sparql.expr.ExprAggregator;
import org.apache.jena.sparql.util.Symbol;

/** Executes the parts of a query as Jena does it. It tells the {@link QueryWatch} about the rows that a part keeps, and it can end a sort and a property path. */
// [impl->dsn~query-end~2]
// [impl->dsn~query-memory~2]
public final class WatchedExecutor extends OpExecutor {

    /** The number of comparisons between two examinations */
    private static final int STEP = 1 << 10;

    /** The value is true if the caller keeps all rows, as an update does. */
    static final Symbol KEEPS_ROWS = Symbol.create("urn:cimnemom:keeps-rows");

    private final QueryWatch.Work work = QueryWatch.work();

    private WatchedExecutor(ExecutionContext context) {
        super(context);
    }

    /** Use this class for all queries, updates and shapes of this process. */
    public static void install() {
        QC.setFactory(ARQ.getContext(), WatchedExecutor::new);
    }

    @Override
    public QueryIterator executeOp(Op part, QueryIterator input) {
        var rows = super.executeOp(part, input);
        return execCxt.getContext().isTrue(KEEPS_ROWS) ? kept(rows) : rows;
    }

    /** The rows that a part of the query keeps in memory until its end */
    private QueryIterator kept(QueryIterator rows) {
        return work.isFree() || rows.isJoinIdentity() ? rows : new QueryIteratorWrapper(rows) {
            @Override
            protected Binding moveToNextBinding() {
                var row = super.moveToNextBinding();
                work.keep(row);
                return row;
            }
        };
    }

    /** Jena examines the sign for the end only before and after a sort. */
    private Comparator<Binding> comparator(List<SortCondition> conditions) {
        var comparator = new BindingComparator(conditions, execCxt);
        return new Comparator<>() {
            private int comparisons;

            @Override
            public int compare(Binding a, Binding b) {
                if (++comparisons % STEP == 0) {
                    work.check();
                }
                return comparator.compare(a, b);
            }
        };
    }

    @Override
    protected QueryIterator execute(OpOrder order, QueryIterator input) {
        return QueryIterSort.create(kept(exec(order.getSubOp(), input)), comparator(order.getConditions()), execCxt);
    }

    @Override
    protected QueryIterator execute(OpDistinct distinct, QueryIterator input) {
        var conditions = distinct.getSubOp() instanceof OpOrder order ? order.getConditions() : null;
        return new QueryIterDistinct(kept(exec(distinct.getSubOp(), input)), conditions, execCxt);
    }

    @Override
    protected QueryIterator execute(OpJoin join, QueryIterator input) {
        return Join.join(kept(exec(join.getLeft(), input)), kept(exec(join.getRight(), root())), execCxt);
    }

    @Override
    protected QueryIterator execute(OpLeftJoin join, QueryIterator input) {
        return Join.leftJoin(kept(exec(join.getLeft(), input)), kept(exec(join.getRight(), root())), join.getExprs(), execCxt);
    }

    @Override
    protected QueryIterator execute(OpMinus minus, QueryIterator input) {
        var common = OpVars.visibleVars(minus.getLeft());
        common.retainAll(OpVars.visibleVars(minus.getRight()));
        return QueryIterMinus.create(kept(exec(minus.getLeft(), input)), kept(exec(minus.getRight(), root())), common, execCxt);
    }

    @Override
    protected QueryIterator execute(OpGroup group, QueryIterator input) {
        if (work.isFree()) {
            return super.execute(group, input);
        }
        var rows = exec(group.getSubOp(), input);
        if (group.getAggregators().isEmpty() && !group.getGroupVars().isEmpty()) {
            // Without a result for each group, the groups are only different rows.
            return new QueryIterDistinct(kept(new QueryIterProcessBinding(rows, execCxt) {
                @Override
                public Binding accept(Binding row) {
                    return key(group.getGroupVars(), row);
                }
            }), null, execCxt);
        }
        var results = group.getAggregators().stream().map(result -> new ExprAggregator(result.getVar(), new WatchedAggregator(result.getAggregator(), work))).toList();
        return new QueryIterGroup(rows, group.getGroupVars(), results, execCxt);
    }

    private Binding key(VarExprList names, Binding row) {
        var key = Binding.builder();
        for (var name : names.getVars()) {
            var value = names.get(name, row, execCxt);
            if (value != null) {
                key.add(name, value);
            }
        }
        return key.build();
    }

    @Override
    protected QueryIterator execute(OpPath path, QueryIterator input) {
        work.hides();
        return new QueryIterPath(path.getTriplePath(), input, ExecutionContext.copyChangeActiveGraph(execCxt, new WatchedGraph(execCxt.getActiveGraph())));
    }
}
