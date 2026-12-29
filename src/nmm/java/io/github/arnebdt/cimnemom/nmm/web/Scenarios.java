package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.model.Scenario;
import io.github.arnebdt.cimnemom.nmm.scenario.ScenarioCopy;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.nmm.workflow.Workflows;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** Makes scenarios. A scenario is a new dataset with a copy of the data for a period. */
// [impl->dsn~scenario-copy~5]
@RestController
class Scenarios {

    private final StoreClient store;
    private final ScenarioCopy copy;
    private final Workflows workflows;

    /**
     * @param workflow the workflow that makes the scenario, or null
     * @param inputs   the values for the workflow
     * @param key      a text of the client. The same key gives the same run.
     */
    record Body(String name, String start, String end, List<String> mas, List<String> omit, String workflow, Map<String, JsonNode> inputs, String key) {
    }

    Scenarios(StoreClient store, ScenarioCopy copy, Workflows workflows) {
        this.workflows = workflows;
        this.store = store;
        this.copy = copy;
    }

    @Needs(Right.READ)
    @GetMapping("/{dataset}/scenario")
    ResponseEntity<Scenario> get(@PathVariable String dataset, HttpServletRequest request) {
        var commit = store.resolve(dataset, Version.of(request).selector());
        return ResponseEntity.ok().eTag("\"" + commit + "\"").body(Scenario.of(dataset, store.graphOrEmpty(dataset, commit, Scenario.GRAPH)));
    }

    /** Make a scenario from the data of the selected version. With a workflow, the answer comes before the copy. */
    @Needs(Right.EDIT)
    @PostMapping("/{dataset}/scenarios")
    ResponseEntity<Object> create(@PathVariable String dataset, @RequestBody Body body, HttpServletRequest request) {
        var version = Version.of(request).checkSaved();
        var values = new ScenarioCopy.Request(body.name(), body.start(), body.end(), body.mas(), body.omit());
        if (body.workflow() != null) {
            return WorkflowController.accepted(workflows.startWithScenario(dataset, new Workflows.Start(body.workflow(), null, body.inputs(), body.key()), values, version.selector(), version.info()));
        }
        if (body.inputs() != null || body.key() != null) {
            throw new VersionException(Code.INVALID, "The members inputs and key need the member workflow.");
        }
        var commit = store.resolve(dataset, version.selector());
        var prepared = copy.prepare(dataset, version.selector(), commit, values, version.info().author());
        copy.make(prepared, version.info(ScenarioCopy.message(dataset, commit)), null, Runnable::run);
        return ResponseEntity.created(URI.create(StoreClient.path(prepared.scenario().name(), "/scenario"))).body(prepared.scenario());
    }
}
