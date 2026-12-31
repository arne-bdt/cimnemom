package io.github.arnebdt.cimnemom.store.web;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.store.VersionStore;
import io.github.arnebdt.cimnemom.store.query.View;
import io.github.arnebdt.cimnemom.store.VersionStore.MergeTrial;
import io.github.arnebdt.cimnemom.store.VersionStore.Trial;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.web.Access;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import io.github.arnebdt.cimnemom.web.ViewHeader;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

/** The data about the version in a request: the selector, the author, the message and the precondition. */
// [impl->dsn~version-parameters~2]
record Version(String dataset, Selector selector, UUID expected, Commit.Info info) {

    /** The maximum number of characters for the names of the kept graphs. */
    private static final int MAX_KEPT = 4000;
    private static final JsonMapper JSON = JsonMapper.shared();

    static Version of(String dataset, HttpServletRequest request) {
        var selector = Selector.parse(request.getParameter("branch"), request.getParameter("commit"),
                request.getParameter("tag"), request.getParameter("asOf"));
        var info = new Commit.Info(VersionHeaders.decode(request.getHeader(VersionHeaders.AUTHOR)),
                VersionHeaders.decode(request.getHeader(VersionHeaders.MESSAGE)));
        return new Version(dataset, selector, expected(request.getHeader(HttpHeaders.IF_MATCH)), info);
    }

    /** The operation of the client, or null. */
    // [impl->dsn~named-operations~1]
    static Operation operation(HttpServletRequest request) {
        var operation = Operation.parse(request.getHeader(VersionHeaders.OPERATION));
        if (operation != null && VersionHeaders.isTrial(request)) {
            throw new VersionException(Code.INVALID, "A trial makes no commit. Thus it cannot have an operation.");
        }
        return operation;
    }

    /** What the user of the service in front of the store can do. */
    // [impl->dsn~graph-permissions~1]
    static Access access(HttpServletRequest request) {
        return Access.decode(request.getHeader(Access.HEADER));
    }

    /** Tell if the client is a service that can use references to the graphs of the merged commit. */
    // [impl->dsn~graph-references~2]
    static boolean hasReferences(HttpServletRequest request) {
        return request.getHeader(VersionHeaders.REFERENCES) != null;
    }

    /** Tell if this client also knows references to the changes of existing graphs. A client of an earlier version does not. */
    // [impl->dsn~replaced-graphs~1]
    static boolean hasReplacements(HttpServletRequest request) {
        return VersionHeaders.ALL_REFERENCES.equals(request.getHeader(VersionHeaders.REFERENCES));
    }

    static View view(HttpServletRequest request, VersionStore store) {
        return View.of(request.getHeader(ViewHeader.NAME), access(request), store::state);
    }

    /** Make sure that the user is permitted to make the changes. */
    static Function<DatasetState, Changes> checked(HttpServletRequest request, Function<DatasetState, Changes> edit) {
        var access = access(request);
        return access.isAll() ? edit : state -> {
            var changes = edit.apply(state);
            access.check(state, changes);
            return changes;
        };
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

    // [impl->dsn~trial~2]
    /** The response for a trial: the changes, and all data that the client needs for the commit. */
    static void write(HttpServletResponse response, String branch, Commit.Info info, Trial trial) throws IOException {
        write(response, branch, info, trial.head(), trial.changes());
    }

    static void write(HttpServletResponse response, String branch, Commit.Info info, MergeTrial trial) throws IOException {
        response.setHeader(VersionHeaders.RESULT, trial.result().name());
        response.setHeader(VersionHeaders.FROM, trial.from().id().toString());
        var kept = trial.kept().stream().map(name -> VersionHeaders.encode(name.toString())).collect(Collectors.joining(","));
        // The header of a response has a maximum size. Without this header, the client examines all graphs.
        if (kept.length() <= MAX_KEPT) {
            response.setHeader(VersionHeaders.KEPT, kept);
        }
        response.setHeader(VersionHeaders.BASES, trial.bases().stream().map(UUID::toString).collect(Collectors.joining(",")));
        write(response, branch, info, trial.head(), trial.changes());
    }

    private static void write(HttpServletResponse response, String branch, Commit.Info info, Commit head, Changes changes)
            throws IOException {
        response.setHeader(VersionHeaders.BRANCH, branch);
        response.setHeader(VersionHeaders.MESSAGE, VersionHeaders.encode(info.message()));
        Blobs.writeChanges(changes, Responses.start(response, MediaType.parseMediaType(VersionHeaders.CHANGES), head));
    }

    /** Make the commit, or only calculate it if the client requests a trial. */
    void change(VersionStore store, String defaultMessage, Function<DatasetState, Changes> edit,
                HttpServletRequest request, HttpServletResponse response) throws IOException {
        var values = request.getParameterValues(VersionHeaders.TRIAL);
        if (values != null && values.length > 1 || values != null && !VersionHeaders.hasTrial(request)) {
            throw new VersionException(Code.INVALID, "The parameter trial must be in the address, and not in the form.");
        }
        if (VersionHeaders.isTrial(request)) {
            var access = access(request);
            write(response, branch(), info(defaultMessage), store.attempt(branch(), expected, state -> {
                var changes = edit.apply(state);
                // The answer contains the statements. Thus it must not contain a graph that the user cannot read.
                access.requireRead(changes);
                return changes;
            }));
        } else {
            send(request, response, store, store.commit(branch(), expected, info(defaultMessage), checked(request, edit)));
        }
    }

    /** Send the new commit, or no content if the change had no effect. */
    void send(HttpServletRequest request, HttpServletResponse response, VersionStore store, Optional<Commit> commit) throws IOException {
        send(request, response, store, commit, HttpServletResponse.SC_CREATED);
    }

    void send(HttpServletRequest request, HttpServletResponse response, VersionStore store, Optional<Commit> commit, int status) throws IOException {
        response.setHeader(HttpHeaders.ETAG, etag(commit.orElseGet(() -> store.resolve(selector))));
        if (commit.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);
            return;
        }
        response.setStatus(status);
        response.setHeader(HttpHeaders.LOCATION, uri(dataset, commit.get()) + (status == HttpServletResponse.SC_ACCEPTED ? "/saving" : ""));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getOutputStream().write(JSON.writeValueAsBytes(access(request).visible(commit.get())));
    }
}
