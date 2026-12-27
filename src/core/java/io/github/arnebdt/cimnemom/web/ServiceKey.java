package io.github.arnebdt.cimnemom.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * The key that the NMM service sends to the store. The two services calculate it from the same secret. Thus the secret itself, for example the
 * password of the database, is never in a request.
 */
// [impl->dsn~store-key~1]
public final class ServiceKey {

    private static final String ALGORITHM = "HmacSHA256";
    private static final byte[] PURPOSE = "cimnemom-store".getBytes(StandardCharsets.UTF_8);

    private ServiceKey() {
    }

    /** @return null if there is no secret */
    public static String of(String secret) {
        if (secret == null || secret.isBlank()) {
            return null;
        }
        try {
            var mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret.strip().getBytes(StandardCharsets.UTF_8), ALGORITHM));
            return HexFormat.of().formatHex(mac.doFinal(PURPOSE));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Rejects each request without the key. Without a secret, it permits all requests. */
    public static final class Filter extends OncePerRequestFilter {
        private final byte[] expected;

        public Filter(String secret) {
            var key = of(secret);
            expected = key == null ? null : ("Bearer " + key).getBytes(StandardCharsets.UTF_8);
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
            var header = request.getHeader(HttpHeaders.AUTHORIZATION);
            // The platform reads the health and the measurements without a key. They contain no grid data.
            if (expected == null || request.getRequestURI().startsWith("/actuator/")
                    || header != null && MessageDigest.isEqual(expected, header.getBytes(StandardCharsets.UTF_8))) {
                chain.doFilter(request, response);
                return;
            }
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getOutputStream().write("{\"title\":\"Unauthorized\",\"status\":401,\"code\":\"key\",\"detail\":\"The request needs the key of the store.\"}"
                    .getBytes(StandardCharsets.UTF_8));
        }
    }
}
