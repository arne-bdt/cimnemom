package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionStore;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;

/** The data about the version in a request: the selector, the author, the message and the precondition. */
// [impl->dsn~version-parameters~1]
record Version(String dataset, Selector selector, UUID expected, Commit.Info info) {

    static Version of(String dataset, HttpServletRequest request) {
        var selector = Selector.parse(request.getParameter("branch"), request.getParameter("commit"),
                request.getParameter("tag"), request.getParameter("asOf"));
        var info = new Commit.Info(text(request.getHeader("SPARQL-VC-Author")), text(request.getHeader("SPARQL-VC-Message")));
        return new Version(dataset, selector, expected(request.getHeader(HttpHeaders.IF_MATCH)), info);
    }

    /** HTTP headers contain only ASCII. A client can encode other characters as in a URL. */
    static String text(String header) {
        if (header == null || header.indexOf('%') < 0) {
            return header;
        }
        try {
            return URLDecoder.decode(header.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return header;
        }
    }

    private static UUID expected(String ifMatch) {
        if (ifMatch == null || ifMatch.equals("*")) {
            return null;
        }
        return Selector.parseId(ifMatch.replace("\"", "").strip());
    }

    /** The branch for a change. */
    String branch() {
        if (selector.branch() == null || selector.asOf() != null) {
            throw new VersionException(Code.INVALID, "You can change only a branch. Use the parameter branch.");
        }
        return selector.branch();
    }

    /** Set the message if the client did not send one. */
    Commit.Info info(String defaultMessage) {
        return info.message().isEmpty() ? new Commit.Info(info.author(), defaultMessage) : info;
    }

    static URI uri(String dataset, Commit commit) {
        return URI.create("/" + dataset + "/version/commits/" + commit.id());
    }

    static String etag(Commit commit) {
        return "\"" + commit.id() + "\"";
    }

    /** The response for a change: the new commit, or no content if the change had no effect. */
    ResponseEntity<Commit> response(VersionStore store, Optional<Commit> commit) {
        return commit.map(c -> ResponseEntity.created(uri(dataset, c)).eTag(etag(c)).body(c))
                .orElseGet(() -> ResponseEntity.noContent().eTag(etag(store.resolve(selector))).build());
    }
}
