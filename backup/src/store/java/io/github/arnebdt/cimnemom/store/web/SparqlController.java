package io.github.arnebdt.cimnemom.store.web;

import io.github.arnebdt.cimnemom.store.query.QueryWatch;
import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.Formats;
import io.github.arnebdt.cimnemom.web.Slots;
import io.github.arnebdt.cimnemom.web.ViewHeader;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.github.arnebdt.cimnemom.store.Datasets;
import io.github.arnebdt.cimnemom.store.StoreSettings;
import io.github.arnebdt.cimnemom.store.VersionStore;
import io.github.arnebdt.cimnemom.store.query.Parameters;
import io.github.arnebdt.cimnemom.store.query.SharedResults;
import io.github.arnebdt.cimnemom.store.query.SparqlQuery;
import io.github.arnebdt.cimnemom.store.query.SparqlUpdate;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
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
    /** The owner of all slots. */
    static final String ALL = "all";
    private static final String FORM = "application/x-www-form-urlencoded";

    private final Datasets datasets;
    private final StoreSettings settings;
    private final SharedResults results;
    private final Slots slots;
    private final QueryWatch watch;

    /**
     * All parts of a request that have an effect on its result. The view and the permissions are a part of it. Thus a user
     * never gets the result of a user with different permissions.
     */
    // [impl->dsn~shared-results~1]
    private record Identity(VersionStore store, UUID commit, String view, String access, String text, String base, List<String> defaultGraphs,
                            List<String> namedGraphs, Parameters parameters, String accept) {
    }

    SparqlController(Datasets datasets, StoreSettings settings, Slots slots, QueryWatch watch, MeterRegistry measurements) {
        this.watch = watch;
        this.slots = slots;
        results = new SharedResults(Counter.builder("cimnemom.queries.shared")
                .description("Queries that got the result of an identical query").register(measurements)::increment);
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
        var identity = new Identity(store, commit.id(), request.getHeader(ViewHeader.NAME), request.getHeader(Access.HEADER), text,
                request.getRequestURL().toString(), graphs(request, "default-graph-uri"), graphs(request, "named-graph-uri"),
                Parameters.of(request.getParameterMap()), request.getHeader(HttpHeaders.ACCEPT));
        var query = new SparqlQuery(text, identity.base(), identity.defaultGraphs(), identity.namedGraphs(), identity.parameters());
        var format = Formats.accept(request.getHeader(HttpHeaders.ACCEPT), query.formats());
        var view = Version.view(request, store);
        var out = Responses.start(response, Formats.mediaType(format), commit);
        results.write(query.isRepeatable() ? identity : null, settings.queryTimeout(), out,
                // A request that waits for an identical one needs no slot.
                to -> {
                    // The state can come from the database. A query that waits for it also needs no slot.
                    var state = store.state(commit.id());
                    slots.run(ALL, () -> {
                        var data = view.dataset(state);
                        watch.run(settings.queryTimeout(), () -> {
                            query.execute(data, format, settings.queryTimeout(), to);
                            return null;
                        });
                    });
                });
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
        // An update can wait for a different change of its dataset. It gets its slot after this wait, thus it does not stop the queries of other datasets.
        // [impl->dsn~concurrent-queries~3]
        version.change(store, "SPARQL update", state -> {
            try (var _ = slots.enter(ALL)) {
                return watch.run(settings.queryTimeout(), () -> update.changes(state, view, settings.queryTimeout()));
            }
        }, request, response);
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
