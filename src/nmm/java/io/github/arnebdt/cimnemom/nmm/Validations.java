package io.github.arnebdt.cimnemom.nmm;

import de.soptim.opencgmes.cimvocabcheck.core.prof.InstanceGraphs;
import de.soptim.opencgmes.cimvocabcheck.core.prof.ValidationPlan;
import de.soptim.opencgmes.cimxml.CimHeaderVocabulary;
import io.github.arnebdt.cimnemom.nmm.RuleSets.Mode;
import io.github.arnebdt.cimnemom.nmm.RuleSets.RuleSet;
import io.github.arnebdt.cimnemom.nmm.RuleSets.Severity;
import io.github.arnebdt.cimnemom.nmm.RuleSets.Trigger;
import io.github.arnebdt.cimnemom.nmm.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.ValidationLog.Report;
import io.github.arnebdt.cimnemom.nmm.ValidationLog.Status;
import io.github.arnebdt.cimnemom.nmm.ValidationLog.Step;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.ViewHeader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.vocabulary.RDF;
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
class Validations implements DisposableBean {

    private static final Logger LOG = LoggerFactory.getLogger(Validations.class);
    /** The start of the names of graphs that contain only the subclasses of one schema. */
    private static final String INHERITANCE = "cgmes:inheritance:";
    static final Node SHAPES_OF_RESULT = WorkingData.property("shapes");

    private static Node sh(String name) {
        return NodeFactory.createURI("http://www.w3.org/ns/shacl#" + name);
    }

    /** The rules do not permit the action. */
    static final class RulesException extends RuntimeException {
        private final UUID commit;
        private final transient List<Report> reports;

        RulesException(UUID commit, List<Report> reports, String detail) {
            super(detail);
            this.commit = commit;
            this.reports = reports;
        }

        UUID commit() {
            return commit;
        }

        List<Report> reports() {
            return reports;
        }
    }

    /** The data for one validation: some authorities at one time. */
    record Scope(List<String> mas, Instant time) {

        ContextRequest request(UUID commit) {
            return new ContextRequest(new Selector(null, commit, null, null), mas, time, null, null, List.of());
        }
    }

    private record Job(String dataset, Report report, RuleSet rules) {
    }

    private final StoreClient store;
    private final Contexts contexts;
    private final WorkingDataCache workingData;
    private final SchemaCache schemas;
    private final ProfileCache profiles;
    private final ValidationLog log;
    private final String solution;
    private final ExecutorService workers;
    /** The requests to the store. A thread of a worker waits for them. */
    private final ExecutorService requests;
    private final Map<UUID, Job> waiting = new ConcurrentHashMap<>();

    Validations(StoreClient store, Contexts contexts, WorkingDataCache workingData, SchemaCache schemas, ProfileCache profiles, ValidationLog log, NmmSettings settings) {
        this.store = store;
        this.contexts = contexts;
        this.workingData = workingData;
        this.schemas = schemas;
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

    RuleSets rules(String dataset, UUID commit) {
        return RuleSets.of(store.graphOrEmpty(dataset, commit, RuleSets.GRAPH));
    }

    // Start

    Report start(String dataset, UUID commit, String branch, Scope scope, RuleSet rules, Trigger trigger, String author) {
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

    /** Start the validations after a change. An error here has no effect on the change. */
    void changed(String dataset, String branch, UUID before, UUID commit, List<Trigger> triggers, String author) {
        try {
            var state = new RemoteState(store, dataset, commit);
            if (!ProfileCache.hasShapes(state)) {
                return;
            }
            if (triggers.contains(Trigger.EDIT)) {
                replaceWaiting(dataset, branch);
            }
            var rules = rules(dataset, before).rules().stream().filter(rule -> rule.mode(triggers) == Mode.BACKGROUND).toList();
            var scopes = rules.isEmpty() ? List.<Scope>of() : scopes(dataset, before, commit);
            for (var rule : rules) {
                var trigger = triggers.stream().filter(item -> rule.mode(item) == Mode.BACKGROUND).findFirst().orElseThrow();
                scopes.forEach(scope -> start(dataset, commit, branch, scope, rule, trigger, author));
            }
        } catch (RuntimeException e) {
            LOG.error("The server cannot start the validation of the commit {} of {}", commit, dataset, e);
        }
    }

    /** Start the validations of all data for a new branch. */
    void branched(String dataset, String branch, UUID commit, String author) {
        try {
            if (new Selector(branch, null, null, null).isTemporary()) {
                return;
            }
            var rules = rules(dataset, commit).rules().stream().filter(rule -> rule.mode(Trigger.BRANCH) == Mode.BACKGROUND).toList();
            if (!rules.isEmpty() && ProfileCache.hasShapes(new RemoteState(store, dataset, commit))) {
                var scopes = allScopes(dataset, commit);
                rules.forEach(rule -> scopes.forEach(scope -> start(dataset, commit, branch, scope, rule, Trigger.BRANCH, author)));
            }
        } catch (RuntimeException e) {
            LOG.error("The server cannot start the validation of the branch {} of {}", branch, dataset, e);
        }
    }

    /** The rule sets that an action must pass. */
    List<RuleSet> required(String dataset, UUID before, List<Trigger> triggers) {
        return rules(dataset, before).rules().stream().filter(rule -> rule.mode(triggers) == Mode.REQUIRED).toList();
    }

    /**
     * Validate a commit before an action.
     *
     * @param before the old data, or null if all data is new
     * @throws RulesException if the results do not permit the action
     */
    // [impl->dsn~validation-gate~1]
    void require(String dataset, String branch, UUID before, UUID commit, List<RuleSet> rules, List<Trigger> triggers, String author) {
        var scopes = before == null ? allScopes(dataset, commit) : scopes(dataset, before, commit);
        var stopped = new ArrayList<Report>();
        var reasons = new LinkedHashSet<String>();
        for (var rule : rules) {
            var trigger = triggers.stream().filter(item -> rule.mode(item) == Mode.REQUIRED).findFirst().orElseThrow();
            for (var scope : scopes) {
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

    /** The results that can stop an action. Two results are equal if they tell the same about the same object. */
    private Set<List<String>> blocking(String dataset, Report report, RuleSet rule) {
        var results = results(dataset, report.id());
        var found = new HashSet<List<String>>();
        results.find(Node.ANY, RDF.type.asNode(), sh("ValidationResult")).mapWith(t -> t.getSubject()).filterKeep(node -> severity(results, node).compareTo(rule.severity()) <= 0)
                .forEach(node -> {
                    var key = new ArrayList<String>();
                    for (var property : List.of(sh("focusNode"), sh("resultPath"), sh("value"), sh("sourceShape"), sh("resultMessage"), SHAPES_OF_RESULT)) {
                        key.add(results.find(node, property, Node.ANY).mapWith(t -> t.getObject().isBlank() ? "" : t.getObject().toString()).toList().stream().sorted().toList().toString());
                    }
                    found.add(key);
                });
        return found;
    }

    private static Severity severity(Graph results, Node node) {
        var value = WorkingData.value(results, node, sh("resultSeverity"));
        return value == null || value.endsWith("Violation") ? Severity.VIOLATION : value.endsWith("Warning") ? Severity.WARNING : Severity.INFO;
    }

    // Find the data

    /** The authorities and the times whose data changed between two commits. */
    List<Scope> scopes(String dataset, UUID before, UUID commit) {
        var old = workingData.of(dataset, before);
        return scopes(workingData.of(dataset, commit), workingData.of(dataset, commit).values().stream()
                .filter(data -> old.get(data.part().model()) == null || !Objects.equals(old.get(data.part().model()).revision(), data.revision())).toList());
    }

    private List<Scope> allScopes(String dataset, UUID commit) {
        var all = workingData.of(dataset, commit);
        return scopes(all, all.values());
    }

    private static List<Scope> scopes(Map<Node, WorkingData> all, Collection<WorkingData> changed) {
        var times = new TreeMap<String, Set<Instant>>();
        var grids = all.values().stream().filter(data -> data.part().kind() == Part.Kind.GRID && data.authority() != null).toList();
        // A boundary has an effect on each grid.
        boolean isShared = changed.stream().anyMatch(data -> data.part().kind() != Part.Kind.GRID);
        for (var data : isShared ? grids : changed.stream().filter(grids::contains).toList()) {
            var newest = grids.stream().filter(item -> item.authority().equals(data.authority())).map(WorkingData::start).filter(Objects::nonNull).max(Instant::compareTo).orElse(null);
            var own = times.computeIfAbsent(data.authority(), name -> new HashSet<>());
            // The data of one hour has an effect only on this hour. All other changes are also visible in the newest data.
            if (changed.contains(data) && data.start() != null) {
                own.add(data.start());
            }
            if (newest != null && (isShared || data.start() == null)) {
                own.add(newest);
            }
        }
        var scopes = new ArrayList<Scope>();
        times.forEach((authority, own) -> {
            if (own.isEmpty()) {
                scopes.add(new Scope(List.of(authority), null));
            } else {
                new TreeSet<>(own).forEach(time -> scopes.add(new Scope(List.of(authority), time)));
            }
        });
        return scopes;
    }

    private InstanceGraphs data(Context context, RemoteState state) {
        var known = schemas.of(state).schemas();
        var own = new TreeMap<String, Set<String>>();
        var headers = new TreeSet<String>();
        var shared = new TreeSet<String>();
        for (var item : context.chosen()) {
            var part = item.data().part();
            if (item.model() != null) {
                headers.add(part.headerInContext().getURI());
            }
            if (item.isNewest() && !state.contains(part.model())) {
                // A model can contain only a header.
                continue;
            }
            var graph = part.modelInContext().getURI();
            var names = new TreeSet<String>();
            for (var property : List.of(ModelHeaders.PROFILE, CimHeaderVocabulary.PREDICATE_CONFORMS_TO)) {
                WorkingData.values(item.data().info(), part.model(), property).forEach(iri -> known.find(iri).ifPresent(names::add));
            }
            names.add(part.profile());
            names.forEach(name -> own.computeIfAbsent(name, n -> new TreeSet<>()).add(graph));
            if (part.kind() != Part.Kind.GRID) {
                shared.add(graph);
            }
        }
        return new InstanceGraphs(own, headers, shared, own.containsKey(solution));
    }

    // Validate

    private record Answer(Step step, Graph results) {
    }

    private Report run(String dataset, Report start, RuleSet rules) {
        var report = start;
        log.put(dataset, report.with(Status.RUNNING, null, null), null);
        try {
            var state = new RemoteState(store, dataset, report.commit());
            var context = contexts.resolveAll(dataset, new Scope(report.mas(), report.scenarioTime()).request(report.commit()));
            var catalog = profiles.of(state);
            var unknown = rules.shapes().stream().filter(name -> catalog.sets().stream().noneMatch(set -> set.name().equals(name))).toList();
            var plan = catalog.plan(data(context, state), rules::contains);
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
            results.find(Node.ANY, RDF.type.asNode(), sh("ValidationResult")).forEach(t -> counts.merge(severity(results, t.getSubject()), 1, Integer::sum));
            boolean isStopped = counts.keySet().stream().anyMatch(severity -> severity.compareTo(rules.severity()) <= 0);
            long errors = steps.stream().filter(Step::isError).count();
            boolean isEmpty = plan.runs().isEmpty();
            var done = new Report(report.id(), report.commit(), report.branch(), report.ruleSet(), report.trigger(),
                    isStopped ? Status.VIOLATIONS : errors > 0 ? Status.INCOMPLETE : isEmpty ? Status.NOTHING : Status.CONFORMS, report.mas(), report.scenarioTime(), report.author(),
                    report.created(), now(), counts.getOrDefault(Severity.VIOLATION, 0), counts.getOrDefault(Severity.WARNING, 0), counts.getOrDefault(Severity.INFO, 0),
                    errors > 0 ? errors + " sets of shapes gave no report." : isEmpty ? "No set of shapes applies to this data." : null,
                    context.chosen().stream().map(item -> item.data().part().model().getURI()).toList(), steps);
            log.put(dataset, done, compress(results));
            return done;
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
                var nodes = results.find(Node.ANY, RDF.type.asNode(), sh("ValidationResult")).mapWith(t -> t.getSubject()).toList();
                nodes.forEach(node -> results.add(node, SHAPES_OF_RESULT, NodeFactory.createURI(set.id())));
                return new Answer(new Step(set.name(), set.profiles(), run.graphs(), run.missing(), nodes.size(), null, false), results);
            }
        } catch (RuntimeException e) {
            return new Answer(new Step(set.name(), set.profiles(), run.graphs(), run.missing(), null, message(e), true), GraphMemFactory.empty());
        }
    }

    // Results

    Graph results(String dataset, UUID id) {
        var graph = GraphMemFactory.createDefaultGraph();
        log.results(dataset, id).ifPresent(bytes -> {
            try (var in = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                RDFParser.source(in).lang(Lang.NTRIPLES).parse(graph);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        return graph;
    }

    /** The results as N-Triples. */
    byte[] text(String dataset, UUID id) {
        return log.results(dataset, id).map(bytes -> {
            try (var in = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                return in.readAllBytes();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }).orElse(new byte[0]);
    }

    private static byte[] compress(Graph graph) {
        var out = new ByteArrayOutputStream();
        try (var zip = new GZIPOutputStream(out)) {
            RDFWriter.source(graph).lang(Lang.NTRIPLES).output(zip);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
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
