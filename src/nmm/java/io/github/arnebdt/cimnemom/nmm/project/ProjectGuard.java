package io.github.arnebdt.cimnemom.nmm.project;

import io.github.arnebdt.cimnemom.nmm.change.BranchGuard;
import io.github.arnebdt.cimnemom.nmm.project.Project.Entry;
import io.github.arnebdt.cimnemom.nmm.project.Project.Status;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Keeps the status of a project and the content of its branch consistent. */
// [impl->dsn~project-status~1]
@Component
class ProjectGuard implements BranchGuard {

    private final ProjectLog log;
    private final StoreClient store;
    private final Transfer transfer;

    ProjectGuard(ProjectLog log, StoreClient store, Transfer transfer) {
        this.log = log;
        this.store = store;
        this.transfer = transfer;
    }

    @Override
    public void beforeChange(String dataset, String branch) {
        log.ofBranch(dataset, branch).filter(project -> project.status() == Status.IN_OPERATION).ifPresent(project -> {
            throw new VersionException(Code.PRECONDITION_FAILED, "The project \"" + project.title() + "\" is in operation. Nobody can change its branch " + branch + " now.");
        });
    }

    @Override
    public void beforeMerge(String dataset, String branch, String into) {
        log.ofBranch(dataset, branch).filter(project -> project.parent().equals(into)).ifPresent(project -> {
            if (project.status() == Status.CANCELLED) {
                throw new VersionException(Code.PRECONDITION_FAILED, "The project \"" + project.title() + "\" is cancelled. Set its status to PLANNED before the merge.");
            }
            var target = store.head(dataset, into);
            if (project.isOpen() && transfer.needsNewerModel(dataset, store.changesSince(dataset, store.head(dataset, branch), target), target)) {
                throw new VersionException(Code.PRECONDITION_FAILED, "The branch " + into + " has a newer model than the project \"" + project.title()
                        + "\". After a merge, the newer model would not contain the project. First use the newest data of the parent in the project.");
            }
        });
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
