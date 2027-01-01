package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.change.ChangeSets;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.study.Datasets;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.nmm.validation.Validations;
import io.github.arnebdt.cimnemom.nmm.workflow.Workflows;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Deletes datasets and branches, and loads or unloads them. The register must not refer to deleted commits. */
// [impl->dsn~delete-models~1]
@RestController
class DatasetController {

    /** The answer of the store: the commits that it deleted. */
    record Deleted(List<UUID> commits) {
    }

    private final Users users;
    private final DatasetTypes types;
    private final StoreClient store;
    private final Register register;
    private final Validations queue;
    private final ChangeSets sets;
    private final Datasets datasets;
    private final Workflows workflows;
    private final SavingImports imports;

    DatasetController(StoreClient store, Register register, Users users, ChangeSets sets, Validations queue, Datasets datasets, Workflows workflows, SavingImports imports,
                      DatasetTypes types) {
        this.types = types;
        this.imports = imports;
        this.workflows = workflows;
        this.datasets = datasets;
        this.queue = queue;
        this.sets = sets;
        this.users = users;
        this.store = store;
        this.register = register;
    }

    @Needs(value = {Right.EDIT, Right.CONFIGURE}, action = "deletion")
    @DeleteMapping("/datasets/{name}")
    ResponseEntity<Void> delete(@PathVariable String name, HttpServletRequest request) {
        requireDeletion(name);
        // A step must not save data after the deletion.
        workflows.cancelAll(name);
        // A different person can make a dataset with this name at the same time.
        requireDeletion(name);
        datasets.delete(name, Requests.headers(request));
        workflows.forget(name);
        return ResponseEntity.noContent().build();
    }

    private void requireDeletion(String name) {
        var user = users.current();
        if (!user.has(Right.CONFIGURE) && !types.isMadeBy(name, user.name()) && !workflows.madeEmpty(name)) {
            throw new VersionException(Code.FORBIDDEN, "You can delete only the studies that you made. A model administrator can delete each dataset.");
        }
    }

    /** Load or unload one branch or all branches. The store records this decision. */
    @Needs({Right.EDIT, Right.CONFIGURE})
    @PostMapping({"/datasets/{name}/load", "/datasets/{name}/unload"})
    ResponseEntity<Void> load(@PathVariable String name, @RequestParam(required = false) String branch, HttpServletRequest request) {
        var function = request.getRequestURI().endsWith("/unload") ? "/unload" : "/load";
        // Without the branch in the memory, nobody can read the official data.
        if (function.equals("/unload") && !users.current().has(Right.CONFIGURE)) {
            var known = users.protectedBranches(name);
            if (branch == null ? !known.isEmpty() : known.contains(branch)) {
                users.require(Right.APPROVE, "unload a protected branch");
            }
        }
        var parameter = branch == null ? "" : "?branch=" + StoreClient.encode(branch);
        store.send(HttpMethod.POST, Datasets.path(name) + function + parameter, Requests.headers(request), new byte[0]).close();
        return ResponseEntity.noContent().build();
    }

    /** Delete a branch. With the parameter "data", also delete the commits that only this branch contains. This always applies to a temporary branch.
     * With the parameter "unsaved", unsaved work of other users does not stop the deletion of the commits. */
    @Needs(value = {Right.EDIT, Right.CONFIGURE}, action = "deletion")
    @DeleteMapping("/{dataset}/version/branches/{name}")
    ResponseEntity<Deleted> deleteBranch(@PathVariable String dataset, @PathVariable String name,
                                         @RequestParam(defaultValue = "false") boolean data, @RequestParam(defaultValue = "false") boolean unsaved,
                                         HttpServletRequest request) {
        if (users.isProtected(name)) {
            users.require(Right.APPROVE, "delete a protected branch");
        }
        if (data && !new Selector(name, null, null, null).isTemporary()) {
            users.require(Right.APPROVE, "delete commits");
        }
        var path = StoreClient.path(dataset, "/version/branches/" + StoreClient.encode(name) + "?data=" + data + "&unsaved=" + unsaved);
        // The deletion waits for the saves of the branch, and the store then does not know their commits.
        var deleted = imports.duringDeletion(dataset, () -> {
            try (var answer = store.send(HttpMethod.DELETE, path, Requests.headers(request), null)) {
                return answer.status() == 204 ? null : answer.json(Deleted.class).commits();
            }
        });
        if (!new Selector(name, null, null, null).isTemporary()) {
            sets.branchDeleted(dataset, name, Version.of(request).info().author());
        }
        if (deleted == null) {
            return ResponseEntity.noContent().build();
        }
        forget(dataset, deleted);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(new Deleted(deleted));
    }

    /** Delete an unsaved commit of a temporary branch and all commits after it. */
    // [impl->dsn~delete-steps~1]
    @Needs(value = {Right.EDIT, Right.CONFIGURE}, action = "deletion")
    @DeleteMapping("/{dataset}/version/branches/{name}/commits/{id}")
    ResponseEntity<Deleted> deleteSteps(@PathVariable String dataset, @PathVariable String name, @PathVariable UUID id, HttpServletRequest request) {
        var path = StoreClient.path(dataset, "/version/branches/" + StoreClient.encode(name) + "/commits/" + id);
        try (var answer = store.send(HttpMethod.DELETE, path, Requests.headers(request), null)) {
            var deleted = answer.json(Deleted.class);
            forget(dataset, deleted.commits());
            return ResponseEntity.ok().eTag("\"" + answer.commit() + "\"").contentType(MediaType.APPLICATION_JSON).body(deleted);
        }
    }

    /** Nothing must refer to commits that disappeared. */
    private void forget(String dataset, List<UUID> commits) {
        register.delete(dataset, commits);
        queue.forget(dataset, commits);
    }
}
