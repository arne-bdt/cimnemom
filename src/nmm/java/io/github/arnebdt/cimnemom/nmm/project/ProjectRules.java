package io.github.arnebdt.cimnemom.nmm.project;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.cache.ProfileCache;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Roles;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Mode;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.RuleSet;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Trigger;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.project.FutureGrids.Step;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationResults;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationScopes;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationScopes.Scope;
import io.github.arnebdt.cimnemom.nmm.validation.Validations;
import io.github.arnebdt.cimnemom.web.Access;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.apache.jena.graph.Node;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Applies the rule sets to the grid of the future, in the background. For each date with projects, it finds the results that the grid
 * before this date does not have.
 *
 * <p>A validation of a large grid needs much time. Thus the service does only one at a time for each dataset, and it keeps each result until a project,
 * the structure of the grid or a rule changes. New operating data, for example SSH, starts no validation.
 */
// [impl->dsn~project-rules~3]
@Component
class ProjectRules {

    private static final Logger LOG = LoggerFactory.getLogger(ProjectRules.class);

    enum Status {
        /** No rule set applies to projects, or the dataset has no shapes. */
        OFF,
        /** The service did not yet examine the grid with this project. */
        WAITING, DONE,
        /** The grid of the future does not contain this project, because it has a conflict or because it needs a different project. */
        LEFT_OUT,
        /** One or more rules gave no result. */
        INCOMPLETE
    }

    /**
     * @param date  the date of the grid that contains the project for the first time
     * @param isOld true if the service did not yet examine the newest versions
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record State(Status status, LocalDate date, boolean isOld, Instant time) {
    }

    /** The findings about one project that a user can see. */
    record Ruled(State state, List<Finding> findings, boolean isLimited) {
    }

    /** @param data the graphs that the validation read. Only a user who can read all of them can see the finding. */
    private record Found(Finding finding, List<String> data) {
    }

    private record Known(State state, List<Found> found, boolean isLimited) {
    }

    private record Key(String dataset, UUID project) {
        static Key of(String dataset, UUID project) {
            return new Key(dataset.toLowerCase(Locale.ROOT), project);
        }
    }

    /**
     * Everything that has an effect on the results of one validation.
     *
     * @param data    the revisions of the data that describes the grid
     * @param commits the versions of the projects in the grid that change this data
     */
    private record Input(RuleSet rules, Object version, Scope scope, Map<String, UUID> data, List<UUID> commits) {
    }

    /** @param keys the sorted keys of all results */
    private record Outcome(long[] keys, List<ValidationResults.Result> added, List<String> data, boolean isComplete) {
    }

    private final ProjectLog log;
    private final StoreClient store;
    private final FutureGrids grids;
    private final WorkingDataCache workingData;
    private final ProfileCache profiles;
    private final Validations validations;
    private final ValidationScopes scopes;
    private final Roles roles;
    private final NmmSettings settings;
    private final int maxFindings;
    private final Map<Key, Known> known = new ConcurrentHashMap<>();
    /** The projects and the branches of each dataset at the last examination. */
    private final Map<String, List<Object>> examined = new ConcurrentHashMap<>();
    private final Map<String, Map<Input, Outcome>> outcomes = new ConcurrentHashMap<>();
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("project-rules").daemon().factory());
    /** The examinations of different datasets at the same time. */
    private final ExecutorService workers;

    ProjectRules(ProjectLog log, StoreClient store, FutureGrids grids, WorkingDataCache workingData, ProfileCache profiles, Validations validations,
                 ValidationScopes scopes, Roles roles, NmmSettings settings) {
        this.log = log;
        this.store = store;
        this.grids = grids;
        this.workingData = workingData;
        this.profiles = profiles;
        this.validations = validations;
        this.scopes = scopes;
        this.roles = roles;
        this.settings = settings;
        this.maxFindings = settings.projects().maxFindings();
        this.workers = Executors.newFixedThreadPool(settings.projects().ruleThreads(), Thread.ofPlatform().name("project-rules-", 0).daemon().factory());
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

    /** The findings about a project. A user who cannot read all data of the validation gets no finding. */
    Ruled of(String dataset, Project project, List<Project> all, Map<String, StoreClient.Ref> heads, Access access) {
        var result = known.get(Key.of(dataset, project.id()));
        boolean isOld = !inputs(all, heads, true).equals(examined.get(dataset.toLowerCase(Locale.ROOT)));
        if (result == null) {
            return new Ruled(new State(Status.WAITING, null, true, null), List.of(), false);
        }
        var canRead = new HashMap<List<String>, Boolean>();
        var visible = result.found().stream().filter(item -> canRead.computeIfAbsent(item.data(), data -> data.stream().allMatch(access::canRead)))
                .map(Found::finding).toList();
        var state = result.state();
        return new Ruled(new State(state.status(), state.date(), state.isOld() || isOld, state.time()), visible, result.isLimited() || visible.size() < result.found().size());
    }

    /** A list that changes if a project or one of its branches changes. */
    private static List<Object> inputs(List<Project> all, Map<String, StoreClient.Ref> heads, boolean withParents) {
        var result = new ArrayList<Object>();
        for (var project : all) {
            if (project.isOpen()) {
                result.addAll(Arrays.asList(project.id(), project.status(), project.target(), project.parent(), project.needs(), project.agreed(), commit(heads, project.branch()),
                        withParents ? commit(heads, project.parent()) : null));
            }
        }
        return result;
    }

    private static UUID commit(Map<String, StoreClient.Ref> heads, String branch) {
        return heads.containsKey(branch) ? heads.get(branch).commit() : null;
    }

    private void examine() {
        try {
            var datasets = log.datasets();
            workers.invokeAll(datasets.stream().map(dataset -> (Callable<Void>) () -> {
                examineQuietly(dataset);
                return null;
            }).toList());
            var names = datasets.stream().map(name -> name.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
            outcomes.keySet().retainAll(names);
            examined.keySet().retainAll(names);
            known.keySet().removeIf(key -> !names.contains(key.dataset()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            LOG.warn("The service cannot apply the rules to the projects", e);
        }
    }

    private void examineQuietly(String dataset) throws InterruptedException {
        try {
            examine(dataset);
        } catch (StoreException e) {
            LOG.debug("The service cannot apply the rules to the projects of {}", dataset, e);
        } catch (RuntimeException e) {
            // For example, a rule set has an incorrect value. The other datasets do not depend on it.
            LOG.warn("The service cannot apply the rules to the projects of {}", dataset, e);
        }
    }

    private void examine(String dataset) throws InterruptedException {
        var name = dataset.toLowerCase(Locale.ROOT);
        var all = log.list(dataset);
        var heads = store.branches(dataset);
        var now = inputs(all, heads, true);
        if (now.equals(examined.get(name))) {
            return;
        }
        var open = all.stream().filter(Project::isOpen).toList();
        var ids = open.stream().map(Project::id).collect(Collectors.toSet());
        known.keySet().removeIf(key -> key.dataset().equals(name) && !ids.contains(key.project()));
        var own = open.stream().map(Project::branch).collect(Collectors.toSet());
        var used = new HashSet<Input>();
        for (var root : open.stream().map(Project::parent).filter(parent -> !own.contains(parent) && heads.containsKey(parent)).distinct().toList()) {
            if (!new Run(dataset, all, heads, root, used).examine()) {
                // Somebody changed a project. The next start uses the results that exist.
                return;
            }
        }
        outcomes.getOrDefault(name, Map.of()).keySet().retainAll(used);
        examined.put(name, now);
    }

    /** The validations for all projects of one branch. */
    private final class Run {
        private final String dataset;
        private final List<Project> all;
        private final Map<String, StoreClient.Ref> heads;
        private final String root;
        private final Set<Input> used;
        private final Map<Input, Outcome> outcomes;
        private final UUID start;
        /** For each authority, the revisions of the data that describes its grid. */
        private final Map<String, Map<String, UUID>> data = new HashMap<>();
        private final Map<String, Instant> newest = new HashMap<>();

        Run(String dataset, List<Project> all, Map<String, StoreClient.Ref> heads, String root, Set<Input> used) {
            this.dataset = dataset;
            this.all = all;
            this.heads = heads;
            this.root = root;
            this.used = used;
            this.start = heads.get(root).commit();
            this.outcomes = ProjectRules.this.outcomes.computeIfAbsent(dataset.toLowerCase(Locale.ROOT), key -> new HashMap<>());
        }

        /** @return false if somebody changed a project in the meantime */
        boolean examine() throws InterruptedException {
            var rules = validations.rules(dataset, start).rules().stream().filter(rule -> rule.mode(Trigger.PROJECT) == Mode.BACKGROUND).toList();
            var state = new RemoteState(store, dataset, start);
            if (rules.isEmpty() || !ProfileCache.hasShapes(state)) {
                all.stream().filter(this::isHere).forEach(project -> put(project.id(), new State(Status.OFF, null, false, null), List.of()));
                return true;
            }
            var version = profiles.version(state);
            readData();
            var stages = grids.stages(dataset, all, heads, root);
            stages.leftOut().forEach(id -> put(id, new State(Status.LEFT_OUT, null, false, Instant.now()), List.of()));
            var dates = new TreeMap<LocalDate, List<Step>>();
            stages.steps().forEach(step -> dates.computeIfAbsent(stages.dates().get(step.project()), date -> new ArrayList<>()).add(step));
            var last = new HashMap<List<Object>, Outcome>();
            var commits = new HashMap<String, List<UUID>>();
            var before = start;
            for (var stage : dates.entrySet()) {
                var steps = stage.getValue();
                var commit = steps.getLast().commit();
                var found = new HashMap<UUID, List<Found>>();
                boolean isComplete = true;
                var changed = commit.equals(before) ? List.<Scope>of() : scopes.changed(dataset, before, commit);
                for (var step : steps) {
                    authorities(step).forEach(mas -> commits.computeIfAbsent(mas, name -> new ArrayList<>()).add(version(step)));
                }
                for (var rule : rules) {
                    for (var scope : changed) {
                        if (isInterrupted()) {
                            return false;
                        }
                        var mas = scope.mas().getFirst();
                        var key = List.<Object>of(rule, scope);
                        if (!last.containsKey(key)) {
                            last.put(key, outcome(rule, version, scope, List.of(), start, null));
                        }
                        var outcome = outcome(rule, version, scope, List.copyOf(commits.getOrDefault(mas, List.of())), commit, last.get(key));
                        last.put(key, outcome);
                        isComplete &= outcome.isComplete();
                        assign(outcome, rule, steps.stream().filter(step -> authorities(step).contains(mas)).toList(), found);
                    }
                }
                for (var step : steps) {
                    put(step.project(), new State(isComplete ? Status.DONE : Status.INCOMPLETE, stage.getKey(), false, Instant.now()), found.getOrDefault(step.project(), List.of()));
                }
                before = commit;
            }
            return true;
        }

        private boolean isHere(Project project) {
            var byBranch = all.stream().filter(Project::isOpen).collect(Collectors.toMap(Project::branch, item -> item));
            var next = project;
            var done = new HashSet<UUID>();
            while (next != null && done.add(next.id())) {
                if (next.parent().equals(root)) {
                    return project.isOpen();
                }
                next = byBranch.get(next.parent());
            }
            return false;
        }

        private boolean isInterrupted() throws InterruptedException {
            if (Thread.interrupted()) {
                throw new InterruptedException();
            }
            return !inputs(log.list(dataset), store.branches(dataset), false).equals(inputs(all, heads, false));
        }

        private void readData() {
            var slots = workingData.slots(dataset, start);
            var everything = workingData.of(dataset, start).values();
            var grid = everything.stream().filter(item -> item.part().kind() == Part.Kind.GRID && item.authority() != null).toList();
            for (var item : grid) {
                data.computeIfAbsent(item.authority(), mas -> new HashMap<>());
                if (item.start() != null) {
                    newest.merge(item.authority(), item.start(), (a, b) -> a.isAfter(b) ? a : b);
                }
            }
            for (var item : everything) {
                if (slots.isStructure(item) && !roles.isResult(dataset, start, item)) {
                    (item.part().kind() == Part.Kind.GRID ? Set.of(Objects.requireNonNullElse(item.authority(), "")) : data.keySet())
                            .forEach(mas -> data.computeIfPresent(mas, (key, revisions) -> with(revisions, item)));
                }
            }
        }

        private static Map<String, UUID> with(Map<String, UUID> revisions, WorkingData item) {
            revisions.put(item.part().model().toString(), item.revision());
            return revisions;
        }

        private UUID version(Step step) {
            var project = all.stream().filter(item -> item.id().equals(step.project())).findFirst().orElseThrow();
            return project.status() == Project.Status.AGREED ? project.agreed() : commit(heads, project.branch());
        }

        /** The authorities whose grid a project changes. A boundary has an effect on each grid. */
        private Collection<String> authorities(Step step) {
            var result = new HashSet<String>();
            for (var model : step.models()) {
                if (Part.of(model).orElseThrow().kind() != Part.Kind.GRID) {
                    return data.keySet();
                }
                var info = workingData.of(dataset, step.commit(), model);
                var old = info == null ? workingData.of(dataset, start, model) : info;
                if (old != null && old.authority() != null) {
                    result.add(old.authority());
                }
            }
            return result;
        }

        /** @param before the results without the projects of this date, or null for the start */
        private Outcome outcome(RuleSet rule, Object version, Scope scope, List<UUID> commits, UUID commit, Outcome before) throws InterruptedException {
            var mas = scope.mas().getFirst();
            // Each new SSH has a later time. This is no reason for a new validation.
            var time = Objects.equals(scope.time(), newest.get(mas)) ? null : scope.time();
            var input = new Input(rule, version, new Scope(scope.mas(), time), data.getOrDefault(mas, Map.of()), commits);
            used.add(input);
            var old = outcomes.get(input);
            if (old != null) {
                return old;
            }
            var result = validations.examine(dataset, commit, scope, rule);
            var keys = result.results().stream().mapToLong(ValidationResults.Result::key).distinct().sorted().toArray();
            var added = before == null ? List.<ValidationResults.Result>of() : result.results().stream()
                    .filter(item -> Arrays.binarySearch(before.keys(), item.key()) < 0).limit(maxFindings + 1L).toList();
            var outcome = switch (result.report().status()) {
                // Without a result, the next date must compare with the last correct one.
                case FAILED -> new Outcome(before == null ? keys : before.keys(), List.of(), result.report().data(), false);
                default -> new Outcome(keys, added, result.report().data(), !result.report().hasError());
            };
            if (outcome.isComplete()) {
                outcomes.put(input, outcome);
            }
            return outcome;
        }

        /** A result belongs to the projects that change its object. If there are none, it belongs to all projects of this date. */
        private void assign(Outcome outcome, RuleSet rule, List<Step> steps, Map<UUID, List<Found>> found) {
            for (var result : outcome.added()) {
                var owners = steps.stream().filter(step -> changes(step, result.object()) || changes(step, result.value())).toList();
                for (var step : owners.isEmpty() ? steps : owners) {
                    var graph = step.models().stream().filter(model -> Part.of(model).filter(part -> part.kind() == Part.Kind.GRID).isPresent())
                            .min((a, b) -> a.toString().compareTo(b.toString())).orElse(null);
                    var finding = new Finding(Finding.Kind.RULE, graph == null ? null : graph.toString(), null, text(result.object()), text(result.path()), null,
                            result.value() == null ? null : Finding.Value.of(List.of(result.value())), null, null, result.message(),
                            rule.title().isEmpty() ? rule.name() : rule.title());
                    found.computeIfAbsent(step.project(), id -> new ArrayList<>()).add(new Found(finding, outcome.data()));
                }
            }
        }

        private static boolean changes(Step step, Node node) {
            return node != null && step.objects().contains(node);
        }

        private static String text(Node node) {
            return node == null ? null : node.toString();
        }

        private void put(UUID project, State state, List<Found> found) {
            known.put(Key.of(dataset, project), new Known(state, found.stream().limit(maxFindings).toList(), found.size() > maxFindings));
        }
    }
}
