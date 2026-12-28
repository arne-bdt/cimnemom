package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.model.Scenario;
import io.github.arnebdt.cimnemom.nmm.scenario.ScenarioCopy;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Makes scenarios. A scenario is a new dataset with a copy of the data for a period. */
// [impl->dsn~scenario-copy~4]
@RestController
class Scenarios {

    private final StoreClient store;
    private final ScenarioCopy copy;

    Scenarios(StoreClient store, ScenarioCopy copy) {
        this.store = store;
        this.copy = copy;
    }

    @Needs(Right.READ)
    @GetMapping("/{dataset}/scenario")
    ResponseEntity<Scenario> get(@PathVariable String dataset, HttpServletRequest request) {
        var commit = store.resolve(dataset, Version.of(request).selector());
        return ResponseEntity.ok().eTag("\"" + commit + "\"").body(Scenario.of(dataset, store.graphOrEmpty(dataset, commit, Scenario.GRAPH)));
    }

    /** Make a scenario from the data of the selected version. */
    @Needs(Right.EDIT)
    @PostMapping("/{dataset}/scenarios")
    ResponseEntity<Scenario> create(@PathVariable String dataset, @RequestBody ScenarioCopy.Request body, HttpServletRequest request) {
        var version = Version.of(request).checkSaved();
        var commit = store.resolve(dataset, version.selector());
        var prepared = copy.prepare(dataset, version.selector(), commit, body, version.info().author());
        copy.make(prepared, version.info(ScenarioCopy.message(dataset, commit)));
        return ResponseEntity.created(URI.create(StoreClient.path(prepared.scenario().name(), "/scenario"))).body(prepared.scenario());
    }
}
