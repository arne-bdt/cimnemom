package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
    /** In the answer to a trial of a merge: the graphs that the client must merge. It is missing if there are too many. */
    public static final String KEPT = "SPARQL-VC-Kept";

    /**
     * If the value is "true", the client of the store can read and send references to complete new graphs of the merged commit. Only a service uses it:
     * it must never forward this header from a user.
     */
    // [impl->dsn~graph-references~2]
    public static final String REFERENCES = "SPARQL-VC-References";

    /** This value of the same header also permits references to the changes of large existing graphs. */
    // [impl->dsn~replaced-graphs~1]
    public static final String ALL_REFERENCES = "all";

    /** The name of the change and the number of the attempt, for a client that wants to save the change only one time. */
    public static final String OPERATION = "SPARQL-VC-Operation";

    public static final String TRIAL = "trial";
    public static final String PATCH = "text/rdf-patch";
    /** The changes as Jelly and Zstandard. Jena can also write RDF Patch with Thrift, but not with literals of some megabytes. */
    public static final String CHANGES = "application/vnd.cimnemom.changes";

    /** The names of graphs to copy from a different dataset, and changes. */
    public static final String COPIES = "application/vnd.cimnemom.copies";

    private VersionHeaders() {
    }

    /**
     * With the parameter "trial", a service calculates the changes of a request but makes no commit. The parameter must
     * be in the address. In a form, a service could miss it and make a commit.
     */
    public static boolean isTrial(HttpServletRequest request) {
        var values = parameters(request.getQueryString()).filter(p -> name(p).equals(TRIAL)).map(VersionHeaders::value).toList();
        if (values.size() > 1 || !values.stream().allMatch(value -> value.matches("|true|false"))) {
            throw new VersionException(Code.INVALID, "The parameter trial must be true or false.");
        }
        return !values.isEmpty() && !values.getFirst().equals("false");
    }

    /** Tell if the address contains the parameter. */
    public static boolean hasTrial(HttpServletRequest request) {
        return parameters(request.getQueryString()).anyMatch(p -> name(p).equals(TRIAL));
    }

    /** The parameters of an address in their encoded form. */
    private static Stream<String> parameters(String query) {
        return query == null || query.isEmpty() ? Stream.empty() : Stream.of(query.split("&"));
    }

    private static String name(String parameter) {
        int end = parameter.indexOf('=');
        return decode(end < 0 ? parameter : parameter.substring(0, end));
    }

    /** The value in its encoded form. */
    private static String value(String parameter) {
        int end = parameter.indexOf('=');
        return end < 0 ? "" : parameter.substring(end + 1);
    }

    /** Remove a parameter from the encoded parameters of an address. */
    public static String without(String query, String name) {
        return parameters(query).filter(p -> !name(p).equals(name)).collect(Collectors.joining("&"));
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
