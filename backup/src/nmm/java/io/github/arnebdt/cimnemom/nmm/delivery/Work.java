package io.github.arnebdt.cimnemom.nmm.delivery;

import io.github.arnebdt.cimnemom.nmm.config.ArchiveLimits;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

/** The threads and the Java memory for the compression and the decompression, for all requests together. */
// [impl->dsn~archive-upload~1]
final class Work implements AutoCloseable {

    /** The semaphore counts parts of this size, because its number has 32 bits. */
    private static final int UNIT = 1024;

    private final ExecutorService threads;
    private final Semaphore memory;
    private final int all;

    Work(ArchiveLimits limits) {
        threads = Executors.newFixedThreadPool(limits.threads(), Thread.ofPlatform().daemon().name("archive-", 0).factory());
        all = (int) Math.min(Integer.MAX_VALUE, limits.memory().toBytes() / UNIT);
        memory = new Semaphore(all, true);
    }

    /** One piece of work with a block. */
    interface Task<T> {
        T run();
    }

    private int units(int bytes) {
        return Math.min(all, (bytes + UNIT - 1) / UNIT);
    }

    /** Wait for the memory, and then do the task in a different thread. */
    CompletableFuture<Integer> start(int bytes, Task<Integer> task) {
        int units = units(bytes);
        memory.acquireUninterruptibly(units);
        try {
            return CompletableFuture.supplyAsync(() -> {
                try {
                    return task.run();
                } finally {
                    memory.release(units);
                }
            }, threads);
        } catch (RuntimeException e) {
            // The service stops.
            memory.release(units);
            throw e;
        }
    }

    /** Wait for the memory, and then do the task in this thread. */
    <T> T run(int bytes, Task<T> task) {
        int units = units(bytes);
        memory.acquireUninterruptibly(units);
        try {
            return task.run();
        } finally {
            memory.release(units);
        }
    }

    ExecutorService threads() {
        return threads;
    }

    @Override
    public void close() {
        threads.shutdown();
    }
}
