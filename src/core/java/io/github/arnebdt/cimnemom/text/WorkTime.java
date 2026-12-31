package io.github.arnebdt.cimnemom.text;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

/**
 * Counts the time of a calculation with the texts of a request, for example a comparison. The calculation and the reading have one limit together. Only
 * the thread that makes this object can use it. A calculation that waits for something else needs a new object after that.
 */
// [impl->dsn~file-limits~2]
public final class WorkTime {

    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    /** The clock is slow in comparison with one step. */
    private static final int STEPS = 256;

    private final RequestTexts request;
    private long last = now();
    private int steps;

    public WorkTime(RequestTexts request) {
        this.request = request;
    }

    /** The time in which this thread works. Java does not know it for a virtual thread. Then this is the usual time. */
    static long now() {
        return Thread.currentThread().isVirtual() ? System.nanoTime() : THREADS.getCurrentThreadCpuTime();
    }

    /**
     * Call this for each small part of the calculation.
     *
     * @throws io.github.arnebdt.cimnemom.version.VersionException if the request needs too much time
     */
    public void step() {
        if (++steps >= STEPS) {
            steps = 0;
            long now = now();
            request.add(now - last, 0);
            last = now;
        }
    }
}
