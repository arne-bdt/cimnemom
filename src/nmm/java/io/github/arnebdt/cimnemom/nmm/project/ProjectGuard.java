package io.github.arnebdt.cimnemom.nmm.project;

import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.change.BranchGuard;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges.Content;
import io.github.arnebdt.cimnemom.nmm.project.Project.Entry;
import io.github.arnebdt.cimnemom.nmm.project.Project.Status;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Keeps the status of a project and the content of its branch consistent. */
// [impl->dsn~project-status~3]
@Component
class ProjectGuard implements BranchGuard {

    private final ProjectLog log;
    private final StoreClient store;
    private final Transfer transfer;
    private final WorkingDataCache workingData;

    ProjectGuard(ProjectLog log, StoreClient store, Transfer transfer, WorkingDataCache workingData) {
        this.transfer = transfer;
        this.workingData = workingData;
        this.log = log;
        this.store = store;
    }

    @Override
    public void beforeChange(String dataset, String branch) {
        log.ofBranch(dataset, branch).filter(project -> project.status() == Status.IN_OPERATION).ifPresent(project -> {
            throw new VersionException(Code.PRECONDITION_FAILED, "The project \"" + project.title() + "\" is in operation. Nobody can change its branch " + branch + " now.");
        });
    }

    // [impl->dsn~master-data-later-file~1]
    @Override
    public boolean hasProject(String dataset, String branch) {
        return log.ofBranch(dataset, branch).isPresent();
    }

    /**
     * A commit can be in many branches. It belongs to a project if somebody made it for this project: the branch was the first
     * one with this commit, and the parent does not contain it.
     */
    // [impl->dsn~project-status~3]
    @Override
    public List<String> branchesOf(String dataset, UUID commit, String into) {
        var projects = log.list(dataset).stream().filter(project -> !project.closed() && project.parent().equals(into)).toList();
        if (projects.isEmpty()) {
            return List.of();
        }
        if (store.contains(dataset, store.head(dataset, into), commit)) {
            return List.of();
        }
        var origin = store.origin(dataset, commit);
        return projects.stream().map(Project::branch).filter(branch -> origin.filter(branch::equals).isPresent()).toList();
    }

    @Override
    public void beforeMerge(String dataset, String branch, UUID commit, String into) {
        log.ofBranch(dataset, branch).filter(project -> project.parent().equals(into)).ifPresent(project -> {
            if (project.status() == Status.CANCELLED) {
                throw new VersionException(Code.PRECONDITION_FAILED, "The project \"" + project.title() + "\" is cancelled. Set its status to PLANNED before the merge.");
            }
        });
    }

    @Override
    public boolean isProject(String dataset, String from, UUID commit, String into) {
        var branches = log.list(dataset).stream().filter(project -> !project.closed() && project.parent().equals(into)).map(Project::branch).toList();
        if (branches.isEmpty() || branches.contains(from)) {
            return !branches.isEmpty();
        }
        var heads = store.branches(dataset);
        return branches.stream().anyMatch(branch -> heads.containsKey(branch) && heads.get(branch).commit().equals(commit)) || !branchesOf(dataset, commit, into).isEmpty();
    }

    // [impl->dsn~master-data-projects~2]
    @Override
    public Content changesOfProject(String dataset, UUID commit, UUID head) {
        return transfer.merge(dataset, store.changesSince(dataset, commit, head), head, workingData.of(dataset, head)).requireNoConflict();
    }

    @Override
    public void merged(String dataset, String branch, String into, UUID commit, String author) {
        log.ofBranch(dataset, branch).filter(project -> project.isOpen() && project.parent().equals(into)).ifPresent(project -> {
            var time = Instant.now();
            log.update(dataset, project.id(), current -> current.inOperation(commit, new Entry(time, author, null, Status.IN_OPERATION, commit, null)));
            // The parent of the parent contains the changes now.
            for (var other : log.list(dataset)) {
                if (other.isOpen() && other.parent().equals(branch)) {
                    log.update(dataset, other.id(), current -> {
                        var old = current.details();
                        return current.with(new Project.Details(old.title(), old.description(), old.target(), old.responsible(), old.type(), old.group(), into, old.needs()))
                                .withStatus(current.status(), current.agreed(), new Entry(time, author, Map.of("parent", into), null, null, null));
                    });
                }
            }
        });
    }

    @Override
    public void branchDeleted(String dataset, String branch, String author) {
        log.ofBranch(dataset, branch).ifPresent(project -> log.update(dataset, project.id(), current -> current.withoutBranch(
                new Entry(Instant.now(), author, null, current.status().isOpen() ? Status.CANCELLED : null, null, "The branch " + branch + " was deleted."))));
    }

    @Override
    public void datasetDeleted(String dataset) {
        log.delete(dataset);
    }
}
