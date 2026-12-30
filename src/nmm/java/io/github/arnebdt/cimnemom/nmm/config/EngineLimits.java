package io.github.arnebdt.cimnemom.nmm.config;

import io.github.arnebdt.cimnemom.settings.Range;
import java.time.Duration;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * The limits for the engine of the workflows, and for the definitions of workflows. The last setting is not a limit.
 *
 * @param interval           the time between two searches for steps and for old attempts
 * @param stepsForPerson     the number of steps of one person that this server does at the same time, or null for half of the threads
 * @param cleaners           the number of old attempts that this server cleans at the same time, or null for a quarter of the threads
 * @param batch              the number of old attempts or runs in one search
 * @param cleanupInterval    the time between two searches for runs that the service can delete
 * @param interruptions      a step fails after this number of interruptions
 * @param interruptionPause  the pause of a step after an interruption
 * @param longestPause       the longest pause before a step tries again, if a different program does not answer
 * @param lockWait           how long "Continue" waits for a different change of the run
 * @param transactionTimeout the time limit for a lock in the database, and for a transaction without work
 * @param statusWait         how long a request for a run waits for a change
 * @param requestInterval    the time between two searches of such a request in the database
 * @param maxRuns            the largest number of runs in one answer
 * @param maxWorkflows       the largest number of workflows of one dataset
 * @param maxSize            the largest size of a new definition. One character counts as one byte.
 * @param maxSteps           the largest number of steps in a new definition
 * @param maxInputs          the largest number of inputs in a new definition
 * @param maxAttempts        the largest number of attempts for a step in a new definition
 * @param maxProblems        the largest number of problems in the answer about an incorrect definition
 * @param longestTime        the longest time limit in a new definition, and the longest time from the creation of a run to its end
 * @param suppliedWorkflows  the folder with the workflows that each dataset shows, or an empty text
 */
// [impl->dsn~capability-limits~1]
public record EngineLimits(
        @DefaultValue("1s") Duration interval,
        Integer stepsForPerson,
        Integer cleaners,
        @DefaultValue("100") int batch,
        @DefaultValue("1h") Duration cleanupInterval,
        @DefaultValue("3") int interruptions,
        @DefaultValue("10s") Duration interruptionPause,
        @DefaultValue("30s") Duration longestPause,
        @DefaultValue("2s") Duration lockWait,
        @DefaultValue("10s") Duration transactionTimeout,
        @DefaultValue("20s") Duration statusWait,
        @DefaultValue("500ms") Duration requestInterval,
        @DefaultValue("500") int maxRuns,
        @DefaultValue("100") int maxWorkflows,
        @DefaultValue("256KB") DataSize maxSize,
        @DefaultValue("50") int maxSteps,
        @DefaultValue("50") int maxInputs,
        @DefaultValue("10") int maxAttempts,
        @DefaultValue("100") int maxProblems,
        @DefaultValue("24h") Duration longestTime,
        @DefaultValue("classpath:/workflows/") String suppliedWorkflows) {

    /** The longest time limit that an operator can permit. */
    public static final Duration LONGEST = Duration.ofDays(30);

    public EngineLimits {
        Range.time("nmm.engine.interval", interval, Range.SHORT, Duration.ofHours(1));
        Range.number("nmm.engine.steps-for-person", stepsForPerson, 1, Range.MANY);
        Range.number("nmm.engine.cleaners", cleaners, 1, Range.MANY);
        Range.number("nmm.engine.batch", batch, 1, Range.MANY);
        Range.time("nmm.engine.cleanup-interval", cleanupInterval, Range.SHORT, Duration.ofDays(30));
        Range.number("nmm.engine.interruptions", interruptions, 1, 1000);
        Range.time("nmm.engine.interruption-pause", interruptionPause, Duration.ZERO, Range.DAY);
        Range.time("nmm.engine.longest-pause", longestPause, Duration.ofSeconds(1), Range.DAY);
        Range.time("nmm.engine.lock-wait", lockWait, Range.SHORT, Duration.ofHours(1));
        Range.time("nmm.engine.transaction-timeout", transactionTimeout, Range.SHORT, Range.DAY);
        Range.time("nmm.engine.status-wait", statusWait, Range.SHORT, Duration.ofHours(1));
        Range.time("nmm.engine.request-interval", requestInterval, Range.SHORT, Duration.ofHours(1));
        Range.number("nmm.engine.max-runs", maxRuns, 1, 1_000_000);
        Range.number("nmm.engine.max-workflows", maxWorkflows, 1, Range.MANY);
        Range.size("nmm.engine.max-size", maxSize, Range.BYTE, DataSize.ofMegabytes(100));
        Range.number("nmm.engine.max-steps", maxSteps, 1, Range.MANY);
        Range.number("nmm.engine.max-inputs", maxInputs, 1, Range.MANY);
        Range.number("nmm.engine.max-attempts", maxAttempts, 1, Range.MANY);
        Range.number("nmm.engine.max-problems", maxProblems, 1, Range.MANY);
        Range.time("nmm.engine.longest-time", longestTime, Duration.ofSeconds(1), LONGEST);
    }

    /** One person with many runs must not stop the runs of all others. */
    EngineLimits withThreads(int threads) {
        return new EngineLimits(interval, stepsForPerson == null ? Integer.valueOf(Math.max(1, threads / 2)) : stepsForPerson,
                cleaners == null ? Integer.valueOf(Math.max(4, threads / 4)) : cleaners, batch, cleanupInterval, interruptions, interruptionPause, longestPause, lockWait,
                transactionTimeout, statusWait, requestInterval, maxRuns, maxWorkflows, maxSize, maxSteps, maxInputs, maxAttempts, maxProblems, longestTime, suppliedWorkflows);
    }
}
