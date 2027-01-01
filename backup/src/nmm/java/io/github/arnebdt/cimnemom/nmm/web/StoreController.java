package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.change.ChangeSets;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges.MergeRequest;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges.Merged;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges.RevertRequest;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.context.Views;
import io.github.arnebdt.cimnemom.nmm.exchange.FileReading;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.nmm.validation.Validations;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Errors;
import io.github.arnebdt.cimnemom.web.Slots;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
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

/**
 * The interfaces of the store, for the clients of this service. Reads go to the store without a change. Each change of
 * data goes through {@link ModelChanges}.
 */
// [impl->dsn~one-address~1]
@RestController
class StoreController {

    private static final List<String> ANSWER_HEADERS = List.of(HttpHeaders.CONTENT_TYPE, HttpHeaders.CONTENT_LENGTH, HttpHeaders.ETAG,
            HttpHeaders.LOCATION, VersionHeaders.BRANCH, VersionHeaders.MESSAGE, VersionHeaders.RESULT, VersionHeaders.FROM, VersionHeaders.BASES);

    /** The number of models whose header keeps a later change after a revert. */
    private static final String KEPT_HEADERS = "Cimnemom-Kept-Headers";

    private static final Duration WAIT_FOR_SLOT = Duration.ofMinutes(1);

    private final Users users;
    private final StoreClient store;
    private final ModelChanges changes;
    private final ChangeSets sets;
    private final Validations validations;
    private final Views views;
    private final ImportBodies bodies;
    private final FileReading reading;
    private final Slots slots;

    StoreController(StoreClient store, ModelChanges changes, ChangeSets sets, Validations validations, Views views, NmmSettings settings, Users users,
                    ImportBodies bodies, FileReading reading) {
        this.sets = sets;
        this.users = users;
        this.store = store;
        this.changes = changes;
        this.validations = validations;
        this.views = views;
        this.bodies = bodies;
        this.reading = reading;
        this.slots = new Slots(settings.maxQueries(), WAIT_FOR_SLOT);
    }

    /** The headers for a request that the store does with the permissions of the user. */
    // [impl->dsn~permission-enforcement~1]
    private HttpHeaders userHeaders(HttpServletRequest request) {
        var headers = Requests.headers(request);
        StoreClient.limit(headers, users.forReading(Users.requested()));
        return headers;
    }

    /** The body as a stream. Most requests have a smaller limit already. */
    private InputStream stream(HttpServletRequest request) throws IOException {
        return bodies.stream(request);
    }

    private byte[] body(HttpServletRequest request) throws IOException {
        return stream(request).readAllBytes();
    }

    private static String path(HttpServletRequest request) {
        return request.getRequestURI() + (request.getQueryString() == null ? "" : "?" + request.getQueryString());
    }

    /** Only the datasets that the user has a permission for. */
    // [impl->dsn~dataset-permissions~2]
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
        inSlot(false, () -> forward(view.path(request), view.headers(userHeaders(request)), view.body(request, body), request, response));
    }

    /**
     * One user must not use all the slots of the store.
     *
     * @param isShort the store does no query for this request, thus it needs no slot
     */
    // [impl->dsn~concurrent-queries~3]
    private void inSlot(boolean isShort, Slots.Action action) throws IOException {
        if (isShort) {
            action.run();
            return;
        }
        var name = users.current().name();
        slots.run(name == null ? "" : name, action);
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
        var headers = Requests.headers(request);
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
        if (HttpMethod.POST.equals(method) || HttpMethod.PUT.equals(method)) {
            answer(store.stream(method, path, userHeaders(request), stream(request)), response);
        } else {
            answer(store.send(method, path, userHeaders(request), null), response);
        }
    }

    private void forward(String path, HttpHeaders headers, byte[] body, HttpServletRequest request, HttpServletResponse response) throws IOException {
        var method = HttpMethod.valueOf(request.getMethod());
        boolean hasBody = HttpMethod.POST.equals(method) || HttpMethod.PUT.equals(method);
        answer(store.send(method, path, headers, hasBody ? body : null), response);
    }

    private static void answer(StoreClient.Answer received, HttpServletResponse response) throws IOException {
        try (var answer = received) {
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
            inSlot(!request.getRequestURI().endsWith("/update"), () -> forward(path(request), request, response));
            return null;
        }
        for (var name : List.of("id", "beside", "reverts")) {
            if (ContextRequest.parameters(request.getQueryString()).containsKey(name)) {
                throw new VersionException(Code.INVALID, "Only the store supports the parameter " + name + ".");
            }
        }
        var isGraph = request.getRequestURI().endsWith("/data");
        var isPatch = request.getRequestURI().endsWith("/version/commits");
        var expected = request.getHeader(HttpHeaders.IF_MATCH);
        // With the expected commit, there is no second attempt. Then a large body does not need memory.
        // [impl->dsn~request-limits~4]
        boolean isStream = (isGraph || isPatch) && expected != null && !expected.strip().equals("*");
        var in = stream(request);
        if (isStream) {
            return change(dataset, request, null, () -> in);
        }
        try (var kept = reading.keep()) {
            // The filter already limits an update.
            var start = kept.read(in, bodies.largestInMemory(), isGraph || isPatch ? bodies.small() : Long.MAX_VALUE);
            // The filter permits no larger update. A larger graph or patch goes to the store as a stream, but only one time. If the imports use the memory,
            // this also applies to a smaller one, because it must not wait for them.
            boolean isComplete = kept.isComplete();
            var isSent = new AtomicBoolean();
            return change(dataset, request, start, () -> {
                if (isComplete) {
                    return new ByteArrayInputStream(start);
                }
                if (isSent.getAndSet(true)) {
                    throw new VersionException(Code.BUSY, "A different client changed the branch at the same time. The server does not keep this data for a second attempt, because "
                            + (start.length >= bodies.largestInMemory() ? "it is larger than " + bodies.largestInMemory() + " bytes (setting access.max-update-size)"
                            : "the imports use the memory (setting nmm.import-memory)") + ". Nothing changed. Send it again.");
                }
                return new SequenceInputStream(new ByteArrayInputStream(start), in);
            });
        }
    }

    /**
     * @param start the start of the body, or null. For an update, this is the complete body.
     * @param body  opens the body for each attempt
     */
    private ResponseEntity<Commit> change(String dataset, HttpServletRequest request, byte[] start, Supplier<InputStream> body) throws IOException {
        var isGraph = request.getRequestURI().endsWith("/data");
        var isPatch = request.getRequestURI().endsWith("/version/commits");
        var result = new AtomicReference<ResponseEntity<Commit>>();
        inSlot(isGraph || isPatch, () -> result.set(Requests.response(dataset, changes.change(dataset, HttpMethod.valueOf(request.getMethod()), request.getRequestURI(),
                request.getQueryString(), merged(request), userHeaders(request), body,
                () -> isPatch ? Views.View.NONE : isGraph ? views.ofGraphs(dataset, request, "graph") : views.ofQuery(dataset, request, start)))));
        return result.get();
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
        if (VersionHeaders.isTrial(request)) {
            throw new VersionException(Code.INVALID, "This service does not support the parameter trial for a merge.");
        }
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(sets.merge(dataset, body, userHeaders(request)));
    }

    /** Cancel the changes of one commit. With the parameter "trial", the answer contains only the changes as RDF Patch. */
    // [impl->dsn~managed-revert~1]
    @Needs({Right.EDIT, Right.CONFIGURE})
    @PostMapping("/{dataset}/version/revert")
    ResponseEntity<Commit> revert(@PathVariable String dataset, @RequestBody RevertRequest body, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        if (VersionHeaders.isTrial(request)) {
            var preview = changes.previewRevert(dataset, body, userHeaders(request));
            response.setHeader(HttpHeaders.ETAG, "\"" + preview.head() + "\"");
            response.setHeader(KEPT_HEADERS, String.valueOf(preview.keptHeaders()));
            response.setContentType(VersionHeaders.PATCH + ";charset=utf-8");
            preview.changes().write(response.getOutputStream());
            return null;
        }
        var reverted = changes.revert(dataset, body, userHeaders(request));
        var headers = new HttpHeaders();
        headers.set(KEPT_HEADERS, String.valueOf(reverted.keptHeaders()));
        return Requests.response(dataset, reverted.result(), headers);
    }

    /** The commit that the client merged itself. Only RDF Patch supports this, thus the body is not a form. */
    private static String merged(HttpServletRequest request) {
        return request.getRequestURI().endsWith("/version/commits") ? request.getParameter("merged") : null;
    }

    /** Validate data. Without the parameter "graph", the store validates all models and all headers of the context. */
    // [impl->dsn~shacl-interface~3]
    @Needs(Right.READ)
    @PostMapping("/{dataset}/shacl")
    void validate(@PathVariable String dataset, HttpServletRequest request, HttpServletResponse response) throws IOException {
        forwardInView(views.ofValidation(dataset, request), body(request), request, response);
    }
}
