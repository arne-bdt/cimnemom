package io.github.arnebdt.cimnemom.version;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.apache.jena.graph.Node;

/** Does the same work for many graphs on up to eight threads. All datasets in the process use the same threads. */
// [impl->dsn~graph-tasks~1]
public final class GraphTasks {

    /** The maximum number of threads that calculate at the same time. */
    static final int COUNT = Math.min(8, Runtime.getRuntime().availableProcessors());
    /** One more thread starts only if all threads wait for others. If there are too many, a thread waits without a substitute. */
    private static final ForkJoinPool THREADS = new ForkJoinPool(COUNT, GraphTasks::thread, null, false,
            COUNT, COUNT + 256, 1, pool -> true, 1, TimeUnit.MINUTES);

    private GraphTasks() {
    }

    private static ForkJoinWorkerThread thread(ForkJoinPool pool) {
        var thread = ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool);
        // The default is the class loader of the system. It does not find the libraries in the JAR file of a service.
        thread.setContextClassLoader(GraphTasks.class.getClassLoader());
        return thread;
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

    /** Start one task. The caller does not wait. */
    static <T> CompletableFuture<T> start(Supplier<T> work) {
        return CompletableFuture.supplyAsync(work, THREADS);
    }

    /**
     * Get an answer from a different process. If all common threads wait for answers, one more thread does the work of other tasks. Thus
     * slow answers do not stop them.
     */
    public static <T> T waitFor(Supplier<T> request) {
        if (!ForkJoinTask.inForkJoinPool()) {
            return request.get();
        }
        var answer = new Answer<>(request);
        try {
            ForkJoinPool.managedBlock(answer);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException("The task was interrupted.");
        }
        return answer.result;
    }

    private static final class Answer<T> implements ForkJoinPool.ManagedBlocker {
        private final Supplier<T> request;
        private T result;
        private boolean isDone;

        Answer(Supplier<T> request) {
            this.request = request;
        }

        @Override
        public boolean block() {
            result = request.get();
            isDone = true;
            return true;
        }

        @Override
        public boolean isReleasable() {
            return isDone;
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
