package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.nmm.workflow.Definitions;
import io.github.arnebdt.cimnemom.version.Commit;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** Workflows and their runs. */
// [impl->dsn~workflow-definitions~1]
@RestController
class WorkflowController {

    private final Definitions definitions;

    WorkflowController(Definitions definitions) {
        this.definitions = definitions;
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
}
