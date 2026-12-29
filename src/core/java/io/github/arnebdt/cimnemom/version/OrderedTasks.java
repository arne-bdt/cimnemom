package io.github.arnebdt.cimnemom.version;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/**
 * Makes the parts of one result on the threads of {@link GraphTasks}, and gives them to a receiver in their sequence. The receiver operates in
 * the thread of the caller. Thus a slow client never stops a common thread.
 *
 * <p>Some parts are ready before the receiver needs them. All results in the process share the memory for these parts. If there is no free
 * memory, a result continues with one part at a time. Thus results never wait for each other.
 *
 * @param <T> a part of the result
 */
// [impl->dsn~ordered-tasks~1]
public final class OrderedTasks<T> implements AutoCloseable {

    /** The memory that is free for parts before the receiver needs them. It is negative if many results need their next part. */
    static final AtomicLong FREE = new AtomicLong(Runtime.getRuntime().maxMemory() / 4);
    /** The maximum number of parts that are open. A large part must not stop the small parts after it. */
    static final int MAX_OPEN = 4 * GraphTasks.COUNT;

    /** Uses one part. */
    public interface Receiver<T> {
        void accept(T part) throws IOException;
    }

    /** Makes one part. */
    public interface Work<T> {
        /** @param stop throws an exception if nobody needs the part. A long task calls it frequently. */
        T make(Runnable stop);
    }

    /** Makes one part from data that a different process sent. */
    public interface WorkWithData<D, T> {
        /** @param stop see {@link Work} */
        T make(D data, Runnable stop);
    }

    /** One part, and the memory that it uses. */
    private record Open<T>(AtomicLong bytes, CompletableFuture<T> part) {
    }

    private final ToLongFunction<T> size;
    private final Receiver<T> receiver;
    private final ArrayDeque<Open<T>> open = new ArrayDeque<>();
    private volatile boolean isStopped;

    /** @param size the memory that a complete part uses, in bytes */
    public OrderedTasks(ToLongFunction<T> size, Receiver<T> receiver) {
        this.size = size;
        this.receiver = receiver;
    }

    /**
     * Start the work for the next part. If there is not sufficient memory, the receiver gets earlier parts first.
     *
     * @param bytes the approximate memory that the work needs
     */
    public void add(long bytes, Work<T> work) throws IOException {
        var used = reserve(bytes);
        open.add(new Open<>(used, GraphTasks.start(() -> make(used, work))));
    }

    /**
     * Start the work for the next part. Its data comes from a different process.
     *
     * @param bytes   the approximate memory that the data and the work need
     * @param request waits for the data, and does not calculate. It uses none of the common threads.
     */
    public <D> void add(long bytes, Supplier<D> request, WorkWithData<D, T> work) throws IOException {
        var used = reserve(bytes);
        open.add(new Open<>(used, GraphTasks.start(() -> {
            stop();
            return request.get();
        }, data -> make(used, stop -> work.make(data, stop)))));
    }

    /** If there is not sufficient memory, the receiver gets earlier parts first. */
    private AtomicLong reserve(long bytes) throws IOException {
        while (!open.isEmpty() && (open.size() >= MAX_OPEN || open.getFirst().part().isDone() || FREE.get() < bytes)) {
            receive();
        }
        var used = new AtomicLong();
        use(used, bytes);
        return used;
    }

    private T make(AtomicLong used, Work<T> work) {
        stop();
        var part = work.make(this::stop);
        use(used, size.applyAsLong(part));
        return part;
    }

    private static void use(AtomicLong bytes, long next) {
        FREE.addAndGet(bytes.getAndSet(next) - next);
    }

    private void stop() {
        if (isStopped) {
            throw new IllegalStateException("Nobody needs this part.");
        }
    }

    /** Give the first part to the receiver. If its work failed, throw the exception. */
    private void receive() throws IOException {
        var first = open.getFirst();
        T part;
        try {
            part = first.part().join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException reason) {
                throw reason;
            }
            if (e.getCause() instanceof Error reason) {
                throw reason;
            }
            throw e;
        }
        receiver.accept(part);
        open.removeFirst();
        use(first.bytes(), 0);
    }

    /** Wait for all parts. */
    public void finish() throws IOException {
        while (!open.isEmpty()) {
            receive();
        }
    }

    /** Stop the open work, for example after an error. This does not wait. The memory is free when the work ends. */
    @Override
    public void close() {
        isStopped = true;
        open.forEach(part -> part.part().whenComplete((result, error) -> use(part.bytes(), 0)));
        open.clear();
    }
}
