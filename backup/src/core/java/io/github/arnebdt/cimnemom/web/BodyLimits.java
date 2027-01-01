package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limits the bodies that a service keeps in memory. A request that the service does not know as large always has the small limit. Thus a new
 * function cannot forget the limit.
 */
// [impl->dsn~request-limits~4]
public final class BodyLimits extends OncePerRequestFilter {

    /** The decoded path is not important: a different form of the same address only gets the small limit. */
    private final Pattern updates;
    private final Pattern imports;
    private final long maxBody;
    private final long maxUpdate;

    /**
     * @param updates the paths that accept a large update or many decisions
     * @param imports the paths that have a limit of their own, or that read the body as a stream
     */
    public BodyLimits(AccessSettings settings, String updates, String imports) {
        this.updates = Pattern.compile(updates);
        this.imports = Pattern.compile(imports);
        this.maxBody = settings.maxBodySize().toBytes();
        this.maxUpdate = settings.maxUpdateSize().toBytes();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        var path = request.getRequestURI();
        // The server reads a form itself, and completely.
        boolean isForm = isForm(request.getContentType());
        if (!isForm && imports.matcher(path).matches()) {
            chain.doFilter(request, response);
            return;
        }
        long limit = updates.matcher(path).matches() ? maxUpdate : maxBody;
        if (request.getContentLengthLong() > limit) {
            send(response, HttpStatus.CONTENT_TOO_LARGE, "too_large", message(limit));
        } else if (isForm && limit < maxUpdate && request.getHeader(HttpHeaders.TRANSFER_ENCODING) != null) {
            // The limit of the server for forms is the one for updates.
            send(response, HttpStatus.LENGTH_REQUIRED, "invalid", "A form needs the header Content-Length.");
        } else {
            try {
                chain.doFilter(new Limited(request, limit, message(limit)), response);
            } catch (VersionException e) {
                // A different filter read the body.
                if (e.code() != Code.TOO_LARGE || response.isCommitted()) {
                    throw e;
                }
                send(response, HttpStatus.CONTENT_TOO_LARGE, "too_large", e.getMessage());
            }
        }
    }

    private static boolean isForm(String type) {
        return type != null && type.strip().toLowerCase(java.util.Locale.ROOT).startsWith(MediaType.APPLICATION_FORM_URLENCODED_VALUE);
    }

    private String message(long limit) {
        return "The body of this request is larger than the limit of the server, which is " + limit + " bytes (setting " + (limit == maxUpdate ? "access.max-update-size" : "access.max-body-size") + ").";
    }

    private static void send(HttpServletResponse response, HttpStatus status, String code, String detail) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getOutputStream().write(("{\"title\":\"" + status.getReasonPhrase() + "\",\"status\":" + status.value() + ",\"code\":\"" + code
                + "\",\"detail\":\"" + detail + "\"}").getBytes(StandardCharsets.UTF_8));
    }

    /** Without the header Content-Length, only the reader of the body finds out that it is too large. */
    private static final class Limited extends HttpServletRequestWrapper {
        private final long limit;
        private final String message;
        private ServletInputStream in;

        Limited(HttpServletRequest request, long limit, String message) {
            super(request);
            this.limit = limit;
            this.message = message;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (in == null) {
                in = new LimitedBody(super.getInputStream(), limit, message);
            }
            return in;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            var encoding = getCharacterEncoding();
            return new BufferedReader(new InputStreamReader(getInputStream(), encoding == null ? StandardCharsets.UTF_8.name() : encoding));
        }
    }

    private static final class LimitedBody extends ServletInputStream {
        private final ServletInputStream in;
        private final long limit;
        private final String message;
        private long read;

        LimitedBody(ServletInputStream in, long limit, String message) {
            this.in = in;
            this.limit = limit;
            this.message = message;
        }

        private int count(int bytes, int result) {
            read += Math.max(bytes, 0);
            if (read > limit) {
                throw new VersionException(Code.TOO_LARGE, message);
            }
            return result;
        }

        @Override
        public int read() throws IOException {
            int value = in.read();
            return count(value < 0 ? 0 : 1, value);
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int bytes = in.read(buffer, offset, length);
            return count(bytes, bytes);
        }

        @Override
        public boolean isFinished() {
            return in.isFinished();
        }

        @Override
        public boolean isReady() {
            return in.isReady();
        }

        @Override
        public void setReadListener(ReadListener listener) {
            in.setReadListener(listener);
        }
    }
}
