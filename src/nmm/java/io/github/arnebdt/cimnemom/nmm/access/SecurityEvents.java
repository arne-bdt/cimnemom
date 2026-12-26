package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.web.SecurityLog;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Writes a maximum of one security event for each request, after the answer is known. The other parts of the service tell the action,
 * the reason and the user with attributes of the request.
 */
// [impl->dsn~security-events~1]
public class SecurityEvents extends OncePerRequestFilter {

    static final String ACTION = SecurityEvents.class.getName() + ".action";
    static final String REASON = SecurityEvents.class.getName() + ".reason";
    static final String USER = SecurityEvents.class.getName() + ".user";
    static final String DENIED = "access-denied";

    static void set(HttpServletRequest request, String action, String reason) {
        request.setAttribute(ACTION, action);
        request.setAttribute(REASON, reason);
    }

    static String nameOf(Authentication authentication) {
        return authentication.getPrincipal() instanceof OidcUser user && user.getPreferredUsername() != null ? user.getPreferredUsername() : authentication.getName();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        var isComplete = false;
        try {
            chain.doFilter(request, response);
            isComplete = true;
        } finally {
            write(request, isComplete ? response.getStatus() : HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
    }

    private static void write(HttpServletRequest request, int status) {
        var action = (String) request.getAttribute(ACTION);
        if (status == HttpServletResponse.SC_FORBIDDEN && !"login".equals(action)) {
            action = DENIED;
        } else if (action == null && status == HttpServletResponse.SC_UNAUTHORIZED && request.getHeader(HttpHeaders.AUTHORIZATION) != null) {
            action = "authentication";
        }
        if (action == null) {
            return;
        }
        var fields = new LinkedHashMap<String, Object>();
        var user = request.getAttribute(USER);
        fields.put("user.name", user == null ? "anonymous" : user);
        fields.put("source.ip", request.getRemoteAddr());
        fields.put("http.request.method", request.getMethod());
        fields.put("url.path", request.getRequestURI());
        fields.put("http.response.status_code", status);
        fields.put("event.reason", request.getAttribute(REASON));
        // The end of a session is not an error, but the browser gets one.
        SecurityLog.write(action, action.equals("session-end") || status < 400, fields);
    }
}
