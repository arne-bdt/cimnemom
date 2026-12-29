package io.github.arnebdt.cimnemom.version;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.apache.jena.graph.Node;

/** Does the same work for many graphs on up to eight threads. All datasets in the process use the same threads. */
// [impl->dsn~graph-tasks~1]
public final class GraphTasks {

    /** The maximum number of threads that calculate at the same time. */
    static final int COUNT = Math.min(8, Runtime.getRuntime().availableProcessors());
    private static final ForkJoinPool THREADS = new ForkJoinPool(COUNT, GraphTasks::thread, null, false);
    /** The maximum number of parts of results that the threads make at the same time. One thread stays free for {@link #forEach}. */
    static final int MAX_PARTS = Math.max(1, COUNT - 1);
    private static final Executor PARTS = new Parts();
    /** The requests to a different process that are open at the same time, for all results together. */
    private static final Semaphore REQUESTS = new Semaphore(COUNT, true);
    /** These threads only wait for answers. */
    private static final Executor READERS = Executors.newVirtualThreadPerTaskExecutor();

    /** The save in the background must leave processors for the requests. */
    private static final ForkJoinPool BACKGROUND = new ForkJoinPool(Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 8), GraphTasks::thread, null, false);
    private static final ThreadLocal<Boolean> IS_BACKGROUND = ThreadLocal.withInitial(() -> false);

    private GraphTasks() {
    }

    private static ForkJoinWorkerThread thread(ForkJoinPool pool) {
        var thread = ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool);
        // The default is the class loader of the system. It does not find the libraries in the JAR file of a service.
        thread.setContextClassLoader(GraphTasks.class.getClassLoader());
        return thread;
    }

    /** Do some work with a maximum of half of the processors. */
    // [impl->dsn~background-saving~1]
    public static void inBackground(Runnable work) {
        IS_BACKGROUND.set(true);
        try {
            work.run();
        } finally {
            IS_BACKGROUND.remove();
        }
    }

    private static ForkJoinPool threads() {
        return IS_BACKGROUND.get() || ForkJoinTask.getPool() == BACKGROUND ? BACKGROUND : THREADS;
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
        threads().invoke(ForkJoinTask.adapt(all));
        if (failure.get() != null) {
            throw failure.get();
        }
    }

    /** Start one part of a result. The caller does not wait. */
    static <T> CompletableFuture<T> start(Supplier<T> work) {
        return CompletableFuture.supplyAsync(work, PARTS);
    }

    /** Gives parts to the common threads in the sequence of their arrival, but only some at a time. */
    private static final class Parts implements Executor {
        private final Queue<Runnable> waiting = new ArrayDeque<>();
        private int running;

        @Override
        public void execute(Runnable part) {
            synchronized (this) {
                waiting.add(part);
            }
            startNext();
        }

        private void startNext() {
            Runnable part;
            synchronized (this) {
                if (running == MAX_PARTS || waiting.isEmpty()) {
                    return;
                }
                running++;
                part = waiting.remove();
            }
            // With the method execute, this thread would do its own next part before the work of others.
            THREADS.externalSubmit(ForkJoinTask.adapt(() -> {
                try {
                    part.run();
                } finally {
                    synchronized (this) {
                        running--;
                    }
                    startNext();
                }
            }));
        }
    }

    /**
     * Read data from a different process, then do work with it. The first step uses none of the common threads. Thus slow answers do not stop other
     * tasks. The maximum number of requests at the same time is the same as the number of threads.
     */
    static <D, T> CompletableFuture<T> start(Supplier<D> request, Function<D, T> work) {
        return CompletableFuture.supplyAsync(() -> {
            REQUESTS.acquireUninterruptibly();
            try {
                return request.get();
            } finally {
                REQUESTS.release();
            }
        }, READERS).thenApplyAsync(work, PARTS);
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
