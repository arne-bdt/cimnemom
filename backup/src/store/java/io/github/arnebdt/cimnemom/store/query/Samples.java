package io.github.arnebdt.cimnemom.store.query;

import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.lang.ref.WeakReference;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ThreadLocalRandom;

/** Some of the objects that a work made. The garbage collector tells which of them the work still needs. One thread adds the objects. */
// [impl->dsn~query-memory~2]
final class Samples {

    private static final RuntimeMXBean TIME = ManagementFactory.getRuntimeMXBean();
    private static final long SMALLEST = 1 << 18;
    private static final int MOST = 1 << 14;

    /** One object of many. If it is still in memory, this is probably also true for the others that the thread made at the same time. */
    private static final class Sample extends WeakReference<Object> {
        private final long bytes;
        private final long time = TIME.getUptime();

        Sample(Object object, long bytes) {
            super(object);
            this.bytes = bytes;
        }
    }

    private Object candidate;
    private long bytes;
    private long step = SMALLEST;
    private int number;
    /** The thread of the guard reads the samples at the same time. */
    private final Queue<Sample> all = new ConcurrentLinkedQueue<>();

    /**
     * @param size the approximate size of the object, and of similar objects that nobody tells about
     * @return true if the objects since the last sample need a new one. Then call {@link #take}.
     */
    boolean add(Object object, long size) {
        bytes += size;
        // A large object has a larger probability. Thus the result does not depend on the sequence of the objects.
        if (size == bytes || ThreadLocalRandom.current().nextLong(bytes) < size) {
            candidate = object;
        }
        return bytes >= step;
    }

    /** @param most the largest possible size of all objects since the last sample */
    void take(long most) {
        all.add(new Sample(candidate, Math.min(bytes, most)));
        number++;
        if (number > MOST) {
            all.removeIf(old -> old.refersTo(null));
            number = all.size();
            if (number > MOST / 2) {
                step *= 2;
            }
        }
        candidate = null;
        bytes = 0;
    }

    /**
     * An estimate of the memory that the garbage collector cannot release now.
     *
     * @param collection the time of the last garbage collection. A newer object can be garbage.
     */
    long kept(long collection) {
        return all.stream().filter(sample -> sample.time <= collection && !sample.refersTo(null)).mapToLong(sample -> sample.bytes).sum();
    }

    void clear() {
        all.clear();
    }
}
