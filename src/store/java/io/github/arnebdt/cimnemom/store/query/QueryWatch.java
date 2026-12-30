package io.github.arnebdt.cimnemom.store.query;

import com.sun.management.GarbageCollectionNotificationInfo;
import com.sun.management.ThreadMXBean;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;
import javax.management.Notification;
import javax.management.NotificationEmitter;
import javax.management.NotificationListener;
import javax.management.openmbean.CompositeData;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.QueryCancelledException;
import org.apache.jena.sparql.engine.binding.Binding;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Ends queries, updates and validations that need too much time or memory.
 *
 * <p>The watch interrupts the thread of the work. The iterators of Jena examine this sign, also in the queries of a SHACL shape. The other loops call {@link Work#check}.
 */
// [impl->dsn~query-end~1]
public final class QueryWatch implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(QueryWatch.class);
    private static final ThreadMXBean THREADS = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final ThreadLocal<Work> PRESENT = new ThreadLocal<>();
    /** The work of a thread without a watch. Nobody ends it. */
    private static final Work FREE = new Work();
    private static final Set<String> HEAP = ManagementFactory.getMemoryPoolMXBeans().stream().filter(pool -> pool.getType() == MemoryType.HEAP)
            .map(MemoryPoolMXBean::getName).collect(Collectors.toUnmodifiableSet());
    /** A query needs some time to release its memory. Until then, the watch does not end a different one. */
    private static final long RELEASE = TimeUnit.SECONDS.toNanos(2);

    /** The query needed more memory than the server has. */
    // [impl->dsn~query-memory~1]
    public static final class MemoryException extends QueryCancelledException {
        @Override
        public String getMessage() {
            return "The server ended the query, because the free memory is too small for it. Select less data, or sort and group fewer rows.";
        }
    }

    /** An action that can write to a client. */
    @FunctionalInterface
    public interface Action<T, E extends Exception> {
        T run() throws E;
    }

    /** A query, an update or a validation in one thread. */
    public static final class Work {

        private enum Cause { TIME, MEMORY, LIMIT }

        /** One object of many. If it is still in memory, this is probably also true for the objects that the thread made before it. */
        private static final class Sample extends WeakReference<Object> {
            private final long bytes;

            Sample(Object object, long bytes) {
                super(object);
                this.bytes = bytes;
            }
        }

        /** The number of objects between two measurements */
        private static final int STEP = 8;
        /** The approximate size of an object without its texts */
        private static final long OBJECT = 64;
        private static final long SMALLEST_SAMPLE = 1 << 18;
        private static final int MOST_SAMPLES = 1 << 14;

        private final Thread thread = Thread.currentThread();
        private final long first = THREADS.getThreadAllocatedBytes(thread.threadId());
        private volatile Cause cause;
        private volatile long stopped;
        private volatile VersionException problem;
        private volatile boolean hides;
        private boolean hasEnded;
        private int objects;
        private long bytes;
        private long last = first;
        private long step = SMALLEST_SAMPLE;
        private List<Sample> samples = new ArrayList<>();

        /** @throws RuntimeException if the work must end */
        public void check() {
            if (cause != null) {
                throw switch (cause) {
                    case TIME -> new QueryCancelledException();
                    case MEMORY -> new MemoryException();
                    case LIMIT -> problem;
                };
            }
        }

        /** End this work with an error. Jena ignores most errors of a function and continues with the next row. */
        VersionException fail(VersionException error) {
            if (!isFree()) {
                synchronized (this) {
                    problem = problem == null ? error : problem;
                    stop(Cause.LIMIT);
                }
            }
            return error;
        }

        private synchronized void stop(Cause reason) {
            if (!hasEnded && cause == null) {
                stopped = System.nanoTime();
                cause = reason;
                thread.interrupt();
            }
        }

        /** After this, the thread can do different work. */
        private synchronized void end() {
            hasEnded = true;
            samples = List.of();
            if (cause != null) {
                Thread.interrupted();
            }
        }

        /** Nobody watches the thread, for example in a test. */
        boolean isFree() {
            return this == FREE;
        }

        /** Tell the watch about an object that the work possibly keeps, for example a row before a sort. */
        // [impl->dsn~query-memory~1]
        public void keep(Object object) {
            if (!isFree() && ++objects % STEP == 0) {
                bytes += STEP * size(object);
                if (bytes >= step) {
                    // Rows can share a long text. Then they are together not larger than the allocated memory.
                    long now = THREADS.getThreadAllocatedBytes(thread.threadId());
                    if (add(new Sample(object, Math.min(bytes, now - last)))) {
                        step *= 2;
                    }
                    last = now;
                    bytes = 0;
                }
            }
        }

        private static long size(Object object) {
            return switch (object) {
                case Binding row -> {
                    long size = OBJECT;
                    for (var names = row.vars(); names.hasNext(); ) {
                        size += size(row.get(names.next()));
                    }
                    yield size;
                }
                case Triple triple -> OBJECT + size(triple.getSubject()) + size(triple.getObject());
                case Node node when node.isURI() -> OBJECT + node.getURI().length();
                case Node node when node.isLiteral() -> OBJECT + node.getLiteralLexicalForm().length();
                default -> OBJECT;
            };
        }

        /** From now on, the work also keeps objects that nobody tells about, for example the groups of a query. */
        // [impl->dsn~query-memory~1]
        public void hides() {
            if (!isFree()) {
                hides = true;
            }
        }

        /** @return true if there are many samples, thus the next ones must be for more objects */
        private synchronized boolean add(Sample sample) {
            boolean isFull = samples.size() == MOST_SAMPLES;
            if (isFull) {
                samples.removeIf(old -> old.refersTo(null));
            }
            samples.add(sample);
            return isFull && samples.size() > MOST_SAMPLES / 2;
        }

        /** An estimate of the memory that the garbage collector cannot release before the end of this work */
        private synchronized long kept() {
            return samples.stream().filter(sample -> !sample.refersTo(null)).mapToLong(sample -> sample.bytes).sum();
        }

        /** All memory that this work used until now, also the memory that is free again */
        private long allocated() {
            return THREADS.getThreadAllocatedBytes(thread.threadId()) - first;
        }
    }

    private final long limit;
    private final long largest = Runtime.getRuntime().maxMemory();
    private final Set<Work> all = ConcurrentHashMap.newKeySet();
    private final ScheduledThreadPoolExecutor clock = thread("query-time");
    private final ScheduledThreadPoolExecutor guard = thread("query-memory");
    private final List<NotificationEmitter> collectors = ManagementFactory.getGarbageCollectorMXBeans().stream().map(NotificationEmitter.class::cast).toList();
    private final NotificationListener listener = this::collected;
    /** The used memory after the last complete collection that this class requested, or 0. Only the guard uses it. */
    private long confirmed;

    /** @param memory the used memory of Java after a garbage collection, from which the watch ends a query */
    public QueryWatch(long memory) {
        limit = memory;
        collectors.forEach(collector -> collector.addNotificationListener(listener, null, null));
    }

    private static ScheduledThreadPoolExecutor thread(String name) {
        var executor = new ScheduledThreadPoolExecutor(1, Thread.ofPlatform().daemon().name(name).factory());
        executor.setRemoveOnCancelPolicy(true);
        return executor;
    }

    /** The work of this thread */
    public static Work work() {
        var work = PRESENT.get();
        return work == null ? FREE : work;
    }

    /**
     * Do a part of a request that the watch can end. It must not change data outside of its own memory.
     *
     * @throws QueryCancelledException if the watch ended it
     * @throws VersionException if a function made a result above a limit
     */
    public <T, E extends Exception> T run(Duration time, Action<T, E> action) throws E {
        var work = new Work();
        PRESENT.set(work);
        all.add(work);
        var alarm = clock.schedule(() -> work.stop(Work.Cause.TIME), time.toNanos(), TimeUnit.NANOSECONDS);
        try {
            var result = action.run();
            work.check();
            return result;
        } catch (StackOverflowError e) {
            LOG.debug("The parts of a request contain each other too many times.", e);
            throw new VersionException(Code.INVALID, "The parts of this request contain each other too many times.");
        } catch (Exception e) {
            // The interruption can cause a different exception, for example in the connection to the client.
            work.check();
            throw e;
        } finally {
            alarm.cancel(false);
            all.remove(work);
            PRESENT.remove();
            work.end();
        }
    }

    // [impl->dsn~query-memory~1]
    private void collected(Notification notification, Object nothing) {
        if (all.isEmpty() || !notification.getType().equals(GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION)) {
            return;
        }
        var info = GarbageCollectionNotificationInfo.from((CompositeData) notification.getUserData());
        long used = info.getGcInfo().getMemoryUsageAfterGc().entrySet().stream().filter(pool -> HEAP.contains(pool.getKey())).mapToLong(pool -> pool.getValue().getUsed()).sum();
        if (used > limit) {
            // The thread of the notifications must stay free.
            guard.execute(() -> examine(used));
        }
    }

    /**
     * End the query that keeps the most memory. If the queries keep only a small part of the free memory, for example because the loaded data needs almost all of it, their end
     * would not help. Then no query ends.
     */
    // [impl->dsn~query-memory~1]
    private void examine(long usedNow) {
        if (all.stream().anyMatch(work -> work.cause != null && System.nanoTime() - work.stopped < RELEASE)) {
            return;
        }
        if (confirmed > 0 && usedNow < confirmed + (largest - confirmed) / 4 || largest(usedNow) == null) {
            return;
        }
        // The number can contain garbage, because most collections examine only a part of the memory.
        System.gc();
        long used = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
        confirmed = used > limit ? used : 0;
        var guilty = used > limit ? largest(used) : null;
        if (guilty != null) {
            confirmed = 0;
            LOG.warn("The server ends a query, because {} of {} MB of the Java memory are in use. The query allocated {} MB and keeps approximately {} MB.", used >> 20, largest >> 20,
                    guilty.allocated() >> 20, guilty.kept() >> 20);
            guilty.stop(Work.Cause.MEMORY);
        }
    }

    private Work largest(long used) {
        long free = largest - used;
        var works = all.stream().filter(work -> work.cause == null).toList();
        if (works.stream().mapToLong(Work::kept).sum() >= free / 2) {
            return largest(works, Work::kept);
        }
        // Not all work tells which objects it keeps. Almost without free memory, the complete allocation is the measure.
        if (free > (largest - limit) / 2) {
            return null;
        }
        var large = works.stream().filter(work -> work.allocated() >= free / 2).toList();
        var hidden = large.stream().filter(work -> work.hides).toList();
        return largest(hidden.isEmpty() ? large : hidden, Work::allocated);
    }

    private static Work largest(List<Work> works, ToLongFunction<Work> size) {
        return works.stream().max(Comparator.comparingLong(size)).orElse(null);
    }

    @Override
    public void close() {
        collectors.forEach(collector -> {
            try {
                collector.removeNotificationListener(listener);
            } catch (javax.management.ListenerNotFoundException e) {
                LOG.debug("The listener is not there.", e);
            }
        });
        clock.shutdownNow();
        guard.shutdownNow();
    }
}
