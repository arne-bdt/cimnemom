package io.github.arnebdt.cimnemom.store;

import org.springframework.context.SmartLifecycle;

/** Saves the queues at the stop of the service. It waits itself, thus the time limit of Spring for a stop has no effect. */
// [impl->dsn~background-saving~2]
final class SavesAtStop implements SmartLifecycle {

    /** The web server stops in the phases above this one. Thus no new commit arrives. The connections to the database close later. */
    private static final int PHASE = DEFAULT_PHASE - 4096;

    private final Datasets datasets;
    private volatile boolean isRunning;

    SavesAtStop(Datasets datasets) {
        this.datasets = datasets;
    }

    @Override
    public void start() {
        isRunning = true;
    }

    @Override
    public void stop() {
        datasets.stop();
        isRunning = false;
    }

    @Override
    public boolean isRunning() {
        return isRunning;
    }

    @Override
    public int getPhase() {
        return PHASE;
    }
}
