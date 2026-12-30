package io.github.arnebdt.cimnemom.nmm.config;

import io.github.arnebdt.cimnemom.settings.Range;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The limits of the pages. They protect the memory of the browser, and not the service. The pages read them one time at their start.
 *
 * @param maxFound    the largest number of objects that a page reads for one search
 * @param maxFindings a page does not read a report of a validation with more results
 * @param maxReports  the largest number of reports that a page reads for the results of one object
 */
// [impl->dsn~page-limits~3]
@ConfigurationProperties("nmm.ui")
public record PageLimits(
        @DefaultValue("10000") int maxFound,
        @DefaultValue("5000") int maxFindings,
        @DefaultValue("20") int maxReports) {

    // [impl->dsn~limit-settings~1]
    public PageLimits {
        Range.number("nmm.ui.max-found", maxFound, 1, 1_000_000);
        Range.number("nmm.ui.max-findings", maxFindings, 1, 1_000_000);
        Range.number("nmm.ui.max-reports", maxReports, 1, 1000);
    }
}
