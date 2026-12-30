package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.config.PageLimits;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The limits that the administrator set for the pages. */
// [impl->dsn~page-limits~3]
@RestController
class LimitsController {

    /**
     * @param maxRuns         the largest number of runs in one answer of the service
     * @param maxImports      the largest number of imports of a delivery archive in one answer
     * @param maxTimes        the largest number of times in the overview of a delivery archive
     * @param parallelUploads the number of files that one user can send to a delivery archive at the same time
     */
    record Answer(int maxFound, int maxFindings, int maxReports, int maxRuns, int maxImports, int maxTimes, int parallelUploads) {
    }

    private final Answer limits;

    LimitsController(PageLimits pages, NmmSettings settings) {
        limits = new Answer(pages.maxFound(), pages.maxFindings(), pages.maxReports(), settings.engine().maxRuns(),
                settings.archive().maxRuns(), settings.archive().maxTimes(), settings.archive().maxUploads());
    }

    @Needs(Right.READ)
    @GetMapping("/limits")
    Answer limits() {
        return limits;
    }
}
