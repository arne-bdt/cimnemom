package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.project.FutureGrids;
import io.github.arnebdt.cimnemom.nmm.project.Project;
import io.github.arnebdt.cimnemom.nmm.project.Projects.Step;
import io.github.arnebdt.cimnemom.nmm.project.Projects;
import io.github.arnebdt.cimnemom.nmm.project.Transfer;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The projects of a dataset, their checks, and the grid of the future. */
// [impl->dsn~project-records~2]
@RestController
@RequestMapping("/{dataset}/projects")
class ProjectController {

    /** @param choices the decisions about conflicts, or null */
    record Update(List<Transfer.Choice> choices) {
    }

    private final Projects projects;
    private final FutureGrids grids;
    private final Users users;

    ProjectController(Projects projects, FutureGrids grids, Users users) {
        this.projects = projects;
        this.grids = grids;
        this.users = users;
    }

    @Needs(Right.READ)
    @GetMapping
    List<Projects.View> list(@PathVariable String dataset, @RequestParam(required = false) String branch, @RequestParam(required = false) String object) {
        return projects.list(dataset, branch, object);
    }

    @Needs(Right.READ)
    @GetMapping("/{id}")
    Projects.View get(@PathVariable String dataset, @PathVariable UUID id) {
        return projects.get(dataset, id);
    }

    @Needs(Right.EDIT)
    @PostMapping
    ResponseEntity<Project> create(@PathVariable String dataset, @RequestBody Step step, HttpServletRequest http) {
        var project = projects.create(dataset, step, Requests.headers(http));
        return ResponseEntity.created(URI.create(StoreClient.path(dataset, "/projects/" + project.id()))).body(project);
    }

    @Needs(value = Right.EDIT, action = "project")
    @PostMapping("/{id}")
    Project change(@PathVariable String dataset, @PathVariable UUID id, @RequestBody Step step, HttpServletRequest http) {
        return projects.change(dataset, id, step, Requests.headers(http));
    }

    @Needs(value = Right.EDIT, action = "deletion")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable String dataset, @PathVariable UUID id) {
        projects.delete(dataset, id);
    }

    /** Use the newest data of the parent. */
    @Needs(value = Right.EDIT, action = "merge")
    @PostMapping("/{id}/update")
    Projects.Updated update(@PathVariable String dataset, @PathVariable UUID id, @RequestBody Update update, HttpServletRequest http) {
        Requests.requireValues("choices", update.choices());
        return projects.update(dataset, id, update.choices() == null ? List.of() : update.choices(), Requests.headers(http));
    }

    /** The calculation changes no permanent data. Thus a user who can only read can also use it. */
    @Needs(Right.READ)
    @PostMapping("/grid")
    FutureGrids.Grid grid(@PathVariable String dataset, @RequestBody FutureGrids.Request request) {
        Requests.requireValues("projects", request.projects());
        return grids.of(dataset, request, users.forReading(dataset));
    }
}
