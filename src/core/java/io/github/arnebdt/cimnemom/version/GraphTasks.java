package io.github.arnebdt.cimnemom.version;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.apache.jena.graph.Node;

/** Does the same work for many graphs on up to eight threads. All datasets in the process use the same threads. */
// [impl->dsn~graph-tasks~1]
public final class GraphTasks {

    private static final ForkJoinPool THREADS = new ForkJoinPool(Math.min(8, Runtime.getRuntime().availableProcessors()));

    private GraphTasks() {
    }

    /** Do the work for each item. If one or more items fail, the method throws the first exception after all work stops. */
    public static <T> void forEach(Collection<T> items, Consumer<T> work) {
        if (items.size() < 2) {
            items.forEach(work);
            return;
        }
        var failure = new AtomicReference<RuntimeException>();
        var tasks = items.stream().map(item -> ForkJoinTask.adapt(() -> {
            try {
                if (failure.get() == null) {
                    work.accept(item);
                }
            } catch (RuntimeException e) {
                failure.compareAndSet(null, e);
            }
        })).toList();
        // A thread that waits for its tasks also does their work. Thus the threads cannot block each other.
        Runnable all = () -> ForkJoinTask.invokeAll(tasks);
        THREADS.invoke(ForkJoinTask.adapt(all));
        if (failure.get() != null) {
            throw failure.get();
        }
    }

    /**
     * Do the work for lists of graphs. The first graph of each series comes before all others, because it can become their base.
     *
     * @param size the maximum number of graphs in one list
     */
    public static void forEachSeries(Collection<Node> names, int size, Consumer<List<Node>> work) {
        var first = new ArrayList<List<Node>>();
        var others = new ArrayList<Node>();
        var known = new HashSet<String>();
        for (var name : names.stream().sorted(Comparator.comparing(Node::toString)).toList()) {
            if (known.add(BaseGraphs.series(name))) {
                first.add(List.of(name));
            } else {
                others.add(name);
            }
        }
        forEach(first, work);
        forEach(parts(others, size), work);
    }

    /** Divide a list into lists with a maximum size. */
    public static <T> List<List<T>> parts(List<T> all, int size) {
        var parts = new ArrayList<List<T>>();
        for (int start = 0; start < all.size(); start += size) {
            parts.add(all.subList(start, Math.min(all.size(), start + size)));
        }
        return parts;
    }
}
