package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.data.Sql;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.nmm.workflow.Report.Kind;
import io.github.arnebdt.cimnemom.nmm.workflow.Runs.Closing;
import io.github.arnebdt.cimnemom.nmm.workflow.Work.Attempt;
import io.github.arnebdt.cimnemom.nmm.workflow.Work.Call;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/** Does the steps in this server, and repairs the runs after a stop. */
// [impl->dsn~workflow-leases~2]
class Worker implements Runs.Listener {

    private static final Logger LOG = LoggerFactory.getLogger(Worker.class);
    /** The time between two attempts, if the database gives no answer. */
    private static final Duration PAUSE = Duration.ofMillis(500);

    /** The actions after a commit whose step ended. Nothing can take the step from them. */
    private record Late(Runs runs, Closing closing) implements Call {

        @Override
        public Attempt attempt() {
            return closing.attempt();
        }

        @Override
        public void check() throws InterruptedException {
            if (Thread.interrupted()) {
                throw new InterruptedException();
            }
        }

        @Override
        public void save(UUID input, JsonNode work) {
            // The step has these values.
        }

        @Override
        public void protect(Runnable action) {
            if (!runs.protect(closing, action)) {
                throw new CancellationException("The step is closed, or it continues.");
            }
        }

        @Override
        public void progress(String text, Integer done, Integer total) {
            // The step ended.
        }
    }

    private final class Active implements Call {
        private final Attempt attempt;
        private volatile Thread thread;
        private volatile boolean isStopped;
        private volatile long lastSign;

        private Active(Attempt attempt, long lastSign) {
            this.attempt = attempt;
            this.lastSign = lastSign;
        }

        @Override
        public Attempt attempt() {
            return attempt;
        }

        /** Usually the last sign of life gives the answer. If it is too old, only the database knows it. A long calculation must not end because of an interruption. */
        @Override
        public void check() throws InterruptedException {
            if (!isStopped && System.nanoTime() - lastSign >= lease.toNanos()) {
                long before = System.nanoTime();
                if (repeat(() -> runs.isRunning(attempt.token()))) {
                    lastSign = before;
                } else {
                    isStopped = true;
                }
            }
            if (isStopped || Thread.interrupted()) {
                throw new InterruptedException("The attempt is not valid now.");
            }
        }

        @Override
        public void save(UUID input, JsonNode work) throws InterruptedException {
            if (!repeat(() -> runs.save(attempt.token(), input, work))) {
                isStopped = true;
            }
            check();
        }

        /** Wait for the database. */
        private boolean repeat(BooleanSupplier action) throws InterruptedException {
            while (true) {
                try {
                    return action.getAsBoolean();
                } catch (DatabaseException e) {
                    if (!Sql.isTemporary(e)) {
                        throw e;
                    }
                    LOG.info("The step {} waits for the database: {}", attempt.operation(), e.getMessage());
                }
                if (isStopped || !isRunning) {
                    throw new InterruptedException("The attempt is not valid now.");
                }
                Thread.sleep(PAUSE);
            }
        }

        @Override
        public void protect(Runnable action) {
            if (!runs.protect(attempt.token(), lease, action)) {
                isStopped = true;
                throw new CancellationException("The attempt is not valid now.");
            }
        }

        @Override
        public void progress(String text, Integer done, Integer total) {
            try {
                runs.progress(attempt.token(), text, done, total);
            } catch (DatabaseException e) {
                // The text is only for the page.
                LOG.info("Cannot save the progress of {}: {}", attempt.operation(), e.getMessage());
            }
        }

        private void stop() {
            isStopped = true;
            var running = thread;
            if (running != null) {
                running.interrupt();
            }
        }
    }

    private final Runs runs;
    private final Work work;
    private final Duration lease;
    private final WorkerLimits limits;
    private final Semaphore free;
    private final Map<UUID, Active> active = new ConcurrentHashMap<>();
    private final Semaphore wake = new Semaphore(0);
    private ScheduledExecutorService clock;
    /** A store that does not answer can stop this thread for a long time. Thus it must not renew the leases. */
    private ScheduledExecutorService closer;
    /** A module that does not answer can stop such a thread for a long time. */
    private ExecutorService cleaners;
    /** The steps that a thread cleans now. */
    private final Set<String> cleaning = ConcurrentHashMap.newKeySet();
    private Thread dispatcher;
    private volatile boolean isRunning;
    private volatile long lastRepair;
    private volatile long leasesFrom;
    /** The time of the database at the last repair. */
    private Instant lastTime;
    private long lastTimeAt;

    Worker(Runs runs, Work work, Duration lease, int threads, WorkerLimits limits) {
        this.limits = limits;
        this.runs = runs;
        this.work = work;
        this.lease = lease;
        this.free = new Semaphore(threads);
        runs.listen(this);
    }

    void start() {
        lastRepair = System.nanoTime();
        leasesFrom = lastRepair + lease.toNanos();
        clock = Executors.newScheduledThreadPool(2, Thread.ofPlatform().name("workflow-clock-", 0).daemon().factory());
        closer = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("workflow-closer").daemon().factory());
        cleaners = Executors.newFixedThreadPool(limits.cleaners(), Thread.ofPlatform().name("workflow-cleaner-", 0).daemon().factory());
        isRunning = true;
        long renewal = Math.max(1, lease.toMillis() * 7 / 30);
        clock.scheduleWithFixedDelay(() -> safely(this::renew), renewal, renewal, TimeUnit.MILLISECONDS);
        // Two repairs must be nearer than half a lease. If not, each one looks like the first one after an interruption.
        clock.scheduleWithFixedDelay(() -> safely(this::repair), 0, Math.min(limits.interval().toMillis(), Math.max(1, lease.toMillis() / 5)), TimeUnit.MILLISECONDS);
        closer.scheduleWithFixedDelay(() -> safely(this::close), 0, limits.interval().toMillis(), TimeUnit.MILLISECONDS);
        dispatcher = Thread.ofPlatform().name("workflow-dispatch").daemon().start(this::dispatch);
    }

    @Override
    public void ready() {
        wake.release();
    }

    @Override
    public void ended(long run) {
        active.values().stream().filter(call -> call.attempt.run() == run).forEach(Active::stop);
        if (isRunning) {
            safely(() -> closer.execute(() -> safely(this::close)));
        }
    }

    private void safely(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            // Without this, the executor never starts the action again.
            if (isRunning) {
                LOG.warn("The workflow engine tries again: {}", e.toString());
            }
        }
    }

    private void dispatch() {
        while (isRunning) {
            try {
                wake.drainPermits();
                free.acquire();
                int count = 1 + free.drainPermits();
                long before = System.nanoTime();
                List<Attempt> attempts = List.of();
                try {
                    attempts = runs.claim(count, lease, activeSteps(), limits.stepsForPerson());
                } catch (RuntimeException e) {
                    if (isRunning) {
                        LOG.warn("The workflow engine cannot select steps: {}", e.toString());
                    }
                } finally {
                    free.release(count - attempts.size());
                }
                attempts.forEach(attempt -> execute(attempt, before));
                if (attempts.isEmpty()) {
                    wake.tryAcquire(limits.interval().toMillis(), TimeUnit.MILLISECONDS);
                }
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** The number of steps that this server does now, by the person. Without a login, there is no name. */
    // [impl->dsn~workflow-leases~2]
    private Map<String, Integer> activeSteps() {
        return active.values().stream().map(call -> call.attempt.person().name()).filter(Objects::nonNull).collect(Collectors.toMap(name -> name, name -> 1, Integer::sum));
    }

    private void execute(Attempt attempt, long claimed) {
        var call = new Active(attempt, claimed);
        active.put(attempt.token(), call);
        call.thread = Thread.ofVirtual().name(attempt.operation()).unstarted(() -> {
            try {
                var report = execute(call);
                if (isRunning && !call.isStopped) {
                    save(call, report);
                }
            } finally {
                active.remove(attempt.token());
                free.release();
                wake.release();
            }
        });
        call.thread.start();
        if (!isRunning) {
            giveBack(call);
        }
    }

    private Report execute(Active call) {
        try {
            return work.execute(call);
        } catch (InterruptedException e) {
            return Report.known(Kind.UNAVAILABLE, "The attempt ended.");
        } catch (DatabaseException e) {
            LOG.warn("The database did not do an action of {}: {}", call.attempt.operation(), e.getMessage());
            return Sql.isTemporary(e) ? Report.known(Kind.UNAVAILABLE, "The database does not answer.") : Report.known(Kind.RESULT, "The database rejects a value of this step.");
        } catch (Exception e) {
            if (!call.isStopped) {
                LOG.warn("The step {} failed.", call.attempt.operation(), e);
            }
            return Report.failed(Kind.TECHNICAL, e.toString());
        }
    }

    /** The work is complete. Thus wait for the database. The token makes sure that a report has no effect if somebody else has the step. */
    private void save(Active call, Report result) {
        var report = result;
        while (isRunning && !call.isStopped && !Thread.currentThread().isInterrupted()) {
            try {
                if (!runs.report(call.attempt.token(), report)) {
                    LOG.info("The result of {} came too late.", call.attempt.operation());
                }
                return;
            } catch (DatabaseException e) {
                LOG.warn("Cannot save the result of {}: {}", call.attempt.operation(), e.getMessage());
                if (!Sql.isTemporary(e)) {
                    // The database operates, but it does not accept this result. A repetition has no use.
                    report = Report.known(Kind.RESULT, "The database rejects the result of this step.");
                }
            }
            try {
                Thread.sleep(PAUSE);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void renew() {
        var calls = Map.copyOf(active);
        long before = System.nanoTime();
        var valid = runs.renew(calls.keySet(), lease);
        calls.forEach((token, call) -> {
            if (valid.contains(token)) {
                call.lastSign = before;
            } else if (active.containsKey(token)) {
                call.stop();
            }
        });
    }

    /** After an interruption of the database, all leases are too old at the same moment. After a new time in its clock also. Then nobody stopped. */
    private void repair() {
        long now = System.nanoTime();
        var time = runs.time();
        long jump = lastTime == null ? 0 : Duration.between(lastTime, time).toNanos() - (now - lastTimeAt);
        lastTime = time;
        lastTimeAt = now;
        if (now - lastRepair > lease.toNanos() / 2 || Math.abs(jump) > lease.toNanos() / 2) {
            leasesFrom = now + lease.toNanos();
            renew();
        }
        try {
            runs.expire(now - leasesFrom > 0 ? time : null, Set.copyOf(active.keySet()));
        } catch (DatabaseException e) {
            if (Sql.isTemporary(e)) {
                throw e;
            }
            LOG.warn("The workflow engine cannot find old attempts: {}", e.getMessage());
        }
        lastRepair = System.nanoTime();
    }

    /** End the old attempts. This has no open transaction during a call of the store or of a module. */
    // [impl->dsn~workflow-cancel~2]
    private void close() {
        // Runs wait for this, but not for the cleaning.
        for (var closing : runs.closings(limits.batch())) {
            if (!isRunning) {
                return;
            }
            if (closing.closing() == 2) {
                // One dataset must not stop the others.
                safely(() -> runs.closed(closing, work.open(closing.dataset(), closing.operation(), closing.number()).orElse(null)));
            }
        }
        for (var closing : runs.closings(limits.batch())) {
            var name = closing.operation() + "/" + closing.number();
            if (closing.closing() == 1 && isRunning && cleaning.add(name)) {
                cleaners.execute(() -> {
                    try {
                        safely(() -> clean(closing));
                    } finally {
                        cleaning.remove(name);
                    }
                });
            }
        }
    }

    private void clean(Closing closing) {
        var problem = closing.commit() == null ? null : complete(closing);
        if (closing.work() != null) {
            work.clean(closing.dataset(), closing.work());
        }
        runs.cleaned(closing, problem);
    }

    /** The step ended after its commit, but possibly before the actions that follow it. @return a problem, or null */
    // [impl->dsn~workflow-cancel~2]
    private String complete(Closing closing) {
        var text = "The server did not do all actions after the commit " + closing.commit() + ".";
        if (closing.attempt() == null) {
            return text;
        }
        try {
            work.complete(new Late(runs, closing), closing.commit());
            return null;
        } catch (CancellationException e) {
            // A person continued the run. Then the next attempt does these actions.
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The server stops.", e);
        } catch (Exception e) {
            if (e instanceof DatabaseException error && Sql.isTemporary(error) || work.isTemporary(e)) {
                // The next repetition does it.
                throw e instanceof RuntimeException problem ? problem : new IllegalStateException("The connection ended.", e);
            }
            LOG.warn("The actions after the commit of {} failed.", closing.operation(), e);
            return text;
        }
    }

    /** Give the steps back before the end of the process. Without the database, a different server gets them after their leases. */
    void stop() {
        isRunning = false;
        if (clock == null) {
            return;
        }
        clock.shutdownNow();
        closer.shutdownNow();
        cleaners.shutdownNow();
        dispatcher.interrupt();
        active.values().forEach(this::giveBack);
    }

    private void giveBack(Active call) {
        safely(() -> runs.giveBack(call.attempt.token()));
        call.stop();
    }

    boolean isRunning() {
        return isRunning;
    }
}
