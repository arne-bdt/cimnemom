package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * A key permits one module to do one calculation. The module gets the permissions of the user, but it can only read the data of one
 * dataset and write its result into one branch. The module does not get the access token of the user.
 */
// [impl->dsn~calculation-keys~1]
@Component
public class CalculationKeys {

    static final String HEADER = "Cimnemom-Calculation";

    private record Key(User user, String dataset, String branch) {

        /** Only these requests. A comparison of the complete path leaves no other form of the same address. */
        private boolean permits(HttpServletRequest request) {
            var path = request.getRequestURI();
            return switch (request.getMethod()) {
                case "GET" -> path.equals(StoreClient.path(dataset, "/context")) || path.equals(StoreClient.path(dataset, "/version/changes"));
                case "POST" -> path.equals(StoreClient.path(dataset, "/sparql"))
                        || path.equals(StoreClient.path(dataset, "/cimxml")) && Arrays.equals(request.getParameterValues("branch"), new String[] {branch});
                default -> false;
            };
        }
    }

    private final SecureRandom random = new SecureRandom();
    private final Map<String, Key> keys = new ConcurrentHashMap<>();

    /** Make a key for the user of this request. */
    public String create(User user, String dataset, String branch) {
        var bytes = new byte[32];
        random.nextBytes(bytes);
        var key = HexFormat.of().formatHex(bytes);
        keys.put(key, new Key(user, dataset, branch));
        return key;
    }

    public void end(String key) {
        keys.remove(key);
    }

    /** It must operate before the examination of the login. */
    OncePerRequestFilter filter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
                var name = request.getHeader(HEADER);
                if (name == null) {
                    chain.doFilter(request, response);
                    return;
                }
                var key = keys.get(name);
                if (key == null || !key.permits(request)) {
                    SecurityEvents.set(request, SecurityEvents.DENIED, key == null ? "The key of a calculation is not valid" : "The key of a calculation does not permit this request");
                    LoginConfiguration.problem(response, key == null ? HttpServletResponse.SC_UNAUTHORIZED : HttpServletResponse.SC_FORBIDDEN, "calculation",
                            key == null ? "The calculation ended." : "A calculation can only read its inputs and write its result.");
                    return;
                }
                if (!key.user().isLocal()) {
                    SecurityContextHolder.setContext(new SecurityContextImpl(new User.Token(key.user(), null)));
                }
                chain.doFilter(request, response);
            }
        };
    }
}
