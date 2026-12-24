package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.ModelChanges.MergeRequest;
import io.github.arnebdt.cimnemom.nmm.ModelChanges.Merged;
import io.github.arnebdt.cimnemom.nmm.ModelChanges.Result;
import io.github.arnebdt.cimnemom.nmm.ModelChanges.RevertRequest;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Errors;
import io.github.arnebdt.cimnemom.web.LimitedInputStream;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/**
 * The interfaces of the store, for the clients of this service. Reads go to the store without a change. Each change of
 * data goes through {@link ModelChanges}.
 */
// [impl->dsn~one-address~1]
@RestController
class StoreController {

    private static final List<String> REQUEST_HEADERS = List.of(HttpHeaders.ACCEPT, HttpHeaders.CONTENT_TYPE, HttpHeaders.IF_MATCH,
            VersionHeaders.AUTHOR, VersionHeaders.MESSAGE);
    private static final List<String> ANSWER_HEADERS = List.of(HttpHeaders.CONTENT_TYPE, HttpHeaders.CONTENT_LENGTH, HttpHeaders.ETAG,
            HttpHeaders.LOCATION, VersionHeaders.BRANCH, VersionHeaders.MESSAGE, VersionHeaders.RESULT, VersionHeaders.FROM, VersionHeaders.BASES);

    private final StoreClient store;
    private final ModelChanges changes;
    private final CimXml cimXml;
    private final JsonMapper json;
    private final long maxBytes;

    StoreController(StoreClient store, ModelChanges changes, CimXml cimXml, JsonMapper json, NmmSettings settings) {
        this.store = store;
        this.changes = changes;
        this.cimXml = cimXml;
        this.json = json;
        this.maxBytes = settings.maxImportSize().toBytes();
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
        if (headers.getContentType() == null && request.getRequestURI().endsWith("/data")) {
            // The store uses the same type. The HTTP client would select a different type.
            headers.set(HttpHeaders.CONTENT_TYPE, "text/turtle");
        }
        return headers;
    }

    private byte[] body(HttpServletRequest request) throws IOException {
        return new LimitedInputStream(request.getInputStream(), maxBytes).readAllBytes();
    }

    private static String path(HttpServletRequest request) {
        return request.getRequestURI() + (request.getQueryString() == null ? "" : "?" + request.getQueryString());
    }

    /** Send the request to the store, and its answer to the client. */
    @RequestMapping(path = {"/datasets", "/{dataset}/**"}, method = {RequestMethod.GET, RequestMethod.HEAD})
    void read(HttpServletRequest request, HttpServletResponse response) throws IOException {
        forward(path(request), request, response);
    }

    @PostMapping({"/{dataset}/sparql", "/{dataset}/version/branches", "/{dataset}/version/tags"})
    void post(HttpServletRequest request, HttpServletResponse response) throws IOException {
        forward(path(request), request, response);
    }

    @DeleteMapping("/{dataset}/version/branches/{name}")
    void deleteBranch(HttpServletRequest request, HttpServletResponse response) throws IOException {
        forward(path(request), request, response);
    }

    private void forward(String path, HttpServletRequest request, HttpServletResponse response) throws IOException {
        var method = HttpMethod.valueOf(request.getMethod());
        boolean hasBody = HttpMethod.POST.equals(method) || HttpMethod.PUT.equals(method);
        try (var answer = store.send(method, path, headers(request), hasBody ? body(request) : null)) {
            response.setStatus(answer.status());
            for (var name : ANSWER_HEADERS) {
                var value = answer.header(name);
                if (value != null) {
                    response.setHeader(name, value);
                }
            }
            try {
                answer.body().transferTo(response.getOutputStream());
            } catch (IOException e) {
                // The client has a part of the answer. Break the connection.
                throw new Errors.IncompleteResponseException(e);
            }
        }
    }

    /** Make a dataset that contains the vocabularies of the profiles. */
    @PutMapping("/datasets/{name}")
    ResponseEntity<Void> create(@PathVariable String name, HttpServletRequest request) {
        store.send(HttpMethod.PUT, path(request), headers(request), new byte[0]).close();
        writeSchemas(name, new Commit.Info("cimnemom", "Load the vocabularies of the profiles"));
        return ResponseEntity.created(URI.create("/" + StoreClient.encode(name) + "/version/refs")).build();
    }

    /** Write the vocabularies of the profiles again, for example after the operator changed the profiles. */
    // [impl->dsn~schema-graphs~1]
    @PostMapping("/{dataset}/schemas")
    ResponseEntity<Commit> schemas(@PathVariable String dataset, HttpServletRequest request) {
        return response(dataset, writeSchemas(dataset, new Commit.Info(
                VersionHeaders.decode(request.getHeader(VersionHeaders.AUTHOR)), "Load the vocabularies of the profiles")));
    }

    private Result writeSchemas(String dataset, Commit.Info info) {
        return ModelChanges.repeat(dataset, new HttpHeaders(), () -> {
            var state = new RemoteState(store, dataset, store.head(dataset, Selector.MAIN));
            var schemas = cimXml.schemas(state);
            return schemas.isEmpty() ? new Result(state.commit(), null)
                    : changes.commit(dataset, Selector.MAIN, state.commit(), info, schemas, "");
        });
    }

    /** All requests that change data. */
    @RequestMapping(path = {"/{dataset}/update", "/{dataset}/version/commits"}, method = RequestMethod.POST)
    ResponseEntity<Commit> change(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        if (VersionHeaders.isTrial(request)) {
            forward(path(request), request, response);
            return null;
        }
        return response(dataset, changes.change(dataset, HttpMethod.valueOf(request.getMethod()), request.getRequestURI(),
                request.getQueryString(), merged(request), headers(request), body(request)));
    }

    @RequestMapping(path = "/{dataset}/data", method = {RequestMethod.PUT, RequestMethod.POST, RequestMethod.DELETE})
    ResponseEntity<Commit> changeGraph(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        return change(dataset, request, response);
    }

    @PostMapping("/{dataset}/version/merge")
    ResponseEntity<Merged> merge(@PathVariable String dataset, @RequestBody MergeRequest body, HttpServletRequest request) {
        rejectTrial(request);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(changes.merge(dataset, body, headers(request), json::writeValueAsBytes));
    }

    @PostMapping("/{dataset}/version/revert")
    ResponseEntity<Commit> revert(@PathVariable String dataset, @RequestBody RevertRequest body, HttpServletRequest request) {
        rejectTrial(request);
        return response(dataset, changes.revert(dataset, body, headers(request), json::writeValueAsBytes));
    }

    /** The commit that the client merged itself. Only RDF Patch supports this, thus the body is not a form. */
    private static String merged(HttpServletRequest request) {
        return request.getRequestURI().endsWith("/version/commits") ? request.getParameter("merged") : null;
    }

    private static void rejectTrial(HttpServletRequest request) {
        if (VersionHeaders.isTrial(request)) {
            throw new VersionException(Code.INVALID, "This service does not support the parameter trial for a merge or a revert.");
        }
    }

    static ResponseEntity<Commit> response(String dataset, Result result) {
        var etag = "\"" + result.branch() + "\"";
        return result.commit() == null ? ResponseEntity.noContent().eTag(etag).build()
                : ResponseEntity.created(URI.create(StoreClient.path(dataset, "/version/commits/" + result.commit().id())))
                        .eTag(etag).contentType(MediaType.APPLICATION_JSON).body(result.commit());
    }

    /** Validate data. Without the parameter "graph", the store validates all models and their headers. */
    // [impl->dsn~shacl-interface~2]
    @PostMapping("/{dataset}/shacl")
    void validate(@PathVariable String dataset, @RequestParam(name = "graph", required = false) List<String> graphs,
                  HttpServletRequest request, HttpServletResponse response) throws IOException {
        var path = path(request);
        if (graphs == null) {
            var selector = Selector.parse(request.getParameter("branch"), request.getParameter("commit"),
                    request.getParameter("tag"), request.getParameter("asOf"));
            var commit = store.resolve(dataset, selector);
            var models = models(store.graphs(dataset, commit).keySet().stream());
            path += (request.getQueryString() == null ? "?" : "&") + StoreClient.graphParameters(models).replaceFirst("^&", "");
        }
        forward(path, request, response);
    }

    static List<Node> models(Stream<Node> graphs) {
        return graphs.filter(graph -> Part.of(graph).isPresent()).toList();
    }
}
