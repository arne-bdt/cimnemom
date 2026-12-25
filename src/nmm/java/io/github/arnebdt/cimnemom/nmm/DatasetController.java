package io.github.arnebdt.cimnemom.nmm;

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

    private final StoreClient store;
    private final Register register;
    private final ExchangeLog exchanges;
    private final ValidationLog validations;

    DatasetController(StoreClient store, Register register, ExchangeLog exchanges, ValidationLog validations) {
        this.validations = validations;
        this.store = store;
        this.register = register;
        this.exchanges = exchanges;
    }

    /** Make an empty dataset. */
    void create(String name) {
        store.send(HttpMethod.PUT, path(name), new HttpHeaders(), new byte[0]).close();
        // An earlier dataset can have the same name. If its deletion was not complete, this completes it.
        forget(name);
    }

    @DeleteMapping("/datasets/{name}")
    ResponseEntity<Void> delete(@PathVariable String name, HttpServletRequest request) {
        store.send(HttpMethod.DELETE, path(name), StoreController.headers(request), null).close();
        forget(name);
        return ResponseEntity.noContent().build();
    }

    private void forget(String name) {
        register.delete(name);
        exchanges.delete(name);
        validations.delete(name);
    }

    private static String path(String name) {
        return "/datasets/" + StoreClient.encode(name);
    }

    /** Load or unload one branch or all branches. The store records this decision. */
    @PostMapping({"/datasets/{name}/load", "/datasets/{name}/unload"})
    ResponseEntity<Void> load(@PathVariable String name, @RequestParam(required = false) String branch, HttpServletRequest request) {
        var function = request.getRequestURI().endsWith("/unload") ? "/unload" : "/load";
        var parameter = branch == null ? "" : "?branch=" + StoreClient.encode(branch);
        store.send(HttpMethod.POST, path(name) + function + parameter, StoreController.headers(request), new byte[0]).close();
        return ResponseEntity.noContent().build();
    }

    /** Delete a branch. With the parameter "data", also delete the commits that only this branch contains. This always applies to a temporary branch. */
    @DeleteMapping("/{dataset}/version/branches/{name}")
    ResponseEntity<Deleted> deleteBranch(@PathVariable String dataset, @PathVariable String name,
                                         @RequestParam(defaultValue = "false") boolean data, HttpServletRequest request) {
        var path = StoreClient.path(dataset, "/version/branches/" + StoreClient.encode(name) + "?data=" + data);
        try (var answer = store.send(HttpMethod.DELETE, path, StoreController.headers(request), null)) {
            if (answer.status() == 204) {
                return ResponseEntity.noContent().build();
            }
            var deleted = answer.json(Deleted.class);
            register.delete(dataset, deleted.commits());
            validations.delete(dataset, deleted.commits());
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(deleted);
        }
    }
}
