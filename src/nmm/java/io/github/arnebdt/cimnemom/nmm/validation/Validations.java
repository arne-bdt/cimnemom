package io.github.arnebdt.cimnemom.nmm.validation;

import de.soptim.opencgmes.cimvocabcheck.core.prof.ValidationPlan;
import io.github.arnebdt.cimnemom.nmm.cache.ProfileCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Context;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.model.ProfileCatalog;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Mode;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.RuleSet;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Trigger;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Reason;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Report;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Status;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Step;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationScopes.Scope;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.ViewHeader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

/** Validates commits with the rule sets, in the background or before an action. */
// [impl->dsn~validation-queue~2]
@Component
public class Validations implements DisposableBean {

    private static final Logger LOG = LoggerFactory.getLogger(Validations.class);
    /** The start of the names of graphs that contain only the subclasses of one schema. */
    private static final String INHERITANCE = "cgmes:inheritance:";

    /** The rules do not permit the action. */
    public static final class RulesException extends RuntimeException {
        private final UUID commit;
        private final transient List<Report> reports;

        public RulesException(UUID commit, List<Report> reports, String detail) {
            super(detail);
            this.commit = commit;
            this.reports = reports;
        }

        public UUID commit() {
            return commit;
        }

        public List<Report> reports() {
            return reports;
        }
    }

    private record Commit(String dataset, UUID id) {
    }

    private final int maximum;
    private final int maxOpen;
    /** The rule sets of the last commits. Each change of the data reads them. */
    private final Map<Commit, RuleSets> known = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Commit, RuleSets> eldest) {
            return size() > maximum;
        }
    });

    private record Job(String dataset, Report report, RuleSet rules) {
    }

    private final StoreClient store;
    private final Contexts contexts;
    private final ValidationScopes scopes;
    private final ProfileCache profiles;
    private final ValidationLog log;
    private final String solution;
    private final ExecutorService workers;
    /** The requests to the store. A thread of a worker waits for them. */
    private final ExecutorService requests;
    private final Map<UUID, Job> waiting = new ConcurrentHashMap<>();

    /** A validation of this server that did not end. The report in the log can stay open if the database stops. Thus nobody must wait for the log. */
    private record Active(String dataset, Report report, RuleSet rules, CompletableFuture<Report> end) {
    }

    private final Map<UUID, Active> active = new ConcurrentHashMap<>();
    /** After the start of the service, the open validations of the log do not operate until this is true. */
    private volatile boolean isContinued;

    public Validations(StoreClient store, Contexts contexts, ValidationScopes scopes, ProfileCache profiles, ValidationLog log, NmmSettings settings) {
        this.maximum = settings.cache().ruleSets();
        this.maxOpen = settings.maxValidations();
        this.store = store;
        this.contexts = contexts;
        this.scopes = scopes;
        this.profiles = profiles;
        this.log = log;
        this.solution = settings.solutionProfile();
        this.workers = Executors.newFixedThreadPool(settings.validationThreads(), Thread.ofPlatform().name("validation-", 0).daemon().factory());
        this.requests = Executors.newFixedThreadPool(settings.validationThreads(), Thread.ofPlatform().name("validation-request-", 0).daemon().factory());
    }

    @Override
    public void destroy() {
        workers.shutdownNow();
        requests.shutdownNow();
    }

    /** A restart can stop validations. Start them again. */
    // A workflow must find these validations.
    @Order(0)
    @EventListener(ApplicationReadyEvent.class)
    void continueOpen() {
        // The next lines read this list only one time. Thus a validation that ends in the meantime is not in it again.
        log.open().forEach((dataset, reports) -> reports.forEach(report -> {
            try {
                enqueue(dataset, report.with(Status.QUEUED, null, null), rules(dataset, commitOfRules(report)).get(report.ruleSet()));
            } catch (RuntimeException e) {
                log.put(dataset, report.with(Status.FAILED, "The server stopped, and it cannot continue the validation: " + message(e), now()), null, null);
            }
        }));
        isContinued = true;
    }

    /** If the database is absent at the end of a validation, its report stays open in the log. Such a validation does not operate. */
    // [impl->dsn~quality-gates~3]
    List<ValidationLog.Open> active(List<ValidationLog.Open> open) {
        return open.stream().filter(item -> isActive(item.report())).toList();
    }

    private boolean isActive(Report report) {
        return !isContinued || active.containsKey(report.id());
    }

    /** The same report, or an error if the validation came to its end and the log does not know this. */
    // [impl->dsn~validation-reports~3]
    public Report current(String dataset, Report report) {
        if (report.status().isDone() || isActive(report)) {
            return report;
        }
        // The validation possibly ended after the client read the log.
        var now = log.get(dataset, report.id()).orElse(report);
        return now.status().isDone() ? now : now.with(Status.FAILED, "The server could not save the result. Start the validation again.", null);
    }

    public RuleSets rules(String dataset, UUID commit) {
        var key = new Commit(dataset.toLowerCase(Locale.ROOT), commit);
        var found = known.get(key);
        if (found == null) {
            var graph = store.graphOrEmpty(dataset, commit, RuleSets.GRAPH);
            found = RuleSets.of(graph);
            // An empty graph can also be a commit that the store does not know at this time.
            if (!graph.isEmpty()) {
                known.put(key, found);
            }
        }
        return found;
    }

    /** A report from an older version does not contain the commit of its rules. */
    private static UUID commitOfRules(Report report) {
        return report.rulesCommit() == null ? report.commit() : report.rulesCommit();
    }

    /** Test if a validation used the same sets of shapes and the same rules as a different rule set needs. */
    private boolean hasSameInput(String dataset, Report report, RuleSet rules) {
        try {
            return report.rulesCommit() != null && rules(dataset, report.rulesCommit()).rules().stream()
                    .anyMatch(item -> item.name().equals(report.ruleSet()) && item.hasSameInput(rules));
        } catch (VersionException e) {
            // The rule sets of an old commit are not correct.
            return false;
        }
    }

    // Start

    /** @param rulesCommit the commit that contains the rule set */
    private Report start(String dataset, UUID commit, String branch, Scope scope, RuleSet rules, UUID rulesCommit, Trigger trigger, String author) {
        var report = create(commit, branch, scope, rules, rulesCommit, trigger, author);
        enqueue(dataset, report, rules);
        return report;
    }

    /** Start a validation for a user. The limit does not apply to the validations after a change, because the rule sets demand them. */
    // [impl->dsn~open-validations~1]
    public synchronized Report start(String dataset, UUID commit, String branch, Scope scope, RuleSet rules, String author) {
        if (active.values().stream().filter(item -> item.report().trigger() == Trigger.MANUAL && Objects.equals(item.report().author(), author)).count() >= maxOpen) {
            throw new VersionException(VersionException.Code.TOO_MANY, "You have " + maxOpen + " open validations. Wait for the end of one.");
        }
        return start(dataset, commit, branch, scope, rules, commit, Trigger.MANUAL, author);
    }

    private static Report create(UUID commit, String branch, Scope scope, RuleSet rules, UUID rulesCommit, Trigger trigger, String author) {
        return new Report(Uuid7.create(Instant.now()), commit, branch, rules.name(), trigger, Status.QUEUED, scope.mas(), scope.time(), author, now(), null, 0, 0, 0,
                null, List.of(), List.of(), rulesCommit, 0, 0, List.of(), null);
    }

    /** @return the end of the validation. The report is not complete if the database stopped or if the data disappeared. */
    private CompletableFuture<Report> enqueue(String dataset, Report report, RuleSet rules) {
        var end = new CompletableFuture<Report>();
        // Nobody must find an open report in the log whose validation is not here.
        active.put(report.id(), new Active(dataset, report, rules, end));
        try {
            log.put(dataset, report, null, null);
        } catch (RuntimeException e) {
            active.remove(report.id());
            throw e;
        }
        waiting.put(report.id(), new Job(dataset, report, rules));
        workers.execute(() -> {
            var last = report;
            try {
                var job = waiting.remove(report.id());
                if (job != null) {
                    last = run(job.dataset(), job.report(), job.rules());
                }
            } catch (RuntimeException e) {
                // The log does not know the end. The gates and the lists use only validations that operate.
                LOG.error("The server cannot save the end of the validation {} of {}", report.id(), dataset, e);
            } finally {
                end(last);
            }
        });
        return end;
    }

    private void end(Report report) {
        var ended = active.remove(report.id());
        if (ended != null) {
            ended.end().complete(report);
        }
    }

    /**
     * Validate a commit for a workflow. This uses a complete report about the same data and the same rules, and a validation that operates
     * now. It never uses a report with an error again.
     *
     * @param started gets the identifiers of the new validations
     * @return the reports. A report that is not complete tells only that the validation came to its end. The rules of this set give its status.
     */
    // [impl->dsn~workflow-tasks~3]
    public List<CompletableFuture<Report>> complete(String dataset, UUID commit, String branch, List<Scope> parts, RuleSet rules, String author, Consumer<UUID> started) {
        return parts.stream().map(scope -> {
            var done = known(dataset, commit, scope, rules);
            if (done != null && !done.hasError()) {
                return CompletableFuture.completedFuture(judged(dataset, done, rules));
            }
            var now = active.values().stream().filter(item -> item.dataset().equalsIgnoreCase(dataset) && item.report().commit().equals(commit)
                    && Objects.equals(item.report().scenarioTime(), scope.time()) && Set.copyOf(item.report().mas()).equals(Set.copyOf(scope.mas()))
                    && item.rules().hasSameInput(rules)).findFirst();
            if (now.isPresent()) {
                return now.get().end().thenApply(report -> judged(dataset, report, rules));
            }
            var report = create(commit, branch, scope, rules, commit, Trigger.MANUAL, author);
            started.accept(report.id());
            return enqueue(dataset, report, rules);
        }).toList();
    }

    /** The sets of shapes that a rule set names and that the dataset does not have. */
    // [impl->dsn~workflow-tasks~3]
    public List<String> unknownShapes(String dataset, UUID commit, RuleSet rules) {
        return unknownShapes(profiles.of(new RemoteState(store, dataset, commit)), rules);
    }

    private static List<String> unknownShapes(ProfileCatalog catalog, RuleSet rules) {
        return rules.shapes().stream().filter(name -> catalog.sets().stream().noneMatch(set -> set.name().equals(name))).toList();
    }

    /** The other rule set can have different severities. */
    private Report judged(String dataset, Report report, RuleSet rules) {
        return report.status() == Status.CONFORMS || report.status() == Status.VIOLATIONS ? complete(dataset, report).judge(rules) : report;
    }

    /** Nobody needs these validations now. If one operates, it comes to its end. */
    public void withdraw(String dataset, Collection<UUID> reports) {
        for (var id : reports) {
            var job = waiting.remove(id);
            if (job != null) {
                var last = job.report().with(Status.REPLACED, "The workflow that needed this validation ended before the start.", now());
                end(last);
                log.update(dataset, last, null, null);
            }
        }
    }

    /**
     * In an edit, only the newest data is important. The validations that a user started stay, because the user selected their data.
     *
     * @return the validations that do not start now
     */
    private List<Job> replaceWaiting(String dataset, String branch) {
        var replaced = new ArrayList<Job>();
        waiting.forEach((id, job) -> {
            if (job.report().trigger() == Trigger.EDIT && job.dataset().equalsIgnoreCase(dataset) && branch.equals(job.report().branch()) && waiting.remove(id, job)) {
                replaced.add(job);
                log.update(dataset, job.report().with(Status.REPLACED, "A newer change replaced this data before the start.", now()), null, null);
            }
        });
        return replaced;
    }

    /** Commits disappeared. Delete their reports, and do not start the validations that wait for them. */
    // [impl->dsn~delete-steps~1]
    public void forget(String dataset, Collection<UUID> commits) {
        waiting.forEach((id, job) -> {
            if (job.dataset().equalsIgnoreCase(dataset) && commits.contains(job.report().commit())) {
                waiting.remove(id, job);
            }
        });
        log.delete(dataset, commits);
    }

    /** Somebody deleted the dataset. Delete its reports, and do not start the validations that wait. */
    // [impl->dsn~validation-reports~3]
    public void forget(String dataset) {
        waiting.forEach((id, job) -> {
            if (job.dataset().equalsIgnoreCase(dataset)) {
                waiting.remove(id, job);
            }
        });
        log.delete(dataset);
    }

    /** Start the validations after a change. An error here has no effect on the change. */
    public void changed(String dataset, String branch, UUID before, UUID commit, List<Trigger> triggers, String author) {
        try {
            var state = new RemoteState(store, dataset, commit);
            if (!ProfileCache.hasShapes(state)) {
                return;
            }
            var rules = rules(dataset, before).rules().stream().filter(rule -> rule.mode(triggers) == Mode.BACKGROUND).toList();
            var parts = rules.isEmpty() ? List.<Scope>of() : scopes.changed(dataset, before, commit);
            var replaced = triggers.contains(Trigger.EDIT) ? replaceWaiting(dataset, branch) : List.<Job>of();
            for (var rule : rules) {
                var trigger = triggers.stream().filter(item -> rule.mode(item) == Mode.BACKGROUND).findFirst().orElseThrow();
                // Nobody examined the changes of the earlier steps in the replaced validations.
                var earlier = replaced.stream().map(Job::report).filter(report -> report.ruleSet().equals(rule.name()))
                        .map(report -> new Scope(report.mas(), report.scenarioTime())).toList();
                var all = new LinkedHashSet<>(parts);
                all.addAll(scopes.withData(dataset, commit, earlier));
                all.forEach(scope -> start(dataset, commit, branch, scope, rule, before, trigger, author));
            }
        } catch (RuntimeException e) {
            LOG.error("The server cannot start the validation of the commit {} of {}", commit, dataset, e);
        }
    }

    /** Start the validations of all data for a new branch. */
    public void branched(String dataset, String branch, UUID commit, String author) {
        try {
            if (new Selector(branch, null, null, null).isTemporary()) {
                return;
            }
            var rules = rules(dataset, commit).rules().stream().filter(rule -> rule.mode(Trigger.BRANCH) == Mode.BACKGROUND).toList();
            if (!rules.isEmpty() && ProfileCache.hasShapes(new RemoteState(store, dataset, commit))) {
                var parts = scopes.all(dataset, commit);
                rules.forEach(rule -> parts.forEach(scope -> start(dataset, commit, branch, scope, rule, commit, Trigger.BRANCH, author)));
            }
        } catch (RuntimeException e) {
            LOG.error("The server cannot start the validation of the branch {} of {}", branch, dataset, e);
        }
    }

    /** The rule sets that an action must pass. */
    public List<RuleSet> required(String dataset, UUID before, List<Trigger> triggers) {
        return required(rules(dataset, before), triggers);
    }

    /**
     * The same for a change that is not a commit now. It also examines the rule sets after the change.
     *
     * <p>A graph with an error stops each later change of the data, because nobody then knows the applicable rules. Thus no change can make such a graph.
     *
     * @throws VersionException if the rule sets are not correct after the change
     */
    // [impl->dsn~rule-sets~3]
    public List<RuleSet> required(String dataset, UUID before, Changes changes, List<Trigger> triggers) {
        var change = changes.graphs().get(RuleSets.GRAPH);
        if (change == null || change.isEmpty()) {
            return required(dataset, before, triggers);
        }
        var graph = GraphMemFactory.createDefaultGraph();
        store.graphOrEmpty(dataset, before, RuleSets.GRAPH).find().forEach(graph::add);
        change.deletions().forEach(graph::delete);
        change.additions().forEach(graph::add);
        return required(applicable(dataset, before, RuleSets.of(graph)), triggers);
    }

    /** The same for a branch that moves to a different commit. */
    // [impl->dsn~rule-sets~3]
    public List<RuleSet> required(String dataset, UUID before, UUID after, List<Trigger> triggers) {
        try {
            return required(applicable(dataset, before, rules(dataset, after)), triggers);
        } catch (VersionException e) {
            throw new VersionException(e.code(), "The rule sets of the version " + after + " are not correct. " + e.getMessage());
        }
    }

    /** The rule sets before a change. If they have an error, the ones after the change apply, because the change repairs them. */
    private RuleSets applicable(String dataset, UUID before, RuleSets after) {
        try {
            return rules(dataset, before);
        } catch (VersionException e) {
            return after;
        }
    }

    private static List<RuleSet> required(RuleSets rules, List<Trigger> triggers) {
        return rules.rules().stream().filter(rule -> rule.mode(triggers) == Mode.REQUIRED).toList();
    }

    /**
     * Validate a commit before an action.
     *
     * @param before the old data, or null if all data is new
     * @throws RulesException if the results do not permit the action
     */
    // [impl->dsn~validation-gate~3]
    public void require(String dataset, String branch, UUID before, UUID commit, List<RuleSet> rules, List<Trigger> triggers, String author) {
        var parts = before == null ? scopes.all(dataset, commit) : scopes.changed(dataset, before, commit);
        var stopped = new ArrayList<Report>();
        var reasons = new LinkedHashSet<String>();
        var rulesCommit = before == null ? commit : before;
        for (var rule : rules) {
            var trigger = triggers.stream().filter(item -> rule.mode(item) == Mode.REQUIRED).findFirst().orElseThrow();
            for (var scope : parts) {
                var report = runNow(dataset, create(commit, branch, scope, rule, rulesCommit, trigger, author), rule);
                boolean isIncomplete = report.status() == Status.FAILED || report.hasError();
                long count = blocking(dataset, report, rule).size();
                if (!isIncomplete && report.status() == Status.VIOLATIONS && rule.onlyNew() && before != null) {
                    count = countNew(dataset, report, before, scope, rule, author);
                }
                // An old result of a different set must not hide the error.
                if (isIncomplete) {
                    stopped.add(report);
                    reasons.add("The rule set " + rule.name() + " gave no complete report" + (report.message() == null ? "." : ": " + report.message()));
                } else if (count > 0) {
                    stopped.add(report);
                    reasons.add("The rule set " + rule.name() + " has " + count + (rule.onlyNew() && before != null ? " new" : "") + " results.");
                }
            }
        }
        if (!stopped.isEmpty()) {
            throw new RulesException(commit, stopped, "The rules of this dataset do not permit this action. " + String.join(" ", reasons));
        }
    }

    private long countNew(String dataset, Report report, UUID before, Scope scope, RuleSet rule, String author) {
        var known = known(dataset, before, scope, rule);
        if (known == null) {
            known = runNow(dataset, create(before, report.branch(), scope, rule, before, report.trigger(), author), rule);
        }
        var old = blocking(dataset, known, rule);
        return blocking(dataset, report, rule).stream().filter(item -> !old.contains(item)).count();
    }

    /** The report about the version before. An older commit with the same data and the same rules can also have it. */
    private Report known(String dataset, UUID before, Scope scope, RuleSet rule) {
        try {
            var input = input(prepare(dataset, before, scope), rule);
            return Optional.ofNullable(log.newestByInput(dataset, List.of(input)).get(input))
                    // The missing results of a set with an error would look new.
                    .filter(item -> item.status() == Status.CONFORMS || item.status() == Status.VIOLATIONS && !item.hasError()).orElse(null);
        } catch (VersionException e) {
            // The version before has no data for this validation.
            return null;
        }
    }

    private Prepared prepare(String dataset, UUID commit, Scope scope) {
        return new Prepared(new RemoteState(store, dataset, commit), contexts.resolveAll(dataset, scope.request(commit)), scope.mas());
    }

    // Validate

    /** The data of one validation. */
    private record Prepared(RemoteState state, Context context, List<String> mas) {
    }

    private String input(Prepared data, RuleSet rules) {
        return input(data.mas(), data.context(), profiles.fingerprint(data.state()), rules);
    }

    /** The hash of all facts that can change the results. */
    String input(List<String> mas, Context context, String version, RuleSet rules) {
        return ValidationInput.of(mas, context, version, rules, solution);
    }

    /** @param off the rules of the set that did not operate */
    private record Answer(Step step, Graph results, List<String> off) {
    }

    /** Validate in this thread. */
    private Report runNow(String dataset, Report start, RuleSet rules) {
        active.put(start.id(), new Active(dataset, start, rules, new CompletableFuture<>()));
        var last = start;
        try {
            log.put(dataset, start, null, null);
            last = run(dataset, start, rules);
            return last;
        } finally {
            end(last);
        }
    }

    /** The log contains the validation. If somebody deletes it in the meantime, it does not come back. */
    // [impl->dsn~validation-reports~3]
    private Report run(String dataset, Report start, RuleSet rules) {
        var report = start;
        String input = null;
        try {
            log.update(dataset, report.with(Status.RUNNING, null, null), null, null);
            var data = prepare(dataset, report.commit(), new Scope(report.mas(), report.scenarioTime()));
            input = input(data, rules);
            // A quality gate finds the validation of this input also if it belongs to a different commit.
            log.update(dataset, report.with(Status.RUNNING, null, null), input, null);
            var done = examine(dataset, report, rules, data);
            // Without its results, a report must not permit an action.
            return log.update(dataset, done.report(), input, ValidationResults.write(done.results())) ? done.report()
                    : report.with(Status.FAILED, "Somebody deleted this version of the data.", now());
        } catch (InterruptedException e) {
            // The server stops. The next start continues.
            Thread.currentThread().interrupt();
            return report;
        } catch (Exception e) {
            LOG.warn("The validation {} of {} failed", report.id(), dataset, e);
            var failed = report.with(Status.FAILED, message(e), now());
            log.update(dataset, failed, input, null);
            return failed;
        }
    }

    private record Done(Report report, Graph results) {
    }

    /** What a validation found in data that nobody keeps, for example in the grid of the future. */
    public record Examined(Report report, List<ValidationResults.Result> results) {
    }

    /** Validate a commit now, and do not keep a report. */
    // [impl->dsn~project-rules~3]
    public Examined examine(String dataset, UUID commit, Scope scope, RuleSet rules) throws InterruptedException {
        var report = create(commit, null, scope, rules, null, Trigger.PROJECT, "cimnemom");
        try {
            var done = examine(dataset, report, rules, prepare(dataset, commit, scope));
            return new Examined(done.report(), ValidationResults.list(done.results(), rules));
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            LOG.warn("The validation of the commit {} of {} failed", commit, dataset, e);
            return new Examined(report.with(Status.FAILED, message(e), now()), List.of());
        }
    }

    private Done examine(String dataset, Report report, RuleSet rules, Prepared data) throws Exception {
        var state = data.state();
        var context = data.context();
        var catalog = profiles.of(state);
        var unknown = unknownShapes(catalog, rules);
        var plan = catalog.plan(scopes.graphs(context, state), rules::contains);
        var used = plan.runs().stream().flatMap(run -> run.schemas().stream()).distinct().toList();
        var more = DatasetGraphFactory.create();
        used.forEach(name -> catalog.inheritance(List.of(name)).forEach(t ->
                more.add(NodeFactory.createURI(INHERITANCE + name), t.getSubject(), t.getPredicate(), t.getObject())));
        var view = context.view(more);
        var answers = new ArrayList<Future<Answer>>();
        for (var run : plan.runs()) {
            answers.add(requests.submit(() -> validate(dataset, report.commit(), view, run, rules)));
        }
        var steps = new ArrayList<Step>();
        var results = GraphMemFactory.createDefaultGraph();
        var off = new HashSet<String>();
        for (var answer : answers) {
            steps.add(answer.get().step());
            off.addAll(answer.get().off());
            answer.get().results().find().forEach(results::add);
        }
        plan.skipped().forEach(item -> steps.add(new Step(item.shapes().name(), item.shapes().profiles(), List.of(), List.of(), null, ProfileCatalog.reason(item), false,
                Reason.valueOf(item.reason().name()))));
        unknown.forEach(name -> steps.add(new Step(name, List.of(), List.of(), List.of(), null, "The dataset has no shapes with this name.", true, null)));
        var errors = steps.stream().filter(Step::isError).toList();
        var message = errors.size() == 1 ? "The set of shapes " + errors.getFirst().shapes() + " gave no report: " + errors.getFirst().message()
                : !errors.isEmpty() ? errors.size() + " sets of shapes gave no report: " + errors.stream().map(Step::shapes).sorted().collect(Collectors.joining(", ")) + "."
                : plan.runs().isEmpty() ? "No set of shapes applies to this data." : null;
        // The rule set decides about the status and the numbers.
        var done = new Report(report.id(), report.commit(), report.branch(), report.ruleSet(), report.trigger(), Status.CONFORMS, report.mas(), report.scenarioTime(), report.author(),
                report.created(), now(), 0, 0, 0, message, context.chosen().stream().map(item -> item.data().part().model().getURI()).toList(), steps, report.rulesCommit(), 0, off.size(),
                ValidationResults.rules(results), null).judge(rules);
        return new Done(done, results);
    }

    private Answer validate(String dataset, UUID commit, String view, ValidationPlan.Run run, RuleSet rules) {
        var set = run.shapes();
        var graphs = new ArrayList<>(run.graphs());
        run.schemas().forEach(name -> graphs.add(INHERITANCE + name));
        var address = new StringBuilder("/shacl?commit=" + commit + "&shapes=" + StoreClient.encode(set.id()));
        graphs.forEach(graph -> address.append("&graph=").append(StoreClient.encode(graph)));
        try {
            var headers = new HttpHeaders();
            var off = List.<String>of();
            var body = new byte[0];
            if (!rules.off().isEmpty()) {
                // [impl->dsn~own-severities~1]
                // Only the shapes of this set can be disabled in this request.
                var shapes = store.graph(dataset, commit, NodeFactory.createURI(set.id()));
                off = rules.off().stream().filter(iri -> shapes.contains(NodeFactory.createURI(iri), Node.ANY, Node.ANY)).toList();
            }
            if (!off.isEmpty()) {
                // [impl->dsn~disabled-shapes~2]
                // An address has a limit, and a rule set can stop many rules.
                headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
                body = off.stream().map(iri -> "disable=" + StoreClient.encode(iri)).collect(Collectors.joining("&")).getBytes(StandardCharsets.UTF_8);
            }
            headers.set(ViewHeader.NAME, view);
            headers.set(HttpHeaders.ACCEPT, Lang.NTRIPLES.getHeaderString());
            try (var answer = store.send(HttpMethod.POST, StoreClient.path(dataset, address.toString()), headers, body)) {
                var results = GraphMemFactory.createDefaultGraph();
                RDFParser.source(answer.body()).lang(Lang.NTRIPLES).parse(results);
                var nodes = ValidationResults.nodes(results);
                nodes.forEach(node -> results.add(node, ValidationResults.SHAPES, NodeFactory.createURI(set.id())));
                return new Answer(new Step(set.name(), set.profiles(), run.graphs(), run.missing(), nodes.size(), null, false, null), results, off);
            }
        } catch (RuntimeException e) {
            return new Answer(new Step(set.name(), set.profiles(), run.graphs(), run.missing(), null, message(e), true, null), GraphMemFactory.empty(), List.of());
        }
    }

    private Set<List<String>> blocking(String dataset, Report report, RuleSet rule) {
        return ValidationResults.blocking(ValidationResults.read(log.results(dataset, report.id()).orElse(new byte[0])), rule);
    }

    /** The results of a validation as N-Triples. At the end, they contain the own severities of the rules. */
    public byte[] text(String dataset, Report report) {
        var results = ValidationResults.text(log.results(dataset, report.id()).orElse(new byte[0]));
        var own = ValidationResults.own(report.rules()).getBytes(StandardCharsets.UTF_8);
        var all = Arrays.copyOf(results, results.length + own.length);
        System.arraycopy(own, 0, all, results.length, own.length);
        return all;
    }

    /** The report with its rules. An older version of the service did not store them. */
    public Report complete(String dataset, Report report) {
        return report.rules() != null ? report
                : report.withRules(ValidationResults.rules(ValidationResults.read(log.results(dataset, report.id()).orElse(new byte[0]))));
    }

    /**
     * Apply a different rule set to the stored results.
     *
     * @param report the complete report
     * @param commit the commit that contains the rule set
     */
    // [impl->dsn~validation-interface~2]
    public Report judge(String dataset, Report report, RuleSet rules, UUID commit) {
        boolean isSame = hasSameInput(dataset, report, rules);
        return report.judge(rules).with(commit, !isSame);
    }

    // Quality gates

    /** Find the validations that did not end and that a rule set can use. */
    // [impl->dsn~quality-gates~3]
    Optional<Report> findOpen(String dataset, List<ValidationLog.Open> open, UUID commit, Scope scope, RuleSet rules, String input) {
        return open.stream().filter(item -> item.input() != null ? item.input().equals(input)
                // Before its start, a validation does not know its input. Then the commit must be the same.
                : item.report().commit().equals(commit) && Objects.equals(item.report().scenarioTime(), scope.time())
                        && item.report().mas().stream().sorted().toList().equals(scope.mas().stream().sorted().toList()) && hasSameInput(dataset, item.report(), rules))
                .map(ValidationLog.Open::report).findFirst();
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    /** The store describes its errors in a JSON document. */
    private static String message(Throwable error) {
        if (error instanceof StoreException e) {
            return e.detail();
        }
        return error instanceof VersionException || error.getMessage() != null ? error.getMessage() : error.toString();
    }
}
