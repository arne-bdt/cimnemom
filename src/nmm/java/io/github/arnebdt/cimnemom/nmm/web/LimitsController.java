package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.config.PageLimits;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The limits that the administrator set for the pages. */
// [impl->dsn~page-limits~5]
@RestController
class LimitsController {

    /**
     * @param maxRuns         the largest number of runs in one answer of the service
     * @param maxImports      the largest number of imports of a delivery archive in one answer
     * @param maxTimes        the largest number of times in the overview of a delivery archive
     * @param parallelUploads the number of files that one user can send to a delivery archive at the same time
     * @param parallelTimes   the other values are limits of the page with the results, see {@link PageLimits}
     */
    record Answer(int maxFound, int maxFindings, int maxReports, int maxRuns, int maxImports, int maxTimes, int parallelUploads,
                  int parallelTimes, int maxColumns, int maxValues, int maxSubstations, int nearDays, int gridCheckSeconds) {
    }

    private final Answer limits;

    LimitsController(PageLimits pages, NmmSettings settings) {
        limits = new Answer(pages.maxFound(), pages.maxFindings(), pages.maxReports(), settings.engine().maxRuns(),
                settings.archive().maxRuns(), settings.archive().maxTimes(), settings.archive().maxUploads(),
                pages.parallelTimes(), pages.maxColumns(), pages.maxValues(), pages.maxSubstations(), pages.nearDays(), pages.gridCheckSeconds());
    }

    @Needs(Right.READ)
    @GetMapping("/limits")
    Answer limits() {
        return limits;
    }
}
