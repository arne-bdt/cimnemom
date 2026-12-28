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
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * A key permits one module to do one calculation. The module gets the permissions of the user, but it can only read the data of one
 * dataset and write its result into one branch. The module does not get the access token of the user.
 */
// [impl->dsn~calculation-keys~3]
@Component
public class CalculationKeys {

    private static final List<String> SELECTORS = List.of("branch", "commit", "tag", "asOf");
    static final String HEADER = "Cimnemom-Calculation";

    /** @param hasError true after a request of the module got an answer with an error of this service or of the store */
    private record Key(User user, String dataset, String commit, String branch, AtomicBoolean hasError) {

        /** Only these requests. A comparison of the complete path leaves no other form of the same address. */
        private boolean permits(HttpServletRequest request) {
            var path = request.getRequestURI();
            return switch (request.getMethod()) {
                case "GET" -> (path.equals(StoreClient.path(dataset, "/context")) || path.equals(StoreClient.path(dataset, "/version/changes"))) && selects(request, "commit", commit);
                // The body of a form could contain a second selection.
                case "POST" -> path.equals(StoreClient.path(dataset, "/sparql")) && "application/sparql-query".equals(request.getContentType()) && selects(request, "commit", commit)
                        || path.equals(StoreClient.path(dataset, "/cimxml")) && selects(request, "branch", branch);
                default -> false;
            };
        }

        /** The request must select this version, and no other one. */
        private static boolean selects(HttpServletRequest request, String name, String value) {
            return SELECTORS.stream().allMatch(other -> Arrays.equals(request.getParameterValues(other), other.equals(name) ? new String[] {value} : null));
        }
    }

    private final SecureRandom random = new SecureRandom();
    private final Map<String, Key> keys = new ConcurrentHashMap<>();

    /**
     * Make a key for the user of this request.
     *
     * @param commit the only version that the module can read
     * @param branch the only branch that the module can change
     */
    public String create(User user, String dataset, String commit, String branch) {
        var bytes = new byte[32];
        random.nextBytes(bytes);
        var key = HexFormat.of().formatHex(bytes);
        keys.put(key, new Key(user, dataset, commit, branch, new AtomicBoolean()));
        return key;
    }

    /**
     * Test if a request of the module failed because of this service or the store. The text of the module does not tell this. Thus a
     * workflow knows that a repetition can help.
     */
    // [impl->dsn~workflow-tasks~1]
    public boolean hasError(String key) {
        var found = keys.get(key);
        return found != null && found.hasError().get();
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
                SecurityContextHolder.setContext(new SecurityContextImpl(new User.Token(key.user().asModule(), null)));
                var isComplete = false;
                try {
                    chain.doFilter(request, response);
                    isComplete = response.getStatus() < HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
                } finally {
                    // An exception can break an answer after its start.
                    if (!isComplete) {
                        key.hasError().set(true);
                    }
                }
            }
        };
    }
}
