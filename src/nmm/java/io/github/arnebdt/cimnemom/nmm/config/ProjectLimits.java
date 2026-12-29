package io.github.arnebdt.cimnemom.nmm.config;

import io.github.arnebdt.cimnemom.settings.Range;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The limits for projects.
 *
 * @param checkThreads   the number of projects that the service compares at the same time
 * @param ruleThreads    the number of datasets for which the service applies the rule sets to the future grid at the same time
 * @param maxFindings    the largest number of findings of one project
 * @param futureGrids    the number of future grids that the store keeps for all datasets
 * @param maxDifferences the largest number of differences between a complete model of a project and the model of the parent
 * @param maxNeeds       the largest number of other projects that a project can need
 */
// [impl->dsn~capability-limits~1]
public record ProjectLimits(
        Integer checkThreads,
        Integer ruleThreads,
        @DefaultValue("1000") int maxFindings,
        @DefaultValue("20") int futureGrids,
        @DefaultValue("100000") int maxDifferences,
        @DefaultValue("100") int maxNeeds) {

    public ProjectLimits {
        int threads = Math.max(1, Runtime.getRuntime().availableProcessors() / 8);
        checkThreads = Range.number("nmm.projects.check-threads", checkThreads, threads, 1, Range.MANY);
        ruleThreads = Range.number("nmm.projects.rule-threads", ruleThreads, threads, 1, Range.MANY);
        Range.number("nmm.projects.max-findings", maxFindings, 1, 1_000_000);
        Range.number("nmm.projects.future-grids", futureGrids, 1, Range.MANY);
        Range.number("nmm.projects.max-differences", maxDifferences, 1, 100_000_000);
        Range.number("nmm.projects.max-needs", maxNeeds, 1, Range.MANY);
    }
}
