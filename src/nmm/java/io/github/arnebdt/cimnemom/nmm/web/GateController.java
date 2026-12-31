package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.validation.Gates;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Tells which quality gates a version passes. */
// [impl->dsn~gate-interface~2]
@RestController
class GateController {

    private final Gates gates;
    private final Users users;

    GateController(Gates gates, Users users) {
        this.users = users;
        this.gates = gates;
    }

    /**
     * The status of all quality gates. A new validation changes the answer without a new commit, thus there is no ETag.
     *
     * @param times newest or all
     * @param from  the first time in the answer
     * @param ruleSets gates, or all for the status of each rule set
     */
    @Needs(Right.READ)
    @GetMapping("/{dataset}/gates")
    Gates.Overview gates(@PathVariable String dataset, @RequestParam(required = false) String times, @RequestParam(required = false) String from,
                         @RequestParam(defaultValue = "gates") String ruleSets, HttpServletRequest request) {
        var context = ContextRequest.of(ContextRequest.parameters(request.getQueryString()));
        if (context.start() != null || context.version() != null || !context.models().isEmpty()) {
            throw new VersionException(Code.INVALID, "A quality gate supports only the parameters mas and scenarioTime.");
        }
        if (times != null && !times.equals("newest") && !times.equals("all")) {
            throw new VersionException(Code.INVALID, "The parameter times must be newest or all.");
        }
        if (!ruleSets.equals("gates") && !ruleSets.equals("all")) {
            throw new VersionException(Code.INVALID, "The parameter ruleSets must be gates or all.");
        }
        boolean isAll = "all".equals(times);
        if (from != null && !isAll) {
            throw new VersionException(Code.INVALID, "Use the parameter from only with times=all.");
        }
        var access = users.forReading(dataset);
        var reader = new Gates.Reader(access, users.canReadAll(dataset), report -> users.canReadReport(dataset, access, report.data(), report.author()), ruleSets.equals("all"));
        if (context.isExplicit()) {
            if (times != null) {
                throw new VersionException(Code.INVALID, "The parameters mas and scenarioTime select one context. Do not use them with the parameter times.");
            }
            return gates.one(dataset, context, reader);
        }
        return isAll ? gates.all(dataset, context.selector(), from == null ? null : Part.parseTime(from), reader) : gates.newest(dataset, context.selector(), reader);
    }
}
