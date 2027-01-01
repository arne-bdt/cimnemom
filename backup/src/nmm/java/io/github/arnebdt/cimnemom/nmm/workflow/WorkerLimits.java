package io.github.arnebdt.cimnemom.nmm.workflow;

import java.time.Duration;

/**
 * The limits for the parts of the engine with the state. These parts know only this package, thus they do not read the settings themselves.
 * The names are the same as in the settings.
 */
// [impl->dsn~capability-limits~1]
public record WorkerLimits(Duration interval, int stepsForPerson, int cleaners, int batch, int interruptions, Duration interruptionPause, Duration longestPause,
                           Duration lockWait, Duration transactionTimeout, Duration longestTime) {

    /** The pause before a step tries again: 1 s after the first failure, and each one is two times as long as the one before. */
    Duration pauseBefore(int number) {
        var pause = Duration.ofSeconds(1L << Math.clamp(number - 1L, 0, 20));
        return pause.compareTo(longestPause) < 0 ? pause : longestPause;
    }
}
