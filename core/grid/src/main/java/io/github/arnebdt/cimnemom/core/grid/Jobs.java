package io.github.arnebdt.cimnemom.core.grid;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Work that continues after the answer to the request. At this time, the jobs are only in the memory. An import loses nothing because of this: its
 * unsaved change also ends with the process, and a repeated import with the same key finds its saved change.
 */
public final class Jobs implements AutoCloseable {

    public enum State {
        RUNNING, DONE, FAILED, STOPPED
    }

    /** The form of all errors. */
    public record Error(String code, Map<String, String> values) {
    }

    /** What the person sees. The result is null before the end, and the error is null without a failure. */
    public record Status(UUID id, String kind, State state, double progress, Record result, Error error) {
    }

    /** One run of a job. */
    public interface Work {

        /** The same for each repetition of this job. */
        UUID id();

        /** @param part from 0 to 1 */
        void progress(double part);

        /** A person stopped the job. It must end soon. */
        boolean stopped();
    }

    @FunctionalInterface
    public interface Task {
        Record run(Work work) throws Exception;
    }

    private static final System.Logger LOG = System.getLogger(Jobs.class.getName());
    private final Events events;
    private final Map<UUID, Run> runs = new ConcurrentHashMap<>();
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();

    Jobs(Events events) {
        this.events = events;
    }

    /** @param key the same person and the same key give the running or completed job. Null for a new job */
    public Status start(String who, String kind, String key, Task task) {
        var id = key == null ? UUID.randomUUID() : UUID.nameUUIDFromBytes((who + "\0" + kind + "\0" + key).getBytes(StandardCharsets.UTF_8));
        var run = new Run(who, new Status(id, kind, State.RUNNING, 0, null, null));
        var present = runs.merge(id, run, (old, next) -> old.status.state() == State.FAILED || old.status.state() == State.STOPPED ? next : old);
        if (present == run) {
            threads.execute(() -> run.run(task));
        }
        return present.status;
    }

    private Run find(String who, UUID id) {
        return Optional.ofNullable(runs.get(id)).filter(run -> run.who.equals(who)).orElseThrow(() -> new NoSuchElementException("job " + id));
    }

    public Status status(String who, UUID id) {
        return find(who, id).status;
    }

    public void stop(String who, UUID id) {
        find(who, id).isStopped = true;
    }

    /** The result of a completed import is its draft, and both have the same identifier. After the end of the draft, the same key imports again. */
    void forget(UUID id) {
        runs.computeIfPresent(id, (key, run) -> run.status.state() == State.RUNNING ? run : null);
    }

    /** Forget the jobs that ended before this time. */
    void deleteOld(Instant end) {
        runs.values().removeIf(run -> run.status.state() != State.RUNNING && run.changed.isBefore(end));
    }

    @Override
    public void close() {
        threads.shutdownNow();
    }

    private final class Run implements Work {

        private final String who;
        private volatile Status status;
        private volatile Instant changed = Instant.now();
        private volatile boolean isStopped;

        private Run(String who, Status status) {
            this.who = who;
            this.status = status;
        }

        private void run(Task task) {
            try {
                set(State.DONE, 1, task.run(this), null);
            } catch (CancellationException e) {
                set(State.STOPPED, status.progress(), null, null);
            } catch (Problem e) {
                set(State.FAILED, status.progress(), null, new Error(e.code(), e.values()));
            } catch (NoSuchElementException e) {
                set(State.FAILED, status.progress(), null, new Error("not-found", Map.of()));
            } catch (Exception | StackOverflowError | OutOfMemoryError e) {
                LOG.log(System.Logger.Level.ERROR, "The job " + status.id() + " failed", e);
                set(State.FAILED, status.progress(), null, new Error("internal", Map.of()));
            }
        }

        private void set(State state, double progress, Record result, Error error) {
            changed = Instant.now();
            status = new Status(status.id(), status.kind(), state, progress, result, error);
            events.send(listener -> listener.equals(who) ? Optional.of(status) : Optional.empty());
        }

        @Override
        public void progress(double part) {
            set(State.RUNNING, part, null, null);
        }

        @Override
        public boolean stopped() {
            return isStopped;
        }

        @Override
        public UUID id() {
            return status.id();
        }
    }
}
