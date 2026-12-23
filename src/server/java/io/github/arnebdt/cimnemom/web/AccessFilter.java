package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.ServerSettings;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Protects the server from web pages in the browser of a user.
 *
 * <p>There is no login. Without this filter, each web page that the user opens could change the data.
 */
// [impl->dsn~browser-protection~2]
@Component
class AccessFilter extends OncePerRequestFilter {

    private static final Set<String> QUERY_METHODS = Set.of("GET", "HEAD", "POST", "OPTIONS");

    private final Set<String> hosts;
    private final Set<String> queryOrigins;

    AccessFilter(ServerSettings settings) {
        hosts = Set.copyOf(settings.allowedHosts());
        queryOrigins = Set.copyOf(settings.queryOrigins());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // An attacker can give the address of this server to a different host name.
        if (!hosts.contains(request.getServerName().toLowerCase())) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        var origin = request.getHeader(HttpHeaders.ORIGIN);
        // A browser sends no origin for some requests of other web pages, for example for an image.
        if (origin == null && "cross-site".equals(request.getHeader("Sec-Fetch-Site"))) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        if (origin == null || isSameOrigin(origin, request)) {
            chain.doFilter(request, response);
            return;
        }
        response.addHeader(HttpHeaders.VARY, HttpHeaders.ORIGIN);
        if (!queryOrigins.contains(origin) || !request.getRequestURI().matches("/[^/]+/sparql")
                || !QUERY_METHODS.contains(request.getMethod())) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        response.setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin);
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            response.setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, "GET, POST");
            response.setHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, "Accept, Content-Type");
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean isSameOrigin(String origin, HttpServletRequest request) {
        return origin.equals(request.getScheme() + "://" + request.getHeader(HttpHeaders.HOST));
    }
}
