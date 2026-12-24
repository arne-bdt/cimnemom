package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.StoreClient.Answer;
import io.github.arnebdt.cimnemom.nmm.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;

/**
 * Changes the data of a dataset and keeps the headers of its models correct.
 *
 * <p>The store calculates the changes, but makes no commit. This class adds the new headers. Then the store makes one
 * commit with all changes.
 */
// [impl->dsn~managed-change~1]
@Component
class ModelChanges {

    private static final int MAX_ATTEMPTS = 10;

    /**
     * The result of a change.
     *
     * @param branch the newest commit of the branch after the change
     * @param commit the new commit, or null if there is none
     */
    record Result(UUID branch, Commit commit) {
    }

    /** The result of a merge, in the same form as in the store. */
    record Merged(String result, Commit commit) {
    }

    record MergeRequest(String into, String from, List<String> ours) {
    }

    record RevertRequest(String branch, UUID commit, List<String> ours) {
    }

    private final StoreClient store;

    ModelChanges(StoreClient store) {
        this.store = store;
    }

    /**
     * Do an action that ends with a commit. If a different client was faster, do it again.
     *
     * @param protectedChange the client told the commit that it expects. Then there is no second attempt.
     */
    static <T> T repeat(boolean protectedChange, Supplier<T> action) {
        for (int attempt = 1; ; attempt++) {
            try {
                return action.get();
            } catch (StoreException e) {
                if (!e.isOutdated() || protectedChange || attempt == MAX_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    /** Send a change to the store, with new headers for the changed models. */
    Result change(String dataset, HttpMethod method, String path, HttpHeaders headers, byte[] body) {
        return repeat(headers.containsHeader(HttpHeaders.IF_MATCH), () -> {
            try (var trial = store.send(method, trial(path), headers, body)) {
                return complete(dataset, trial, headers, StoreClient.changes(trial), "");
            }
        });
    }

    private static String trial(String path) {
        return path + (path.contains("?") ? "&" : "?") + "trial=true";
    }

    /** Add the new headers and make the commit. */
    private Result complete(String dataset, Answer trial, HttpHeaders headers, Changes changes, String parameters) {
        if (changes.isEmpty() && parameters.isEmpty()) {
            return new Result(trial.commit(), null);
        }
        ModelHeaders.update(new RemoteState(store, dataset, trial.commit()), changes, Instant.now());
        var info = new Commit.Info(VersionHeaders.decode(headers.getFirst(VersionHeaders.AUTHOR)),
                VersionHeaders.decode(trial.header(VersionHeaders.MESSAGE)));
        return commit(dataset, trial.header(VersionHeaders.BRANCH), trial.commit(), info, changes, parameters);
    }

    Result commit(String dataset, String branch, UUID head, Commit.Info info, Changes changes, String parameters) {
        try (var answer = store.commit(dataset, branch, head, info, changes, parameters)) {
            return new Result(answer.commit(), answer.status() == 201 ? answer.json(Commit.class) : null);
        }
    }

    /**
     * Merge a version into a branch.
     *
     * @param json writes a request for the store
     */
    Merged merge(String dataset, MergeRequest request, HttpHeaders headers, Function<Object, byte[]> json) {
        if (request.ours() != null) {
            throw new VersionException(Code.INVALID, "This service sets the member ours.");
        }
        var path = StoreClient.path(dataset, "/version/merge");
        var body = json.apply(new MergeRequest(request.into(), request.from(), List.of(Part.HEADER)));
        return repeat(headers.containsHeader(HttpHeaders.IF_MATCH), () -> {
            try (var trial = store.send(HttpMethod.POST, trial(path), headers, body)) {
                var result = trial.header(VersionHeaders.RESULT);
                if (!result.equals("NEW_COMMIT")) {
                    var expected = new HttpHeaders(headers);
                    expected.setIfMatch("\"" + trial.commit() + "\"");
                    try (var answer = store.send(HttpMethod.POST, path, expected, json.apply(request))) {
                        return answer.json(Merged.class);
                    }
                }
                var changes = mergeHeaders(dataset, trial);
                var merged = complete(dataset, trial, headers, changes, "&merged=" + trial.header(VersionHeaders.FROM));
                return new Merged(result, merged.commit());
            }
        });
    }

    Result revert(String dataset, RevertRequest request, HttpHeaders headers, Function<Object, byte[]> json) {
        if (request.ours() != null) {
            throw new VersionException(Code.INVALID, "This service sets the member ours.");
        }
        var body = json.apply(new RevertRequest(request.branch(), request.commit(), List.of(Part.HEADER)));
        return repeat(headers.containsHeader(HttpHeaders.IF_MATCH), () -> {
            try (var trial = store.send(HttpMethod.POST, trial(StoreClient.path(dataset, "/version/revert")), headers, body)) {
                return complete(dataset, trial, headers, mergeHeaders(dataset, trial), "");
            }
        });
    }

    private Changes mergeHeaders(String dataset, Answer trial) {
        var changes = StoreClient.changes(trial);
        var bases = Stream.of(trial.header(VersionHeaders.BASES).split(","))
                .map(id -> new RemoteState(store, dataset, UUID.fromString(id))).toList();
        var theirs = new RemoteState(store, dataset, UUID.fromString(trial.header(VersionHeaders.FROM)));
        ModelHeaders.merge(bases, new RemoteState(store, dataset, trial.commit()), theirs, changes);
        return changes;
    }
}
