package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.store.log.UnsavedContents;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tells the other servers that this one operates, and deletes the unsaved contents that nobody needs. The two actions have their own threads. Thus no
 * other work of the server, and no large cleanup, can delay a sign until a different server deletes the unsaved work of this one.
 */
// [impl->dsn~unsaved-contents~1]
final class SignsOfLife implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(SignsOfLife.class);

    private final ScheduledExecutorService threads = Executors.newScheduledThreadPool(2, Thread.ofPlatform().daemon().name("signs-of-life-", 0).factory());

    SignsOfLife(Datasets datasets, UnsavedContents.Limits limits) {
        repeat(datasets::giveSign, limits.signInterval());
        repeat(datasets::cleanUnsaved, limits.cleanupInterval());
    }

    private void repeat(Runnable action, Duration interval) {
        threads.scheduleWithFixedDelay(() -> {
            try {
                action.run();
            } catch (RuntimeException e) {
                if (!threads.isShutdown()) {
                    LOG.error("The server cannot use its temporary data in the database. It tries again after {}.", interval, e);
                }
            }
        }, 0, interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public void close() {
        threads.shutdownNow();
    }
}
