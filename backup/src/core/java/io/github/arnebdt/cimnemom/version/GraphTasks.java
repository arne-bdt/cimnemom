package io.github.arnebdt.cimnemom.version;

import io.github.arnebdt.cimnemom.settings.WorkSettings;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.apache.jena.graph.Node;

/** Does the same work for many graphs on some threads. All datasets in the process use the same threads. {@link WorkSettings} contains their number. */
// [impl->dsn~graph-tasks~2]
public final class GraphTasks {

    /** The threads and the memory for one group of settings. */
    static final class Group {
        final WorkSettings settings;
        private final ForkJoinPool threads;
        /** The save in the background must leave processors for the requests. */
        private final ForkJoinPool background;
        private final Parts parts;
        /** The requests to a different process that are open at the same time, for all results together. */
        private final Semaphore requests;
        /** The memory that is free for parts before the receiver needs them. It is negative if many results need their next part. */
        final AtomicLong free;

        private Group(WorkSettings settings) {
            this.settings = settings;
            threads = new ForkJoinPool(settings.threads(), GraphTasks::thread, null, false);
            background = new ForkJoinPool(settings.backgroundThreads(), GraphTasks::thread, null, false);
            parts = new Parts(threads, settings.parts());
            requests = new Semaphore(settings.requests(), true);
            free = new AtomicLong(settings.resultMemory().toBytes());
        }
    }

    private static final Object CHANGE = new Object();
    private static volatile Group group;
    /** These threads only wait for answers. */
    private static final Executor READERS = Executors.newVirtualThreadPerTaskExecutor();

    private static final ThreadLocal<Boolean> IS_BACKGROUND = ThreadLocal.withInitial(() -> false);

    private GraphTasks() {
    }

    /**
     * Use these settings for all work that starts after this call. A service calls this method at its start. Open work continues with the earlier
     * settings, and threads without work end after some time.
     */
    public static void configure(WorkSettings settings) {
        synchronized (CHANGE) {
            if (group == null || !group.settings.equals(settings)) {
                group = new Group(settings);
            }
        }
    }

    /** The present threads. A program that does not call {@link #configure} uses the defaults. */
    static Group group() {
        var now = group;
        if (now != null) {
            return now;
        }
        synchronized (CHANGE) {
            if (group == null) {
                group = new Group(WorkSettings.defaults());
            }
            return group;
        }
    }

    public static WorkSettings settings() {
        return group().settings;
    }

    private static ForkJoinWorkerThread thread(ForkJoinPool pool) {
        var thread = ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool);
        // The default is the class loader of the system. It does not find the libraries in the JAR file of a service.
        thread.setContextClassLoader(GraphTasks.class.getClassLoader());
        return thread;
    }

    /** Do some work on the threads for the background. */
    // [impl->dsn~background-saving~2]
    public static void inBackground(Runnable work) {
        IS_BACKGROUND.set(true);
        try {
            work.run();
        } finally {
            IS_BACKGROUND.remove();
        }
    }

    private static ForkJoinPool threads() {
        var now = group();
        return IS_BACKGROUND.get() || ForkJoinTask.getPool() == now.background ? now.background : now.threads;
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
        return CompletableFuture.supplyAsync(work, group().parts);
    }

    /** Gives parts to the common threads in the sequence of their arrival, but only some at a time. */
    private static final class Parts implements Executor {
        private final Queue<Runnable> waiting = new ArrayDeque<>();
        private final ForkJoinPool threads;
        private final int maximum;
        private int running;

        /** @param maximum the number of parts at the same time. The other threads stay free for {@link #forEach}. */
        Parts(ForkJoinPool threads, int maximum) {
            this.threads = threads;
            this.maximum = maximum;
        }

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
                if (running == maximum || waiting.isEmpty()) {
                    return;
                }
                running++;
                part = waiting.remove();
            }
            // With the method execute, this thread would do its own next part before the work of others.
            threads.externalSubmit(ForkJoinTask.adapt(() -> {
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
     * tasks. The settings contain the maximum number of requests at the same time.
     */
    static <D, T> CompletableFuture<T> start(Supplier<D> request, Function<D, T> work) {
        var now = group();
        return CompletableFuture.supplyAsync(() -> {
            now.requests.acquireUninterruptibly();
            try {
                return request.get();
            } finally {
                now.requests.release();
            }
        }, READERS).thenApplyAsync(work, now.parts);
    }

    /**
     * Read data for each item from a different process, then do work with it. The caller waits for the end of all work. A slow answer stops none of the
     * common threads. If one or more items fail, the method throws the first exception after all work stops.
     */
    public static <T, D> void forEach(Collection<T> items, Function<T, D> request, BiConsumer<T, D> work) {
        var all = items.stream().map(item -> start(() -> request.apply(item), data -> {
            work.accept(item, data);
            return item;
        })).toList();
        CompletionException failure = null;
        for (var one : all) {
            try {
                one.join();
            } catch (CompletionException e) {
                failure = failure == null ? e : failure;
            }
        }
        if (failure != null) {
            throw failure.getCause() instanceof RuntimeException cause ? cause : failure;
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
