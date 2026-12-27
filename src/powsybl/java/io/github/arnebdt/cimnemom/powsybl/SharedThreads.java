package io.github.arnebdt.cimnemom.powsybl;

import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.function.IntFunction;

/**
 * The threads for calculations with many cases, for example outages. OpenLoadFlow makes a model of the grid for each thread.
 * Thus all calculations together use only a limited number of threads, and the next calculation waits.
 */
// [impl->dsn~powsybl-outages~2]
final class SharedThreads implements AutoCloseable {

    /** For a small number of cases, the preparation of more threads needs more time than it saves. */
    private static final int MINIMUM = 50;

    private final int count;
    private final Semaphore free;
    private final ExecutorService executor = Executors.newCachedThreadPool(Thread.ofPlatform().name("cases-", 0).factory());

    SharedThreads(int count) {
        this.count = count;
        this.free = new Semaphore(count, true);
    }

    ExecutorService executor() {
        return executor;
    }

    /** @param work gets the number of threads that it can use */
    <T> T use(int cases, IntFunction<T> work) {
        int wanted = cases < MINIMUM ? 1 : count;
        try {
            free.acquire(wanted);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        }
        try {
            return work.apply(wanted);
        } finally {
            free.release(wanted);
        }
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
