package io.github.arnebdt.cimnemom.store.web;

import io.github.arnebdt.cimnemom.web.ContentOutputStream;
import io.github.arnebdt.cimnemom.version.Commit;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.OutputStream;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

/** Prepares large responses. */
final class Responses {

    /** After an error, the server can still send a correct error message if the client did not get data. */
    private static final int BYTES_BEFORE_SENDING = 1 << 20;

    private Responses() {
    }

    static OutputStream start(HttpServletResponse response, MediaType type, Commit commit) throws IOException {
        response.setBufferSize(BYTES_BEFORE_SENDING);
        response.setContentType(type.toString());
        response.setHeader(HttpHeaders.ETAG, Version.etag(commit));
        return new ContentOutputStream(response.getOutputStream());
    }
}
