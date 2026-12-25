package io.github.arnebdt.cimnemom.store.query;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.jena.query.QueryCancelledException;

/**
 * Calculates the result of identical requests one time if they are in progress at the same time.
 *
 * <p>The first request calculates. The others wait, and then each of them sends the same bytes to its client. Until then, the
 * first request does not send data. Thus a slow client does not stop the others.
 */
// [impl->dsn~shared-results~1]
public final class SharedResults {

    /** Without other requests, a larger result goes to the client immediately. */
    static final int ALONE = 1 << 20;
    /** The server does not keep a larger result for other requests. */
    static final int LARGEST = 1 << 24;

    /** Writes a result. */
    @FunctionalInterface
    public interface Calculation {
        void write(OutputStream out) throws IOException;
    }

    private final ConcurrentHashMap<Object, Running> all = new ConcurrentHashMap<>();
    private final Runnable shared;

    /** @param shared the server calls it for each request that gets the result of a different request */
    public SharedResults(Runnable shared) {
        this.shared = shared;
    }

    /**
     * Write a result.
     *
     * @param key   two requests with the same key have the same result for all users. It is null if nobody can share the result.
     * @param limit the longest time to wait for a different request
     */
    public void write(Object key, Duration limit, OutputStream out, Calculation calculation) throws IOException {
        if (key == null) {
            calculation.write(out);
            return;
        }
        while (true) {
            var mine = new Running(key, out);
            var other = all.putIfAbsent(key, mine);
            if (other == null) {
                mine.calculate(calculation);
                return;
            }
            if (other.join()) {
                var result = other.await(limit);
                if (result == null) {
                    calculation.write(out);
                } else {
                    shared.run();
                    out.write(result);
                    out.flush();
                }
                return;
            }
        }
    }

    /** One calculation in progress. It keeps the start of the result in memory. */
    private final class Running extends OutputStream {
        private final Object key;
        private final OutputStream out;
        /** The complete result, or null if it is too large. */
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private ByteArrayOutputStream start = new ByteArrayOutputStream();
        private int waiting;
        private boolean isClosed;

        Running(Object key, OutputStream out) {
            this.key = key;
            this.out = out;
        }

        /** Wait for this calculation. The result is false if this is too late. */
        synchronized boolean join() {
            if (!isClosed) {
                waiting++;
            }
            return !isClosed;
        }

        /** From now on, an identical request starts its own calculation. */
        private synchronized boolean close(boolean onlyIfAlone) {
            if (onlyIfAlone && waiting > 0) {
                return false;
            }
            isClosed = true;
            all.remove(key, this);
            return true;
        }

        void calculate(Calculation calculation) throws IOException {
            try {
                calculation.write(this);
            } catch (Throwable e) {
                close(false);
                // An identical query has the same error, for example the time limit.
                result.completeExceptionally(e);
                throw e;
            }
            if (start != null) {
                close(false);
                var bytes = start.toByteArray();
                result.complete(bytes);
                out.write(bytes);
            }
            out.flush();
        }

        byte[] await(Duration limit) throws IOException {
            try {
                return result.get(limit.toMillis(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                throw new QueryCancelledException();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new QueryCancelledException();
            } catch (ExecutionException e) {
                switch (e.getCause()) {
                    case RuntimeException cause -> throw cause;
                    case IOException cause -> throw cause;
                    default -> throw new IllegalStateException(e.getCause());
                }
            }
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[] {(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            if (start == null) {
                out.write(bytes, offset, length);
                return;
            }
            start.write(bytes, offset, length);
            if (start.size() > ALONE && close(start.size() <= LARGEST)) {
                result.complete(null);
                start.writeTo(out);
                start = null;
            }
        }

        @Override
        public void flush() throws IOException {
            if (start == null) {
                out.flush();
            }
        }
    }
}
