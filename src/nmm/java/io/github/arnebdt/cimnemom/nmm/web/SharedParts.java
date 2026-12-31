package io.github.arnebdt.cimnemom.nmm.web;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongFunction;

/**
 * Reads a long sequence in parts for many clients. Most clients wait for the same new entries, thus clients that start at the same position share their first part.
 * A client that reads old entries reads its other parts alone. It keeps no part after its use, thus the memory does not depend on the length of the sequence.
 */
// [impl->dsn~workflow-events~1]
final class SharedParts<T> {

    /** Reads the parts of one client. */
    interface Reader<T> {
        T read(long position) throws ExecutionException, InterruptedException;
    }

    private final LongFunction<T> source;
    private final Map<Long, FutureTask<T>> first = new HashMap<>();

    SharedParts(LongFunction<T> source) {
        this.source = source;
    }

    /** Only one thread can call this. The readers can operate in different threads. */
    Reader<T> from(long start) {
        var shared = new AtomicReference<>(first.computeIfAbsent(start, position -> new FutureTask<>(() -> source.apply(position))));
        // The reader must not know this object, because it contains the first parts of all clients.
        var others = source;
        return position -> {
            var part = shared.getAndSet(null);
            if (part == null) {
                return others.apply(position);
            }
            // Only the first call reads. The others wait for its result.
            part.run();
            return part.get();
        };
    }
}
