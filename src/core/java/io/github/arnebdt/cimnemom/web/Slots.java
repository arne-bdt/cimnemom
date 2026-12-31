package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Limits the number of actions at the same time, for each owner. An action waits for a free slot, but not without end. */
// [impl->dsn~concurrent-queries~2]
public final class Slots {

    /** An action that can write to a client. */
    public interface Action {
        void run() throws IOException;
    }

    /** A place for one action. */
    public interface Slot extends AutoCloseable {
        @Override
        void close();
    }

    private static final class Owner {
        private final Semaphore free;
        private int actions;

        Owner(int maximum) {
            free = new Semaphore(maximum, true);
        }
    }

    private final int maximum;
    private final Duration limit;
    private final Supplier<VersionException> full;
    /** Only the owners with an action. */
    private final ConcurrentHashMap<Object, Owner> owners = new ConcurrentHashMap<>();

    /** @param limit the longest time to wait for a slot */
    public Slots(int maximum, Duration limit) {
        this(maximum, limit, "queries");
    }

    /** @param actions the name of the actions for the message to the user */
    public Slots(int maximum, Duration limit, String actions) {
        this(maximum, limit, () -> new VersionException(Code.BUSY, "The server does too many " + actions + " at the same time. Try again later."));
    }

    /** @param full makes the error if there is no free slot */
    public Slots(int maximum, Duration limit, Supplier<VersionException> full) {
        if (maximum < 1) {
            throw new IllegalArgumentException("The number of slots must be 1 or more, and not " + maximum + ".");
        }
        this.maximum = maximum;
        this.limit = limit;
        this.full = full;
    }

    public void run(Object owner, Action action) throws IOException {
        try (var _ = enter(owner)) {
            action.run();
        }
    }

    /** Wait for a free slot. The caller must close it. */
    public Slot enter(Object owner) {
        var slots = owners.compute(owner, (key, known) -> {
            var used = known == null ? new Owner(maximum) : known;
            used.actions++;
            return used;
        });
        if (!isFree(slots)) {
            leave(owner);
            throw full.get();
        }
        return () -> {
            slots.free.release();
            leave(owner);
        };
    }

    private void leave(Object owner) {
        owners.compute(owner, (key, used) -> --used.actions == 0 ? null : used);
    }

    private boolean isFree(Owner slots) {
        try {
            return slots.free.tryAcquire(limit.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** The number of owners with an action. */
    public int size() {
        return owners.size();
    }
}
