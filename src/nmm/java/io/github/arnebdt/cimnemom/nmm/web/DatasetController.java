package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.DatasetSources;
import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.OfficialDatasets;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.calculation.Calculations;
import io.github.arnebdt.cimnemom.nmm.change.ChangeSets;
import io.github.arnebdt.cimnemom.nmm.model.Scenario;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog;
import io.github.arnebdt.cimnemom.nmm.validation.Validations;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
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
    private final DatasetSources sources;
    private final OfficialDatasets official;
    private final StoreClient store;
    private final Register register;
    private final ExchangeLog exchanges;
    private final ValidationLog validations;
    private final Validations queue;
    private final ChangeSets sets;
    private final Calculations calculations;

    DatasetController(StoreClient store, Register register, ExchangeLog exchanges, ValidationLog validations, Users users,
                      DatasetSources sources, OfficialDatasets official, ChangeSets sets, Calculations calculations, Validations queue) {
        this.queue = queue;
        this.calculations = calculations;
        this.official = official;
        this.sets = sets;
        this.sources = sources;
        this.users = users;
        this.validations = validations;
        this.store = store;
        this.register = register;
        this.exchanges = exchanges;
    }

    /**
     * Make an empty dataset.
     *
     * @param source the dataset that the permissions come from, or null for the dataset itself
     */
    void create(String name, String source) {
        // Such a name changes the address. Then the request does not come to the function of the store that examines the names.
        if (name.isBlank() || name.matches("\\.+|(?s).*[/\\\\].*")) {
            throw new VersionException(Code.INVALID, "This name is not permitted for a dataset: " + name);
        }
        store.send(HttpMethod.PUT, path(name), new HttpHeaders(), new byte[0]).close();
        // An earlier dataset can have the same name. If its deletion was not complete, this completes it.
        forget(name);
        sources.put(name, source == null ? name : source);
    }

    @Needs(value = {Right.EDIT, Right.CONFIGURE}, action = "deletion")
    @DeleteMapping("/datasets/{name}")
    ResponseEntity<Void> delete(@PathVariable String name, HttpServletRequest request) {
        var user = users.current();
        if (!user.has(Right.CONFIGURE) && !Scenario.isCreator(store.graphOrEmpty(name, store.head(name, Selector.MAIN), Scenario.GRAPH), user.name())) {
            throw new VersionException(Code.FORBIDDEN, "You can delete only the scenarios that you made. A model administrator can delete each dataset.");
        }
        store.send(HttpMethod.DELETE, path(name), Requests.headers(request), null).close();
        forget(name);
        return ResponseEntity.noContent().build();
    }

    private void forget(String name) {
        register.delete(name);
        exchanges.delete(name);
        validations.delete(name);
        sets.delete(name);
        calculations.forget(name);
        sources.delete(name);
        official.set(name, false);
    }

    private static String path(String name) {
        return "/datasets/" + StoreClient.encode(name);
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
        store.send(HttpMethod.POST, path(name) + function + parameter, Requests.headers(request), new byte[0]).close();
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
        try (var answer = store.send(HttpMethod.DELETE, path, Requests.headers(request), null)) {
            if (!new Selector(name, null, null, null).isTemporary()) {
                sets.branchDeleted(dataset, name, Version.of(request).info().author());
            }
            if (answer.status() == 204) {
                return ResponseEntity.noContent().build();
            }
            var deleted = answer.json(Deleted.class);
            forget(dataset, deleted.commits());
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(deleted);
        }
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
