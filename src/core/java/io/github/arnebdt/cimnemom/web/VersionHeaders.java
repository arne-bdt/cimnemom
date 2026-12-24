package io.github.arnebdt.cimnemom.web;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** The HTTP headers for versions. */
public final class VersionHeaders {

    public static final String AUTHOR = "SPARQL-VC-Author";
    public static final String MESSAGE = "SPARQL-VC-Message";
    /** In the answer to a trial: the branch that the request would change. */
    public static final String BRANCH = "SPARQL-VC-Branch";
    /** In the answer to a trial of a merge: the result, the merged commit and the common commits. */
    public static final String RESULT = "SPARQL-VC-Result";
    public static final String FROM = "SPARQL-VC-From";
    public static final String BASES = "SPARQL-VC-Bases";

    public static final String PATCH = "text/rdf-patch";
    /** The changes as Jelly and Zstandard. Jena can also write RDF Patch with Thrift, but not with literals of some megabytes. */
    public static final String CHANGES = "application/vnd.cimnemom.changes";

    private VersionHeaders() {
    }

    /** HTTP headers contain only ASCII. A client can encode other characters as in a URL. */
    public static String decode(String header) {
        if (header == null || header.indexOf('%') < 0) {
            return header;
        }
        try {
            return URLDecoder.decode(header.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return header;
        }
    }

    public static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
