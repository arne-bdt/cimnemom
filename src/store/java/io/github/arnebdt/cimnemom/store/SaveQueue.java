package io.github.arnebdt.cimnemom.store;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.store.log.Event;
import io.github.arnebdt.cimnemom.store.log.EventLog;
import io.github.arnebdt.cimnemom.store.log.EventLog.OutdatedException;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The commits of one dataset that all users can read, but that the database does not contain. One thread saves them in their
 * sequence. The parent of each commit is the commit before it on the same branch: a saved one, or one in this queue.
 *
 * <p>Methods need the lock of the dataset, if their description does not tell the opposite.
 */
// [impl->dsn~background-saving~2]
public final class SaveQueue {

    private static final Logger LOG = LoggerFactory.getLogger(SaveQueue.class);
    private static final int MAX_ATTEMPTS = 5;
    private static final String STOP = "The server stops.";
    private static final Duration STOP_PAUSE = Duration.ofMillis(20);
    private static final int MAX_FAILURES = 1000;
    private static final Duration LONGEST_PAUSE = Duration.ofSeconds(30);

    /** Tells if the database contains a commit. */
    public enum State { SAVED, SAVING, FAILED }

    /** @param problem the reason why the last attempt failed, or null */
    public record Saving(UUID commit, State state, @JsonInclude(JsonInclude.Include.NON_NULL) String problem) {
    }

    /** One unsaved commit on a branch. */
    static final class Entry {
        private final EventLog.Entry data;
        private final DatasetState state;
        /** The move of the branch before this commit. It can have the same time. */
        private final Map.Entry<Instant, UUID> before;
        private final int space;
        private final long since = System.nanoTime();
        private volatile String problem;

        /** @param space the part of the {@link SaveLimit} that this commit uses */
        Entry(EventLog.Entry data, DatasetState state, Map.Entry<Instant, UUID> before, int space) {
            this.data = data;
            this.state = state;
            this.before = before;
            this.space = space;
        }

        EventLog.Entry data() {
            return data;
        }

        DatasetState state() {
            return state;
        }

        Map.Entry<Instant, UUID> before() {
            return before;
        }

        Commit commit() {
            return data.event().commit();
        }

        String branch() {
            return data.event().name();
        }
    }

    /** The entry is not the first one now. A reading of the events found it in the database, or it cannot be saved. */
    private static final class GoneException extends RuntimeException {
        private GoneException() {
            super(null, null, false, false);
        }
    }

    /** What the queue needs from the versions of the dataset. */
    interface Owner {
        /** The number for the next event, after a new reading of the events. The reading can remove entries from the queue. */
        long nextNumber();

        /** The database now contains the first entry. */
        void saved(Entry entry);

        /** The entries of a branch do not exist any more. They are in their sequence. */
        void lost(List<Entry> entries);
    }

    private final EventLog log;
    private final Owner owner;
    private final ReentrantLock lock;
    private final Condition changed;
    private final Duration patience;
    private final Duration firstPause;
    private final SaveLimit limit;
    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    /** The same entries for readers without the lock. */
    private final Map<UUID, Entry> known = new ConcurrentHashMap<>();
    private final Map<UUID, String> failures = Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, String> eldest) {
            return size() > MAX_FAILURES;
        }
    });
    /** The commits whose requests the server did not finish. */
    private final Set<UUID> requests = ConcurrentHashMap.newKeySet();
    /** The number of the changes that wait for an empty queue. New entries wait behind them. */
    private int waiting;
    private boolean isRunning;
    private volatile boolean isStopping;
    /** Why the queue does not accept an entry, or null. */
    private volatile String closed;

    SaveQueue(EventLog log, Owner owner, ReentrantLock lock, SaveLimit limit, Duration patience, Duration firstPause) {
        this.log = log;
        this.owner = owner;
        this.lock = lock;
        this.changed = lock.newCondition();
        this.limit = limit;
        this.patience = patience;
        this.firstPause = firstPause;
    }

    // Read without the lock

    /** The state of an unsaved commit, or null. */
    DatasetState state(UUID commit) {
        var entry = known.get(commit);
        return entry == null ? null : entry.state();
    }

    Entry entry(UUID commit) {
        return known.get(commit);
    }

    /** The number of the unsaved commits. */
    int size() {
        return known.size();
    }

    /** The age of the oldest unsaved commit, or zero. */
    Duration age() {
        return Duration.ofNanos(known.values().stream().mapToLong(entry -> System.nanoTime() - entry.since).max().orElse(0));
    }

    /** A request with this commit starts. From now on, nobody can tell that the commit is unknown. */
    // [impl->dsn~saving-state~1]
    public void start(UUID commit) {
        requests.add(commit);
    }

    public void end(UUID commit) {
        requests.remove(commit);
    }

    /** The state of a commit that is not saved, or null. The sequence of the tests is the sequence in which a commit changes its state. */
    // [impl->dsn~saving-state~1]
    Saving find(UUID commit) {
        if (requests.contains(commit)) {
            return new Saving(commit, State.SAVING, null);
        }
        var entry = known.get(commit);
        if (entry != null) {
            return new Saving(commit, State.SAVING, entry.problem);
        }
        var problem = failures.get(commit);
        return problem == null ? null : new Saving(commit, State.FAILED, problem);
    }

    // Wait

    boolean isEmpty() {
        return entries.isEmpty();
    }

    /** Wait until the database contains all commits. New commits for the background wait behind this change. */
    // [impl->dsn~background-saving~2]
    void awaitEmpty() {
        waiting++;
        try {
            await(entries::isEmpty);
        } finally {
            waiting--;
            changed.signalAll();
        }
    }

    /** Wait until the commit is not in the queue. Then it is saved, or it does not exist any more. */
    void awaitEnd(UUID commit) {
        await(() -> !known.containsKey(commit));
    }

    /** Wait behind the changes that wait for an empty queue. */
    void awaitTurn() {
        await(() -> waiting == 0);
    }

    private void await(BooleanSupplier end) {
        long left = patience.toNanos();
        try {
            while (!end.getAsBoolean()) {
                if (left <= 0) {
                    throw new VersionException(Code.BUSY, "The server still saves an import of this dataset. Nothing changed. Try again later.");
                }
                left = changed.awaitNanos(left);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VersionException(Code.BUSY, "The server stops.");
        }
    }

    // Change

    void requireOpen() {
        if (closed != null) {
            throw new VersionException(Code.NOT_FOUND, closed);
        }
    }

    void add(Entry entry) {
        entries.add(entry);
        failures.remove(entry.commit().id());
        known.put(entry.commit().id(), entry);
        if (!isRunning) {
            isRunning = true;
            Thread.ofVirtual().name("save").start(this::run);
        }
    }

    boolean isFirst(Event event) {
        return !entries.isEmpty() && event.commit() != null && event.commit().id().equals(entries.peek().commit().id());
    }

    /** The database contains the first entry. */
    void removeFirst(Entry entry) {
        if (entries.peek() != entry) {
            return;
        }
        owner.saved(entry);
        remove(entry);
    }

    void removeFirst() {
        removeFirst(entries.peek());
    }

    private void remove(Entry entry) {
        entries.remove(entry);
        known.remove(entry.commit().id());
        limit.release(entry.space);
        changed.signalAll();
    }

    /** Discard all entries of a branch. Each of them starts from the one before it. */
    // [impl->dsn~background-saving~2]
    void discard(String branch, String problem) {
        var lost = entries.stream().filter(entry -> entry.branch().equals(branch)).toList();
        if (lost.isEmpty()) {
            return;
        }
        LOG.warn("The server could not save the commits {} on the branch {}. They do not exist any more. {}", lost.stream().map(entry -> entry.commit().id()).toList(), branch, problem);
        lost.forEach(entry -> failures.put(entry.commit().id(), problem));
        owner.lost(lost);
        lost.forEach(this::remove);
    }

    /** The dataset does not exist any more. */
    void close(String problem) {
        closed = problem;
        entries.stream().map(Entry::branch).distinct().toList().forEach(branch -> discard(branch, problem));
    }

    /**
     * Save the queue at the end of the process. The caller does not have the lock. The thread that saves can hold it while the database does not
     * answer. Thus this method never waits for the lock.
     *
     * @return the commits that are not saved at the end of the time
     */
    // [impl->dsn~background-saving~2]
    List<UUID> stop(Instant end) {
        isStopping = true;
        boolean hasSignal = false;
        while (true) {
            if (lock.tryLock()) {
                try {
                    if (!hasSignal) {
                        // A long pause ends now.
                        changed.signalAll();
                        hasSignal = true;
                    }
                    if (entries.isEmpty()) {
                        closed = STOP;
                        return List.of();
                    }
                } finally {
                    lock.unlock();
                }
            }
            long left = Duration.between(Instant.now(), end).toNanos();
            if (left <= 0 || Thread.currentThread().isInterrupted()) {
                closed = STOP;
                return unsaved();
            }
            LockSupport.parkNanos(Math.min(left, STOP_PAUSE.toNanos()));
        }
    }

    /** The unsaved commits, from old to new. This needs no lock. */
    private List<UUID> unsaved() {
        return known.values().stream().sorted(Comparator.comparingLong((Entry entry) -> entry.since)).map(entry -> entry.commit().id()).toList();
    }

    // The thread that saves

    private Entry next() {
        lock.lock();
        try {
            isRunning = closed == null && !entries.isEmpty();
            return isRunning ? entries.peek() : null;
        } finally {
            lock.unlock();
        }
    }

    /** The number for the event. If a different server was faster, this finds it. */
    private long number(Entry entry) {
        lock.lock();
        try {
            requireFirst(entry);
            long number = owner.nextNumber();
            // The events can contain this commit, or a different commit for its branch.
            requireFirst(entry);
            return number;
        } finally {
            lock.unlock();
        }
    }

    private void requireFirst(Entry entry) {
        if (entries.peek() != entry) {
            throw new GoneException();
        }
    }

    /** The problems of the entry that the thread saves now. */
    private static final class Attempts {
        private final Entry entry;
        private int failed;
        private Duration pause;
        /** The number of the event in the last attempt. */
        private long number;
        private boolean isFirst = true;
        /** The database already had an event with this number. */
        private boolean isOutdated;
        /** The log contains the complete error of the first attempt. */
        private boolean isReported;

        private Attempts(Entry entry, Duration pause) {
            this.entry = entry;
            this.pause = pause;
        }
    }

    /** This thread must not end while there are entries. Without it, all edits of the dataset would stop. */
    private void run() {
        Attempts attempts = null;
        for (var entry = next(); entry != null; entry = next()) {
            if (attempts == null || attempts.entry != entry) {
                attempts = new Attempts(entry, firstPause);
            }
            try {
                save(attempts);
            } catch (GoneException e) {
                // The next entry follows.
            } catch (Throwable e) {
                try {
                    failed(attempts, e);
                } catch (RuntimeException | Error other) {
                    LOG.error("Error after a save without success", other);
                }
            }
        }
    }

    private void save(Attempts attempts) {
        var entry = attempts.entry;
        if (!attempts.isFirst) {
            // Possibly, the database accepted the last attempt, but its answer did not arrive. Then no new encoding is necessary.
            long number = number(entry);
            boolean isRefused = attempts.isOutdated && attempts.number == number;
            attempts.isOutdated = false;
            if (isRefused) {
                throw new IllegalStateException("The database refused the event " + number + ", but no other server wrote it.");
            }
        }
        attempts.isFirst = false;
        try {
            GraphTasks.inBackground(() -> log.append(() -> attempts.number = number(entry), List.of(entry.data()), List.of(), null));
        } catch (OutdatedException e) {
            LOG.info("A different server changed the dataset before the save of the commit {}.", entry.commit().id());
            attempts.isOutdated = true;
            return;
        }
        lock.lock();
        try {
            removeFirst(entry);
        } finally {
            lock.unlock();
        }
    }

    private void failed(Attempts attempts, Throwable e) {
        var entry = attempts.entry;
        var id = entry.commit().id();
        boolean isUnavailable = e instanceof DatabaseException database && !database.isAboutData();
        // The second reading found a different content. A new attempt gives the same result.
        boolean isIncorrect = e instanceof VersionException version && version.code() == Code.INVALID;
        if (!isUnavailable) {
            attempts.failed++;
        }
        lock.lock();
        try {
            if (entries.peek() != entry) {
                return;
            }
            if (isIncorrect || attempts.failed >= MAX_ATTEMPTS) {
                LOG.error("The server cannot save the commit {}.", id, e);
                discard(entry.branch(), isIncorrect ? e.getMessage() : "The database did not accept the data in " + MAX_ATTEMPTS + " attempts. The log of the server contains the cause.");
                return;
            }
            entry.problem = isUnavailable ? "The database does not answer, or it cannot save data now. The server tries again." : "The database did not accept the data. The server tries again.";
            if (attempts.isReported) {
                LOG.warn("The server did not save the commit {}. It tries again in {}. {}", id, attempts.pause, e.getMessage());
            } else {
                LOG.warn("The server did not save the commit {}. It tries again in {}.", id, attempts.pause, e);
                attempts.isReported = true;
            }
            pause(entry, attempts.pause);
            attempts.pause = attempts.pause.multipliedBy(2).compareTo(LONGEST_PAUSE) > 0 ? LONGEST_PAUSE : attempts.pause.multipliedBy(2);
        } finally {
            lock.unlock();
        }
    }

    /** At the stop of the server, there is no time for long pauses. */
    private void pause(Entry entry, Duration pause) {
        long end = System.nanoTime() + pause.toNanos();
        try {
            while (entries.peek() == entry && closed == null) {
                long left = Math.min(end - System.nanoTime(), isStopping ? TimeUnit.SECONDS.toNanos(1) : Long.MAX_VALUE);
                if (left <= 0) {
                    return;
                }
                changed.awaitNanos(left);
                if (isStopping) {
                    return;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
