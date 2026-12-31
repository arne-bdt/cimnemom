package io.github.arnebdt.cimnemom.nmm.project;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.access.DatasetType;
import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.project.Project.Details;
import io.github.arnebdt.cimnemom.nmm.project.Project.Entry;
import io.github.arnebdt.cimnemom.nmm.project.Project.Status;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException.Conflict;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

/** The projects of a dataset: their properties, their status, and the newest data of the parent. */
@Component
public class Projects {

    private static final int MAX_WORDS = 200;
    private static final int MAX_TEXT = 10_000;

    /**
     * New values for a project. A member that is null does not change, and an empty text removes the value.
     *
     * @param branch only for a new project: a branch that exists, or the name of a new one. Without it, the service makes a name from the title.
     * @param commit only for the status AGREED: the version that the user read
     */
    public record Step(String branch, String title, String description, LocalDate target, String responsible, String type, String group, String parent,
                List<UUID> needs, Status status, UUID commit, String comment) {
    }

    /**
     * A project with its results.
     *
     * @param head                    the newest commit of the branch, or null
     * @param isChangedAfterAgreement true if the branch has a newer version than the one that somebody agreed to
     * @param checks                  the results, or null if the project is not open
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record View(Project project, UUID head, boolean isChangedAfterAgreement, ProjectChecks.Result checks) {
    }

    /** @param commit the newest commit of the branch. It is the old one if the project has the newest data of its parent. */
    public record Updated(UUID commit, boolean isChanged) {
    }

    private final int maxNeeds;
    private final ProjectLog log;
    private final ProjectChecks checks;
    private final Transfer transfer;
    private final ModelChanges changes;
    private final StoreClient store;
    private final Users users;
    private final DatasetTypes types;
    private final SavingImports imports;

    Projects(ProjectLog log, ProjectChecks checks, Transfer transfer, ModelChanges changes, StoreClient store, Users users, SavingImports imports, NmmSettings settings,
             DatasetTypes types) {
        this.types = types;
        this.maxNeeds = settings.projects().maxNeeds();
        this.imports = imports;
        this.log = log;
        this.checks = checks;
        this.transfer = transfer;
        this.changes = changes;
        this.store = store;
        this.users = users;
    }

    private Project find(String dataset, UUID id) {
        return log.get(dataset, id).orElseThrow(() -> ProjectLog.unknown(id));
    }

    /**
     * The projects from old to new.
     *
     * @param object only the open projects that change this object, or null for all
     */
    public List<View> list(String dataset, String branch, String object) {
        var all = log.list(dataset);
        var wanted = object == null ? all : checks.changing(dataset, all, Set.of(object), users.forReading(dataset));
        return views(dataset, all, branch == null ? wanted : wanted.stream().filter(project -> project.branch().equals(branch) && !project.closed()).toList(), false);
    }

    /** The open projects that change one of the objects. */
    // [impl->dsn~move-effects~2]
    public List<Project> changing(String dataset, Set<String> objects) {
        return checks.changing(dataset, log.list(dataset), objects, users.forReading(dataset));
    }

    /** One project with all findings. The service examines it now if there is a new version. */
    public View get(String dataset, UUID id) {
        var project = find(dataset, id);
        checks.refresh(dataset, project);
        return views(dataset, log.list(dataset), List.of(project), true).getFirst();
    }

    private List<View> views(String dataset, List<Project> all, List<Project> wanted, boolean hasFindings) {
        if (wanted.isEmpty()) {
            return List.of();
        }
        var heads = store.branches(dataset);
        var results = checks.results(dataset, all, wanted, heads, users.forReading(dataset), hasFindings);
        return wanted.stream().map(project -> {
            var head = project.closed() || !heads.containsKey(project.branch()) ? null : heads.get(project.branch()).commit();
            return new View(project, head, project.status() == Status.AGREED && !project.agreed().equals(head), results.get(project.id()));
        }).toList();
    }

    // [impl->dsn~project-records~2]
    public Project create(String dataset, Step step, HttpHeaders headers) {
        if (types.of(dataset) == DatasetType.STUDY) {
            throw new VersionException(Code.INVALID, "A study cannot have new projects. Make the project in the master data.");
        }
        if (step.status() != null && step.status() != Status.PLANNED) {
            throw new VersionException(Code.INVALID, "A new project has the status PLANNED.");
        }
        var details = apply(new Details(null, null, null, null, null, null, Selector.MAIN, List.of()), step);
        if (details.title() == null || details.target() == null) {
            throw new VersionException(Code.INVALID, "The request needs the members title and target.");
        }
        var heads = store.branches(dataset);
        var branch = step.branch() == null || step.branch().isBlank() ? freeName(details.title(), heads.keySet()) : step.branch().strip();
        if (branch.equals(Selector.MAIN) || users.isProtected(branch) || isTemporary(branch) || branch.equals(details.parent())) {
            throw new VersionException(Code.INVALID, "A project needs a branch of its own. It cannot use the branch " + branch + ".");
        }
        var now = Instant.now();
        var id = Uuid7.create(now);
        examine(dataset, id, branch, details);
        var project = Project.of(id, branch, details, new Entry(now, author(headers), null, Status.PLANNED, null, text(step.comment(), "comment", MAX_TEXT)));
        if (log.ofBranch(dataset, branch).isPresent()) {
            throw ProjectLog.exists(project);
        }
        if (!heads.containsKey(branch)) {
            changes.createBranch(dataset, branch, details.parent(), headers);
        }
        log.add(dataset, project);
        return project;
    }

    private static boolean isTemporary(String branch) {
        return new Selector(branch, null, null, null).isTemporary();
    }

    /** Make the name of a branch from a title. */
    private static String freeName(String title, Set<String> used) {
        var plain = Normalizer.normalize(title.replace("ß", "ss"), Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        var start = "project-" + (plain.length() > 60 ? plain.substring(0, 60).replaceAll("-$", "") : plain);
        var name = start.replaceAll("-$", "");
        var lower = used.stream().map(other -> other.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        for (int i = 2; lower.contains(name); i++) {
            name = start + "-" + i;
        }
        return name;
    }

    private static String text(String text, String name, int limit) {
        var clean = text == null ? "" : text.replace("\0", "").strip();
        if (clean.length() > limit) {
            throw new VersionException(Code.INVALID, "The member " + name + " has more than " + limit + " characters.");
        }
        return clean.isEmpty() ? null : clean;
    }

    private static String next(String old, String value, String name, int limit) {
        return value == null ? old : text(value, name, limit);
    }

    private static Details apply(Details old, Step step) {
        var title = next(old.title(), step.title(), "title", MAX_WORDS);
        var parent = next(old.parent(), step.parent(), "parent", MAX_WORDS);
        return new Details(title == null ? old.title() : title, next(old.description(), step.description(), "description", MAX_TEXT),
                step.target() == null ? old.target() : step.target(), next(old.responsible(), step.responsible(), "responsible", MAX_WORDS),
                next(old.type(), step.type(), "type", MAX_WORDS), next(old.group(), step.group(), "group", MAX_WORDS), parent == null ? Selector.MAIN : parent,
                step.needs() == null ? old.needs() : step.needs().stream().filter(Objects::nonNull).distinct().toList());
    }

    /** The parent and the other projects must exist, and no project can wait for itself. */
    private void examine(String dataset, UUID id, String branch, Details details) {
        if (isTemporary(details.parent()) || !store.branches(dataset).containsKey(details.parent())) {
            throw new VersionException(Code.INVALID, "The parent must be a branch that exists and that is not temporary: " + details.parent());
        }
        if (details.needs().size() > maxNeeds) {
            throw new VersionException(Code.INVALID, "A project can need " + maxNeeds + " other projects at most. An administrator can increase the setting nmm.projects.max-needs.");
        }
        var all = log.list(dataset);
        var byId = all.stream().collect(Collectors.toMap(Project::id, project -> project));
        details.needs().stream().filter(other -> !byId.containsKey(other)).findFirst().ifPresent(other -> {
            throw ProjectLog.unknown(other);
        });
        var byBranch = all.stream().filter(project -> !project.closed()).collect(Collectors.toMap(Project::branch, project -> project));
        var done = new HashSet<UUID>();
        var next = new ArrayDeque<UUID>(details.needs());
        if (details.parent().equals(branch)) {
            next.add(id);
        } else if (byBranch.containsKey(details.parent())) {
            next.add(byBranch.get(details.parent()).id());
        }
        while (!next.isEmpty()) {
            var other = next.pop();
            if (other.equals(id)) {
                throw new VersionException(Code.INVALID, "The project would wait for itself, directly or through other projects.");
            }
            var project = byId.get(other);
            if (project != null && done.add(other)) {
                next.addAll(project.needs());
                if (byBranch.containsKey(project.parent())) {
                    next.add(byBranch.get(project.parent()).id());
                }
            }
        }
    }

    private static String author(HttpHeaders headers) {
        return new Commit.Info(VersionHeaders.decode(headers.getFirst(VersionHeaders.AUTHOR)), "").author();
    }

    /** The changed members as text for the history. */
    private static Map<String, String> differences(Details old, Details next) {
        var result = new TreeMap<String, String>();
        put(result, "title", old.title(), next.title());
        put(result, "description", old.description(), next.description());
        put(result, "target", old.target(), next.target());
        put(result, "responsible", old.responsible(), next.responsible());
        put(result, "type", old.type(), next.type());
        put(result, "group", old.group(), next.group());
        put(result, "parent", old.parent(), next.parent());
        put(result, "needs", old.needs(), next.needs());
        return result;
    }

    private static void put(Map<String, String> result, String name, Object old, Object next) {
        if (!Objects.equals(old, next)) {
            result.put(name, next == null ? "" : next instanceof List<?> list ? list.stream().map(String::valueOf).collect(Collectors.joining(" ")) : next.toString());
        }
    }

    private static void requireStep(Project project, Status next) {
        if (project.closed()) {
            throw new VersionException(Code.PRECONDITION_FAILED, "Somebody deleted the branch of this project. Nobody can change the project now.");
        }
        if (project.status() == Status.IN_OPERATION || next != null && !project.status().canBecome(next)) {
            throw new VersionException(Code.PRECONDITION_FAILED, "The project has the status " + project.status() + ". This step is not possible now.");
        }
    }

    // [impl->dsn~project-status~3]
    public Project change(String dataset, UUID id, Step step, HttpHeaders headers) {
        if (step.branch() != null) {
            throw new VersionException(Code.INVALID, "Nobody can change the branch of a project.");
        }
        var project = find(dataset, id);
        requireStep(project, step.status());
        var comment = text(step.comment(), "comment", MAX_TEXT);
        if (step.status() == Status.AGREED) {
            users.requireMerge(dataset, project.parent());
            if (step.commit() == null) {
                throw new VersionException(Code.INVALID, "An agreement needs the member commit with the version that you read.");
            }
            imports.requireSaved(step.commit());
            if (!store.head(dataset, project.branch()).equals(step.commit())) {
                throw new VersionException(Code.PRECONDITION_FAILED, "The branch " + project.branch() + " has a new version. Read its changes before you agree.");
            }
        }
        if (step.parent() != null || step.needs() != null) {
            examine(dataset, id, project.branch(), apply(project.details(), step));
        }
        var author = author(headers);
        return log.update(dataset, id, current -> {
            // A different user can be faster.
            requireStep(current, step.status());
            var next = apply(current.details(), step);
            var values = differences(current.details(), next);
            if (values.isEmpty() && step.status() == null && comment == null) {
                return current;
            }
            var status = step.status() == null ? current.status() : step.status();
            var agreed = status != Status.AGREED ? null : step.status() == Status.AGREED ? step.commit() : current.agreed();
            return current.with(next).withStatus(status, agreed, new Entry(Instant.now(), author, values, step.status(), step.status() == Status.AGREED ? agreed : null, comment));
        });
    }

    /** Delete the description of a project. Its branch and its changes stay. */
    public void delete(String dataset, UUID id) {
        var project = find(dataset, id);
        if (project.status() == Status.IN_OPERATION) {
            throw new VersionException(Code.PRECONDITION_FAILED, "The project is in operation. It is a part of the history, thus nobody can delete it.");
        }
        log.list(dataset).stream().filter(other -> other.needs().contains(id)).findFirst().ifPresent(other -> {
            throw new VersionException(Code.PRECONDITION_FAILED, "The project \"" + other.title() + "\" needs this project.");
        });
        log.delete(dataset, id);
    }

    /**
     * Put the changes of the project on top of the newest version of its parent.
     *
     * @param choices the decisions about conflicts. If a conflict has no decision, nothing changes.
     */
    // [impl->dsn~project-update~1]
    public Updated update(String dataset, UUID id, List<Transfer.Choice> choices, HttpHeaders headers) {
        var project = find(dataset, id);
        requireStep(project, null);
        headers.remove(HttpHeaders.IF_MATCH);
        if (headers.getFirst(VersionHeaders.MESSAGE) == null) {
            headers.set(VersionHeaders.MESSAGE, VersionHeaders.encode("Use the newest data of " + project.parent() + " in the project " + project.title()));
        }
        return ModelChanges.repeat(dataset, project.branch(), false, () -> {
            var head = store.head(dataset, project.branch());
            var parent = store.head(dataset, project.parent());
            if (store.contains(dataset, head, parent)) {
                return new Updated(head, false);
            }
            var next = parent;
            if (store.contains(dataset, parent, head)) {
                changes.follow(dataset, project.branch(), head, parent, headers);
            } else {
                var result = transfer.calculate(dataset, store.changesSince(dataset, head, parent), parent, choices);
                if (!result.conflicts().isEmpty()) {
                    throw users.forReading(dataset).visible(new VersionException(Code.MERGE_CONFLICT, "The project and its parent changed the same data in different ways.",
                            result.conflicts().stream().map(finding -> new Conflict(finding.graph(), finding.subject(), finding.predicate())).toList()));
                }
                next = changes.putOnTop(dataset, project.branch(), head, project.parent(), parent, result.content(), choices.isEmpty(), headers);
            }
            var commit = next;
            if (choices.isEmpty()) {
                // The project itself is the same. Thus the agreement also applies to the new version.
                log.update(dataset, id, current -> current.status() != Status.AGREED || !head.equals(current.agreed()) ? current
                        : current.withStatus(Status.AGREED, commit, new Entry(Instant.now(), author(headers), null, null, commit, "The project uses the newest data of its parent.")));
            }
            return new Updated(commit, true);
        });
    }
}
