package io.github.arnebdt.cimnemom.store.web;

import io.github.arnebdt.cimnemom.web.Formats;
import io.github.arnebdt.cimnemom.store.Datasets;
import io.github.arnebdt.cimnemom.store.StoreSettings;
import io.github.arnebdt.cimnemom.store.query.Parameters;
import io.github.arnebdt.cimnemom.store.query.SparqlQuery;
import io.github.arnebdt.cimnemom.store.query.SparqlUpdate;
import io.github.arnebdt.cimnemom.store.query.View;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The SPARQL 1.1 protocol with a parameter for the version. */
// [impl->dsn~sparql-interface~1]
@RestController
class SparqlController {

    private static final String QUERY = "application/sparql-query";
    private static final String UPDATE = "application/sparql-update";
    private static final String FORM = "application/x-www-form-urlencoded";

    private final Datasets datasets;
    private final StoreSettings settings;

    SparqlController(Datasets datasets, StoreSettings settings) {
        this.datasets = datasets;
        this.settings = settings;
    }

    @GetMapping("/{dataset}/sparql")
    void get(@PathVariable String dataset, @RequestParam String query, HttpServletRequest request,
             HttpServletResponse response) throws IOException, HttpMediaTypeNotAcceptableException {
        execute(dataset, query, request, response);
    }

    @PostMapping(path = "/{dataset}/sparql", consumes = FORM)
    void postForm(@PathVariable String dataset, @RequestParam String query, HttpServletRequest request,
                  HttpServletResponse response) throws IOException, HttpMediaTypeNotAcceptableException {
        execute(dataset, query, request, response);
    }

    @PostMapping(path = "/{dataset}/sparql", consumes = QUERY)
    void postQuery(@PathVariable String dataset, @RequestBody byte[] query, HttpServletRequest request,
                   HttpServletResponse response) throws IOException, HttpMediaTypeNotAcceptableException {
        execute(dataset, utf8(query), request, response);
    }

    private void execute(String dataset, String text, HttpServletRequest request, HttpServletResponse response)
            throws IOException, HttpMediaTypeNotAcceptableException {
        var store = datasets.get(dataset);
        var commit = store.resolve(Version.of(dataset, request).selector());
        var query = new SparqlQuery(text, request.getRequestURL().toString(), graphs(request, "default-graph-uri"), graphs(request, "named-graph-uri"),
                Parameters.of(request.getParameterMap()));
        var format = Formats.accept(request.getHeader(HttpHeaders.ACCEPT), query.formats());
        var out = Responses.start(response, Formats.mediaType(format), commit);
        query.execute(Version.view(request, store).dataset(store.state(commit.id())), format, settings.queryTimeout(), out);
    }

    @PostMapping(path = "/{dataset}/update", consumes = FORM)
    void updateForm(@PathVariable String dataset, @RequestParam String update, HttpServletRequest request,
                    HttpServletResponse response) throws IOException {
        update(dataset, update, request, response);
    }

    @PostMapping(path = "/{dataset}/update", consumes = UPDATE)
    void updateBody(@PathVariable String dataset, @RequestBody byte[] update, HttpServletRequest request,
                    HttpServletResponse response) throws IOException {
        update(dataset, utf8(update), request, response);
    }

    private void update(String dataset, String text, HttpServletRequest request, HttpServletResponse response) throws IOException {
        var store = datasets.get(dataset);
        var version = Version.of(dataset, request);
        var update = new SparqlUpdate(text, request.getRequestURL().toString(), graphs(request, "using-graph-uri"), graphs(request, "using-named-graph-uri"),
                Parameters.of(request.getParameterMap()));
        var view = Version.view(request, store);
        version.change(store, "SPARQL update", state -> update.changes(state, view, settings.queryTimeout()), request, response);
    }

    private static List<String> graphs(HttpServletRequest request, String parameter) {
        var values = request.getParameterValues(parameter);
        return values == null ? List.of() : List.of(values);
    }

    /** SPARQL always uses UTF-8. */
    private static String utf8(byte[] text) {
        var string = new String(text, StandardCharsets.UTF_8);
        if (string.isBlank()) {
            throw new VersionException(Code.INVALID, "The request has no body.");
        }
        return string;
    }
}
