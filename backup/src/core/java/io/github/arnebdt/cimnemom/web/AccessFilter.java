package io.github.arnebdt.cimnemom.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Protects the server from web pages in the browser of a user.
 *
 * <p>Without this filter, each web page that the user opens could change the data, with or without a login.
 */
// [impl->dsn~browser-protection~4]
public class AccessFilter extends OncePerRequestFilter {

    private static final Set<String> QUERY_METHODS = Set.of("GET", "HEAD", "POST", "OPTIONS");
    private static final Set<String> LOOPBACK = Set.of("localhost", "127.0.0.1", "[::1]");

    private final Set<String> hosts;
    private final Set<String> queryOrigins;

    public AccessFilter(AccessSettings settings) {
        hosts = new HashSet<>(LOOPBACK);
        settings.allowedHosts().forEach(host -> hosts.add(host.toLowerCase(Locale.ROOT)));
        queryOrigins = Set.copyOf(settings.queryOrigins());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // An attacker can give the address of this server to a different host name.
        // A platform reads the health and the metrics with the IP address of the container. They contain no grid data.
        if (!hosts.contains(request.getServerName().toLowerCase(Locale.ROOT)) && !request.getRequestURI().startsWith("/actuator/")) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        var origin = request.getHeader(HttpHeaders.ORIGIN);
        // A browser sends no origin for some requests of other web pages, for example for an image.
        if (origin == null && "cross-site".equals(request.getHeader("Sec-Fetch-Site")) && !isLinkToStartPage(request)) {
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

    /**
     * A user can follow a link to the start page, which contains no data. The login server sends the browser back in the same way
     * after a login and after a logout. After a logout, the start page immediately leads to the start of the next login.
     */
    private static boolean isLinkToStartPage(HttpServletRequest request) {
        var path = request.getRequestURI();
        return HttpMethod.GET.matches(request.getMethod())
                && (path.equals("/") || path.startsWith("/login/oauth2/code/") || path.startsWith("/oauth2/authorization/"))
                && "document".equals(request.getHeader("Sec-Fetch-Dest"));
    }

    private static boolean isSameOrigin(String origin, HttpServletRequest request) {
        return origin.equals(request.getScheme() + "://" + request.getHeader(HttpHeaders.HOST));
    }
}
