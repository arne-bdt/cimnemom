package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.config.PageLimits;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The limits that the administrator set for the pages. */
// [impl->dsn~page-limits~2]
@RestController
class LimitsController {

    /** @param maxRuns the largest number of runs in one answer of the service */
    record Answer(int maxFound, int maxFindings, int maxReports, int maxRuns) {
    }

    private final Answer limits;

    LimitsController(PageLimits pages, NmmSettings settings) {
        limits = new Answer(pages.maxFound(), pages.maxFindings(), pages.maxReports(), settings.engine().maxRuns());
    }

    @Needs(Right.READ)
    @GetMapping("/limits")
    Answer limits() {
        return limits;
    }
}
