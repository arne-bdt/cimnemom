package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.change.ModelChanges.Result;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** What many controllers do with a request and with the result of a change. */
public final class Requests {

    private static final List<String> REQUEST_HEADERS = List.of(HttpHeaders.ACCEPT, HttpHeaders.CONTENT_TYPE, HttpHeaders.IF_MATCH,
            VersionHeaders.AUTHOR, VersionHeaders.MESSAGE);

    private Requests() {
    }

    /** The headers for the store. All other headers of the client stay here. */
    static HttpHeaders headers(HttpServletRequest request) {
        var headers = new HttpHeaders();
        for (var name : REQUEST_HEADERS) {
            var value = request.getHeader(name);
            if (value != null) {
                headers.set(name, value);
            }
        }
        if (headers.getContentType() != null && MediaType.APPLICATION_JSON.equalsTypeAndSubtype(headers.getContentType())) {
            // This service writes the JSON again, and always with UTF-8.
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        if (headers.getContentType() == null && request.getRequestURI().endsWith("/data")) {
            // The store uses the same type. The HTTP client would select a different type.
            headers.set(HttpHeaders.CONTENT_TYPE, "text/turtle");
        }
        return headers;
    }

    /** @param values the member of a JSON document, or null if the document does not contain it */
    static void requireValues(String member, Collection<?> values) {
        if (values != null && values.stream().anyMatch(Objects::isNull)) {
            throw new VersionException(Code.INVALID, "The member " + member + " must not contain null.");
        }
    }

    /** The new commit, or only the newest commit if the change has no effect. */
    static ResponseEntity<Commit> response(String dataset, Result result) {
        return response(dataset, result, new HttpHeaders());
    }

    /** @param headers more headers of the answer */
    static ResponseEntity<Commit> response(String dataset, Result result, HttpHeaders headers) {
        var etag = "\"" + result.branch() + "\"";
        if (!result.isSaved()) {
            // [impl->dsn~import-saving~2]
            return ResponseEntity.accepted().location(URI.create(StoreClient.path(dataset, "/version/commits/" + result.commit().id() + "/saving")))
                    .headers(headers).eTag(etag).contentType(MediaType.APPLICATION_JSON).body(result.commit());
        }
        return result.commit() == null ? ResponseEntity.noContent().headers(headers).eTag(etag).build()
                : ResponseEntity.created(URI.create(StoreClient.path(dataset, "/version/commits/" + result.commit().id())))
                        .headers(headers).eTag(etag).contentType(MediaType.APPLICATION_JSON).body(result.commit());
    }
}
