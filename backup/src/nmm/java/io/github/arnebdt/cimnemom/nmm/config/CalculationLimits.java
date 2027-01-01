package io.github.arnebdt.cimnemom.nmm.config;

import io.github.arnebdt.cimnemom.settings.Range;
import java.time.Duration;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * The limits for calculations in the modules.
 *
 * @param maxTimes       the largest number of scenario times of one calculation
 * @param kept           the number of calculations in memory. An open calculation always stays.
 * @param statusWait     how long a request for the status waits for a change
 * @param statusTimeout  the time limit for the status of a module. It must be longer than the time that the module waits for a change.
 * @param startTimeout   the time limit for all other answers of a module
 * @param checkTimeout   the time limit for the answer to a question of a workflow
 * @param maxCheckAnswer the largest answer to a question of a workflow. The database keeps it, and the pages load it.
 * @param connectTimeout the time limit for a connection to a module
 * @param userWait       how long a module can give no answer during a calculation of a user
 * @param workflowWait   the same for a calculation of a workflow
 * @param parallelStops  the number of requests to stop calculations at the same time
 * @param stopTime       the time for these requests and for the temporary branches at the stop of the service
 */
// [impl->dsn~capability-limits~1]
public record CalculationLimits(
        @DefaultValue("3000") int maxTimes,
        @DefaultValue("1000") int kept,
        @DefaultValue("20s") Duration statusWait,
        @DefaultValue("40s") Duration statusTimeout,
        @DefaultValue("4s") Duration startTimeout,
        @DefaultValue("5m") Duration checkTimeout,
        @DefaultValue("20KB") DataSize maxCheckAnswer,
        @DefaultValue("3s") Duration connectTimeout,
        @DefaultValue("30s") Duration userWait,
        @DefaultValue("5m") Duration workflowWait,
        @DefaultValue("20") int parallelStops,
        @DefaultValue("8s") Duration stopTime) {

    public CalculationLimits {
        Range.number("nmm.calculations.max-times", maxTimes, 1, 1_000_000);
        Range.number("nmm.calculations.kept", kept, 1, 1_000_000);
        Range.time("nmm.calculations.status-wait", statusWait, Range.SHORT, Duration.ofHours(1));
        Range.time("nmm.calculations.status-timeout", statusTimeout, Range.SHORT, Range.DAY);
        Range.time("nmm.calculations.start-timeout", startTimeout, Range.SHORT, Range.DAY);
        Range.time("nmm.calculations.check-timeout", checkTimeout, Range.SHORT, Range.DAY);
        Range.size("nmm.calculations.max-check-answer", maxCheckAnswer, DataSize.ofBytes(100), DataSize.ofMegabytes(10));
        Range.time("nmm.calculations.connect-timeout", connectTimeout, Range.SHORT, Range.DAY);
        Range.time("nmm.calculations.user-wait", userWait, Range.SHORT, Range.DAY);
        Range.time("nmm.calculations.workflow-wait", workflowWait, Range.SHORT, Range.DAY);
        Range.number("nmm.calculations.parallel-stops", parallelStops, 1, Range.MANY);
        Range.time("nmm.calculations.stop-time", stopTime, Range.SHORT, Duration.ofHours(1));
    }
}
