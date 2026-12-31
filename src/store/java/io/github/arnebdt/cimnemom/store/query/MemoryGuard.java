package io.github.arnebdt.cimnemom.store.query;

import com.sun.management.GarbageCollectionNotificationInfo;
import com.sun.management.GarbageCollectorMXBean;
import com.sun.management.GcInfo;
import io.github.arnebdt.cimnemom.store.query.QueryWatch.Work;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.time.Duration;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;
import javax.management.ListenerNotFoundException;
import javax.management.Notification;
import javax.management.NotificationEmitter;
import javax.management.NotificationListener;
import javax.management.openmbean.CompositeData;
import org.apache.jena.query.QueryCancelledException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Ends the work that needs too much memory. It examines the memory after a garbage collection, when a work collects many objects, and before a work makes a long text.
 *
 * <p>All decisions are in one thread. A work that collects objects or makes a long text waits for the decision. Thus it cannot fill the memory in the meantime.
 */
// [impl->dsn~query-memory~2]
final class MemoryGuard implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(MemoryGuard.class);
    private static final Set<String> HEAP = ManagementFactory.getMemoryPoolMXBeans().stream().filter(pool -> pool.getType() == MemoryType.HEAP)
            .map(MemoryPoolMXBean::getName).collect(Collectors.toUnmodifiableSet());
    private static final List<GarbageCollectorMXBean> COLLECTORS = ManagementFactory.getGarbageCollectorMXBeans().stream().map(GarbageCollectorMXBean.class::cast).toList();
    /** A query needs some time to release its memory. Until then, the guard does not end a different one. */
    private static final long RELEASE = TimeUnit.SECONDS.toNanos(2);
    private static final long PAUSE = 50;
    /** This part of the memory stays free for small objects of others when a work makes a long text. */
    private static final int RESERVED_PART = 32;

    /**
     * The result of a garbage collection.
     *
     * @param time the milliseconds since the start of Java
     * @param used the memory in use after it. It can contain garbage, because most collections examine only a part of the memory.
     */
    record Result(long time, long used) {
        static final Result NONE = new Result(-1, 0);

        static Result of(GcInfo info) {
            return new Result(info.getEndTime(),
                    info.getMemoryUsageAfterGc().entrySet().stream().filter(pool -> HEAP.contains(pool.getKey())).mapToLong(pool -> pool.getValue().getUsed()).sum());
        }

        static Result last() {
            return COLLECTORS.stream().map(GarbageCollectorMXBean::getLastGcInfo).filter(Objects::nonNull).max(Comparator.comparingLong(GcInfo::getEndTime)).map(Result::of).orElse(NONE);
        }
    }

    private final Collection<Work> all;
    private final long limit;
    private final long largest = Runtime.getRuntime().maxMemory();
    private final long interval;
    private final ExecutorService decisions = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("query-memory").factory());
    private final NotificationListener listener = this::collected;
    /** The memory in use for which the guard found no more work to end, or 0. Another examination is useful only if the use is higher. */
    private volatile long confirmed;
    /** The time of the last garbage collection that the guard examined */
    private volatile long examined = Result.NONE.time();
    private volatile boolean isCollecting;
    /** The end of the last collection that the guard requested. Only the thread of the decisions uses it. */
    private long requested;

    /**
     * @param all      the present work
     * @param limit    the memory in use after a garbage collection from which the guard ends work
     * @param interval the shortest time between two complete garbage collections that the guard requests
     */
    MemoryGuard(Collection<Work> all, long limit, Duration interval) {
        this.all = all;
        this.limit = limit;
        this.interval = interval.toNanos();
        requested = System.nanoTime() - this.interval;
        COLLECTORS.forEach(collector -> ((NotificationEmitter) collector).addNotificationListener(listener, null, null));
    }

    private static long used() {
        return Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
    }

    /** The memory that the present data needs, with all that is known without a new collection */
    long base() {
        return Math.max(Result.last().used(), confirmed);
    }

    private void collected(Notification notification, Object nothing) {
        if (!notification.getType().equals(GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION)) {
            return;
        }
        var result = Result.of(GarbageCollectionNotificationInfo.from((CompositeData) notification.getUserData()).getGcInfo());
        if (result.used() <= limit) {
            confirmed = 0;
        } else if (!all.isEmpty()) {
            // The thread of the notifications must stay free.
            decisions.execute(() -> examine(result));
        }
    }

    /** Tell if the data that already was in memory at the last examination explains the use. */
    private boolean isKnown(Result result) {
        return result.time() <= examined || confirmed > 0 && result.used() < confirmed + (largest - confirmed) / 4;
    }

    /** A work collected more objects. If the last garbage collection found too little memory, the work waits for a decision. */
    void examine(Work work) {
        if (isCollecting) {
            // Java can do a complete collection at the same time as other work. The memory must not become full in the meantime.
            ask(work, () -> true);
            return;
        }
        // The memory in use also contains garbage. But this test needs almost no time.
        if (used() > limit) {
            var result = Result.last();
            if (result.used() > limit && !isKnown(result)) {
                ask(work, () -> {
                    examine(result);
                    return true;
                });
            }
        }
    }

    /**
     * Wait until there is memory for a long text.
     *
     * @throws QueryCancelledException if there is no memory for it
     */
    void require(Work work, long bytes) {
        while (!isFree(work, bytes) && !ask(work, () -> isFreeAfterCollection(work, bytes))) {
            work.check();
            try {
                Thread.sleep(PAUSE);
            } catch (InterruptedException e) {
                stopWaiting(work);
            }
        }
        work.check();
    }

    private boolean ask(Work work, BooleanSupplier question) {
        try {
            return decisions.submit(question::getAsBoolean).get();
        } catch (InterruptedException e) {
            throw stopWaiting(work);
        } catch (RejectedExecutionException e) {
            throw new QueryCancelledException();
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        }
    }

    private static QueryCancelledException stopWaiting(Work work) {
        Thread.currentThread().interrupt();
        work.check();
        // The service stops.
        throw new QueryCancelledException();
    }

    /** More than one work can ask at the same time. Thus the memory that a work got, but does not use now, is not free. */
    private synchronized boolean isFree(Work work, long bytes) {
        work.reserved = 0;
        boolean isFree = largest - largest / RESERVED_PART - used() - all.stream().mapToLong(other -> other.reserved).sum() >= bytes;
        work.reserved = isFree ? bytes : 0;
        return isFree;
    }

    private boolean isFreeAfterCollection(Work work, long bytes) {
        if (isFree(work, bytes)) {
            return true;
        }
        if (work.hasEnd() || isReleasing() || !canCollect()) {
            return false;
        }
        var result = collect();
        if (isFree(work, bytes)) {
            return true;
        }
        var guilty = guilty(result);
        if (guilty == null) {
            LOG.warn("The server ends a query, because it makes a text that needs {} MB, and {} of {} MB of the Java memory are in use.", bytes >> 20, result.used() >> 20, largest >> 20);
            work.stop(Work.Cause.MEMORY);
        } else {
            end(guilty, result);
        }
        return false;
    }

    private boolean isReleasing() {
        return all.stream().anyMatch(work -> work.hasEnd() && System.nanoTime() - work.stopped() < RELEASE);
    }

    private boolean canCollect() {
        return System.nanoTime() - requested >= interval;
    }

    /** Find the memory that is really in use. */
    private Result collect() {
        isCollecting = true;
        System.gc();
        isCollecting = false;
        requested = System.nanoTime();
        var result = new Result(Result.last().time(), ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
        examined = result.time();
        confirmed = result.used() > limit ? result.used() : 0;
        return result;
    }

    /**
     * End the work that keeps the most memory. If the present work keeps only a small part of the free memory, for example because the loaded data needs almost all of it, its end
     * would not help. Then no work ends.
     */
    private void examine(Result result) {
        if (isReleasing()) {
            return;
        }
        if (isKnown(result)) {
            // A work that ended released its memory.
            confirmed = Math.min(confirmed, result.used());
            return;
        }
        examined = result.time();
        if (guilty(result) == null) {
            return;
        }
        var exact = result;
        if (canCollect()) {
            exact = collect();
        } else {
            confirmed = result.used();
        }
        var guilty = exact.used() > limit ? guilty(exact) : null;
        if (guilty != null) {
            end(guilty, exact);
        }
    }

    private void end(Work guilty, Result result) {
        LOG.warn("The server ends a query, because {} of {} MB of the Java memory are in use. The query allocated {} MB and keeps approximately {} MB.", result.used() >> 20, largest >> 20,
                guilty.allocated() >> 20, guilty.kept(result.time()) >> 20);
        guilty.stop(Work.Cause.MEMORY);
    }

    private Work guilty(Result result) {
        long free = largest - result.used();
        var works = all.stream().filter(work -> !work.hasEnd()).toList();
        if (works.stream().mapToLong(work -> work.kept(result.time())).sum() >= free / 2) {
            return largest(works, work -> work.kept(result.time()));
        }
        // A property path and a validation do not tell which objects they keep. They can be the cause only if the use increased since their start.
        return free > (largest - limit) / 2 ? null : largest(works.stream().filter(work -> work.canHide(result.used(), largest, limit)).toList(), Work::allocated);
    }

    private static Work largest(List<Work> works, ToLongFunction<Work> size) {
        return works.stream().max(Comparator.comparingLong(size)).orElse(null);
    }

    @Override
    public void close() {
        COLLECTORS.forEach(collector -> {
            try {
                ((NotificationEmitter) collector).removeNotificationListener(listener);
            } catch (ListenerNotFoundException e) {
                LOG.debug("The listener is not there.", e);
            }
        });
        decisions.shutdownNow();
    }
}
