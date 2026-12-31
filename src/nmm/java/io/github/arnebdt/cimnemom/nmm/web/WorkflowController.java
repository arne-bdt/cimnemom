package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.nmm.workflow.Definition;
import io.github.arnebdt.cimnemom.nmm.workflow.Definitions;
import io.github.arnebdt.cimnemom.nmm.workflow.RunLog.Run;
import io.github.arnebdt.cimnemom.nmm.workflow.Workflows;
import io.github.arnebdt.cimnemom.version.Commit;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** Workflows and their runs. */
// [impl->dsn~workflow-definitions~4]
@RestController
class WorkflowController {

    private final Definitions definitions;
    private final Workflows workflows;

    /** @param from do this step and all steps after it again, or null */
    record Continue(String from) {
    }

    WorkflowController(Definitions definitions, Workflows workflows) {
        this.definitions = definitions;
        this.workflows = workflows;
    }

    @Needs(Right.READ)
    @GetMapping("/{dataset}/workflows")
    ResponseEntity<Definitions.Overview> list(@PathVariable String dataset) {
        var found = definitions.list(dataset);
        return ResponseEntity.ok().eTag("\"" + found.commit() + "\"").body(found);
    }

    @Needs(Right.CONFIGURE)
    @PutMapping("/{dataset}/workflows/{name}")
    ResponseEntity<Commit> save(@PathVariable String dataset, @PathVariable String name, @RequestBody JsonNode body, HttpServletRequest request) {
        return Requests.response(dataset, definitions.save(dataset, name, body, Version.of(request)));
    }

    @Needs(Right.CONFIGURE)
    @DeleteMapping("/{dataset}/workflows/{name}")
    ResponseEntity<Commit> delete(@PathVariable String dataset, @PathVariable String name, HttpServletRequest request) {
        return Requests.response(dataset, definitions.save(dataset, name, null, Version.of(request)));
    }

    // [impl->dsn~workflow-examination~1]
    @Needs(Right.CONFIGURE)
    @GetMapping("/{dataset}/workflows/options")
    Definition.Options options(@PathVariable String dataset) {
        return definitions.options(dataset);
    }

    /** @param problems the list is empty if the service would save the definition */
    record Examination(List<Definition.Problem> problems) {
    }

    /** The examination changes nothing. Thus an incorrect definition is not an error of the request. */
    // [impl->dsn~workflow-examination~1]
    @Needs(value = Right.CONFIGURE, changes = false)
    @PostMapping("/{dataset}/workflows/{name}/examination")
    Examination examine(@PathVariable String dataset, @PathVariable String name, @RequestBody JsonNode body) {
        return new Examination(definitions.examine(dataset, name, body));
    }

    /** @param definition the hash of the definition that the administrator read */
    record Approval(String definition) {
    }

    // [impl->dsn~workflow-approval~2]
    @Needs(value = Right.GRANT, action = "permission-change")
    @PutMapping("/{dataset}/workflows/{name}/approval")
    ResponseEntity<Void> approve(@PathVariable String dataset, @PathVariable String name, @RequestBody Approval body) {
        definitions.approve(dataset, name, body.definition());
        return ResponseEntity.noContent().build();
    }

    // Runs

    static ResponseEntity<Object> accepted(Run run) {
        return ResponseEntity.accepted().location(URI.create("/runs/" + run.id())).body(run);
    }

    // [impl->dsn~workflow-interface~5]
    @Needs(Right.EDIT)
    @PostMapping("/{dataset}/runs")
    ResponseEntity<Object> start(@PathVariable String dataset, @RequestBody Workflows.Start body) {
        return accepted(workflows.start(dataset, body));
    }

    // [impl->dsn~workflow-interface~5]
    @Needs(Right.READ)
    @GetMapping("/runs")
    List<Run> runs(@RequestParam(required = false) String dataset, @RequestParam(required = false) String branch, @RequestParam(required = false) String status,
                   @RequestParam(defaultValue = "100") int limit) {
        return workflows.list(dataset, branch, status, limit);
    }

    /** The parameter "after" contains the last number of the history that the client knows. Then the answer waits some seconds for a newer entry. */
    // [impl->dsn~workflow-interface~5]
    @Needs(Right.READ)
    @GetMapping("/runs/{id}")
    Run run(@PathVariable UUID id, @RequestParam(required = false) Long after) {
        return workflows.get(id, after);
    }

    /** Cancel. The answer does not wait for the end of the work. */
    @Needs({Right.EDIT, Right.CONFIGURE})
    @PostMapping("/runs/{id}/stop")
    Run stop(@PathVariable UUID id) {
        return workflows.cancel(id);
    }

    @Needs(Right.EDIT)
    @PostMapping("/runs/{id}/continue")
    ResponseEntity<Object> resume(@PathVariable UUID id, @RequestBody(required = false) Continue body) {
        return accepted(workflows.resume(id, body == null ? null : body.from()));
    }
}
