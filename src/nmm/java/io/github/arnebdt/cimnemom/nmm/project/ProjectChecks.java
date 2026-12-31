package io.github.arnebdt.cimnemom.nmm.project;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.project.Finding.Check;
import io.github.arnebdt.cimnemom.nmm.project.Finding.Kind;
import io.github.arnebdt.cimnemom.nmm.project.Finding.Severity;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Compares the open projects with their parents and with each other, in the background. */
// [impl->dsn~project-checks~4]
@Component
public class ProjectChecks {

    private static final Logger LOG = LoggerFactory.getLogger(ProjectChecks.class);

    /** The result for one project alone. The comparison with other projects uses the index. */
    private record Own(UUID commit, UUID parent, Instant time, List<Finding> findings, ProjectIndex index, String problem) {

        boolean isFor(UUID head, UUID parentHead) {
            return problem == null && commit.equals(head) && parent.equals(parentHead);
        }
    }

    private record Key(String dataset, UUID project) {
        static Key of(String dataset, UUID project) {
            return new Key(dataset.toLowerCase(Locale.ROOT), project);
        }
    }

    /**
     * The result of all checks.
     *
     * @param commit   the version of the project, or null if there is no result at this time
     * @param parent   the version of the parent
     * @param isOld    true if the project or its parent has a newer version
     * @param isWaiting true if the service did not yet examine the newest version of a different open project. Then the comparison is not complete.
     * @param isLimited true if the user cannot see all findings, or if there are too many
     * @param problem  the reason why the service cannot compare the versions, or null
     * @param rules    tells to which grid the results of the rule sets apply
     * @param counts   the number of the findings for each check and each severity
     * @param findings the findings, or null in a list of projects
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Result(UUID commit, UUID parent, Instant time, boolean isOld, boolean isWaiting, boolean isLimited, String problem,
                  ProjectRules.State rules, Map<Check, Map<Severity, Long>> counts, List<Finding> findings) {
    }

    private final ProjectLog log;
    private final StoreClient store;
    private final WorkingDataCache workingData;
    private final Transfer transfer;
    private final ProjectRules rules;
    private final NmmSettings settings;
    private final int maxFindings;
    private final Map<Key, Own> known = new ConcurrentHashMap<>();
    private final Map<Key, Object> locks = new ConcurrentHashMap<>();
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("project-checks").daemon().factory());
    /** The comparisons of different projects at the same time. */
    private final ExecutorService workers;

    ProjectChecks(ProjectLog log, StoreClient store, WorkingDataCache workingData, Transfer transfer, ProjectRules rules, NmmSettings settings) {
        this.rules = rules;
        this.log = log;
        this.store = store;
        this.workingData = workingData;
        this.transfer = transfer;
        this.settings = settings;
        this.maxFindings = settings.projects().maxFindings();
        this.workers = Executors.newFixedThreadPool(settings.projects().checkThreads(), Thread.ofPlatform().name("project-check-", 0).daemon().factory());
    }

    @PostConstruct
    void start() {
        long interval = settings.projectInterval().toMillis();
        clock.scheduleWithFixedDelay(this::examine, interval, interval, TimeUnit.MILLISECONDS);
    }

    @PreDestroy
    void stop() {
        clock.shutdownNow();
        workers.shutdownNow();
    }

    private void examine() {
        try {
            var open = new HashSet<Key>();
            var tasks = new ArrayList<Callable<Void>>();
            for (var dataset : log.datasets()) {
                try {
                    var heads = store.branches(dataset);
                    for (var project : log.list(dataset)) {
                        if (project.isOpen()) {
                            open.add(Key.of(dataset, project.id()));
                            tasks.add(() -> {
                                examineQuietly(dataset, project, heads);
                                return null;
                            });
                        }
                    }
                } catch (StoreException e) {
                    LOG.debug("The service cannot examine the projects of {}", dataset, e);
                }
            }
            workers.invokeAll(tasks);
            known.keySet().retainAll(open);
            locks.keySet().retainAll(open);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            LOG.warn("The service cannot examine the projects", e);
        }
    }

    /** An error of one project does not stop the examination of the others. */
    private void examineQuietly(String dataset, Project project, Map<String, StoreClient.Ref> heads) {
        try {
            examine(dataset, project, heads);
        } catch (StoreException e) {
            LOG.debug("The service cannot examine the project {} of {}", project.id(), dataset, e);
        } catch (RuntimeException e) {
            LOG.warn("The service cannot examine the project {} of {}", project.id(), dataset, e);
        }
    }

    /** Compare a project with its parent, if one of them has a new version. */
    private Own examine(String dataset, Project project, Map<String, StoreClient.Ref> heads) {
        var key = Key.of(dataset, project.id());
        var head = heads.get(project.branch());
        var parent = heads.get(project.parent());
        if (head == null || parent == null) {
            return null;
        }
        synchronized (locks.computeIfAbsent(key, k -> new Object())) {
            var old = known.get(key);
            if (old != null && old.isFor(head.commit(), parent.commit())) {
                return old;
            }
            var next = calculate(dataset, head.commit(), parent.commit());
            known.put(key, next);
            return next;
        }
    }

    private Own calculate(String dataset, UUID head, UUID parent) {
        try {
            var prepared = transfer.prepare(dataset, store.changesSince(dataset, head, parent));
            var changes = prepared.since();
            var index = ProjectIndex.of(changes.changes(), part -> workingData.of(dataset, changes.base(), part.model()) == null || workingData.of(dataset, head, part.model()) == null);
            return new Own(head, parent, Instant.now(), transfer.calculate(dataset, prepared, parent, workingData.of(dataset, parent), List.of()).findings(), index, null);
        } catch (StoreException | VersionException e) {
            // For example, nobody loaded the branch.
            return new Own(head, parent, Instant.now(), List.of(), ProjectIndex.EMPTY, e instanceof StoreException error ? error.detail() : e.getMessage());
        } catch (RuntimeException e) {
            LOG.warn("The service cannot compare the versions {} and {} of {}", head, parent, dataset, e);
            return new Own(head, parent, Instant.now(), List.of(), ProjectIndex.EMPTY, "The service cannot compare the versions. See its log.");
        }
    }

    /** Examine one project now. */
    void refresh(String dataset, Project project) {
        if (project.isOpen()) {
            examine(dataset, project, store.branches(dataset));
        }
    }

    private static boolean isOld(Own own, StoreClient.Ref head, StoreClient.Ref parent) {
        return own == null || head == null || parent == null || !own.commit().equals(head.commit()) || !own.parent().equals(parent.commit());
    }

    /** The results for some projects. A project without an open status has no result. */
    Map<UUID, Result> results(String dataset, List<Project> all, List<Project> wanted, Map<String, StoreClient.Ref> heads, Access access, boolean hasFindings) {
        var open = all.stream().filter(Project::isOpen).toList();
        var entries = new ArrayList<ProjectIndex.Entry>();
        open.forEach(project -> {
            var own = known.get(Key.of(dataset, project.id()));
            if (own != null) {
                entries.add(new ProjectIndex.Entry(project.id(), own.index()));
            }
        });
        var byId = all.stream().collect(Collectors.toMap(Project::id, Function.identity()));
        var byBranch = new HashMap<String, Project>();
        open.forEach(project -> byBranch.put(project.branch(), project));
        var results = new HashMap<UUID, Result>();
        var waiting = open.stream().filter(project -> isOld(known.get(Key.of(dataset, project.id())), heads.get(project.branch()), heads.get(project.parent())))
                .map(Project::id).collect(Collectors.toSet());
        for (var project : wanted) {
            if (!project.isOpen()) {
                continue;
            }
            var own = known.get(Key.of(dataset, project.id()));
            var findings = new ArrayList<Finding>(dates(project, byId, byBranch));
            if (own != null) {
                findings.addAll(own.findings());
                findings.addAll(ProjectIndex.compare(new ProjectIndex.Entry(project.id(), own.index()), entries,
                        (one, other) -> isAncestor(byId.get(one), byId.get(other), byBranch) || isAncestor(byId.get(other), byId.get(one), byBranch)));
            }
            var ruled = rules.of(dataset, project, all, heads, access);
            findings.addAll(ruled.findings());
            var visible = findings.stream().filter(finding -> finding.graph() == null || access.canRead(finding.graph())).toList();
            var counts = new TreeMap<Check, Map<Severity, Long>>();
            visible.forEach(finding -> counts.computeIfAbsent(finding.check(), check -> new TreeMap<>()).merge(finding.severity(), 1L, Long::sum));
            boolean isOld = waiting.contains(project.id());
            results.put(project.id(), new Result(own == null ? null : own.commit(), own == null ? null : own.parent(), own == null ? null : own.time(),
                    isOld, waiting.size() > (isOld ? 1 : 0),
                    visible.size() < findings.size() || ruled.isLimited() || hasFindings && visible.size() > maxFindings, own == null ? null : own.problem(), ruled.state(), counts,
                    hasFindings ? visible.stream().sorted((a, b) -> a.severity().compareTo(b.severity())).limit(maxFindings).toList() : null));
        }
        return results;
    }

    /** Tell if the branch of a project comes from a different project. */
    static boolean isAncestor(Project ancestor, Project project, Map<String, Project> byBranch) {
        var done = new HashSet<String>();
        for (var next = byBranch.get(project.parent()); next != null && done.add(next.branch()); next = byBranch.get(next.parent())) {
            if (next.id().equals(ancestor.id())) {
                return true;
            }
        }
        return false;
    }

    private static List<Finding> dates(Project project, Map<UUID, Project> byId, Map<String, Project> byBranch) {
        var findings = new ArrayList<Finding>();
        if (!project.target().isAfter(LocalDate.now(ZoneOffset.UTC))) {
            findings.add(Finding.ofDates(Kind.DUE, null));
        }
        var needed = new HashMap<UUID, Project>();
        project.needs().stream().map(byId::get).filter(other -> other != null).forEach(other -> needed.put(other.id(), other));
        var parent = byBranch.get(project.parent());
        if (parent != null) {
            needed.put(parent.id(), parent);
        }
        needed.values().forEach(other -> {
            if (other.status() == Project.Status.CANCELLED) {
                findings.add(Finding.ofDates(Kind.NEEDS_CANCELLED, other.id()));
            } else if (other.isOpen() && other.target().isAfter(project.target())) {
                findings.add(Finding.ofDates(Kind.NEEDS_LATER, other.id()));
            }
        });
        return findings;
    }

    /** The open projects that change one of the objects. */
    List<Project> changing(String dataset, List<Project> projects, Set<String> objects, Access access) {
        return projects.stream().filter(Project::isOpen).filter(project -> {
            var own = known.get(Key.of(dataset, project.id()));
            return own != null && own.index().contains(objects, access::canRead);
        }).toList();
    }
}
