package io.github.arnebdt.cimnemom.store.web;

import io.github.arnebdt.cimnemom.store.Datasets;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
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

    @PutMapping("/datasets/{name}")
    ResponseEntity<Void> create(@PathVariable String name) {
        datasets.create(name);
        return ResponseEntity.created(URI.create("/" + name + "/version/refs")).build();
    }
}
