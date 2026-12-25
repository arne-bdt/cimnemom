package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.ModelChanges.MergeRequest;
import io.github.arnebdt.cimnemom.nmm.ModelChanges.Merged;
import io.github.arnebdt.cimnemom.nmm.ModelChanges.Result;
import io.github.arnebdt.cimnemom.nmm.ModelChanges.RevertRequest;
import io.github.arnebdt.cimnemom.version.Commit;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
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

    private final Users users;
    private final StoreClient store;
    private final ModelChanges changes;
    private final ChangeSets sets;
    private final Validations validations;
    private final Views views;
    private final JsonMapper json;
    private final long maxBytes;

    StoreController(StoreClient store, ModelChanges changes, ChangeSets sets, Validations validations, Views views, JsonMapper json, NmmSettings settings, Users users) {
        this.sets = sets;
        this.users = users;
        this.store = store;
        this.changes = changes;
        this.validations = validations;
        this.views = views;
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

    /** The headers for a request that the store does with the permissions of the user. */
    // [impl->dsn~permission-enforcement~1]
    private HttpHeaders userHeaders(HttpServletRequest request) {
        var headers = headers(request);
        StoreClient.limit(headers, users.forReading(Users.requested()));
        return headers;
    }

    private byte[] body(HttpServletRequest request) throws IOException {
        return new LimitedInputStream(request.getInputStream(), maxBytes).readAllBytes();
    }

    private static String path(HttpServletRequest request) {
        return request.getRequestURI() + (request.getQueryString() == null ? "" : "?" + request.getQueryString());
    }

    /** Only the datasets that the user has a permission for. */
    // [impl->dsn~dataset-permissions~1]
    @Needs(Right.READ)
    @GetMapping("/datasets")
    List<String> datasets() {
        try (var answer = store.send(HttpMethod.GET, "/datasets", new HttpHeaders(), null)) {
            return Stream.of(answer.json(String[].class)).filter(users::canSee).toList();
        }
    }

    /** Send the request to the store, and its answer to the client. */
    @Needs(Right.READ)
    @RequestMapping(path = "/{dataset}/{function}/**", method = {RequestMethod.GET, RequestMethod.HEAD})
    void read(HttpServletRequest request, HttpServletResponse response) throws IOException {
        forward(path(request), request, response);
    }

    /** A query uses the names of a context, for example cgmes:model:EQ. */
    // [impl->dsn~context-queries~1]
    @Needs(Right.READ)
    @RequestMapping(path = "/{dataset}/sparql", method = {RequestMethod.GET, RequestMethod.HEAD, RequestMethod.POST})
    void query(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response) throws IOException {
        var body = body(request);
        forwardInView(views.ofQuery(dataset, request, body), body, request, response);
    }

    /** Without the parameter "graph", the answer contains the stored graphs, and not the names of a context. */
    @Needs(Right.READ)
    @RequestMapping(path = "/{dataset}/data", method = {RequestMethod.GET, RequestMethod.HEAD})
    void readGraph(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response) throws IOException {
        forwardInView(views.ofGraphs(dataset, request, "graph"), new byte[0], request, response);
    }

    private void forwardInView(Views.View view, byte[] body, HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (view.link() != null) {
            response.setHeader(HttpHeaders.LINK, view.link());
        }
        forward(view.path(request), view.headers(userHeaders(request)), view.body(request, body), request, response);
    }

    @Needs(Right.APPROVE)
    @PostMapping("/{dataset}/version/tags")
    void createTag(HttpServletRequest request, HttpServletResponse response) throws IOException {
        forward(path(request), request, response);
    }

    /** Make a branch. An edit starts with a temporary branch, and this needs no validation. */
    @Needs({Right.EDIT, Right.CONFIGURE})
    @PostMapping("/{dataset}/version/branches")
    ResponseEntity<StoreClient.Ref> createBranch(@PathVariable String dataset, HttpServletRequest request) throws IOException {
        var headers = headers(request);
        var author = Version.of(request).info().author();
        var body = changes.prepareBranch(dataset, body(request), author);
        try (var answer = store.send(HttpMethod.POST, path(request), headers, body)) {
            var ref = answer.json(StoreClient.Ref.class);
            validations.branched(dataset, ref.name(), ref.commit(), author);
            return ResponseEntity.created(URI.create(answer.header(HttpHeaders.LOCATION))).contentType(MediaType.APPLICATION_JSON).body(ref);
        }
    }

    private void forward(String path, HttpServletRequest request, HttpServletResponse response) throws IOException {
        var method = HttpMethod.valueOf(request.getMethod());
        forward(path, userHeaders(request), HttpMethod.POST.equals(method) || HttpMethod.PUT.equals(method) ? body(request) : null, request, response);
    }

    private void forward(String path, HttpHeaders headers, byte[] body, HttpServletRequest request, HttpServletResponse response) throws IOException {
        var method = HttpMethod.valueOf(request.getMethod());
        boolean hasBody = HttpMethod.POST.equals(method) || HttpMethod.PUT.equals(method);
        try (var answer = store.send(method, path, headers, hasBody ? body : null)) {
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

    /** All requests that change data. */
    @Needs({Right.EDIT, Right.CONFIGURE})
    @RequestMapping(path = {"/{dataset}/update", "/{dataset}/version/commits"}, method = RequestMethod.POST)
    ResponseEntity<Commit> change(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        if (VersionHeaders.isTrial(request)) {
            forward(path(request), request, response);
            return null;
        }
        for (var name : List.of("id", "beside")) {
            if (ContextRequest.parameters(request.getQueryString()).containsKey(name)) {
                throw new VersionException(Code.INVALID, "Only the store supports the parameter " + name + ". This service selects the identifiers of the commits.");
            }
        }
        var body = body(request);
        var isGraph = request.getRequestURI().endsWith("/data");
        var isPatch = request.getRequestURI().endsWith("/version/commits");
        return response(dataset, changes.change(dataset, HttpMethod.valueOf(request.getMethod()), request.getRequestURI(), request.getQueryString(),
                merged(request), userHeaders(request), body,
                () -> isPatch ? Views.View.NONE : isGraph ? views.ofGraphs(dataset, request, "graph") : views.ofQuery(dataset, request, body)));
    }

    @Needs({Right.EDIT, Right.CONFIGURE})
    @RequestMapping(path = "/{dataset}/data", method = {RequestMethod.PUT, RequestMethod.POST, RequestMethod.DELETE})
    ResponseEntity<Commit> changeGraph(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        return change(dataset, request, response);
    }

    @Needs(value = {Right.EDIT, Right.CONFIGURE}, action = "merge")
    @PostMapping("/{dataset}/version/merge")
    ResponseEntity<Merged> merge(@PathVariable String dataset, @RequestBody MergeRequest body, HttpServletRequest request) {
        rejectTrial(request);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(sets.merge(dataset, body, userHeaders(request), json::writeValueAsBytes));
    }

    @Needs({Right.EDIT, Right.CONFIGURE})
    @PostMapping("/{dataset}/version/revert")
    ResponseEntity<Commit> revert(@PathVariable String dataset, @RequestBody RevertRequest body, HttpServletRequest request) {
        rejectTrial(request);
        return response(dataset, changes.revert(dataset, body, userHeaders(request), json::writeValueAsBytes));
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

    /** Validate data. Without the parameter "graph", the store validates all models and all headers of the context. */
    // [impl->dsn~shacl-interface~3]
    @Needs(Right.READ)
    @PostMapping("/{dataset}/shacl")
    void validate(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response) throws IOException {
        forwardInView(views.ofValidation(dataset, request), body(request), request, response);
    }
}
