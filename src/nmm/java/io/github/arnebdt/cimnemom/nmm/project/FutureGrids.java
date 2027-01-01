package io.github.arnebdt.cimnemom.nmm.project;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.project.Project.Status;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Calculates the grid for a date in the future: a branch together with projects. */
// [impl->dsn~future-grid~3]
@Component
public class FutureGrids {

    /** If two projects have the same date, the agreed one is more important. */
    private static final Comparator<Project> ORDER = Comparator.comparing(Project::target).thenComparing(project -> project.status() != Status.AGREED)
            .thenComparing(project -> project.id().toString());

    /**
     * What a client asks for.
     *
     * @param date     the grid contains the projects with a target up to this date
     * @param planned  if true, the grid also contains projects that nobody agreed to
     * @param projects exactly these projects, or null. Then the date and the status are not important.
     * @param from     the branch at the start. The default is main.
     */
    public record Request(LocalDate date, Boolean planned, List<UUID> projects, String from) {
    }

    public enum Reason {
        /** The changes do not agree with the grid at this date. */
        CONFLICT,
        /** A project that must be ready before is not in the grid. */
        NEEDS_OTHER
    }

    public record LeftOut(UUID project, Reason reason, @JsonInclude(JsonInclude.Include.NON_NULL) UUID needs, List<Finding> findings) {
    }

    /**
     * @param branch   a temporary branch with the result. All functions for data can use it.
     * @param projects the projects in the result, in their sequence
     */
    public record Grid(String branch, UUID commit, List<UUID> projects, List<LeftOut> leftOut) {

        Grid visible(Access access) {
            return new Grid(branch, commit, projects, leftOut.stream().map(item -> new LeftOut(item.project(), item.reason(), item.needs(),
                    item.findings().stream().filter(finding -> finding.graph() == null || access.canRead(finding.graph())).toList())).toList());
        }
    }

    /**
     * One project in a result.
     *
     * @param commit  the version of the result with this project and all projects before
     * @param models  the working data that the project changes there
     * @param objects the objects that the project changes there
     */
    record Step(UUID project, UUID commit, Set<Node> models, Set<Node> objects) {
    }

    private record Calculated(Grid grid, List<Step> steps) {
    }

    /**
     * The grid with all open projects, also those without an agreement.
     *
     * @param dates the date when the grid contains each project. It is later than the target date if a necessary project is later.
     */
    record Stages(UUID start, List<Step> steps, Map<UUID, LocalDate> dates, Set<UUID> leftOut) {
    }

    /** The versions that a result depends on. */
    private record Key(String dataset, UUID start, Map<UUID, UUID> commits, List<UUID> sequence, Map<UUID, List<UUID>> needs) {
    }

    private record NewBranch(String from, boolean temporary) {
    }

    /** Each result needs memory in the store. */
    private final int maxGrids;
    private final ProjectLog log;
    private final StoreClient store;
    private final Transfer transfer;
    private final ModelChanges changes;
    private final WorkingDataCache workingData;
    private final Map<Key, Calculated> grids = new LinkedHashMap<>(16, 0.75f, true);
    private final Map<String, Object> locks = new ConcurrentHashMap<>();

    FutureGrids(ProjectLog log, StoreClient store, Transfer transfer, ModelChanges changes, WorkingDataCache workingData, NmmSettings settings) {
        this.maxGrids = settings.projects().futureGrids();
        this.workingData = workingData;
        this.log = log;
        this.store = store;
        this.transfer = transfer;
        this.changes = changes;
    }

    public Grid of(String dataset, Request request, Access access) {
        var from = request.from() == null ? Selector.MAIN : request.from();
        if (request.date() == null && request.projects() == null) {
            throw new VersionException(Code.INVALID, "The request needs the member date or projects.");
        }
        var all = log.list(dataset);
        var byId = byId(all);
        if (request.projects() != null) {
            request.projects().stream().filter(id -> !byId.containsKey(id)).findFirst().ifPresent(id -> {
                throw ProjectLog.unknown(id);
            });
        }
        var byBranch = byBranch(all);
        var heads = store.branches(dataset);
        if (!heads.containsKey(from)) {
            throw new VersionException(Code.NOT_FOUND, "There is no branch " + from);
        }
        var selected = all.stream().filter(Project::isOpen).filter(project -> heads.containsKey(project.branch()) && isBelow(project, from, byBranch))
                .filter(project -> request.projects() != null ? request.projects().contains(project.id()) : isUpTo(project, request)).sorted(ORDER).toList();
        return calculate(dataset, heads, from, sequence(selected, byId, byBranch), byId, byBranch).grid().visible(access);
    }

    private static boolean isUpTo(Project project, Request request) {
        return !project.target().isAfter(request.date()) && (project.status() == Status.AGREED || Boolean.TRUE.equals(request.planned()));
    }

    /**
     * The titles of the projects up to the date of a request that a grid does not contain. A client can select the projects itself, for example after a
     * calculation that left out a project. Without a date, nobody knows which projects are absent.
     */
    // [impl->dsn~study-origin-grid~1]
    public List<String> absent(String dataset, Request request, List<UUID> projects) {
        if (request.date() == null) {
            return List.of();
        }
        var all = log.list(dataset);
        var byBranch = byBranch(all);
        var from = request.from() == null ? Selector.MAIN : request.from();
        return all.stream().filter(project -> project.isOpen() && !project.closed() && isBelow(project, from, byBranch) && isUpTo(project, request) && !projects.contains(project.id()))
                .sorted(ORDER).map(Project::title).toList();
    }

    /** The title of the project with this branch, or null. */
    public String titleOf(String dataset, String branch) {
        return log.ofBranch(dataset, branch).filter(project -> !project.closed()).map(Project::title).orElse(null);
    }

    private static Map<UUID, Project> byId(List<Project> all) {
        return all.stream().collect(Collectors.toMap(Project::id, Function.identity()));
    }

    private static Map<String, Project> byBranch(List<Project> all) {
        return all.stream().filter(project -> !project.closed()).collect(Collectors.toMap(Project::branch, Function.identity()));
    }

    /** Add all open projects to a branch, in the sequence in which the grid will contain them. */
    // [impl->dsn~project-rules~5]
    Stages stages(String dataset, List<Project> all, Map<String, StoreClient.Ref> heads, String from) {
        var byId = byId(all);
        var byBranch = byBranch(all);
        var selected = all.stream().filter(Project::isOpen).filter(project -> heads.containsKey(project.branch()) && isBelow(project, from, byBranch)).sorted(ORDER).toList();
        var dates = new HashMap<UUID, LocalDate>();
        var sequence = sequence(selected, byId, byBranch);
        sequence.forEach(project -> dates.put(project.id(), needs(project, byId, byBranch).stream().map(other -> dates.get(other.id())).filter(Objects::nonNull)
                .filter(date -> date.isAfter(project.target())).max(Comparator.naturalOrder()).orElse(project.target())));
        var result = calculate(dataset, heads, from, sequence.stream().sorted(Comparator.comparing(project -> dates.get(project.id()))).toList(), byId, byBranch);
        return new Stages(heads.get(from).commit(), result.steps(), dates, result.grid().leftOut().stream().map(LeftOut::project).collect(Collectors.toSet()));
    }

    private Calculated calculate(String dataset, Map<String, StoreClient.Ref> heads, String from, List<Project> sequence, Map<UUID, Project> byId, Map<String, Project> byBranch) {
        var commits = new HashMap<UUID, UUID>();
        sequence.forEach(project -> commits.put(project.id(), project.status() == Status.AGREED ? project.agreed() : heads.get(project.branch()).commit()));
        var needs = new HashMap<UUID, List<UUID>>();
        sequence.forEach(project -> needs.put(project.id(), needs(project, byId, byBranch).stream().filter(other -> other.status() != Status.IN_OPERATION)
                .map(Project::id).toList()));
        var key = new Key(dataset.toLowerCase(Locale.ROOT), heads.get(from).commit(), commits, sequence.stream().map(Project::id).toList(), needs);
        synchronized (locks.computeIfAbsent(key.dataset(), name -> new Object())) {
            var known = known(dataset, key);
            var grid = known != null ? known : calculate(dataset, key, sequence, byBranch);
            remember(key, grid);
            return grid;
        }
    }

    /** Tell if the changes of a project come into a branch, directly or through other projects. */
    private static boolean isBelow(Project project, String branch, Map<String, Project> byBranch) {
        var done = new HashSet<String>();
        for (var next = project; next != null && done.add(next.branch()); next = byBranch.get(next.parent())) {
            if (next.parent().equals(branch)) {
                return true;
            }
        }
        return false;
    }

    private static List<Project> needs(Project project, Map<UUID, Project> byId, Map<String, Project> byBranch) {
        var result = new ArrayList<Project>();
        var parent = byBranch.get(project.parent());
        if (parent != null) {
            result.add(parent);
        }
        project.needs().stream().map(byId::get).filter(other -> other != null && !result.contains(other)).forEach(result::add);
        return result;
    }

    /** Each project comes after the projects that it needs. */
    private static List<Project> sequence(List<Project> selected, Map<UUID, Project> byId, Map<String, Project> byBranch) {
        var result = new ArrayList<Project>();
        selected.forEach(project -> add(project, selected, byId, byBranch, new HashSet<>(), result));
        return result;
    }

    private static void add(Project project, List<Project> selected, Map<UUID, Project> byId, Map<String, Project> byBranch, HashSet<UUID> path, List<Project> result) {
        if (selected.contains(project) && !result.contains(project) && path.add(project.id())) {
            needs(project, byId, byBranch).forEach(other -> add(other, selected, byId, byBranch, path, result));
            result.add(project);
        }
    }

    /** A result that still exists and that nobody changed. The store deletes a branch that nobody used for one day. */
    private Calculated known(String dataset, Key key) {
        Calculated grid;
        synchronized (grids) {
            grid = grids.get(key);
        }
        try {
            return grid != null && store.head(dataset, grid.grid().branch()).equals(grid.grid().commit()) ? grid : null;
        } catch (StoreException e) {
            return null;
        }
    }

    private void remember(Key key, Calculated grid) {
        var old = new HashMap<Key, Calculated>();
        synchronized (grids) {
            grids.put(key, grid);
            var iterator = grids.entrySet().iterator();
            while (grids.size() > maxGrids) {
                var next = iterator.next();
                old.put(next.getKey(), next.getValue());
                iterator.remove();
            }
        }
        old.forEach((oldKey, oldGrid) -> delete(oldKey.dataset(), oldGrid.grid().branch()));
    }

    private void delete(String dataset, String branch) {
        try {
            store.send(HttpMethod.DELETE, StoreClient.path(dataset, "/version/branches/" + StoreClient.encode(branch)), new HttpHeaders(), null).close();
        } catch (StoreException e) {
            // The branch does not exist now.
        }
    }

    private Calculated calculate(String dataset, Key key, List<Project> sequence, Map<String, Project> byBranch) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String branch;
        try (var answer = store.send(HttpMethod.POST, StoreClient.path(dataset, "/version/branches"), headers,
                JsonMapper.shared().writeValueAsBytes(new NewBranch(key.start().toString(), true)))) {
            branch = answer.json(StoreClient.Ref.class).name();
        }
        try {
            var head = key.start();
            var now = new HashMap<>(workingData.of(dataset, head));
            var added = new ArrayList<UUID>();
            var steps = new ArrayList<Step>();
            var leftOut = new ArrayList<LeftOut>();
            for (var project : sequence) {
                var missing = key.needs().get(project.id()).stream().filter(id -> !added.contains(id)).findFirst();
                if (missing.isPresent()) {
                    leftOut.add(new LeftOut(project.id(), Reason.NEEDS_OTHER, missing.get(), List.of()));
                    continue;
                }
                var commit = key.commits().get(project.id());
                var parent = byBranch.get(project.parent());
                var since = store.changesSince(dataset, commit, parent == null || parent.status() == Status.IN_OPERATION ? key.start() : key.commits().get(parent.id()));
                var result = transfer.merge(dataset, since, head, now);
                if (!result.conflicts().isEmpty()) {
                    leftOut.add(new LeftOut(project.id(), Reason.CONFLICT, null, result.conflicts()));
                    continue;
                }
                if (!result.content().changes().isEmpty()) {
                    head = changes.addCalculated(dataset, branch, head, commit, result.content(), "Add the project " + project.title());
                    for (var graph : result.content().changes().graphs().keySet()) {
                        var part = Part.of(graph);
                        if (part.isPresent()) {
                            var data = workingData.of(dataset, head, part.get().model());
                            if (data == null) {
                                now.remove(part.get().model());
                            } else {
                                now.put(part.get().model(), data);
                            }
                        }
                    }
                }
                added.add(project.id());
                var models = result.content().changes().graphs().keySet().stream().flatMap(graph -> Part.of(graph).stream()).map(Part::model).collect(Collectors.toSet());
                steps.add(new Step(project.id(), head, models, models.stream().map(result.content().changes().graphs()::get).filter(Objects::nonNull)
                        .flatMap(change -> Stream.concat(change.additions().stream(), change.deletions().stream())).map(Triple::getSubject).collect(Collectors.toSet())));
            }
            return new Calculated(new Grid(branch, head, added, leftOut), steps);
        } catch (RuntimeException e) {
            delete(dataset, branch);
            throw e;
        }
    }
}
