package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.Datasets;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionStore;
import io.github.arnebdt.cimnemom.version.VersionStore.Merged;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Branches, tags, commits and merges. */
// [impl->dsn~version-interface~1]
@RestController
@RequestMapping("/{dataset}/version")
class VersionController {

    private static final String RDF_PATCH = "text/rdf-patch";
    private static final int MAX_COMMITS = 1000;

    /** A branch or a tag. */
    record Ref(String type, String name, UUID commit) {
    }

    /** A request for a new branch or a new tag. The start is the name of a branch or a tag, or a commit ID. */
    record NewRef(String name, String from) {
    }

    record MergeRequest(String into, String from) {
    }

    record RevertRequest(String branch, UUID commit) {
    }

    private final Datasets datasets;

    VersionController(Datasets datasets) {
        this.datasets = datasets;
    }

    @GetMapping("/refs")
    List<Ref> refs(@PathVariable String dataset) {
        return Stream.of(branches(dataset), tags(dataset)).flatMap(Collection::stream).toList();
    }

    @GetMapping("/branches")
    List<Ref> branches(@PathVariable String dataset) {
        return refs("branch", datasets.get(dataset).branches());
    }

    @GetMapping("/tags")
    List<Ref> tags(@PathVariable String dataset) {
        return refs("tag", datasets.get(dataset).tags());
    }

    private static List<Ref> refs(String type, Map<String, UUID> names) {
        return names.entrySet().stream().map(e -> new Ref(type, e.getKey(), e.getValue())).toList();
    }

    @PostMapping("/branches")
    ResponseEntity<Ref> createBranch(@PathVariable String dataset, @RequestBody NewRef body, HttpServletRequest request) {
        var store = datasets.get(dataset);
        var commit = store.createBranch(body.name(), find(store, body.from()), Version.of(dataset, request).info().author());
        return created(dataset, "branches", new Ref("branch", body.name(), commit.id()));
    }

    @PostMapping("/tags")
    ResponseEntity<Ref> createTag(@PathVariable String dataset, @RequestBody NewRef body, HttpServletRequest request) {
        var store = datasets.get(dataset);
        var commit = store.createTag(body.name(), find(store, body.from()), Version.of(dataset, request).info().author());
        return created(dataset, "tags", new Ref("tag", body.name(), commit.id()));
    }

    private static ResponseEntity<Ref> created(String dataset, String type, Ref ref) {
        return ResponseEntity.created(URI.create("/" + dataset + "/version/" + type + "/" + ref.name())).body(ref);
    }

    @GetMapping("/branches/{name}")
    Ref branch(@PathVariable String dataset, @PathVariable String name) {
        return new Ref("branch", name, datasets.get(dataset).resolve(new Selector(name, null, null, null)).id());
    }

    @GetMapping("/tags/{name}")
    Ref tag(@PathVariable String dataset, @PathVariable String name) {
        return new Ref("tag", name, datasets.get(dataset).resolve(new Selector(null, null, name, null)).id());
    }

    @DeleteMapping("/branches/{name}")
    ResponseEntity<Void> deleteBranch(@PathVariable String dataset, @PathVariable String name, HttpServletRequest request) {
        datasets.get(dataset).deleteBranch(name, Version.of(dataset, request).info().author());
        return ResponseEntity.noContent().build();
    }

    /** Find a version by the name of a branch, the name of a tag or a commit ID, in this sequence. */
    private static Selector find(VersionStore store, String name) {
        if (name == null) {
            return Selector.DEFAULT;
        }
        if (store.branches().containsKey(name)) {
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
                         @RequestParam(required = false) String graph,
                         @RequestParam(defaultValue = "100") int limit) {
        if (limit < 1 || limit > MAX_COMMITS) {
            throw new VersionException(Code.INVALID, "The limit must be from 1 to " + MAX_COMMITS + ".");
        }
        return datasets.get(dataset).history(Version.of(dataset, request).selector(),
                commit -> (author == null || commit.author().equals(author))
                        && (graph == null || commit.graphs().contains(graph)), limit);
    }

    @GetMapping("/commits/{id}")
    ResponseEntity<Commit> commit(@PathVariable String dataset, @PathVariable UUID id) {
        var commit = datasets.get(dataset).commit(id);
        return ResponseEntity.ok().eTag(Version.etag(commit)).body(commit);
    }

    /** The changes of a commit relative to its first parent. */
    @GetMapping("/commits/{id}/changes")
    void changes(@PathVariable String dataset, @PathVariable UUID id, HttpServletResponse response) throws IOException {
        var store = datasets.get(dataset);
        var changes = store.changes(id);
        var out = Responses.start(response, MediaType.parseMediaType(RDF_PATCH + ";charset=utf-8"), store.commit(id));
        changes.write(out);
    }

    /** Make a commit from RDF Patch. */
    @PostMapping(path = "/commits", consumes = RDF_PATCH)
    ResponseEntity<Commit> applyPatch(@PathVariable String dataset, HttpServletRequest request) throws IOException {
        var store = datasets.get(dataset);
        var version = Version.of(dataset, request);
        Changes changes = Changes.read(request.getInputStream());
        return version.response(store,
                store.commit(version.branch(), version.expected(), version.info("RDF Patch"), state -> changes));
    }

    @PostMapping("/merge")
    Merged merge(@PathVariable String dataset, @RequestBody MergeRequest body, HttpServletRequest request) {
        if (body.into() == null || body.from() == null) {
            throw new VersionException(Code.INVALID, "The request needs the members into and from.");
        }
        var store = datasets.get(dataset);
        var version = Version.of(dataset, request);
        return store.merge(body.into(), find(store, body.from()), version.expected(),
                version.info("Merge " + body.from() + " into " + body.into()));
    }

    @PostMapping("/revert")
    ResponseEntity<Commit> revert(@PathVariable String dataset, @RequestBody RevertRequest body, HttpServletRequest request) {
        if (body.commit() == null) {
            throw new VersionException(Code.INVALID, "The request needs the member commit.");
        }
        var store = datasets.get(dataset);
        var branch = body.branch() == null ? Selector.MAIN : body.branch();
        var version = Version.of(dataset, request);
        var result = store.revert(branch, body.commit(), version.expected(), version.info("Revert the commit " + body.commit()));
        return new Version(dataset, new Selector(branch, null, null, null), null, null).response(store, result);
    }
}
