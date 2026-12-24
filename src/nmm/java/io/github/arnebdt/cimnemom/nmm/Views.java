package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import io.github.arnebdt.cimnemom.web.ViewHeader;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.apache.jena.query.QueryException;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.update.UpdateFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

/** Finds the context for the requests that the store answers. */
// [impl->dsn~context-queries~1]
@Component
class Views {

    private static final Pattern IRI = Pattern.compile("<(cgmes:[^<>\\s]*)>");
    /** With these words, a query can find graphs whose names it does not contain. */
    private static final Pattern ANY_GRAPH = Pattern.compile("(?i)\\bGRAPH\\s*[?$]");

    /**
     * The names for one request.
     *
     * @param header the header for the store, or null if the request does not use a context
     * @param commit the commit of the context
     * @param link   the address of the report
     * @param more   more encoded parameters for the store
     */
    record View(String header, UUID commit, String link, String more) {
        static final View NONE = new View(null, null, null, "");

        HttpHeaders headers(HttpHeaders headers) {
            if (header != null) {
                headers.set(ViewHeader.NAME, header);
            }
            return headers;
        }

        /** The context is correct only for its commit. If a different client is faster, the store returns an error. */
        HttpHeaders headersForChange(HttpHeaders headers) {
            var copy = new HttpHeaders();
            copy.putAll(headers);
            if (header != null) {
                copy.set(ViewHeader.NAME, header);
                var expected = copy.getFirst(HttpHeaders.IF_MATCH);
                if (expected == null || expected.strip().equals("*")) {
                    copy.setIfMatch("\"" + commit + "\"");
                }
            }
            return copy;
        }

        /** The address for the store. A branch can move, thus the address contains the commit. */
        String path(HttpServletRequest request) {
            var query = request.getQueryString();
            if (header == null) {
                return request.getRequestURI() + (query == null ? "" : "?" + query);
            }
            for (var name : List.of("branch", "commit", "tag", "asOf")) {
                query = VersionHeaders.without(query, name);
            }
            return request.getRequestURI() + "?commit=" + commit + (query.isEmpty() ? "" : "&" + query) + more;
        }
    }

    private final Contexts contexts;

    Views(Contexts contexts) {
        this.contexts = contexts;
    }

    /** The context for a query or an update. The form can contain the parameters also. */
    View ofQuery(String dataset, HttpServletRequest request, byte[] body) {
        var type = request.getContentType() == null ? null : MediaType.parseMediaType(request.getContentType());
        boolean isForm = body.length > 0 && MediaType.APPLICATION_FORM_URLENCODED.equalsTypeAndSubtype(type);
        var text = new String(body, StandardCharsets.UTF_8);
        var parameters = ContextRequest.parameters(request.getQueryString(), isForm ? text : null);
        boolean isUpdate = request.getRequestURI().endsWith("/update");
        var sparql = parameters.containsKey("query") ? parameters.get("query").getFirst()
                : parameters.containsKey("update") ? parameters.get("update").getFirst() : isForm ? "" : text;
        var names = names(sparql, isUpdate);
        for (var name : List.of("default-graph-uri", "named-graph-uri", "using-graph-uri", "using-named-graph-uri")) {
            names.addAll(parameters.getOrDefault(name, List.of()));
        }
        names.removeIf(name -> !Part.isContextName(name));
        return of(dataset, parameters, names, ANY_GRAPH.matcher(sparql).find(), "");
    }

    /** The IRIs in a query with the scheme of the graph names. */
    private static Set<String> names(String sparql, boolean isUpdate) {
        String complete;
        try {
            // Without the prefixes, the text contains the complete IRIs.
            if (isUpdate) {
                var update = UpdateFactory.create(sparql);
                update.getPrefixMapping().clearNsPrefixMap();
                complete = update.toString();
            } else {
                var query = QueryFactory.create(sparql);
                query.getPrefixMapping().clearNsPrefixMap();
                complete = query.serialize();
            }
        } catch (QueryException e) {
            // The store reports the error.
            complete = sparql;
        }
        var names = new LinkedHashSet<String>();
        IRI.matcher(complete).results().forEach(match -> names.add(match.group(1)));
        return names;
    }

    /** The context for the graphs in a parameter. */
    View ofGraphs(String dataset, HttpServletRequest request, String parameter) {
        var parameters = ContextRequest.parameters(request.getQueryString());
        var names = new LinkedHashSet<>(parameters.getOrDefault(parameter, List.of()));
        names.removeIf(name -> !Part.isContextName(name));
        return names.isEmpty() ? View.NONE : of(dataset, parameters, names, false, "");
    }

    View ofValidation(String dataset, HttpServletRequest request) {
        var parameters = ContextRequest.parameters(request.getQueryString());
        if (parameters.containsKey("graph")) {
            return ofGraphs(dataset, request, "graph");
        }
        var context = contexts.resolve(dataset, ContextRequest.of(parameters));
        var names = context.names();
        context.requireComplete(names.stream().map(Object::toString).toList());
        return view(dataset, ContextRequest.of(parameters), context, StoreClient.graphParameters(names));
    }

    private View of(String dataset, Map<String, List<String>> parameters, Collection<String> names, boolean anyGraph, String more) {
        var request = ContextRequest.of(parameters);
        if (names.isEmpty() && !anyGraph && !request.isExplicit()) {
            return View.NONE;
        }
        Context context;
        try {
            context = contexts.resolve(dataset, request);
        } catch (VersionException e) {
            if (!names.isEmpty() || request.isExplicit()) {
                throw e;
            }
            // The query does not use a context. It reads the stored graphs with their own names.
            return View.NONE;
        }
        if (context.chosen().isEmpty() && context.missing().isEmpty() && !request.isExplicit()) {
            return View.NONE;
        }
        context.requireComplete(names);
        return view(dataset, request, context, more);
    }

    private static View view(String dataset, ContextRequest request, Context context, String more) {
        var link = "<" + StoreClient.path(dataset, "/context?commit=" + context.commit() + request.query()) + ">; rel=\"describedby\"";
        return new View(context.view(), context.commit(), link, more);
    }
}
