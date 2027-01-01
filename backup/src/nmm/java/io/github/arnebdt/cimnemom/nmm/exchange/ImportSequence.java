package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * The sequence of the imports that a client sends at the same time. An import reads its files only after the start of the import before it. Thus it
 * never has something that an older import needs, and the oldest import can always continue.
 */
// [impl->dsn~import-sequence~1]
public final class ImportSequence {

    /**
     * What a client tells about the sequence.
     *
     * @param request the identifier of this import, or null
     * @param after   the identifier of the import before it, or null
     */
    public record Position(UUID request, UUID after) {

        public static final Position NONE = new Position(null, null);

        /** Read the parameters of a request. */
        public static Position of(String request, String after) {
            return new Position(parse("request", request), parse("after", after));
        }

        private static UUID parse(String name, String value) {
            try {
                return value == null ? null : UUID.fromString(value);
            } catch (IllegalArgumentException e) {
                throw new VersionException(Code.INVALID, "The parameter " + name + " must be a UUID, and not " + value + ".");
            }
        }
    }

    private enum State { WAITING, STARTED, DONE, FAILED }

    /** Each user has own identifiers in each dataset. Thus nobody learns something about the imports of others. */
    private record Key(String user, String dataset, UUID request) {
    }

    private final Duration patience;
    private final Duration kept;
    private final InstantSource clock;
    /** It protects the map and the states of all imports. */
    private final Object monitor = new Object();
    private final Map<Key, Turn> turns = new HashMap<>();

    /**
     * @param patience the time that an import waits for the request with the import before it
     * @param kept     the time after the end of an import in which others can name it
     */
    public ImportSequence(Duration patience, Duration kept, InstantSource clock) {
        this.patience = patience;
        this.kept = kept;
        this.clock = clock;
    }

    /** Make an import known to the imports after it. The caller must close the result. Without an earlier call of {@link Turn#done}, the import failed. */
    Turn enter(String user, String dataset, String branch, Position position) {
        var now = clock.instant();
        var turn = new Turn(user, dataset, branch, position.after());
        synchronized (monitor) {
            turns.values().removeIf(old -> old.end != null && old.end.plus(kept).isBefore(now));
            if (position.request() != null && turns.putIfAbsent(new Key(user, dataset, position.request()), turn) != null) {
                throw new VersionException(Code.EXISTS, "The parameter request contains the identifier of a different import. Use a new identifier for each import.");
            }
            // An import that came too early can wait for this one.
            monitor.notifyAll();
        }
        return turn;
    }

    private static VersionException failed(String text) {
        return new VersionException(Code.IMPORT_BEFORE, text + " Nothing changed. Send this file again after the import before it.");
    }

    /**
     * Wait for a change by a different import.
     *
     * @param limit the maximum time, or null
     * @return false after the maximum time
     */
    private boolean await(BooleanSupplier isReady, Duration limit) {
        long start = System.nanoTime();
        try {
            synchronized (monitor) {
                while (!isReady.getAsBoolean()) {
                    // For Object.wait, 0 is a wait without an end.
                    long rest = limit == null ? 0 : limit.minusNanos(System.nanoTime() - start).toMillis();
                    if (limit != null && rest <= 0) {
                        return false;
                    }
                    monitor.wait(rest);
                }
                return true;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VersionException(Code.BUSY, "The server stops.");
        }
    }

    /** One import. Only the thread of its request calls the methods. */
    final class Turn implements AutoCloseable {

        private final String user;
        private final String dataset;
        private final String branch;
        private final UUID after;
        private State state = State.WAITING;
        /** The import before this one, or null if there is none or if it is not known now. */
        private Turn before;
        /** The newest commit of the branch after the end of this import. */
        private UUID commit;
        private Instant end;

        private Turn(String user, String dataset, String branch, UUID after) {
            this.user = user;
            this.dataset = dataset;
            this.branch = branch;
            this.after = after;
        }

        boolean isFirst() {
            return after == null;
        }

        /** Wait until the import before this one can read its files. */
        void awaitStart() {
            if (after == null) {
                return;
            }
            synchronized (monitor) {
                find();
                await(() -> before.state != State.WAITING, null);
                requireNoFailure();
            }
        }

        /** The two requests can arrive in the wrong sequence. */
        private void find() {
            var key = new Key(user, dataset, after);
            if (!await(() -> turns.containsKey(key), patience)) {
                throw failed("The server does not know the import " + after + " that must come before this one. Possibly, this import did not arrive, or the server restarted.");
            }
            var found = turns.get(key);
            if (!found.branch.equals(branch)) {
                throw new VersionException(Code.INVALID, "The parameter after names an import into the branch " + found.branch + ", and not into " + branch + ".");
            }
            for (var turn = found; turn != null; turn = turn.before) {
                if (turn == this) {
                    throw new VersionException(Code.INVALID, "The parameters request and after of the imports make a circle.");
                }
            }
            before = found;
        }

        private void requireNoFailure() {
            if (before.state == State.FAILED) {
                throw failed("The import before this one failed, and this import can need its data.");
            }
        }

        /** This import has its place, and an import after it can also read its files. */
        void start() {
            change(State.STARTED);
        }

        /**
         * Wait for the end of the import before this one.
         *
         * @return the newest commit of the branch at that time, or null without such an import
         */
        UUID awaitBefore() {
            if (after == null) {
                return null;
            }
            synchronized (monitor) {
                await(() -> before.state != State.STARTED, null);
                requireNoFailure();
                return before.commit;
            }
        }

        /** @param head the newest commit of the branch after this import */
        void done(UUID head) {
            synchronized (monitor) {
                commit = head;
                change(State.DONE);
            }
        }

        private void change(State next) {
            synchronized (monitor) {
                state = next;
                monitor.notifyAll();
            }
        }

        @Override
        public void close() {
            synchronized (monitor) {
                if (state != State.DONE) {
                    change(State.FAILED);
                }
                end = clock.instant();
                // Without this, a long sequence would stay in the memory.
                before = null;
            }
        }
    }

    /** The data of the import before this one disappeared, because the server could not save it. */
    static VersionException lost() {
        return failed("The branch does not contain the import before this one now. Possibly, the server could not save it.");
    }
}
