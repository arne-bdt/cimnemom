package io.github.arnebdt.cimnemom.store.web;

import io.github.arnebdt.cimnemom.store.Datasets;
import java.net.URI;
import java.util.List;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The list of datasets. */
@RestController
class DatasetsController {

    private final Datasets datasets;

    DatasetsController(Datasets datasets) {
        this.datasets = datasets;
    }

    @GetMapping("/datasets")
    List<String> list() {
        return datasets.names();
    }

    /** Delete a dataset with all its versions from the database. */
    // [impl->dsn~delete-data~3]
    @DeleteMapping("/datasets/{name}")
    ResponseEntity<Void> delete(@PathVariable String name) {
        datasets.delete(name);
        return ResponseEntity.noContent().build();
    }

    /** Load one branch or all branches of a dataset into the memory. The answer comes after the end of the operation. */
    // [impl->dsn~loaded-branches~2]
    @PostMapping("/datasets/{name}/load")
    ResponseEntity<Void> load(@PathVariable String name, @RequestParam(required = false) String branch, HttpServletRequest request) {
        return setLoaded(name, branch, true, request);
    }

    /** Release the memory of one branch or of all branches of a dataset. The data stays in the database. */
    // [impl->dsn~loaded-branches~2]
    @PostMapping("/datasets/{name}/unload")
    ResponseEntity<Void> unload(@PathVariable String name, @RequestParam(required = false) String branch, HttpServletRequest request) {
        return setLoaded(name, branch, false, request);
    }

    private ResponseEntity<Void> setLoaded(String name, String branch, boolean loaded, HttpServletRequest request) {
        datasets.get(name).setLoaded(branch, loaded, Version.of(name, request).info().author());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/datasets/{name}")
    ResponseEntity<Void> create(@PathVariable String name, HttpServletRequest request) {
        var operation = Version.operation(request);
        if (operation == null) {
            datasets.create(name);
        } else {
            datasets.create(name, operation);
        }
        return ResponseEntity.created(URI.create("/" + name + "/version/refs")).build();
    }
}
