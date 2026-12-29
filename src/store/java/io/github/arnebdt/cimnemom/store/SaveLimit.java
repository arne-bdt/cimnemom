package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** The memory for the unsaved commits of all datasets. The first request that waits gets its space first. */
// [impl->dsn~background-saving~1]
final class SaveLimit {

    /** An estimate of the memory for one statement with its nodes. */
    static final int BYTES_OF_STATEMENT = 160;
    private static final int UNIT = 1024;

    private final int units;
    private final Semaphore free;

    SaveLimit(long bytes) {
        units = Math.clamp(bytes / UNIT, 1, Integer.MAX_VALUE);
        free = new Semaphore(units, true);
    }

    /**
     * Wait for space. The caller must not have the lock of a dataset, because the end of a save needs this lock.
     *
     * @return the space that the caller must release. A commit that is larger than the limit gets all space.
     */
    int claim(long statements, Duration patience) {
        int size = Math.clamp(statements * BYTES_OF_STATEMENT / UNIT + 1, 1, units);
        try {
            if (free.tryAcquire(size, patience.toMillis(), TimeUnit.MILLISECONDS)) {
                return size;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VersionException(Code.BUSY, "The server stops.");
        }
        throw new VersionException(Code.BUSY, "The server still saves other imports, and its memory for them is full. Nothing changed. Try again later.");
    }

    void release(int size) {
        free.release(size);
    }

    /** Tell if no commit uses the space. */
    boolean isFree() {
        return free.availablePermits() == units;
    }
}
