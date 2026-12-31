package io.github.arnebdt.cimnemom.nmm.validation;

import io.github.arnebdt.cimnemom.nmm.cache.ProfileCache;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.context.Context;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.context.MissingObjects;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.RuleSet;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.Severity;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Report;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationScopes.Scope;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.NodeFactory;
import org.springframework.stereotype.Component;

/**
 * Tells which quality gates a version of the data passes. It uses only the reports of earlier validations and starts none.
 *
 * <p>A user who cannot read all data of a context gets no information about its results.
 */
// [impl->dsn~quality-gates~3]
@Component
public class Gates {

    static final int MAX_SCOPES = 200;

    /** The order is the priority: the first status that one of the scopes has is the status of the gate. */
    public enum Status { NOT_PASSED, RUNNING, OUT_OF_DATE, NOT_EXAMINED, LIMITED, PASSED }

    public enum Cause { RESULTS, ERROR, NO_DATA, NO_SHAPES }

    /**
     * The status for some authorities at one time.
     *
     * @param missing  the necessary profiles without data, or without shapes for the cause NO_SHAPES
     * @param models   the models that the necessary data depends on and that the server does not know
     * @param objects  the objects that the necessary data uses, and that the valid version of a boundary does not contain
     * @param report   the report with the results, or null
     * @param message  the reason of an error, or null
     * @param changed  the number of results whose own severity is different from the published one
     * @param off      the number of rules that were off in these sets
     * @param sets     the number of sets of shapes that operated
     * @param skipped  the number of sets of shapes that did not
     */
    public record ScopeStatus(List<String> mas, Instant scenarioTime, Status status, Cause cause, List<String> missing, List<String> models, List<MissingObjects.Item> objects, UUID report, Instant finished, String message,
                        Integer violations, Integer warnings, Integer infos, Integer changed, Integer off, Integer sets, Integer skipped) {
    }

    /**
     * @param isGate   false for a rule set that is no quality gate. Only the parameter ruleSets=all gives such an entry.
     * @param severity the lowest severity that stops the gate
     */
    public record Gate(String name, String title, boolean isGate, Severity severity, Status status, List<ScopeStatus> scopes) {
    }

    /**
     * @param isLimited true if the version contains data that the user cannot read
     * @param next      the time for the next request, or null
     */
    public record Overview(UUID commit, boolean isLimited, Instant next, List<Gate> gates) {
    }

    /**
     * What the user of the request can read.
     *
     * @param canReadAll true if the user can read each graph of the grid
     * @param reports    tells which reports the user can read
     * @param isAllRuleSets true if the answer also contains the rule sets that are no quality gates
     */
    public record Reader(Access access, boolean canReadAll, Predicate<Report> reports, boolean isAllRuleSets) {
    }

    /** The scopes of an answer. */
    private record Selection(List<Scope> scopes, boolean isLimited, Instant next) {
    }

    /**
     * The facts about one scope.
     *
     * @param context   the complete context, or null if the service cannot make it
     * @param profiles  the profiles with data
     * @param isLimited true if the user cannot read all data
     * @param objects   finds the objects that the valid version of a boundary does not contain
     */
    private record Facts(Scope scope, Context context, Set<String> profiles, boolean isLimited, String error, Supplier<List<MissingObjects.Item>> objects) {
    }

    private final StoreClient store;
    private final Contexts contexts;
    private final WorkingDataCache workingData;
    private final ProfileCache profiles;
    private final ValidationScopes scopes;
    private final Validations validations;
    private final ValidationLog log;
    private final MissingObjects missingObjects;

    Gates(StoreClient store, Contexts contexts, WorkingDataCache workingData, ProfileCache profiles, ValidationScopes scopes, Validations validations, ValidationLog log, MissingObjects missingObjects) {
        this.store = store;
        this.contexts = contexts;
        this.workingData = workingData;
        this.profiles = profiles;
        this.scopes = scopes;
        this.validations = validations;
        this.log = log;
        this.missingObjects = missingObjects;
    }

    /**
     * The profiles that a quality gate needs and whose data does not exist, for each scope with this problem.
     *
     * @return a text for each scope
     */
    // [impl->dsn~workflow-tasks~3]
    public List<String> missing(String dataset, UUID commit, List<Scope> parts, RuleSet gate) {
        if (!gate.gate() || gate.needs().isEmpty()) {
            return List.of();
        }
        var state = new RemoteState(store, dataset, commit);
        var reader = new Reader(Access.ALL, true, report -> true, true);
        return parts.stream().flatMap(scope -> {
            var facts = facts(dataset, state, scope, reader);
            // The validation itself finds the reason if there is no context.
            var missing = facts.context() == null ? List.<String>of() : gate.needs().stream().filter(profile -> !facts.profiles().contains(profile)).toList();
            return missing.isEmpty() ? Stream.<String>empty() : Stream.of(String.join(", ", missing) + " of " + String.join(", ", scope.mas()) + (scope.time() == null ? "" : " at " + scope.time()));
        }).toList();
    }

    /** The status for the newest data of each authority. */
    public Overview newest(String dataset, Selector selector, Reader reader) {
        var commit = store.resolve(dataset, selector);
        var times = new TreeMap<String, Instant>();
        var data = readable(dataset, commit, reader);
        data.keySet().forEach(authority -> times.put(authority, null));
        data.forEach((authority, items) -> items.stream().map(WorkingData::start).filter(Objects::nonNull).max(Instant::compareTo).ifPresent(time -> times.put(authority, time)));
        return overview(dataset, selector, commit, reader, new Selection(times.entrySet().stream().map(item -> new Scope(List.of(item.getKey()), item.getValue())).toList(),
                hidesData(dataset, commit, reader), null));
    }

    /** The status for each authority at each of its times. An answer contains only complete times. */
    // [impl->dsn~gate-interface~2]
    public Overview all(String dataset, Selector selector, Instant from, Reader reader) {
        var commit = store.resolve(dataset, selector);
        var byTime = new TreeMap<Instant, List<Scope>>(Comparator.nullsFirst(Comparator.naturalOrder()));
        readable(dataset, commit, reader).forEach((authority, items) -> {
            var times = new TreeSet<>(contexts.scenarioTimes(dataset, commit, authority, reader.access()));
            items.stream().map(WorkingData::start).filter(Objects::nonNull).max(Instant::compareTo).ifPresent(times::add);
            (times.isEmpty() ? Stream.of((Instant) null) : times.stream()).forEach(time ->
                    byTime.computeIfAbsent(time, key -> new ArrayList<>()).add(new Scope(List.of(authority), time)));
        });
        var selected = new ArrayList<Scope>();
        Instant next = null;
        for (var entry : (from == null ? byTime : byTime.tailMap(from, true)).entrySet()) {
            if (!selected.isEmpty() && selected.size() + entry.getValue().size() > MAX_SCOPES) {
                next = entry.getKey();
                break;
            }
            selected.addAll(entry.getValue());
        }
        return overview(dataset, selector, commit, reader, new Selection(selected, hidesData(dataset, commit, reader), next));
    }

    /** The status for one context. */
    public Overview one(String dataset, ContextRequest request, Reader reader) {
        var commit = store.resolve(dataset, request.selector());
        // An error must tell only about data that the user can read.
        var context = contexts.resolve(dataset, request, commit, reader.access());
        return overview(dataset, request.selector(), commit, reader, new Selection(List.of(new Scope(request.authorities(), context.scenarioTime())), context.isLimited(), null));
    }

    /** The data of the grids that the user can read, by the authority. */
    private Map<String, List<WorkingData>> readable(String dataset, UUID commit, Reader reader) {
        return grids(dataset, commit).filter(data -> reader.access().canRead(data.part().model())).collect(Collectors.groupingBy(WorkingData::authority, TreeMap::new, Collectors.toList()));
    }

    private Stream<WorkingData> grids(String dataset, UUID commit) {
        return workingData.of(dataset, commit).values().stream().filter(data -> data.part().kind() == Part.Kind.GRID && data.authority() != null);
    }

    private boolean hidesData(String dataset, UUID commit, Reader reader) {
        return grids(dataset, commit).anyMatch(data -> !reader.access().canRead(data.part().model()));
    }

    private Overview overview(String dataset, Selector selector, UUID commit, Reader reader, Selection selection) {
        var gates = validations.rules(dataset, commit).rules().stream().filter(rule -> rule.gate() || reader.isAllRuleSets()).toList();
        if (gates.isEmpty()) {
            return new Overview(commit, selection.isLimited(), selection.next(), List.of());
        }
        var state = new RemoteState(store, dataset, commit);
        var facts = selection.scopes().stream().map(scope -> facts(dataset, state, scope, reader)).toList();
        var version = profiles.fingerprint(state);
        // An older state of a branch can have newer reports. They are not older reports about the same data.
        var branch = selector.asOf() == null ? selector.branch() : null;

        // Read all reports with only some requests to the database.
        var inputs = new HashSet<String>();
        var older = new HashSet<String>();
        for (var gate : gates) {
            for (var item : facts) {
                if (!item.isLimited() && item.context() != null) {
                    inputs.add(input(item, version, gate));
                    if (branch != null) {
                        older.add(ValidationLog.scope(gate.name(), branch, item.scope().mas(), item.scope().time()));
                    }
                }
            }
        }
        var found = new Found(dataset, commit, version, branch, reader, validations.active(log.open(dataset)), log.newestByInput(dataset, inputs), log.newestByScope(dataset, older));
        return new Overview(commit, selection.isLimited(), selection.next(), gates.stream().map(gate -> {
            var parts = facts.stream().map(item -> found.status(gate, item)).toList();
            var status = parts.stream().map(ScopeStatus::status).min(Comparator.naturalOrder()).orElse(selection.isLimited() ? Status.LIMITED : Status.NOT_EXAMINED);
            return new Gate(gate.name(), gate.title(), gate.gate(), gate.severity(), status == Status.PASSED && selection.isLimited() ? Status.LIMITED : status, parts);
        }).toList());
    }

    // [impl->dsn~quality-gates~3]
    private Facts facts(String dataset, RemoteState state, Scope scope, Reader reader) {
        try {
            var context = contexts.resolveAll(dataset, scope.request(state.commit()));
            return context.visible(reader.access()).isLimited() ? new Facts(scope, null, Set.of(), true, null, List::of)
                    : new Facts(scope, context, scopes.graphs(context, state).byProfile().keySet(), false, null, () -> missingObjects.find(dataset, context));
        } catch (VersionException e) {
            // The cause can be data that the user cannot read.
            return new Facts(scope, null, Set.of(), !reader.canReadAll(), e.getMessage(), List::of);
        }
    }

    private String input(Facts facts, String version, RuleSet gate) {
        return validations.input(facts.scope().mas(), facts.context(), version, gate);
    }

    /** All reports for one answer. */
    private final class Found {
        private final String dataset;
        private final UUID commit;
        private final String version;
        private final String branch;
        private final Reader reader;
        private final List<ValidationLog.Open> open;
        private final Map<String, Report> byInput;
        private final Map<String, Report> byScope;

        Found(String dataset, UUID commit, String version, String branch, Reader reader, List<ValidationLog.Open> open, Map<String, Report> byInput,
              Map<String, Report> byScope) {
            this.dataset = dataset;
            this.commit = commit;
            this.version = version;
            this.branch = branch;
            this.reader = reader;
            this.open = open;
            this.byInput = byInput;
            this.byScope = byScope;
        }

        ScopeStatus status(RuleSet gate, Facts facts) {
            var scope = facts.scope();
            if (facts.isLimited()) {
                return without(scope, Status.LIMITED, null, null, null);
            }
            if (facts.context() == null) {
                // Each validation of this data fails with the same error.
                return without(scope, Status.NOT_PASSED, Cause.ERROR, null, facts.error());
            }
            var needs = gate.gate() ? gate.needs() : List.<String>of();
            var missing = needs.stream().filter(profile -> !facts.profiles().contains(profile)).toList();
            var models = facts.context().missing().stream().filter(item -> needs.contains(item.user().part().profile())).map(Context.Missing::model).distinct().sorted().toList();
            var objects = facts.objects().get().stream().filter(item -> needs.contains(Part.of(NodeFactory.createURI(item.neededBy())).orElseThrow().profile())).toList();
            if (!missing.isEmpty() || !models.isEmpty() || !objects.isEmpty()) {
                return new ScopeStatus(scope.mas(), scope.time(), Status.NOT_PASSED, Cause.NO_DATA, missing, models, objects, null, null, null, null, null, null, null, null, null, null);
            }
            var input = input(facts, version, gate);
            var running = validations.findOpen(dataset, open, commit, scope, gate, input);
            if (running.isPresent()) {
                return without(scope, Status.RUNNING, null, running.get().id(), null);
            }
            var report = byInput.get(input);
            if (report != null) {
                return examined(scope, gate, report);
            }
            var older = branch == null ? null : byScope.get(ValidationLog.scope(gate.name(), branch, scope.mas(), scope.time()));
            // An older report can contain data that the user cannot read.
            return older == null || !reader.reports().test(older) ? without(scope, Status.NOT_EXAMINED, null, null, null)
                    : with(scope, Status.OUT_OF_DATE, null, List.of(), validations.complete(dataset, older).judge(gate));
        }

        private ScopeStatus examined(Scope scope, RuleSet gate, Report report) {
            var judged = validations.complete(dataset, report).judge(gate);
            if (report.status() == ValidationLog.Status.FAILED || report.hasError()) {
                return with(scope, Status.NOT_PASSED, Cause.ERROR, List.of(), judged);
            }
            var without = withoutShapes(gate, report);
            return switch (judged.status()) {
                case VIOLATIONS -> with(scope, Status.NOT_PASSED, Cause.RESULTS, List.of(), judged);
                case NOTHING -> with(scope, Status.NOT_EXAMINED, Cause.NO_SHAPES, without, judged);
                default -> without.isEmpty() ? with(scope, Status.PASSED, null, List.of(), judged) : with(scope, Status.NOT_EXAMINED, Cause.NO_SHAPES, without, judged);
            };
        }

        /**
         * The necessary profiles whose data no set of shapes examined. This applies only if the service selects the sets. If a gate names its
         * sets, a deleted set is an error, and its author knows which profiles they examine.
         */
        private static List<String> withoutShapes(RuleSet gate, Report report) {
            return !gate.gate() || !gate.profiles() ? List.of() : gate.needs().stream()
                    .filter(profile -> report.steps().stream().noneMatch(step -> step.results() != null && step.profiles().contains(profile))).toList();
        }

        private ScopeStatus without(Scope scope, Status status, Cause cause, UUID report, String message) {
            return new ScopeStatus(scope.mas(), scope.time(), status, cause, List.of(), List.of(), List.of(), report, null, message, null, null, null, null, null, null, null);
        }

        private ScopeStatus with(Scope scope, Status status, Cause cause, List<String> missing, Report report) {
            int sets = (int) report.steps().stream().filter(step -> step.results() != null).count();
            // The message can contain the names of data that the user cannot read.
            return new ScopeStatus(scope.mas(), scope.time(), status, cause, missing, List.of(), List.of(), report.id(), report.finished(), cause == Cause.ERROR && reader.canReadAll() ? report.message() : null,
                    report.violations(), report.warnings(), report.infos(), report.changed(), report.off(), sets, report.steps().size() - sets);
        }
    }
}
