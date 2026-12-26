package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.GrantLog;
import io.github.arnebdt.cimnemom.nmm.access.Grants;
import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Role;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The user of the session, and the permissions of all users. */
@RestController
class AccessController {

    /**
     * @param login             false if the service has no login
     * @param grants            the permissions of this user
     * @param protectedBranches the branches of the dataset that need the right APPROVE
     */
    record Session(boolean login, String user, String name, List<String> roles, Set<Right> rights, List<Grants.Grant> grants,
                   List<String> protectedBranches) {
    }

    private final Users users;
    private final GrantLog log;

    AccessController(Users users, GrantLog log) {
        this.users = users;
        this.log = log;
    }

    // [impl->dsn~session-interface~1]
    @Needs({})
    @GetMapping("/session")
    Session session(@RequestParam(required = false) String dataset) {
        var user = users.current();
        if (user.isLocal()) {
            return new Session(false, null, null, List.of(), user.rights(), List.of(), List.of());
        }
        var isVisible = dataset != null && users.canSee(dataset);
        // Without a dataset, the answer contains the permissions for all datasets.
        var grants = isVisible ? users.grants(dataset) : log.newest().grants();
        return new Session(true, user.name(), user.displayName(), user.roles().stream().map(Role::id).sorted().toList(), user.rights(),
                grants.grants().stream().filter(grant -> grant.appliesTo(user)).toList(), users.protectedBranches(isVisible ? dataset : null));
    }

    // [impl->dsn~grant-history~1]
    @Needs(Right.GRANT)
    @GetMapping("/permissions")
    ResponseEntity<GrantLog.Version> get() {
        return response(log.newest());
    }

    @Needs(Right.GRANT)
    @GetMapping("/permissions/history")
    List<GrantLog.Version> history(@RequestParam(defaultValue = "100") int limit) {
        if (limit < 1 || limit > 1000) {
            throw new VersionException(Code.INVALID, "The limit must be from 1 to 1000.");
        }
        return log.history(limit);
    }

    /** Replace all permissions. The header If-Match contains the number of the version that the administrator changed. */
    @Needs(value = Right.GRANT, action = "permission-change")
    @PutMapping("/permissions")
    ResponseEntity<GrantLog.Version> put(@RequestBody Grants grants, HttpServletRequest request) {
        var match = request.getHeader(HttpHeaders.IF_MATCH);
        if (match == null || !match.strip().matches("\"\\d{1,18}\"")) {
            throw new VersionException(Code.INVALID, "The header If-Match must contain the version of the permissions, for example \"3\".");
        }
        var user = users.current();
        var version = log.add(Long.parseLong(match.strip().replace("\"", "")), user.isLocal() ? "anonymous" : user.name(), grants);
        return response(version);
    }

    private static ResponseEntity<GrantLog.Version> response(GrantLog.Version version) {
        return ResponseEntity.ok().eTag("\"" + version.number() + "\"").body(version);
    }
}
