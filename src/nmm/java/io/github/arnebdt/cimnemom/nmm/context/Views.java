package io.github.arnebdt.cimnemom.nmm.context;

import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.RecentTexts;
import io.github.arnebdt.cimnemom.web.Terms;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import io.github.arnebdt.cimnemom.web.ViewHeader;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.query.QueryException;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.update.UpdateFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

/** Finds the context for the requests that the store answers. */
// [impl->dsn~context-queries~1]
@Component
public class Views {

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
    public record View(String header, UUID commit, String link, String more) {
        public static final View NONE = new View(null, null, null, "");

        public HttpHeaders headers(HttpHeaders headers) {
            if (header != null) {
                headers.set(ViewHeader.NAME, header);
            }
            return headers;
        }

        /** The context is correct only for its commit. If a different client is faster, the store returns an error. */
        public HttpHeaders headersForChange(HttpHeaders headers) {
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

        private static String withoutVersion(String parameters) {
            var result = parameters;
            for (var name : List.of("branch", "commit", "tag", "asOf")) {
                result = VersionHeaders.without(result, name);
            }
            return result;
        }

        /** The body for the store. A form can also contain the parameters that the address replaces. */
        public byte[] body(HttpServletRequest request, byte[] body) {
            return header == null || !isForm(request, body) ? body
                    : withoutVersion(new String(body, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
        }

        /** The address for the store. A branch can move, thus the address contains the commit. */
        public String path(HttpServletRequest request) {
            var query = request.getQueryString();
            if (header == null) {
                return request.getRequestURI() + (query == null ? "" : "?" + query);
            }
            query = withoutVersion(query);
            return request.getRequestURI() + "?commit=" + commit + (query.isEmpty() ? "" : "&" + query) + more;
        }
    }

    /**
     * The graphs in the text of a query.
     *
     * @param names       the names that start with cgmes:
     * @param hasVariable true if the query can find more graphs
     */
    // [impl->dsn~query-cache~1]
    private record Graphs(List<String> names, boolean hasVariable) {
        static Graphs of(String sparql, boolean isUpdate) {
            var normal = normal(sparql, isUpdate);
            return new Graphs(IRI.matcher(normal).results().map(match -> match.group(1)).distinct().toList(), ANY_GRAPH.matcher(normal).find());
        }
    }

    private final RecentTexts<Graphs> recent;
    private final Contexts contexts;
    private final Users users;

    public Views(Contexts contexts, Users users, NmmSettings settings) {
        this.recent = new RecentTexts<>(settings.cache().queryTexts().toBytes());
        this.contexts = contexts;
        this.users = users;
    }

    /** A request that names data without permission gets an error. An empty result could look like a fact. */
    // [impl->dsn~permission-enforcement~1]
    private void requireRead(String dataset, Collection<String> names) {
        var access = users.forReading(dataset);
        for (var name : names) {
            boolean isHidden = Part.isContextName(name) ? !name.equals(Part.CONTEXT.getURI()) && !access.canReadSome(name)
                    : name.startsWith("cgmes:") && Part.of(NodeFactory.createURI(name)).isPresent() && !access.canRead(name);
            if (isHidden) {
                throw Access.denied(NodeFactory.createURI(name));
            }
        }
    }

    private static boolean isForm(HttpServletRequest request, byte[] body) {
        return body.length > 0 && request.getContentType() != null
                && MediaType.APPLICATION_FORM_URLENCODED.equalsTypeAndSubtype(MediaType.parseMediaType(request.getContentType()));
    }

    /** The context for a query or an update. The form can contain the parameters also. */
    public View ofQuery(String dataset, HttpServletRequest request, byte[] body) {
        boolean isForm = isForm(request, body);
        var text = new String(body, StandardCharsets.UTF_8);
        var parameters = ContextRequest.parameters(request.getQueryString(), isForm ? text : null);
        boolean isUpdate = request.getRequestURI().endsWith("/update");
        var sparql = parameters.containsKey("query") ? parameters.get("query").getFirst()
                : parameters.containsKey("update") ? parameters.get("update").getFirst() : isForm ? "" : text;
        var graphs = recent.get((isUpdate ? "update " : "query ") + sparql, key -> Graphs.of(sparql, isUpdate));
        var names = new LinkedHashSet<>(graphs.names());
        for (var name : List.of("default-graph-uri", "named-graph-uri", "using-graph-uri", "using-named-graph-uri")) {
            names.addAll(parameters.getOrDefault(name, List.of()));
        }
        // A value for a variable can also be the name of a graph.
        parameters.forEach((name, values) -> {
            if (name.startsWith("$")) {
                // The store reports a value that is not correct.
                values.stream().flatMap(value -> Terms.parse(value).stream()).filter(node -> node.isURI() && node.getURI().startsWith("cgmes:"))
                        .forEach(node -> names.add(node.getURI()));
            }
        });
        requireRead(dataset, names);
        names.removeIf(name -> !Part.isContextName(name));
        if (!isUpdate && parameters.containsKey("view")) {
            return files(dataset, parameters);
        }
        return of(dataset, parameters, names, graphs.hasVariable(), "");
    }

    /** Each model is one named graph, and the default graph is the union of all models. A client can select other graphs. */
    // [impl->dsn~file-view~1]
    private View files(String dataset, Map<String, List<String>> parameters) {
        if (!parameters.get("view").equals(List.of("files"))) {
            throw new VersionException(Code.INVALID, "The parameter view has only the value files.");
        }
        var request = ContextRequest.of(parameters);
        var context = contexts.resolve(dataset, request);
        boolean isSelected = parameters.containsKey("default-graph-uri") || parameters.containsKey("named-graph-uri");
        var more = isSelected ? "" : context.files().stream().map(Object::toString).map(StoreClient::encode)
                .map(name -> "&default-graph-uri=" + name + "&named-graph-uri=" + name).collect(Collectors.joining());
        return view(dataset, request, context, context.fileView(), more);
    }

    /** Write a query without comments and prefixes. Then a simple search finds all names of graphs. */
    private static String normal(String sparql, boolean isUpdate) {
        try {
            // Without the prefixes, the text contains the complete IRIs.
            if (isUpdate) {
                var update = UpdateFactory.create(sparql);
                update.getPrefixMapping().clearNsPrefixMap();
                return update.toString();
            } else {
                var query = QueryFactory.create(sparql);
                query.getPrefixMapping().clearNsPrefixMap();
                return query.serialize();
            }
        } catch (QueryException e) {
            // The store reports the error.
            return sparql;
        }
    }

    /** The context for the graphs in a parameter. */
    public View ofGraphs(String dataset, HttpServletRequest request, String parameter) {
        var parameters = ContextRequest.parameters(request.getQueryString());
        var names = new LinkedHashSet<>(parameters.getOrDefault(parameter, List.of()));
        requireRead(dataset, names);
        names.removeIf(name -> !Part.isContextName(name));
        return names.isEmpty() ? View.NONE : of(dataset, parameters, names, false, "");
    }

    public View ofValidation(String dataset, HttpServletRequest request) {
        var parameters = ContextRequest.parameters(request.getQueryString());
        if (parameters.containsKey("graph")) {
            return ofGraphs(dataset, request, "graph");
        }
        var context = contexts.resolve(dataset, ContextRequest.of(parameters));
        var names = context.names();
        context.requireComplete(names.stream().map(Object::toString).toList());
        return view(dataset, ContextRequest.of(parameters), context, context.view(), StoreClient.graphParameters(names));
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
        return view(dataset, request, context, context.view(), more);
    }

    private static View view(String dataset, ContextRequest request, Context context, String header, String more) {
        var link = "<" + StoreClient.path(dataset, "/context?commit=" + context.commit() + request.query()) + ">; rel=\"describedby\"";
        return new View(header, context.commit(), link, more);
    }
}
