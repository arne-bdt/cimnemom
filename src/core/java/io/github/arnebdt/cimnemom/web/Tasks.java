package io.github.arnebdt.cimnemom.web;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.function.UnaryOperator;

/**
 * The newest status of the tasks that a service does in the background. A client can wait for a change of a status.
 * Only the last tasks stay in memory. A task that did not end always stays, and also the newest one.
 *
 * @param <T> an immutable status
 */
public final class Tasks<T> {

    /**
     * @param size        the maximum for the sum of the sizes of all results
     * @param kept        the number of tasks in memory
     * @param longestWait how long a client can wait for a change
     */
    public record Limits(int size, int kept, Duration longestWait) {
    }

    private final Predicate<T> isDone;
    private final ToIntFunction<T> size;
    private final Limits limits;
    private final Map<UUID, T> all = new LinkedHashMap<>();
    /** The sizes of the results, and their sum. */
    private final Map<UUID, Integer> sizes = new HashMap<>();
    private long sum;

    /** @param size the size of the result in a status */
    public Tasks(Predicate<T> isDone, ToIntFunction<T> size, Limits limits) {
        this.isDone = isDone;
        this.size = size;
        this.limits = limits;
    }

    /** @return false if there is a task with this identifier */
    public synchronized boolean add(UUID id, T status) {
        if (all.putIfAbsent(id, status) != null) {
            return false;
        }
        measure(id, status);
        return true;
    }

    /** Remember the size of a changed task. If there is not sufficient space, the oldest tasks go away. */
    private void measure(UUID id, T status) {
        int next = status == null ? 0 : size.applyAsInt(status);
        var before = next == 0 ? sizes.remove(id) : sizes.put(id, next);
        sum += next - (before == null ? 0 : before);
        var others = all.entrySet().iterator();
        while ((all.size() > limits.kept() || sum > limits.size()) && others.hasNext()) {
            var other = others.next();
            if (!other.getKey().equals(id) && isDone.test(other.getValue()) && (all.size() > limits.kept() || sizes.containsKey(other.getKey()))) {
                others.remove();
                var removed = sizes.remove(other.getKey());
                sum -= removed == null ? 0 : removed;
            }
        }
    }

    /** Change the status. If somebody removed the task, this has no effect. */
    public synchronized T change(UUID id, UnaryOperator<T> change) {
        var next = all.computeIfPresent(id, (key, status) -> change.apply(status));
        measure(id, next);
        notifyAll();
        return next;
    }

    public synchronized T remove(UUID id) {
        var status = all.remove(id);
        measure(id, null);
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
        var end = System.nanoTime() + limits.longestWait().toNanos();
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
