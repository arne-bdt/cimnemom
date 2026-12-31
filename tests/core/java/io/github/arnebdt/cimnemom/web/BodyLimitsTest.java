package io.github.arnebdt.cimnemom.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import jakarta.servlet.FilterChain;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.util.unit.DataSize;

// [utest->dsn~request-limits~4]
class BodyLimitsTest {

    private static final String FORM = "application/x-www-form-urlencoded";

    private final BodyLimits filter = new BodyLimits(new AccessSettings(List.of(), List.of(), DataSize.ofBytes(10), DataSize.ofBytes(100), 32, 100, DataSize.ofMegabytes(1), DataSize.ofKilobytes(64), 100, 1000,
            Duration.ofSeconds(1), DataSize.ofMegabytes(1)), "/update", "/import");
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    /** @param isChunked if true, the request does not tell its size */
    private static MockHttpServletRequest request(String path, String type, int size, boolean isChunked) {
        var request = new MockHttpServletRequest("POST", path) {
            @Override
            public long getContentLengthLong() {
                return isChunked ? -1 : size;
            }
        };
        request.setContentType(type);
        request.setContent("ä".repeat(size / 2).getBytes(StandardCharsets.UTF_8));
        if (isChunked) {
            request.addHeader("Transfer-Encoding", "chunked");
        }
        return request;
    }

    private void assertAnswer(int status, String code) throws Exception {
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("\"code\":\"" + code + "\"", "\"status\":" + status);
    }

    @Test
    void aFormMustTellItsSize() throws Exception {
        FilterChain none = (request, answer) -> {
            throw new AssertionError("The request must not continue.");
        };
        // The path of an import has no limit, but the server reads a form completely.
        for (var path : List.of("/query", "/import")) {
            response.reset();
            filter.doFilter(request(path, " Application/X-WWW-Form-Urlencoded;charset=utf-8", 4, true), response, none);
            assertAnswer(411, "invalid");
            response.reset();
            filter.doFilter(request(path, FORM, 12, false), response, none);
            assertAnswer(413, "too_large");
        }
        response.reset();
        var passed = new AtomicReference<Object>();
        filter.doFilter(request("/update", FORM, 100, true), response, (request, answer) -> passed.set(request));
        filter.doFilter(request("/query", FORM, 10, false), response, (request, answer) -> passed.set(request));
        assertThat(passed.get()).isNotNull();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    /** A filter after this one can read the body before the code that makes the usual error messages. */
    @Test
    void countsTheBodyForEachKindOfReader() throws Exception {
        for (FilterChain reader : List.<FilterChain>of((request, answer) -> request.getInputStream().readAllBytes(), (request, answer) -> request.getReader().readLine(),
                (request, answer) -> {
                    while (request.getInputStream().read() >= 0) {
                        // Read all bytes.
                    }
                })) {
            response.reset();
            filter.doFilter(request("/query", "text/plain", 12, true), response, reader);
            assertAnswer(413, "too_large");
            assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("10 bytes", "access.max-body-size");
            response.reset();
            filter.doFilter(request("/update", "text/plain", 102, true), response, reader);
            assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("100 bytes", "access.max-update-size");
            response.reset();
            filter.doFilter(request("/query", "text/plain", 10, true), response, reader);
            assertThat(response.getStatus()).isEqualTo(200);
        }
        filter.doFilter(request("/query", "text/plain", 10, true), response, (request, answer) -> assertThat(request.getReader().readLine()).isEqualTo("äääää"));
        filter.doFilter(request("/import", "text/plain", 1000, true), response, (request, answer) -> assertThat(request.getInputStream().readAllBytes()).hasSize(1000));
    }

    @Test
    void doesNotHideOtherErrors() {
        assertThatThrownBy(() -> filter.doFilter(request("/query", "text/plain", 2, false), response, (request, answer) -> {
            throw new VersionException(Code.NOT_FOUND, "absent");
        })).hasMessage("absent");
        // The client has a part of the answer. Only a broken connection tells it that something is missing.
        assertThatThrownBy(() -> filter.doFilter(request("/query", "text/plain", 12, true), response, (request, answer) -> {
            answer.flushBuffer();
            request.getInputStream().readAllBytes();
        })).isInstanceOf(VersionException.class);
        assertThat(response.getStatus()).isEqualTo(200);
    }
}
