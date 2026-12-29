package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.config.PageLimits;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The limits that the administrator set for the pages. */
// [impl->dsn~page-limits~1]
@RestController
class LimitsController {

    private final PageLimits limits;

    LimitsController(PageLimits limits) {
        this.limits = limits;
    }

    @Needs(Right.READ)
    @GetMapping("/limits")
    PageLimits limits() {
        return limits;
    }
}
