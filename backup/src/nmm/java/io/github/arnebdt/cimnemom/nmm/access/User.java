package io.github.arnebdt.cimnemom.nmm.access;

import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.security.authentication.AbstractAuthenticationToken;

/**
 * The user or the program that sent a request.
 *
 * @param name        the login name. The commits contain it.
 * @param displayName the name for the web interface
 * @param isLocal     true if the service has no login. Then the user has all rights.
 * @param isModule    true if a module for calculations works for the user. It never gets internal data.
 * @param workflow    the name of the workflow that works, or null for a person. The name of the user is then the person who started it.
 *                    This person is only the author. The permissions come only from the workflow.
 */
// [impl->dsn~login~1]
public record User(String name, String displayName, Set<Role> roles, List<String> groups, boolean isLocal, boolean isModule, String workflow) {

    static final User LOCAL = new User(null, null, Set.of(), List.of(), true, false, null);
    /** A workflow can never approve a change, and it cannot change a setting. */
    // [impl->dsn~workflow-rights~3]
    private static final Set<Right> OF_WORKFLOWS = Collections.unmodifiableSet(EnumSet.of(Right.READ, Right.EDIT));

    /**
     * The user of a workflow. It has no role and no group.
     *
     * @param starter the login name of the person who started the run, or null without a login
     */
    // [impl->dsn~workflow-rights~3]
    public static User ofWorkflow(String workflow, String starter, boolean isLocal) {
        return new User(starter, starter, Set.of(), List.of(), isLocal, false, workflow);
    }

    /** Read the claims of an access token. */
    static User of(Map<String, Object> claims) {
        var name = text(claims, "preferred_username", text(claims, "sub", ""));
        var roles = EnumSet.noneOf(Role.class);
        texts(claims.get("roles")).forEach(role -> Role.of(role).ifPresent(roles::add));
        if (claims.get("realm_access") instanceof Map<?, ?> realm) {
            texts(realm.get("roles")).forEach(role -> Role.of(role).ifPresent(roles::add));
        }
        return new User(name, text(claims, "name", name), roles, texts(claims.get("groups")), false, false, null);
    }

    /** The name for reports and for the security log. The person who started a workflow is not alone responsible for its actions. */
    // [impl->dsn~workflow-rights~3]
    String nameWithWorkflow(String person) {
        return workflow == null || isLocal ? person : "workflow " + workflow + ", started by " + person;
    }

    /** The same user for a module that calculates. */
    User asModule() {
        return new User(name, displayName, roles, groups, isLocal, true, workflow);
    }

    private static String text(Map<String, Object> claims, String name, String other) {
        return claims.get(name) instanceof String text && !text.isBlank() ? text : other;
    }

    private static List<String> texts(Object claim) {
        return claim instanceof Collection<?> items ? items.stream().map(String::valueOf).toList() : List.of();
    }

    /** The rights of the roles. An administrator can add the right RULES to a role, and only the class Users knows this. */
    Set<Right> rights() {
        if (isLocal) {
            return EnumSet.allOf(Right.class);
        }
        if (workflow != null) {
            return OF_WORKFLOWS;
        }
        var rights = EnumSet.noneOf(Right.class);
        roles.forEach(role -> rights.addAll(role.rights()));
        return rights;
    }

    public boolean has(Right right) {
        return rights().contains(right);
    }

    /** The user in the security context of a request. */
    static final class Token extends AbstractAuthenticationToken {
        private final transient User user;
        private final Instant end;

        /** @param end the end of the token, or null if a session can get a new token */
        Token(User user, Instant end) {
            super(List.of());
            this.user = user;
            this.end = end;
            setAuthenticated(true);
        }

        Instant end() {
            return end;
        }

        @Override
        public Object getCredentials() {
            return "";
        }

        @Override
        public User getPrincipal() {
            return user;
        }

        @Override
        public String getName() {
            return user.name();
        }
    }
}
