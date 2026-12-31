package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.config.EngineLimits;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Starts the engine together with the service, and stops it first. Without a database, it does nothing. */
// [impl->dsn~workflow-leases~2]
@Component
public class WorkflowEngine implements SmartLifecycle {

    /** The part of the settings that the engine needs. */
    public static WorkerLimits limitsOf(EngineLimits limits) {
        return new WorkerLimits(limits.interval(), limits.stepsForPerson(), limits.cleaners(), limits.batch(), limits.interruptions(), limits.interruptionPause(),
                limits.longestPause(), limits.lockWait(), limits.transactionTimeout(), limits.longestTime());
    }

    private static final Logger LOG = LoggerFactory.getLogger(WorkflowEngine.class);

    /** The start of the service has more important work. */
    private static final Duration FIRST_CLEANUP = Duration.ofMinutes(1);

    private final Runs runs;
    private final Duration retention;
    private final Duration interval;
    private final Worker worker;
    private volatile ScheduledExecutorService cleaner;

    WorkflowEngine(Runs runs, Work work, NmmSettings settings) {
        this.runs = runs;
        this.retention = settings.workflowRetention();
        this.interval = settings.engine().cleanupInterval();
        this.worker = runs.isAvailable() ? new Worker(runs, work, settings.workflowLease(), settings.workflowThreads(), limitsOf(settings.engine())) : null;
    }

    /** The steps send requests to this service through the modules. Thus the engine starts last, also after the validations that continue. */
    @Order(1)
    @EventListener(ApplicationReadyEvent.class)
    void begin() {
        if (worker != null && !worker.isRunning()) {
            worker.start();
            cleaner = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("workflow-cleaner").daemon().factory());
            cleaner.scheduleWithFixedDelay(this::deleteOld, Math.min(FIRST_CLEANUP.toMillis(), interval.toMillis()), interval.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    // [impl->dsn~workflow-interface~5]
    private void deleteOld() {
        try {
            runs.deleteOld(retention);
        } catch (RuntimeException e) {
            LOG.warn("The server cannot delete old runs: {}", e.toString());
        }
    }

    @Override
    public void start() {
        // The service is not ready at this moment.
    }

    /** All beans still operate. Thus the server can give its steps back, and an attempt can delete its branch. */
    @Override
    public void stop() {
        // The process can stop during its start.
        var present = cleaner;
        if (present != null) {
            present.shutdownNow();
        }
        worker.stop();
    }

    @Override
    public boolean isRunning() {
        return worker != null && worker.isRunning();
    }
}
