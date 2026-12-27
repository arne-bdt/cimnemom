package io.github.arnebdt.cimnemom.nmm.validation;

import de.soptim.opencgmes.cimvocabcheck.core.prof.ValidationPlan;
import io.github.arnebdt.cimnemom.nmm.cache.ProfileCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.model.ProfileCatalog;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Mode;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.RuleSet;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Severity;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Trigger;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Report;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Status;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Step;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationScopes.Scope;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.ViewHeader;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;

/** Validates commits with the rule sets, in the background or before an action. */
// [impl->dsn~validation-queue~1]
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

    private record Job(String dataset, Report report, RuleSet rules) {
    }

    private final StoreClient store;
    private final Contexts contexts;
    private final ValidationScopes scopes;
    private final ProfileCache profiles;
    private final ValidationLog log;
    private final ExecutorService workers;
    /** The requests to the store. A thread of a worker waits for them. */
    private final ExecutorService requests;
    private final Map<UUID, Job> waiting = new ConcurrentHashMap<>();

    public Validations(StoreClient store, Contexts contexts, ValidationScopes scopes, ProfileCache profiles, ValidationLog log, NmmSettings settings) {
        this.store = store;
        this.contexts = contexts;
        this.scopes = scopes;
        this.profiles = profiles;
        this.log = log;
        this.workers = Executors.newFixedThreadPool(settings.validationThreads(), Thread.ofPlatform().name("validation-", 0).daemon().factory());
        this.requests = Executors.newFixedThreadPool(settings.validationThreads(), Thread.ofPlatform().name("validation-request-", 0).daemon().factory());
    }

    @Override
    public void destroy() {
        workers.shutdownNow();
        requests.shutdownNow();
    }

    /** A restart can stop validations. Start them again. */
    @EventListener(ApplicationReadyEvent.class)
    void continueOpen() {
        log.open().forEach((dataset, reports) -> reports.forEach(report -> {
            try {
                enqueue(dataset, report.with(Status.QUEUED, null, null), rules(dataset, report.commit()).get(report.ruleSet()));
            } catch (RuntimeException e) {
                log.put(dataset, report.with(Status.FAILED, "The server stopped, and it cannot continue the validation: " + message(e), now()), null);
            }
        }));
    }

    public RuleSets rules(String dataset, UUID commit) {
        return RuleSets.of(store.graphOrEmpty(dataset, commit, RuleSets.GRAPH));
    }

    // Start

    public Report start(String dataset, UUID commit, String branch, Scope scope, RuleSet rules, Trigger trigger, String author) {
        var report = create(commit, branch, scope, rules, trigger, author);
        enqueue(dataset, report, rules);
        return report;
    }

    private static Report create(UUID commit, String branch, Scope scope, RuleSet rules, Trigger trigger, String author) {
        return new Report(Uuid7.create(Instant.now()), commit, branch, rules.name(), trigger, Status.QUEUED, scope.mas(), scope.time(), author, now(), null, 0, 0, 0,
                null, List.of(), List.of());
    }

    private void enqueue(String dataset, Report report, RuleSet rules) {
        log.put(dataset, report, null);
        waiting.put(report.id(), new Job(dataset, report, rules));
        workers.execute(() -> {
            var job = waiting.remove(report.id());
            if (job != null) {
                run(job.dataset(), job.report(), job.rules());
            }
        });
    }

    /** In an edit, only the newest data is important. */
    private void replaceWaiting(String dataset, String branch) {
        waiting.forEach((id, job) -> {
            if (job.dataset().equalsIgnoreCase(dataset) && branch.equals(job.report().branch()) && waiting.remove(id, job)) {
                log.put(dataset, job.report().with(Status.REPLACED, "A newer change replaced this data before the start.", now()), null);
            }
        });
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

    /** Start the validations after a change. An error here has no effect on the change. */
    public void changed(String dataset, String branch, UUID before, UUID commit, List<Trigger> triggers, String author) {
        try {
            var state = new RemoteState(store, dataset, commit);
            if (!ProfileCache.hasShapes(state)) {
                return;
            }
            if (triggers.contains(Trigger.EDIT)) {
                replaceWaiting(dataset, branch);
            }
            var rules = rules(dataset, before).rules().stream().filter(rule -> rule.mode(triggers) == Mode.BACKGROUND).toList();
            var parts = rules.isEmpty() ? List.<Scope>of() : scopes.changed(dataset, before, commit);
            for (var rule : rules) {
                var trigger = triggers.stream().filter(item -> rule.mode(item) == Mode.BACKGROUND).findFirst().orElseThrow();
                parts.forEach(scope -> start(dataset, commit, branch, scope, rule, trigger, author));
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
                rules.forEach(rule -> parts.forEach(scope -> start(dataset, commit, branch, scope, rule, Trigger.BRANCH, author)));
            }
        } catch (RuntimeException e) {
            LOG.error("The server cannot start the validation of the branch {} of {}", branch, dataset, e);
        }
    }

    /** The rule sets that an action must pass. */
    public List<RuleSet> required(String dataset, UUID before, List<Trigger> triggers) {
        return rules(dataset, before).rules().stream().filter(rule -> rule.mode(triggers) == Mode.REQUIRED).toList();
    }

    /**
     * Validate a commit before an action.
     *
     * @param before the old data, or null if all data is new
     * @throws RulesException if the results do not permit the action
     */
    // [impl->dsn~validation-gate~1]
    public void require(String dataset, String branch, UUID before, UUID commit, List<RuleSet> rules, List<Trigger> triggers, String author) {
        var parts = before == null ? scopes.all(dataset, commit) : scopes.changed(dataset, before, commit);
        var stopped = new ArrayList<Report>();
        var reasons = new LinkedHashSet<String>();
        for (var rule : rules) {
            var trigger = triggers.stream().filter(item -> rule.mode(item) == Mode.REQUIRED).findFirst().orElseThrow();
            for (var scope : parts) {
                var report = run(dataset, create(commit, branch, scope, rule, trigger, author), rule);
                long count = blocking(dataset, report, rule).size();
                if (report.status() == Status.VIOLATIONS && rule.onlyNew() && before != null) {
                    count = countNew(dataset, report, before, scope, rule, author);
                }
                if (report.status() == Status.FAILED || report.status() == Status.INCOMPLETE) {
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
        var known = log.list(dataset, before, 1000).stream().filter(item -> item.ruleSet().equals(rule.name()) && item.mas().equals(scope.mas())
                && Objects.equals(item.scenarioTime(), scope.time()) && (item.status() == Status.CONFORMS || item.status() == Status.VIOLATIONS)).findFirst()
                // An administrator can change the rules between two commits.
                .filter(item -> rules(dataset, before).rules().contains(rule)).orElse(null);
        if (known == null) {
            known = run(dataset, create(before, report.branch(), scope, rule, report.trigger(), author), rule);
        }
        var old = blocking(dataset, known, rule);
        return blocking(dataset, report, rule).stream().filter(item -> !old.contains(item)).count();
    }

    // Validate

    private record Answer(Step step, Graph results) {
    }

    private Report run(String dataset, Report start, RuleSet rules) {
        var report = start;
        log.put(dataset, report.with(Status.RUNNING, null, null), null);
        try {
            var done = examine(dataset, report, rules);
            log.put(dataset, done.report(), ValidationResults.write(done.results()));
            return done.report();
        } catch (InterruptedException e) {
            // The server stops. The next start continues.
            Thread.currentThread().interrupt();
            return report;
        } catch (Exception e) {
            LOG.warn("The validation {} of {} failed", report.id(), dataset, e);
            var failed = report.with(Status.FAILED, message(e), now());
            log.put(dataset, failed, null);
            return failed;
        }
    }

    private record Done(Report report, Graph results) {
    }

    /** What a validation found in data that nobody keeps, for example in the grid of the future. */
    public record Examined(Report report, List<ValidationResults.Result> results) {
    }

    /** Validate a commit now, and do not keep a report. */
    // [impl->dsn~project-rules~2]
    public Examined examine(String dataset, UUID commit, Scope scope, RuleSet rules) throws InterruptedException {
        var report = create(commit, null, scope, rules, Trigger.PROJECT, "cimnemom");
        try {
            var done = examine(dataset, report, rules);
            return new Examined(done.report(), ValidationResults.list(done.results(), rules));
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            LOG.warn("The validation of the commit {} of {} failed", commit, dataset, e);
            return new Examined(report.with(Status.FAILED, message(e), now()), List.of());
        }
    }

    private Done examine(String dataset, Report report, RuleSet rules) throws Exception {
        var state = new RemoteState(store, dataset, report.commit());
        var context = contexts.resolveAll(dataset, new Scope(report.mas(), report.scenarioTime()).request(report.commit()));
        var catalog = profiles.of(state);
        var unknown = rules.shapes().stream().filter(name -> catalog.sets().stream().noneMatch(set -> set.name().equals(name))).toList();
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
        for (var answer : answers) {
            steps.add(answer.get().step());
            answer.get().results().find().forEach(results::add);
        }
        plan.skipped().forEach(item -> steps.add(new Step(item.shapes().name(), item.shapes().profiles(), List.of(), List.of(), null, ProfileCatalog.reason(item), false)));
        unknown.forEach(name -> steps.add(new Step(name, List.of(), List.of(), List.of(), null, "The dataset has no shapes with this name.", true)));
        var counts = new HashMap<Severity, Integer>();
        ValidationResults.nodes(results).forEach(node -> counts.merge(ValidationResults.severity(results, node), 1, Integer::sum));
        boolean isStopped = counts.keySet().stream().anyMatch(severity -> severity.compareTo(rules.severity()) <= 0);
        long errors = steps.stream().filter(Step::isError).count();
        boolean isEmpty = plan.runs().isEmpty();
        var done = new Report(report.id(), report.commit(), report.branch(), report.ruleSet(), report.trigger(),
                isStopped ? Status.VIOLATIONS : errors > 0 ? Status.INCOMPLETE : isEmpty ? Status.NOTHING : Status.CONFORMS, report.mas(), report.scenarioTime(), report.author(),
                report.created(), now(), counts.getOrDefault(Severity.VIOLATION, 0), counts.getOrDefault(Severity.WARNING, 0), counts.getOrDefault(Severity.INFO, 0),
                errors > 0 ? errors + " sets of shapes gave no report." : isEmpty ? "No set of shapes applies to this data." : null,
                context.chosen().stream().map(item -> item.data().part().model().getURI()).toList(), steps);
        return new Done(done, results);
    }

    private Answer validate(String dataset, UUID commit, String view, ValidationPlan.Run run, RuleSet rules) {
        var set = run.shapes();
        var graphs = new ArrayList<>(run.graphs());
        run.schemas().forEach(name -> graphs.add(INHERITANCE + name));
        var address = new StringBuilder("/shacl?commit=" + commit + "&shapes=" + StoreClient.encode(set.id()));
        graphs.forEach(graph -> address.append("&graph=").append(StoreClient.encode(graph)));
        try {
            if (!rules.disabled().isEmpty()) {
                // Only the shapes of this set can be disabled in this request.
                var shapes = store.graph(dataset, commit, NodeFactory.createURI(set.id()));
                rules.disabled().stream().filter(iri -> shapes.contains(NodeFactory.createURI(iri), Node.ANY, Node.ANY))
                        .forEach(iri -> address.append("&disable=").append(StoreClient.encode(iri)));
            }
            var headers = new HttpHeaders();
            headers.set(ViewHeader.NAME, view);
            headers.set(HttpHeaders.ACCEPT, Lang.NTRIPLES.getHeaderString());
            try (var answer = store.send(HttpMethod.POST, StoreClient.path(dataset, address.toString()), headers, new byte[0])) {
                var results = GraphMemFactory.createDefaultGraph();
                RDFParser.source(answer.body()).lang(Lang.NTRIPLES).parse(results);
                var nodes = ValidationResults.nodes(results);
                nodes.forEach(node -> results.add(node, ValidationResults.SHAPES, NodeFactory.createURI(set.id())));
                return new Answer(new Step(set.name(), set.profiles(), run.graphs(), run.missing(), nodes.size(), null, false), results);
            }
        } catch (RuntimeException e) {
            return new Answer(new Step(set.name(), set.profiles(), run.graphs(), run.missing(), null, message(e), true), GraphMemFactory.empty());
        }
    }

    private Set<List<String>> blocking(String dataset, Report report, RuleSet rule) {
        return ValidationResults.blocking(ValidationResults.read(log.results(dataset, report.id()).orElse(new byte[0])), rule);
    }

    /** The results of a validation as N-Triples. */
    public byte[] text(String dataset, UUID id) {
        return ValidationResults.text(log.results(dataset, id).orElse(new byte[0]));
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
