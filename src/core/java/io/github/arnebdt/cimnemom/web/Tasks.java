package io.github.arnebdt.cimnemom.web;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * The newest status of the tasks that a service does in the background. A client can wait for a change of a status.
 * Only the last tasks stay in memory. A task that did not end always stays.
 *
 * @param <T> an immutable status
 */
public final class Tasks<T> {

    private static final int KEPT = 1000;
    private static final Duration MAX_WAIT = Duration.ofSeconds(20);

    private final Predicate<T> isDone;
    private final Map<UUID, T> all = new LinkedHashMap<>();

    public Tasks(Predicate<T> isDone) {
        this.isDone = isDone;
    }

    /** @return false if there is a task with this identifier */
    public synchronized boolean add(UUID id, T status) {
        if (all.putIfAbsent(id, status) != null) {
            return false;
        }
        if (all.size() > KEPT) {
            var others = all.values().iterator();
            while (others.hasNext()) {
                if (isDone.test(others.next())) {
                    others.remove();
                    break;
                }
            }
        }
        return true;
    }

    /** Change the status. If somebody removed the task, this has no effect. */
    public synchronized T change(UUID id, UnaryOperator<T> change) {
        var next = all.computeIfPresent(id, (key, status) -> change.apply(status));
        notifyAll();
        return next;
    }

    public synchronized T remove(UUID id) {
        var status = all.remove(id);
        notifyAll();
        return status;
    }

    public synchronized T get(UUID id) {
        return all.get(id);
    }

    /** All tasks, from new to old. */
    public synchronized List<T> list() {
        return new ArrayList<>(all.values()).reversed();
    }

    /**
     * Wait some seconds until the task ends or the client does not know the status.
     *
     * @return the newest status, or null if there is no task
     */
    public synchronized T await(UUID id, Predicate<T> isKnown) {
        var end = System.nanoTime() + MAX_WAIT.toNanos();
        while (true) {
            var status = all.get(id);
            var left = (end - System.nanoTime()) / 1_000_000;
            if (status == null || isDone.test(status) || !isKnown.test(status) || left <= 0) {
                return status;
            }
            try {
                wait(left);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return status;
            }
        }
    }
}
