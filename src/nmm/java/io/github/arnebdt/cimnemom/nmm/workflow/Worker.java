package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.nmm.workflow.Report.Kind;
import io.github.arnebdt.cimnemom.nmm.workflow.Work.Attempt;
import io.github.arnebdt.cimnemom.nmm.workflow.Work.Call;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/** Does the steps in this server, and repairs the runs after a stop. */
// [impl->dsn~workflow-leases~1]
class Worker implements Runs.Listener {

    private static final Logger LOG = LoggerFactory.getLogger(Worker.class);
    private static final Duration LOOK = Duration.ofSeconds(1);
    private static final int CLOSINGS = 100;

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

        /** The clock of this server decides. Thus the answer is also correct if the database does not answer. */
        @Override
        public boolean isValid() {
            return !isStopped && System.nanoTime() - lastSign < lease.toNanos();
        }

        @Override
        public void save(UUID input, JsonNode work) throws InterruptedException {
            if (!runs.save(attempt.token(), input, work)) {
                isStopped = true;
            }
            check();
        }

        @Override
        public void progress(String text) {
            try {
                runs.progress(attempt.token(), text);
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
    private final Semaphore free;
    private final Map<UUID, Active> active = new ConcurrentHashMap<>();
    private final Semaphore wake = new Semaphore(0);
    private ScheduledExecutorService clock;
    /** A store that does not answer can stop this thread for a long time. Thus it must not renew the leases. */
    private ScheduledExecutorService closer;
    private Thread dispatcher;
    private volatile boolean isRunning;
    private volatile long lastRepair;
    private volatile long leasesFrom;

    Worker(Runs runs, Work work, Duration lease, int threads) {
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
        isRunning = true;
        long renewal = Math.max(1, lease.toMillis() * 7 / 30);
        clock.scheduleWithFixedDelay(() -> safely(this::renew), renewal, renewal, TimeUnit.MILLISECONDS);
        // Two repairs must be nearer than half a lease. If not, each one looks like the first one after an interruption.
        clock.scheduleWithFixedDelay(() -> safely(this::repair), 0, Math.min(LOOK.toMillis(), Math.max(1, lease.toMillis() / 5)), TimeUnit.MILLISECONDS);
        closer.scheduleWithFixedDelay(() -> safely(this::close), 0, LOOK.toMillis(), TimeUnit.MILLISECONDS);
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
                    attempts = runs.claim(count, lease);
                } catch (RuntimeException e) {
                    if (isRunning) {
                        LOG.warn("The workflow engine cannot select steps: {}", e.toString());
                    }
                } finally {
                    free.release(count - attempts.size());
                }
                attempts.forEach(attempt -> execute(attempt, before));
                if (attempts.isEmpty()) {
                    wake.tryAcquire(LOOK.toMillis(), TimeUnit.MILLISECONDS);
                }
            } catch (InterruptedException e) {
                return;
            }
        }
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
            return Report.failed(Kind.UNAVAILABLE, "The attempt ended.");
        } catch (DatabaseException e) {
            LOG.warn("The database did not do an action of {}: {}", call.attempt.operation(), e.getMessage());
            return Sql.isTemporary(e) ? Report.failed(Kind.UNAVAILABLE, "The database does not answer.") : Report.failed(Kind.RESULT, "The database rejects a value of this step.");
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
                    report = Report.failed(Kind.RESULT, "The database rejects the result of this step.");
                }
            }
            try {
                Thread.sleep(500);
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

    /** After an interruption of the database, all leases are too old at the same moment. Then nobody stopped. */
    private void repair() {
        long now = System.nanoTime();
        if (now - lastRepair > lease.toNanos() / 2) {
            leasesFrom = now + lease.toNanos();
            renew();
        }
        runs.expire(now - leasesFrom > 0);
        lastRepair = System.nanoTime();
    }

    /** End the old attempts. This has no open transaction during a call of the store or of a module. */
    // [impl->dsn~workflow-cancel~1]
    private void close() {
        for (var closing : runs.closings(CLOSINGS)) {
            if (!isRunning) {
                return;
            }
            // One dataset must not stop the others.
            safely(() -> {
                if (closing.closing() == 2) {
                    runs.closed(closing, work.open(closing.dataset(), closing.operation(), closing.attempt()).orElse(null));
                }
                if (closing.work() != null) {
                    work.clean(closing.dataset(), closing.work());
                }
                runs.cleaned(closing);
            });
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
