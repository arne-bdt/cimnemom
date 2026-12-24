package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.StoreClient.Answer;
import io.github.arnebdt.cimnemom.nmm.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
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
// [impl->dsn~managed-change~2]
@Component
class ModelChanges {

    private static final int ATTEMPTS_WITHOUT_LOCK = 2;
    private static final int MAX_ATTEMPTS = 25;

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

    /** After some attempts, only one client at a time can try. Otherwise many clients stop each other. */
    private static final ConcurrentHashMap<String, ReentrantLock> LOCKS = new ConcurrentHashMap<>();

    /**
     * Do an action that ends with a commit. If a different client was faster, do it again.
     *
     * @param headers if the client told the commit that it expects, there is no second attempt
     */
    static <T> T repeat(String dataset, HttpHeaders headers, Supplier<T> action) {
        var expected = headers.getFirst(HttpHeaders.IF_MATCH);
        if (expected != null && !expected.strip().equals("*")) {
            return action.get();
        }
        var lock = LOCKS.computeIfAbsent(dataset.toLowerCase(), name -> new ReentrantLock());
        try {
            for (int attempt = 1; ; attempt++) {
                try {
                    return action.get();
                } catch (StoreException e) {
                    if (!e.isOutdated()) {
                        throw e;
                    }
                    if (attempt == MAX_ATTEMPTS) {
                        throw StoreException.busy();
                    }
                }
                if (attempt >= ATTEMPTS_WITHOUT_LOCK && !lock.isHeldByCurrentThread()) {
                    lock.lock();
                }
                LockSupport.parkNanos(ThreadLocalRandom.current().nextLong(attempt * 5_000_000L));
            }
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /**
     * Send a change to the store, with new revisions for the changed working data.
     *
     * @param query  the encoded parameters of the client
     * @param merged the commit that the client merged itself, or null
     * @param view   finds the context for the newest commit
     */
    Result change(String dataset, HttpMethod method, String path, String query, String merged, HttpHeaders headers, byte[] body,
                  Supplier<Views.View> view) {
        var parameters = VersionHeaders.without(query, VersionHeaders.TRIAL);
        var address = trial(parameters.isEmpty() ? path : path + "?" + parameters);
        return repeat(dataset, headers, () -> {
            // The names of the context are different after each commit.
            try (var trial = store.send(method, address, view.get().headersForChange(headers), body)) {
                return complete(dataset, trial, headers, StoreClient.changes(trial), Set.of(),
                        merged == null ? "" : "&merged=" + StoreClient.encode(merged));
            }
        });
    }

    private static String trial(String path) {
        return path + (path.contains("?") ? "&" : "?") + "trial=true";
    }

    /**
     * Add the new information and make the commit.
     *
     * @param unchanged working data that comes from a different commit without a change
     */
    private Result complete(String dataset, Answer trial, HttpHeaders headers, Changes changes, Set<Part> unchanged, String parameters) {
        if (changes.isEmpty() && parameters.isEmpty()) {
            return new Result(trial.commit(), null);
        }
        var id = Uuid7.create(Instant.now());
        ModelHeaders.update(new RemoteState(store, dataset, trial.commit()), changes, id, unchanged);
        var info = new Commit.Info(VersionHeaders.decode(headers.getFirst(VersionHeaders.AUTHOR)),
                VersionHeaders.decode(trial.header(VersionHeaders.MESSAGE)));
        return commit(dataset, trial.header(VersionHeaders.BRANCH), trial.commit(), info, changes, "&id=" + id + parameters);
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
        var body = json.apply(new MergeRequest(request.into(), request.from(), Part.INFOS));
        return repeat(dataset, headers, () -> {
            try (var trial = store.send(HttpMethod.POST, trial(path), headers, body)) {
                var result = trial.header(VersionHeaders.RESULT);
                if (result.equals("NOTHING_TO_DO")) {
                    return new Merged(result, store.commit(dataset, trial.commit()));
                }
                if (!result.equals("NEW_COMMIT")) {
                    // The branch only moves. Use the exact commit, because its branch can have a new commit now.
                    var expected = new HttpHeaders(headers);
                    expected.setIfMatch("\"" + trial.commit() + "\"");
                    var exact = new MergeRequest(request.into(), trial.header(VersionHeaders.FROM), null);
                    try (var answer = store.send(HttpMethod.POST, path, expected, json.apply(exact))) {
                        return answer.json(Merged.class);
                    }
                }
                var changes = StoreClient.changes(trial);
                var unchanged = mergeInfos(dataset, trial, changes);
                var merged = complete(dataset, trial, headers, changes, unchanged, "&merged=" + trial.header(VersionHeaders.FROM));
                return new Merged(result, merged.commit());
            }
        });
    }

    Result revert(String dataset, RevertRequest request, HttpHeaders headers, Function<Object, byte[]> json) {
        if (request.ours() != null) {
            throw new VersionException(Code.INVALID, "This service sets the member ours.");
        }
        var body = json.apply(new RevertRequest(request.branch(), request.commit(), Part.INFOS));
        return repeat(dataset, headers, () -> {
            try (var trial = store.send(HttpMethod.POST, trial(StoreClient.path(dataset, "/version/revert")), headers, body)) {
                var changes = StoreClient.changes(trial);
                return complete(dataset, trial, headers, changes, mergeInfos(dataset, trial, changes), "");
            }
        });
    }

    private Set<Part> mergeInfos(String dataset, Answer trial, Changes changes) {
        var bases = Stream.of(trial.header(VersionHeaders.BASES).split(","))
                .map(id -> new RemoteState(store, dataset, UUID.fromString(id))).toList();
        var theirs = new RemoteState(store, dataset, UUID.fromString(trial.header(VersionHeaders.FROM)));
        return ModelHeaders.merge(bases, new RemoteState(store, dataset, trial.commit()), theirs, changes);
    }
}
