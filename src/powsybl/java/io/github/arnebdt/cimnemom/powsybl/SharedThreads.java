package io.github.arnebdt.cimnemom.powsybl;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntFunction;

/**
 * The threads for calculations with many cases, for example outages. OpenLoadFlow makes a model of the grid for each thread.
 * Thus usually only one calculation with many cases operates at a time.
 */
// [impl->dsn~powsybl-outages~5]
final class SharedThreads implements AutoCloseable {

    private final int count;
    private final int minimum;
    private final ExecutorService executor = Executors.newCachedThreadPool(Thread.ofPlatform().name("cases-", 0).factory());

    /** @param minimum for a smaller number of cases, the preparation of more threads needs more time than it saves */
    SharedThreads(int count, int minimum) {
        this.count = count;
        this.minimum = minimum;
    }

    ExecutorService executor() {
        return executor;
    }

    /** @param work gets the number of threads that it can use */
    <T> T use(int cases, IntFunction<T> work) {
        return work.apply(cases < minimum ? 1 : count);
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
