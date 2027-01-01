package io.github.arnebdt.cimnemom.nmm.web;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.context.MissingInputs;
import io.github.arnebdt.cimnemom.nmm.model.Study;
import io.github.arnebdt.cimnemom.nmm.project.FutureGrids;
import io.github.arnebdt.cimnemom.nmm.study.StudyCopy;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.nmm.workflow.Workflows;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** Makes studies. A study is a new dataset with a copy of the data for a period. */
// [impl->dsn~study-copy~8]
@RestController
class Studies {

    private final StoreClient store;
    private final StudyCopy copy;
    private final Workflows workflows;
    private final FutureGrids grids;
    private final Users users;
    private final DatasetTypes types;
    private final MissingInputs missingInputs;
    private final Contexts contexts;

    /**
     * @param grid      a future grid as the source, in place of a version in the parameters, or null
     * @param operating the study with the operating data, or null
     * @param workflow  the workflow that makes the study, or null
     * @param inputs    the values for the workflow
     * @param key       a text of the client. The same key gives the same run.
     */
    record Body(String name, String start, String end, List<String> mas, List<String> omit, FutureGrids.Request grid, StudyCopy.Operating operating, String workflow, Map<String, JsonNode> inputs, String key) {
    }

    Studies(StoreClient store, StudyCopy copy, Workflows workflows, FutureGrids grids, Users users, DatasetTypes types, MissingInputs missingInputs, Contexts contexts) {
        this.contexts = contexts;
        this.grids = grids;
        this.users = users;
        this.types = types;
        this.missingInputs = missingInputs;
        this.workflows = workflows;
        this.store = store;
        this.copy = copy;
    }

    /**
     * @param operatingTimes the number of scenario times with operating data that the user can read
     */
    record Origin(@JsonUnwrapped Study study, long operatingTimes) {
    }

    @Needs(Right.READ)
    @GetMapping("/{dataset}/study")
    ResponseEntity<Origin> get(@PathVariable String dataset, HttpServletRequest request) {
        var commit = store.resolve(dataset, Version.of(request).selector());
        return ResponseEntity.ok().eTag("\"" + commit + "\"")
                .body(new Origin(Study.of(dataset, store.graphOrEmpty(dataset, commit, Study.GRAPH)), contexts.operatingTimes(dataset, commit)));
    }

    /** Make a study from the data of the selected version. With a workflow, the answer comes before the copy. */
    @Needs(Right.EDIT)
    @PostMapping("/{dataset}/studies")
    ResponseEntity<Object> create(@PathVariable String dataset, @RequestBody Body body, HttpServletRequest request) {
        var version = Version.of(request).checkSaved();
        var selector = version.selector();
        List<UUID> projects = null;
        // [impl->dsn~study-origin-grid~1]
        Study.Grid origin;
        if (body.grid() != null) {
            if (Stream.of("branch", "commit", "tag", "asOf").anyMatch(name -> request.getParameter(name) != null)) {
                throw new VersionException(Code.INVALID, "The member grid selects the version. Use its member from, and no parameter for a version.");
            }
            var grid = grid(dataset, body.grid());
            selector = new Selector(null, grid.commit(), null, null);
            projects = grid.projects();
            origin = body.grid().date() == null ? null : new Study.Grid(body.grid().date(), body.grid().from(), null, null, grids.absent(dataset, body.grid(), projects));
        } else {
            origin = selected(dataset, selector);
        }
        var values = new StudyCopy.Request(body.name(), body.start(), body.end(), body.mas(), body.omit(), body.operating(), projects, origin);
        if (body.workflow() != null) {
            return WorkflowController.accepted(workflows.startWithStudy(dataset, new Workflows.Start(body.workflow(), null, body.inputs(), body.key()), values, selector, version.info()));
        }
        if (body.inputs() != null || body.key() != null) {
            throw new VersionException(Code.INVALID, "The members inputs and key need the member workflow.");
        }
        var commit = store.resolve(dataset, selector);
        var prepared = copy.prepare(dataset, selector, commit, copy.resolved(dataset, values), version.info().author());
        copy.make(prepared, version.info(StudyCopy.message(dataset, commit)), null, Runnable::run);
        return ResponseEntity.created(URI.create(StoreClient.path(prepared.study().name(), "/study"))).body(prepared.study());
    }

    /** The branch or the tag of the request. The result is null for the newest data, a commit and a time. */
    private Study.Grid selected(String dataset, Selector selector) {
        if (selector.tag() == null && (selector.branch() == null || selector.branch().equals(Selector.MAIN))) {
            return null;
        }
        return new Study.Grid(null, selector.branch(), selector.tag(), selector.branch() == null ? null : grids.titleOf(dataset, selector.branch()), List.of());
    }

    /** A calculated grid is only in a temporary branch. The study names its commit as the origin, thus this commit must stay. */
    // [impl->dsn~study-future-grid~1]
    private FutureGrids.Grid grid(String dataset, FutureGrids.Request request) {
        var grid = grids.of(dataset, request, users.forReading(dataset));
        if (!grid.leftOut().isEmpty()) {
            throw new VersionException(Code.MODEL_CONFLICT, "These projects do not agree with the grid, thus the study would not contain them: "
                    + grid.leftOut().stream().map(item -> item.project().toString()).collect(Collectors.joining(", "))
                    + ". The calculation of the future grid tells the reasons. Correct the projects, or select the other projects with the member projects.");
        }
        store.keep(dataset, grid.commit());
        return grid;
    }

    /** Tell what is missing for a calculation in a study. */
    // [impl->dsn~missing-inputs~2]
    @Needs(Right.READ)
    @GetMapping("/{dataset}/study/missing")
    ResponseEntity<MissingInputs.Report> missing(@PathVariable String dataset, HttpServletRequest request) {
        if (types.hasNoTimes(dataset)) {
            throw new VersionException(Code.INVALID, "Master data has no operating data, and no calculation is possible. Make a study from it.");
        }
        var context = ContextRequest.of(ContextRequest.parameters(request.getQueryString()));
        if (context.start() != null || context.version() != null || !context.models().isEmpty()) {
            throw new VersionException(Code.INVALID, "This request supports only the parameters mas and scenarioTime, and the parameters for a version.");
        }
        var commit = store.resolve(dataset, context.selector());
        var origin = store.graphOrEmpty(dataset, commit, Study.GRAPH);
        var report = missingInputs.find(dataset, context, commit, origin.isEmpty() ? null : Study.of(dataset, origin));
        return ResponseEntity.ok().eTag("\"" + commit + "\"").body(report);
    }
}
