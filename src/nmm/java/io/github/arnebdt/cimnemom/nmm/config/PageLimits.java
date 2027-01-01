package io.github.arnebdt.cimnemom.nmm.config;

import io.github.arnebdt.cimnemom.settings.Range;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The limits of the pages. They protect the memory of the browser, and not the service. The pages read them one time at their start.
 *
 * @param maxFound       the largest number of objects that a page reads for one search
 * @param maxFindings    a page does not read a report of a validation with more results
 * @param maxReports     the largest number of reports that a page reads for the results of one object
 * @param parallelTimes  the number of times that the page of the results reads at the same time
 * @param maxColumns     the largest number of times in the table of the results
 * @param maxValues      the largest number of values, objects multiplied by times, that the page of the results keeps
 * @param maxSubstations the largest number of substations in a calculated drawing of the results
 * @param nearDays       a file for master data with a time up to this number of days in the future is usually for an import now, and not for a project
 * @param gridCheckSeconds the time after which a page with a future grid asks again if somebody changed it
 */
// [impl->dsn~page-limits~5]
@ConfigurationProperties("nmm.ui")
public record PageLimits(
        @DefaultValue("10000") int maxFound,
        @DefaultValue("5000") int maxFindings,
        @DefaultValue("20") int maxReports,
        @DefaultValue("6") int parallelTimes,
        @DefaultValue("100") int maxColumns,
        @DefaultValue("5000000") int maxValues,
        @DefaultValue("1000") int maxSubstations,
        @DefaultValue("7") int nearDays,
        @DefaultValue("60") int gridCheckSeconds) {

    // [impl->dsn~limit-settings~1]
    public PageLimits {
        Range.number("nmm.ui.max-found", maxFound, 1, 1_000_000);
        Range.number("nmm.ui.max-findings", maxFindings, 1, 1_000_000);
        Range.number("nmm.ui.max-reports", maxReports, 1, 1000);
        Range.number("nmm.ui.parallel-times", parallelTimes, 1, 100);
        Range.number("nmm.ui.max-columns", maxColumns, 1, 1000);
        Range.number("nmm.ui.max-values", maxValues, 1, 100_000_000);
        Range.number("nmm.ui.max-substations", maxSubstations, 1, 10_000);
        Range.number("nmm.ui.near-days", nearDays, 1, 3650);
        Range.number("nmm.ui.grid-check-seconds", gridCheckSeconds, 5, 86_400);
    }
}
