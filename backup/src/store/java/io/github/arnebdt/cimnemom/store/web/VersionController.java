package io.github.arnebdt.cimnemom.store.web;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.data.GraphCopies;
import io.github.arnebdt.cimnemom.store.Datasets;
import io.github.arnebdt.cimnemom.store.StoreSettings;
import io.github.arnebdt.cimnemom.store.query.QueryWatch;
import io.github.arnebdt.cimnemom.text.PatchTexts;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.GraphContent;
import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.RevertChoice;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.store.SaveQueue;
import io.github.arnebdt.cimnemom.store.VersionStore;
import io.github.arnebdt.cimnemom.store.VersionStore.Merged;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.core.Quad;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Branches, tags, commits and merges. */
// [impl->dsn~version-interface~9]
@RestController
@RequestMapping("/{dataset}/version")
class VersionController {

    private static final int MAX_COMMITS = 1000;
    private static final int MAX_WAIT = 60;

    /**
     * A branch or a tag.
     *
     * @param loaded tells if the branch must be in memory, or null for a tag
     */
    record Ref(String type, String name, UUID commit, @JsonInclude(JsonInclude.Include.NON_NULL) Boolean loaded) {
    }

    /** The commits that a client deleted together with a branch. */
    record Deleted(Collection<UUID> commits) {
    }

    record GraphSize(String name, long size) {
    }

    /**
     * A request for a new branch or a new tag. The start is the name of a branch or a tag, or a commit ID.
     *
     * @param into for a temporary branch with the edits of a user: the branch that gets the changes later
     */
    record NewRef(String name, String from, Boolean temporary, String into) {
    }

    record Contains(boolean contains) {
    }

    record MergeRequest(String into, String from, List<String> ours) {
    }

    record RevertRequest(String branch, UUID commit, List<String> ours, List<RevertChoice> choices) {
    }

    private final Datasets datasets;
    private final StoreSettings settings;
    private final QueryWatch watch;

    VersionController(Datasets datasets, StoreSettings settings, QueryWatch watch) {
        this.watch = watch;
        this.datasets = datasets;
        this.settings = settings;
    }

    @GetMapping("/refs")
    List<Ref> refs(@PathVariable String dataset) {
        return Stream.of(branches(dataset), tags(dataset)).flatMap(Collection::stream).toList();
    }

    @GetMapping("/branches")
    List<Ref> branches(@PathVariable String dataset) {
        var store = datasets.get(dataset);
        var loaded = store.loaded();
        return store.branches().entrySet().stream().map(e -> new Ref("branch", e.getKey(), e.getValue(), loaded.contains(e.getKey()))).toList();
    }

    @GetMapping("/tags")
    List<Ref> tags(@PathVariable String dataset) {
        return datasets.get(dataset).tags().entrySet().stream().map(e -> new Ref("tag", e.getKey(), e.getValue(), null)).toList();
    }

    @PostMapping("/branches")
    ResponseEntity<Ref> createBranch(@PathVariable String dataset, @RequestBody NewRef body, HttpServletRequest request) {
        var store = datasets.get(dataset);
        if (Boolean.TRUE.equals(body.temporary())) {
            if (body.name() != null) {
                throw new VersionException(Code.INVALID, "The server selects the name of a temporary branch.");
            }
            var name = store.createEdit(find(store, body.from()), body.into(), Version.of(dataset, request).info().author());
            return created(dataset, "branches", new Ref("branch", name, store.resolve(new Selector(name, null, null, null)).id(), true));
        }
        if (body.into() != null) {
            throw new VersionException(Code.INVALID, "Only a temporary branch can have the member into.");
        }
        var commit = store.createBranch(body.name(), find(store, body.from()), Version.of(dataset, request).info().author());
        return created(dataset, "branches", new Ref("branch", body.name(), commit.id(), true));
    }

    /** The temporary branches with the edits of the author in the header. Without this header, the list is empty. */
    // [impl->dsn~own-edits~1]
    @GetMapping("/edits")
    List<VersionStore.Edit> edits(@PathVariable String dataset, HttpServletRequest request) {
        return request.getHeader(VersionHeaders.AUTHOR) == null ? List.of()
                : datasets.get(dataset).edits(Version.of(dataset, request).info().author());
    }

    @PostMapping("/tags")
    ResponseEntity<Ref> createTag(@PathVariable String dataset, @RequestBody NewRef body, HttpServletRequest request) {
        var store = datasets.get(dataset);
        var commit = store.createTag(body.name(), find(store, body.from()), Version.of(dataset, request).info().author());
        return created(dataset, "tags", new Ref("tag", body.name(), commit.id(), null));
    }

    private static ResponseEntity<Ref> created(String dataset, String type, Ref ref) {
        return ResponseEntity.created(URI.create("/" + dataset + "/version/" + type + "/" + ref.name())).body(ref);
    }

    @GetMapping("/branches/{name}")
    Ref branch(@PathVariable String dataset, @PathVariable String name) {
        var store = datasets.get(dataset);
        return new Ref("branch", name, store.resolve(new Selector(name, null, null, null)).id(), store.loaded().contains(name) || !store.branches().containsKey(name));
    }

    @GetMapping("/tags/{name}")
    Ref tag(@PathVariable String dataset, @PathVariable String name) {
        return new Ref("tag", name, datasets.get(dataset).resolve(new Selector(null, null, name, null)).id(), null);
    }

    @DeleteMapping("/branches/{name}")
    ResponseEntity<Deleted> deleteBranch(@PathVariable String dataset, @PathVariable String name,
                                         @RequestParam(defaultValue = "false") boolean data, @RequestParam(defaultValue = "false") boolean unsaved,
                                         HttpServletRequest request) {
        var commits = datasets.get(dataset).deleteBranch(name, data, unsaved, Version.of(dataset, request).info().author());
        return data || name.startsWith(Selector.TEMPORARY) ? ResponseEntity.ok(new Deleted(commits)) : ResponseEntity.noContent().build();
    }

    /** Delete an unsaved commit of a temporary branch and all commits after it. */
    // [impl->dsn~delete-steps~1]
    @DeleteMapping("/branches/{name}/commits/{id}")
    ResponseEntity<Deleted> deleteSteps(@PathVariable String dataset, @PathVariable String name, @PathVariable UUID id, HttpServletRequest request) {
        var result = datasets.get(dataset).deleteSteps(name, id, Version.of(dataset, request).expected());
        return ResponseEntity.ok().eTag(Version.etag(result.head())).body(new Deleted(result.commits()));
    }

    /** Find a version by the name of a branch, the name of a tag or a commit ID, in this sequence. */
    private static Selector find(VersionStore store, String name) {
        if (name == null) {
            return Selector.DEFAULT;
        }
        if (Selector.isId(name)) {
            return new Selector(null, UUID.fromString(name), null, null);
        }
        if (!store.isBranch(name) && !store.tags().containsKey(name)) {
            store.refresh();
        }
        if (store.isBranch(name)) {
            return new Selector(name, null, null, null);
        }
        if (store.tags().containsKey(name)) {
            return new Selector(null, null, name, null);
        }
        try {
            return new Selector(null, UUID.fromString(name), null, null);
        } catch (IllegalArgumentException e) {
            throw new VersionException(Code.NOT_FOUND, "There is no branch, no tag and no commit " + name);
        }
    }

    /** The commits from new to old. */
    @GetMapping("/history")
    List<Commit> history(@PathVariable String dataset, HttpServletRequest request,
                         @RequestParam(required = false) String author,
                         @RequestParam(name = "graph", required = false) List<String> graphs,
                         @RequestParam(defaultValue = "100") int limit) {
        if (limit < 1 || limit > MAX_COMMITS) {
            throw new VersionException(Code.INVALID, "The limit must be from 1 to " + MAX_COMMITS + ".");
        }
        var access = Version.access(request);
        if (graphs != null) {
            graphs.stream().filter(name -> !access.canRead(name)).findFirst().ifPresent(name -> access.requireRead(NodeFactory.createURI(name)));
        }
        return datasets.get(dataset).history(Version.of(dataset, request).selector(),
                commit -> (author == null || commit.author().equals(author))
                        && (graphs == null || graphs.stream().anyMatch(commit.graphs()::contains)), limit).stream().map(access::visible).toList();
    }

    /**
     * Test if the history of the selected version contains a commit.
     *
     * @param anyBranch true to examine the histories of all branches. Thus a client does not need one request for each branch.
     */
    @GetMapping("/contains")
    Contains contains(@PathVariable String dataset, HttpServletRequest request, @RequestParam UUID id, @RequestParam(defaultValue = "false") boolean anyBranch) {
        var store = datasets.get(dataset);
        return new Contains(anyBranch ? store.isInBranch(id) : store.contains(Version.of(dataset, request).selector(), id));
    }

    /**
     * The commits that the selected version contains and a different version does not contain.
     *
     * @param since the name of a branch, the name of a tag or a commit ID
     */
    // [impl->dsn~commits-since~1]
    @GetMapping("/commits")
    List<Commit> commitsSince(@PathVariable String dataset, @RequestParam String since, @RequestParam(required = false) String author,
                              HttpServletRequest request) {
        var store = datasets.get(dataset);
        return store.commitsSince(Version.of(dataset, request).selector(), find(store, since), commit -> author == null || commit.author().equals(author))
                .stream().map(Version.access(request)::visible).toList();
    }

    /**
     * The commits whose changes do not apply any more in the selected version.
     *
     * @param since the answer contains only the effect of the reverts that this version does not contain
     */
    // [impl->dsn~revert-link~1]
    @GetMapping("/reverts")
    List<VersionStore.Reverted> reverts(@PathVariable String dataset, @RequestParam String since, HttpServletRequest request) {
        var store = datasets.get(dataset);
        return store.reverted(Version.of(dataset, request).selector(), find(store, since));
    }

    @GetMapping("/commits/{id}")
    ResponseEntity<Commit> commit(@PathVariable String dataset, @PathVariable UUID id, HttpServletRequest request) {
        var commit = datasets.get(dataset).commit(id);
        return ResponseEntity.ok().eTag(Version.etag(commit)).body(Version.access(request).visible(commit));
    }

    /** @param branch the branch for which somebody made the commit, or null */
    record Origin(@JsonInclude(JsonInclude.Include.NON_NULL) String branch) {
    }

    // [impl->dsn~commit-origin~1]
    @GetMapping("/commits/{id}/origin")
    Origin origin(@PathVariable String dataset, @PathVariable UUID id) {
        return new Origin(datasets.get(dataset).origin(id).orElse(null));
    }

    /**
     * Tell if the database contains a commit.
     *
     * @param wait the number of seconds to wait for the end of the save
     */
    // [impl->dsn~saving-state~1]
    @GetMapping("/commits/{id}/saving")
    SaveQueue.Saving saving(@PathVariable String dataset, @PathVariable UUID id, @RequestParam(defaultValue = "0") int wait) {
        if (wait < 0 || wait > MAX_WAIT) {
            throw new VersionException(Code.INVALID, "The parameter wait must be from 0 to " + MAX_WAIT + ".");
        }
        return datasets.get(dataset).saving(id, Duration.ofSeconds(wait));
    }

    /** Make a commit of a temporary branch permanent. */
    // [impl->dsn~kept-commits~1]
    @PostMapping("/commits/{id}/keep")
    ResponseEntity<Void> keep(@PathVariable String dataset, @PathVariable UUID id) {
        datasets.get(dataset).keep(id);
        return ResponseEntity.noContent().build();
    }

    /** The graphs of a commit and the number of their triples. The default graph has the name "default". */
    @GetMapping("/commits/{id}/graphs")
    List<GraphSize> graphs(@PathVariable String dataset, @PathVariable UUID id, HttpServletRequest request) {
        var access = Version.access(request);
        var state = datasets.get(dataset).state(id);
        return state.names().stream().filter(access::canRead)
                .map(name -> new GraphSize(Quad.isDefaultGraph(name) ? "default" : name.toString(), state.size(name)))
                .sorted(Comparator.comparing(GraphSize::name)).toList();
    }

    /** The changes of a commit relative to its first parent. */
    @GetMapping("/commits/{id}/changes")
    void changes(@PathVariable String dataset, @PathVariable UUID id, HttpServletRequest request, HttpServletResponse response) throws IOException {
        var store = datasets.get(dataset);
        var changes = Version.access(request).visible(store.changes(id));
        var out = Responses.start(response, MediaType.parseMediaType(VersionHeaders.PATCH + ";charset=utf-8"), store.commit(id));
        changes.write(out);
    }

    /**
     * The changes of the selected version since its newest common commit with a different version.
     *
     * @param since the name of a branch, the name of a tag or a commit ID
     */
    // [impl->dsn~changes-since~2]
    @GetMapping("/changes")
    void changesSince(@PathVariable String dataset, @RequestParam String since, @RequestParam(name = "graph", required = false) Set<String> graphs,
                      HttpServletRequest request, HttpServletResponse response) throws IOException {
        var store = datasets.get(dataset);
        var found = store.changesSince(Version.of(dataset, request).selector(), find(store, since), name -> graphs == null || graphs.contains(name.toString()));
        response.setHeader(VersionHeaders.BASES, found.base().id().toString());
        Version.access(request).visible(found.changes()).write(Responses.start(response, MediaType.parseMediaType(VersionHeaders.PATCH + ";charset=utf-8"), found.version()));
    }

    /**
     * Make a commit from RDF Patch.
     *
     * @param merged  the commit that the client merged into the branch, or null
     * @param id      the identifier of the new commit, or null if the store selects it
     * @param beside  if true, the branch does not move to the new commit
     * @param shapes  the graph with the shapes that the new data must not violate, or null for no validation
     * @param graphs  the graphs that the server validates
     * @param disable the IRIs of the shapes that the server ignores
     * @param reverts the commit whose changes the client cancels, or null
     * @param save    "background" if the answer must not wait for the database, or null
     */
    // [impl->dsn~revert-link~1]
    // [impl->dsn~background-saving~2]
    @PostMapping(path = "/commits", consumes = {VersionHeaders.PATCH, VersionHeaders.CHANGES})
    void applyPatch(@PathVariable String dataset, @RequestParam(required = false) UUID merged,
                    @RequestParam(required = false) UUID id, @RequestParam(defaultValue = "false") boolean beside,
                    @RequestParam(required = false) String shapes, @RequestParam(name = "graph", required = false) List<String> graphs,
                    @RequestParam(required = false) List<String> disable, @RequestParam(required = false) UUID reverts, @RequestParam(required = false) String save,
                    HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (save != null && !save.equals("background")) {
            throw new VersionException(Code.INVALID, "The parameter save can only have the value background.");
        }
        var store = datasets.get(dataset);
        var options = new VersionStore.NewCommit(id, merged, beside, reverts);
        if (id == null) {
            applyPatch(store, dataset, options, shapes, graphs, disable, save != null, request, response);
            return;
        }
        // A client that lost its connection can ask for this commit from now on.
        store.saves().start(id);
        try {
            applyPatch(store, dataset, options, shapes, graphs, disable, save != null, request, response);
        } finally {
            store.saves().end(id);
        }
    }

    private void applyPatch(VersionStore store, String dataset, VersionStore.NewCommit options, String shapes, List<String> graphs, List<String> disable, boolean isLater,
                            HttpServletRequest request, HttpServletResponse response) throws IOException {
        var merged = options.merged();
        var version = Version.of(dataset, request);
        var operation = Version.operation(request);
        if (shapes == null && (disable != null || graphs != null)) {
            throw new VersionException(Code.INVALID, "The parameters graph and disable need the parameter shapes.");
        }
        boolean binary = request.getContentType().startsWith(VersionHeaders.CHANGES);
        Changes changes = binary ? Blobs.readFinalChanges(request.getInputStream(), Version.hasReferences(request) && merged != null ? references(store, version, merged) : null)
                : PatchTexts.read(request.getInputStream());
        // Statements without an effect disappear later. Without this examination, the answer tells if a hidden statement exists.
        Version.access(request).requireRead(changes);
        Function<DatasetState, Changes> edit = state -> {
            if (shapes != null) {
                var view = Version.view(request, store);
                watch.run(settings.queryTimeout(), () -> {
                    Validation.requireNoViolation(state, changes, shapes, graphs, disable, view);
                    return null;
                });
            }
            return changes;
        };
        if (VersionHeaders.isTrial(request)) {
            version.change(store, merged == null ? "RDF Patch" : "Merge " + merged, edit, request, response);
        } else {
            var info = version.info(merged == null ? "RDF Patch" : "Merge " + merged);
            if (operation != null && isLater) {
                throw new VersionException(Code.INVALID, "The answer to a change with an operation comes after the save. Thus it cannot have the parameter save.");
            }
            if (isLater && store.canSaveLater(version.branch(), options)) {
                version.send(request, response, store, store.commitLater(version.branch(), version.expected(), options, info, changes,
                        Version.checked(request, edit)::apply), HttpServletResponse.SC_ACCEPTED);
            } else {
                version.send(request, response, store, store.commit(version.branch(), version.expected(), options, info, operation, Version.checked(request, edit)));
            }
        }
    }

    /** Find the graphs of the merged commit. The request names only the graph, thus it cannot select a different content of the database. */
    // [impl->dsn~graph-references~2]
    private static Blobs.References<GraphContent> references(VersionStore store, Version version, UUID merged) {
        var state = store.state(merged);
        return new Blobs.References<>() {
            @Override
            public GraphContent find(Node name, int statements) {
                if (statements == 0 || state.size(name) != statements) {
                    throw new VersionException(Code.INVALID, "The merged commit does not contain this version of the graph " + name + ".");
                }
                return state.state(name).content();
            }

            // [impl->dsn~replaced-graphs~1]
            @Override
            public void replace(Changes changes, Node name, int deletions, int additions) {
                if (version.expected() == null) {
                    throw new VersionException(Code.INVALID, "A reference to the change of a graph needs the header If-Match.");
                }
                changes.graphs().put(name, store.replacement(version.expected(), merged, name, deletions, additions));
            }
        };
    }

    /** Make a commit with graphs of a different dataset. The parameters are the same as for a usual commit. */
    // [impl->dsn~graph-copies~2]
    @PostMapping(path = "/copies", consumes = VersionHeaders.COPIES)
    ResponseEntity<Commit> copy(@PathVariable String dataset, @RequestParam(required = false) UUID id, HttpServletRequest request) throws IOException {
        var version = Version.of(dataset, request);
        var copies = GraphCopies.read(request.getInputStream());
        var commit = datasets.copy(dataset, version.branch(), version.expected(), id, version.info("Copy graphs from " + String.join(", ", copies.names())), Version.operation(request), copies);
        return ResponseEntity.status(201).eTag(Version.etag(commit)).body(commit);
    }

    @PostMapping("/merge")
    Merged merge(@PathVariable String dataset, @RequestBody MergeRequest body, HttpServletRequest request,
                 HttpServletResponse response) throws IOException {
        if (body.into() == null || body.from() == null) {
            throw new VersionException(Code.INVALID, "The request needs the members into and from.");
        }
        var store = datasets.get(dataset);
        var version = Version.of(dataset, request);
        var from = find(store, body.from());
        var operation = Version.operation(request);
        var info = version.info("Merge " + body.from() + " into " + body.into());
        if (VersionHeaders.isTrial(request)) {
            var trial = visibleConflicts(request, () -> store.attemptMerge(body.into(), from, version.expected(), ours(body.ours())));
            if (Version.hasReferences(request)) {
                trial.changes().referTo(settings.temporaryData().minStatements());
                trial.changes().referToReplacements(settings.temporaryData().minStatements());
            }
            Version.write(response, body.into(), info, trial);
            return null;
        }
        rejectOurs(body.ours());
        if (Version.access(request).isAll()) {
            return store.merge(body.into(), from, version.expected(), info, operation);
        }
        // The branch must not move between the test and the merge.
        var trial = visibleConflicts(request, () -> store.attemptMerge(body.into(), from, version.expected(), List.of()));
        if (trial.result() == VersionStore.MergeResult.NEW_COMMIT) {
            Version.access(request).check(store.state(trial.head().id()), trial.changes());
        } else if (trial.result() == VersionStore.MergeResult.MOVED_BRANCH) {
            var head = store.state(trial.head().id());
            Version.access(request).check(head, head.changesTo(store.state(trial.from().id())));
        }
        return store.merge(body.into(), new Selector(null, trial.from().id(), null, null), trial.head().id(), info, operation);
    }

    record Attempt(Integer attempt) {
    }

    record Opened(@JsonInclude(JsonInclude.Include.NON_NULL) UUID commit) {
    }

    /** Open an operation for an attempt, and find its commit. The change of an earlier attempt has no effect after this. */
    // [impl->dsn~named-operations~1]
    @PutMapping("/operations/{*name}")
    Opened openOperation(@PathVariable String dataset, @PathVariable String name, @RequestBody Attempt body) {
        if (!Selector.isName(dataset)) {
            throw new VersionException(Code.INVALID, "This is not the name of a dataset: " + dataset);
        }
        return new Opened(datasets.openOperation(dataset, new Operation(name.substring(1), body.attempt() == null ? 0 : body.attempt())).orElse(null));
    }

    /** @param madeDataset true if the operation made the dataset that has this name now */
    record Known(boolean madeDataset) {
    }

    // [impl->dsn~named-operations~1]
    @GetMapping("/operations/{*name}")
    Known operation(@PathVariable String dataset, @PathVariable String name) {
        return new Known(datasets.isMadeBy(dataset, name.substring(1)));
    }

    @PostMapping("/revert")
    void revert(@PathVariable String dataset, @RequestBody RevertRequest body, HttpServletRequest request,
                HttpServletResponse response) throws IOException {
        if (body.commit() == null) {
            throw new VersionException(Code.INVALID, "The request needs the member commit.");
        }
        var store = datasets.get(dataset);
        var branch = body.branch() == null ? Selector.MAIN : body.branch();
        var version = Version.of(dataset, request);
        var info = version.info("Revert the commit " + body.commit());
        var choices = RevertChoice.of(body.choices());
        if (VersionHeaders.isTrial(request)) {
            Version.write(response, branch, info, visibleConflicts(request, () -> store.attemptRevert(branch, body.commit(), version.expected(), ours(body.ours()), choices)));
            return;
        }
        rejectOurs(body.ours());
        var expected = version.expected();
        if (!Version.access(request).isAll()) {
            var trial = visibleConflicts(request, () -> store.attemptRevert(branch, body.commit(), version.expected(), List.of(), choices));
            Version.access(request).check(store.state(trial.head().id()), trial.changes());
            expected = trial.head().id();
        }
        var result = store.revert(branch, body.commit(), expected, info, choices);
        new Version(dataset, new Selector(branch, null, null, null), null, null).send(request, response, store, result);
    }

    private static <T> T visibleConflicts(HttpServletRequest request, Supplier<T> action) {
        try {
            return action.get();
        } catch (VersionException e) {
            throw Version.access(request).visible(e);
        }
    }

    private static List<String> ours(List<String> ours) {
        return ours == null ? List.of() : ours;
    }

    /** Only a client that completes the merge can ignore a conflict. */
    private static void rejectOurs(List<String> ours) {
        if (ours != null) {
            throw new VersionException(Code.INVALID, "The member ours needs the parameter trial.");
        }
    }
}
