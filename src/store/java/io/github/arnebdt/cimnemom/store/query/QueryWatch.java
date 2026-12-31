package io.github.arnebdt.cimnemom.store.query;

import com.sun.management.ThreadMXBean;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.QueryCancelledException;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.expr.aggregate.Accumulator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Ends queries, updates and validations that need too much time or memory.
 *
 * <p>The watch interrupts the thread of the work. The iterators of Jena examine this sign, also in the queries of a SHACL shape. The other loops call {@link Work#check}.
 */
// [impl->dsn~query-end~2]
public final class QueryWatch implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(QueryWatch.class);
    private static final ThreadMXBean THREADS = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final ThreadLocal<Work> PRESENT = new ThreadLocal<>();
    /** The work of a thread without a watch. Nobody ends it. */
    private static final Work FREE = new Work(null);

    /** The query needed more memory than the server has. */
    // [impl->dsn~query-memory~2]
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

        enum Cause { TIME, MEMORY, LIMIT }

        /** The number of rows and triples between two measurements */
        private static final int STEP = 8;
        /** The approximate size of an object without its texts */
        private static final long OBJECT = 64;
        /** A character needs one or two bytes. */
        private static final long CHARACTER = 2;
        /** To make a text, Java needs a place that grows, and then a copy. */
        private static final long COPIES = 4;
        /** For smaller texts, an examination after them is sufficient. */
        private static final long LARGE = 1 << 21;

        private final Thread thread = Thread.currentThread();
        private final long first = THREADS.getThreadAllocatedBytes(thread.threadId());
        /** The guard of the memory, or null if nobody watches the thread */
        private final MemoryGuard guard;
        /** The memory that the guard permitted for the next text. Only the guard changes it. */
        volatile long reserved;
        private volatile Cause cause;
        private volatile long stopped;
        private volatile VersionException problem;
        /** The memory in use before this work made objects that nobody tells about, or a negative number */
        private volatile long before = -1;
        private boolean hasEnded;
        private int objects;
        private long last = first;
        /** The rows contain some of the texts. */
        private final Samples rows = new Samples();
        private final Samples texts = new Samples();

        private Work(MemoryGuard guard) {
            this.guard = guard;
        }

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

        synchronized void stop(Cause reason) {
            if (!hasEnded && cause == null) {
                stopped = System.nanoTime();
                cause = reason;
                thread.interrupt();
            }
        }

        /** After this, the thread can do different work. */
        private synchronized void end() {
            hasEnded = true;
            rows.clear();
            texts.clear();
            if (cause != null) {
                Thread.interrupted();
            }
        }

        /** Nobody watches the thread, for example in a test. */
        boolean isFree() {
            return guard == null;
        }

        /** Somebody told this work to end. */
        boolean hasEnd() {
            return cause != null;
        }

        long stopped() {
            return stopped;
        }

        /** Tell the watch about an object that the work possibly keeps, for example a row before a sort. */
        // [impl->dsn~query-memory~2]
        public void keep(Object object) {
            if (isNextSample()) {
                sample(rows, object, STEP * size(object));
            }
        }

        /** The watch examines only some of the objects. If the result is true, call {@link #keepSample}. */
        boolean isNextSample() {
            return !isFree() && ++objects % STEP == 0;
        }

        /** @param size the size of the object. The others since the last sample have approximately the same one. */
        void keepSample(Object object, Node value) {
            sample(rows, object, STEP * size(value));
        }

        /**
         * Wait until there is memory for a text that a function makes now.
         *
         * @param characters the largest possible number of its characters
         */
        // [impl->dsn~query-memory~2]
        void prepare(double characters) {
            require(characters * CHARACTER * COPIES);
        }

        /** Wait until there is memory for other objects that a function makes now. */
        void require(double bytes) {
            check();
            if (bytes >= LARGE && !isFree()) {
                guard.require(this, (long) bytes);
            }
        }

        /** The function has its result. Others can use the rest of the memory that this work asked for. */
        void release() {
            if (reserved != 0) {
                reserved = 0;
            }
        }

        /**
         * Tell the watch about a new text.
         *
         * @param holder an object that stays in memory together with the text, for example the text itself
         */
        // [impl->dsn~query-memory~2]
        void made(Object holder, long characters) {
            if (!isFree()) {
                release();
                sample(texts, holder, OBJECT + characters * CHARACTER);
                check();
            }
        }

        private void sample(Samples samples, Object object, long size) {
            if (samples.add(object, size)) {
                // Rows can share a long text. Then they are together not larger than the allocated memory.
                long now = THREADS.getThreadAllocatedBytes(thread.threadId());
                samples.take(samples == rows ? now - last : Long.MAX_VALUE);
                if (samples == rows) {
                    last = now;
                }
                guard.examine(this);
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
                // A group has a key, a list of results and places in tables.
                case Accumulator group -> 4 * OBJECT;
                default -> OBJECT;
            };
        }

        /** From now on, the work also keeps objects that nobody tells about, for example the results of a validation. */
        // [impl->dsn~query-memory~2]
        public void hides() {
            if (!isFree() && before < 0) {
                before = guard.base();
            }
        }

        /**
         * Tell if objects that nobody tells about can be the cause of the memory in use. Without this test, the watch would end a work that only reads much data while an import or
         * the loaded data fills the memory.
         */
        // [impl->dsn~query-memory~2]
        boolean canHide(long used, long largest, long limit) {
            // If the loaded data already needs almost all memory, a small increase has no meaning.
            long part = Math.max((largest - before) / 2, (largest - limit) / 4);
            return before >= 0 && used - before >= part && allocated() >= part;
        }

        /** An estimate of the memory that the garbage collector cannot release before the end of this work */
        long kept(long collection) {
            return Math.max(rows.kept(collection), texts.kept(collection));
        }

        /** All memory that this work used until now, also the memory that is free again */
        long allocated() {
            return THREADS.getThreadAllocatedBytes(thread.threadId()) - first;
        }
    }

    private final Set<Work> all = ConcurrentHashMap.newKeySet();
    private final ScheduledThreadPoolExecutor clock = clock();
    private final MemoryGuard guard;

    /**
     * @param memory   the used memory of Java after a garbage collection, from which the watch ends a query
     * @param interval the shortest time between two complete garbage collections that the watch requests
     */
    public QueryWatch(long memory, Duration interval) {
        guard = new MemoryGuard(all, memory, interval);
    }

    private static ScheduledThreadPoolExecutor clock() {
        var executor = new ScheduledThreadPoolExecutor(1, Thread.ofPlatform().daemon().name("query-time").factory());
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
        var work = new Work(guard);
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

    @Override
    public void close() {
        guard.close();
        clock.shutdownNow();
    }
}
