package io.github.arnebdt.cimnemom.nmm.context;

import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.context.Context.Chosen;
import io.github.arnebdt.cimnemom.nmm.context.Context.LeftOut;
import io.github.arnebdt.cimnemom.nmm.context.Context.Missing;
import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.model.Part.Kind;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData.Link;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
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
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;

/** The calculation of one context. Each object calculates only one time. */
// [impl->dsn~context-resolution~5]
final class ContextResolution {

    private static final int TIMES_IN_MESSAGE = 10;

    /** Some data, and the exact commits below it that its user gives. */
    private record Used(WorkingData data, Map<Node, UUID> exact) {
    }

    /** A link that selects data for a different time. The user of the link is the data that contains it. */
    private record Displacing(WorkingData user, WorkingData target) {
    }

    /** Where the calculation finds its data. */
    record Sources(StoreClient store, WorkingDataCache cache, Register register, Roles roles, DatasetTypes types, List<String> boundaryUsers) {
    }

    private final Sources sources;
    private final String dataset;
    private final ContextRequest request;
    private final UUID commit;
    /** All working data at the commit of the request. */
    private final Map<Node, WorkingData> newest;
    private final TimeSlots slots;
    private final SharedVersions shared;
    private final Dependencies dependencies;
    /** If true, the context is a part of a longer period. An authority can then have no data. */
    private final boolean isPart;
    /** The messages of errors contain only data that the user can read. */
    private final Access access;
    /** Results that inputs use. They must agree with the context also. */
    private final Map<Node, WorkingData> usedResults = new LinkedHashMap<>();
    /** The selected data, by purpose, profile and authority. */
    private final Map<String, Chosen> chosen = new LinkedHashMap<>();
    private final Map<Node, LeftOut> leftOut = new LinkedHashMap<>();
    private final Set<Missing> missing = new LinkedHashSet<>();
    /** The data for a time that a selected input topology names. */
    private final List<Used> timed = new ArrayList<>();
    /** The data whose links the service follows at this time. Incorrect files can contain a circle. */
    private final Set<Node> open = new HashSet<>();
    private Instant time;

    /** @param isHidden tells if data with this profile does not exist for the request */
    ContextResolution(Sources sources, String dataset, ContextRequest request, UUID commit, Dependencies dependencies, boolean isPart, Access access, Predicate<String> isHidden) {
        this.sources = sources;
        this.dataset = dataset;
        this.request = request;
        this.commit = commit;
        var newest = sources.cache().of(dataset, commit);
        if (newest.values().stream().anyMatch(data -> isHidden.test(data.part().profile()))) {
            newest = new LinkedHashMap<>(newest);
            newest.values().removeIf(data -> isHidden.test(data.part().profile()));
        }
        this.newest = newest;
        this.slots = sources.cache().slots(dataset, commit);
        this.dependencies = dependencies;
        this.shared = new SharedVersions(newest.values(), dependencies, sources.boundaryUsers());
        this.isPart = isPart;
        this.access = access;
    }

    private boolean isResult(WorkingData data) {
        return sources.roles().isResult(dataset, commit, data);
    }

    /** Test if the register contained the entry at the time of the request. */
    static boolean isKnown(Register.Entry entry, Selector selector) {
        return selector.asOf() == null || !entry.time().isAfter(selector.asOf());
    }

    private boolean canRead(WorkingData data) {
        return access.canRead(data.part().model());
    }

    Context resolve() {
        select();
        var chosen = chosen();
        return new Context(commit, time, chosen, List.copyOf(leftOut.values()), List.copyOf(missing), notes(chosen), bases(chosen), false);
    }

    /** Select the data, without the information about the exchanged models. */
    List<WorkingData> select() {
        if (!request.models().isEmpty()) {
            exchangedModels();
        } else {
            time = scenarioTime();
            var candidates = candidates();
            if (request.version() != null) {
                exchangedVersion(candidates);
            } else if (request.start() != null) {
                startFrom(request.start(), candidates);
            } else {
                newestInputs(candidates);
            }
        }
        return chosen.values().stream().map(Chosen::data).toList();
    }

    // The candidates

    /** If the client gives no scenario time, there must be only one. */
    private Instant scenarioTime() {
        if (request.scenarioTime() != null) {
            return request.scenarioTime();
        }
        var times = scenarioTimes();
        if (times.size() > 1) {
            throw new VersionException(Code.INVALID, "The dataset contains more than one scenario time. Use the parameter scenarioTime. " + text(times));
        }
        return times.isEmpty() ? null : times.getFirst();
    }

    /** The scenario times of the requested grids, from old to new. */
    List<Instant> scenarioTimes() {
        var grids = newest.values().stream().filter(data -> data.part().kind() == Kind.GRID && data.start() != null && isRequested(data) && canRead(data)).toList();
        // Data that applies to many times does not tell which time the client wants.
        var exact = times(grids.stream().filter(data -> !data.hasPeriod()));
        return !exact.isEmpty() ? exact : times(grids.stream());
    }

    private static List<Instant> times(Stream<WorkingData> data) {
        return data.map(WorkingData::start).filter(Objects::nonNull).distinct().sorted().toList();
    }

    /** The newest times are the most important ones. */
    private static String text(List<Instant> times) {
        var last = times.subList(Math.max(0, times.size() - TIMES_IN_MESSAGE), times.size());
        return "The " + (last.size() < times.size() ? "last " : "") + "times are " + last + ".";
    }

    private boolean isRequested(WorkingData data) {
        return request.authorities().isEmpty() || request.authorities().contains(data.authority());
    }

    /**
     * The data of the authorities at the scenario time. If more than one period or time slot contains the time, the data with the
     * last start applies.
     */
    private List<WorkingData> candidates() {
        var candidates = new LinkedHashMap<String, WorkingData>();
        newest.values().stream().filter(data -> data.part().kind() == Kind.GRID && isRequested(data) && slots.covers(data, time))
                .sorted(TimeSlots.best(time))
                .forEach(data -> candidates.put(data.part().series(), data));
        for (var authority : request.authorities()) {
            if (!isPart && candidates.values().stream().filter(this::canRead).noneMatch(data -> authority.equals(data.authority()))) {
                var times = times(newest.values().stream().filter(this::canRead).filter(data -> authority.equals(data.authority())));
                throw new VersionException(Code.NOT_FOUND, "The authority " + authority + " has no data"
                        + (times.isEmpty() ? ". The authorities are " + newest.values().stream().filter(this::canRead).map(WorkingData::authority)
                                .filter(Objects::nonNull).distinct().sorted().toList() + "." : " at " + time + ". " + text(times)));
            }
        }
        return List.copyOf(candidates.values());
    }

    // The three types of start

    /** Take the newest inputs, and add the results that agree with them. */
    private void newestInputs(List<WorkingData> candidates) {
        var inputs = candidates.stream().filter(data -> !isResult(data)).toList();
        var displaced = displaced(inputs);
        // A link is more important than the scenario time. Thus the linked data comes first.
        for (var data : inputs) {
            if (!displaced.containsKey(data)) {
                links(data, Map.of(), false, "used by " + data.part().model());
            }
        }
        for (var data : inputs) {
            if (displaced.containsKey(data)) {
                leaveOut(data, displaced.get(data));
            } else {
                choose(data, newestInput(data));
            }
        }
        timedData(false);
        candidates.stream().filter(this::isResult).forEach(data -> usedResults.putIfAbsent(data.part().model(), data));
        if (!request.authorities().isEmpty()) {
            addResults(results());
            if (chosen.isEmpty() && !isPart) {
                // The authority has only results, for example a coordinator that merges the grids.
                results().stream().filter(data -> leftOut.containsKey(data.part().model()) && canRead(data)).findFirst().ifPresent(this::requireResult);
            }
            addNeighbours();
        } else {
            addOtherKinds();
            addResults(results());
        }
    }

    private String newestInput(WorkingData data) {
        var slot = slots.of(data);
        return "the newest input" + (isInputTopology(data) ? ", because the equipment has terminals without a connection" : "") + (slot == null || data.end() != null || time == null || time.equals(data.start()) ? ""
                : " for the " + switch (slot) {
                    case DAILY -> "day";
                    case HOURLY -> "hour";
                    case QUARTER_HOURLY -> "quarter of an hour";
                    case WHOLE_STUDY, EXACT -> "time";
                });
    }

    private List<WorkingData> results() {
        return List.copyOf(usedResults.values());
    }

    /**
     * Find the inputs that the context does not need, because a link of a different input selects data for a different time.
     *
     * @return the inputs and the links that replace them
     */
    private Map<WorkingData, Displacing> displaced(List<WorkingData> inputs) {
        var displaced = Map.<WorkingData, Displacing>of();
        // Data that is not in the context cannot displace other data. Thus try again after each change.
        for (int i = 0; i <= inputs.size(); i++) {
            var used = new HashMap<String, Map<Node, Displacing>>();
            var done = new HashSet<Node>();
            for (var data : inputs) {
                if (!displaced.containsKey(data)) {
                    collect(data, used, done);
                }
            }
            var next = new LinkedHashMap<WorkingData, Displacing>();
            for (var data : inputs) {
                var others = used.getOrDefault(data.part().series(), Map.of());
                if (!others.isEmpty() && !others.containsKey(data.part().model())) {
                    next.put(data, others.values().iterator().next());
                }
            }
            if (next.equals(displaced)) {
                break;
            }
            displaced = next;
        }
        return displaced;
    }

    /** Collect the names of all data that some data uses. */
    private void collect(WorkingData data, Map<String, Map<Node, Displacing>> used, Set<Node> done) {
        if (done.add(data.part().model())) {
            for (var link : links(data, this::content)) {
                // A boundary and common data never select data for a different time.
                var target = shared.contains(link) ? null : newest(link);
                if (target != null && !isResult(target)) {
                    used.computeIfAbsent(target.part().series(), series -> new LinkedHashMap<>()).putIfAbsent(target.part().model(), new Displacing(data, target));
                    collect(target, used, done);
                }
            }
        }
    }

    /**
     * The newest content. If this branch never contained the data, use the content that the link selects. A link to a substitute does not select a time, thus data
     * with a time has priority.
     */
    // [impl->dsn~substitutes~1]
    private WorkingData newest(Link link) {
        var current = newest.get(link.graph());
        if (current != null) {
            return slots.isSubstitute(current) ? best(current.part().series()) : current;
        }
        boolean isDeleted = sources.store().contains(dataset, commit, link.revision());
        return isDeleted ? null : at(link);
    }

    private void requireResult(WorkingData data) {
        throw new VersionException(Code.MODEL_CONFLICT, "The context has no inputs, and the result " + data.part().model() + " does not agree with the newest data: "
                + leftOut.get(data.part().model()).reason() + " To use this result with its inputs, set start=" + data.part().profile() + ".");
    }

    /** Take the newest data of one profile and exactly the commits that it used. */
    private void startFrom(String profile, List<WorkingData> candidates) {
        var starts = candidates.stream().filter(data -> data.part().profile().equals(profile) && canRead(data)).toList();
        if (starts.isEmpty()) {
            throw new VersionException(Code.NOT_FOUND, "The authorities have no data with the profile " + profile + " at " + time + ".");
        }
        for (var data : starts) {
            links(data, Map.of(), true, "used by " + data.part().model());
            choose(data, "the start");
        }
        timedData(true);
        addResults(candidates.stream().filter(data -> !starts.contains(data)).toList());
        if (request.authorities().isEmpty()) {
            addOtherKinds();
        } else {
            addNeighbours();
        }
    }

    private void exchangedVersion(List<WorkingData> candidates) {
        var graphs = candidates.stream().filter(this::canRead).map(data -> data.part().model().getURI()).toList();
        var entries = new LinkedHashMap<String, Register.Entry>();
        sources.register().graphs(dataset, graphs).stream().filter(entry -> request.version().equals(entry.version()) && !entry.isOnlyInSource()).filter(this::isKnown)
                .forEach(entry -> entries.putIfAbsent(entry.graph(), entry));
        if (entries.isEmpty()) {
            throw new VersionException(Code.NOT_FOUND, "No exchanged model of the authorities has the version " + request.version() + ".");
        }
        exchanged(entries.values());
    }

    private void exchangedModels() {
        var entries = dependencies.models(request.models());
        for (var id : request.models()) {
            if (!entries.containsKey(id) || !access.canRead(entries.get(id).graph())) {
                throw new VersionException(Code.NOT_FOUND, "The server does not know the model " + id + ".");
            }
        }
        exchanged(entries.values());
    }

    private boolean isKnown(Register.Entry entry) {
        return isKnown(entry, request.selector());
    }

    private void exchanged(Collection<Register.Entry> entries) {
        var models = new LinkedHashMap<Register.Entry, WorkingData>();
        for (var entry : entries) {
            var data = at(Dependencies.link(entry));
            if (data == null) {
                throw new VersionException(Code.NOT_FOUND, "The store does not contain the commit " + entry.revision() + " of the model " + entry.model() + ".");
            }
            time = time == null ? data.start() : time;
            models.put(entry, data);
        }
        if (!request.models().isEmpty()) {
            requested(models);
        }
        models.forEach((entry, data) -> {
            links(data, dependencies.exact(List.of(entry)), true, "used by " + entry.model());
            choose(data, "the exchanged model " + entry.model());
        });
        timedData(true);
    }

    /**
     * Find the versions of boundaries and of common data that the requested models name. A user who selects a model gets it with the data for
     * which somebody made it. If the models do not agree, the scenario time selects the version.
     */
    // [impl->dsn~shared-versions~1]
    private void requested(Map<Register.Entry, WorkingData> models) {
        var named = new HashMap<String, Set<Link>>();
        models.forEach((entry, data) -> {
            var exact = dependencies.exact(List.of(entry));
            // An export writes the valid version into the header. The links of the data can still name the version before it.
            var exported = exact.entrySet().stream().map(item -> new Link(item.getKey(), item.getValue())).filter(shared::contains).collect(Collectors.groupingBy(link -> link.part().series(), Collectors.toSet()));
            exported.forEach((series, links) -> named.computeIfAbsent(series, name -> new HashSet<>()).addAll(links));
            named(data, exact, exported.keySet(), named, new HashSet<>());
        });
        named.values().stream().filter(links -> links.size() == 1).map(links -> at(links.iterator().next())).filter(Objects::nonNull)
                .forEach(shared::request);
        // The client can also select the version itself.
        models.values().stream().filter(data -> shared.contains(new Link(data.part().model(), data.revision()))).forEach(shared::request);
    }

    /** @param exported the series whose version the headers of the exports give */
    private void named(WorkingData data, Map<Node, UUID> fromUser, Set<String> exported, Map<String, Set<Link>> named, Set<Node> done) {
        if (!done.add(data.part().model())) {
            return;
        }
        var exact = Dependencies.exact(data, fromUser);
        for (var used : dependencies.links(data)) {
            var link = Dependencies.exact(used, exact);
            if (shared.contains(link) && !exported.contains(link.part().series())) {
                named.computeIfAbsent(link.part().series(), series -> new HashSet<>()).add(link);
            }
            var target = at(link);
            if (target != null) {
                named(target, exact, exported, named, done);
            }
        }
    }

    // Dependencies

    /**
     * Select all data that some data uses, directly or indirectly.
     *
     * @param fromUser the exact commits that the user of this data gives
     * @param isExact  if true, use the commits in the links. Otherwise, use the newest content.
     */
    private void links(WorkingData data, Map<Node, UUID> fromUser, boolean isExact, String reason) {
        if (!open.add(data.part().model())) {
            return;
        }
        var exact = Dependencies.exact(data, fromUser);
        Function<Link, WorkingData> content = isExact ? link -> at(Dependencies.exact(link, exact)) : this::content;
        timedData(data, content).forEach(item -> timed.add(new Used(item, exact)));
        for (var link : links(data, content)) {
            if (shared.contains(link)) {
                if (version(link.part().series()) == null) {
                    missing.add(new Missing(data, link.graph().getURI()));
                }
                continue;
            }
            var exactly = isExact ? content.apply(link) : null;
            // Only the source of a study has an older version. The copy takes its place, and the report tells that the link is outdated.
            var target = exactly != null ? exactly : isExact && !isInSource(link) ? null : newest(link);
            if (target != null && !isExact && isResult(target)) {
                usedResults.putIfAbsent(target.part().model(), target);
            } else if (target == null) {
                missing.add(new Missing(data, link.graph().getURI()));
            } else if (!isChosen(target)) {
                links(target, exact, isExact, "used by " + target.part().model());
                if (!open.contains(target.part().model())) {
                    choose(target, reason);
                }
            }
        }
        for (var target : sharedBy(data)) {
            if (!isChosen(target)) {
                links(target, exact, isExact, "used by " + target.part().model());
                if (!open.contains(target.part().model())) {
                    choose(target, reason);
                }
            }
        }
        open.remove(data.part().model());
    }

    /** The version of a boundary or of common data in this context, or null if none is valid. */
    // [impl->dsn~shared-versions~1]
    private WorkingData version(String series) {
        return shared.at(series, time);
    }

    /** The boundaries and the common data for some data, whatever version its header names. */
    private List<WorkingData> sharedBy(WorkingData data) {
        return shared.usedBy(data, time);
    }

    /** The references to a different version of a boundary or of common data. */
    // [impl->dsn~shared-versions~1]
    private List<Context.Note> notes(List<Chosen> chosen) {
        var notes = new ArrayList<Context.Note>();
        for (var item : chosen) {
            var data = item.data();
            var exact = Dependencies.exact(data, item.model() == null ? Map.of() : dependencies.exact(List.of(item.model())));
            dependencies.links(data).stream().filter(shared::contains).map(link -> Dependencies.exact(link, exact)).forEach(link -> {
                var used = version(link.part().series());
                if (used != null && !(used.part().model().equals(link.graph()) && used.revision().equals(link.revision()))) {
                    notes.add(new Context.Note(data, link.graph().getURI(), link.revision(), List.of(used)));
                }
            });
            for (var model : dependencies.unknown(data)) {
                var used = shared.inPlaceOf(data, model, time);
                if (!used.isEmpty()) {
                    notes.add(new Context.Note(data, model, null, used));
                }
            }
        }
        return List.copyOf(notes);
    }

    /** The notes for the selected data, without the information about the exchanged models. */
    List<Context.Note> notes() {
        return notes(List.copyOf(chosen.values()));
    }

    /** The versions for which somebody made the selected data, if the context contains different ones. */
    // [impl->dsn~missing-shared-objects~2]
    private List<Context.Basis> bases(List<Chosen> chosen) {
        var bases = new ArrayList<Context.Basis>();
        for (var item : chosen) {
            var data = item.data();
            dependencies.links(data).stream().filter(shared::contains).forEach(link -> {
                var used = version(link.part().series());
                if (used != null && !(used.part().model().equals(link.graph()) && used.revision().equals(link.revision()))) {
                    bases.add(new Context.Basis(data, link.graph().getURI(), link.revision()));
                }
            });
            dependencies.unknown(data).stream().filter(model -> !shared.inPlaceOf(data, model, time).isEmpty()).forEach(model -> bases.add(new Context.Basis(data, model, null)));
        }
        return List.copyOf(bases);
    }

    /**
     * The links that the context must follow. A topology that is an input applies to all times. Thus its link to the data of one
     * time, for example an SSH, must not select this time. But the equipment behind this data is necessary.
     *
     * @param content finds the data of a link
     */
    private List<Link> links(WorkingData data, Function<Link, WorkingData> content) {
        return isInputTopology(data) ? structure(data, content, new HashSet<>()).toList() : dependencies.links(data);
    }

    private Stream<Link> structure(WorkingData data, Function<Link, WorkingData> content, Set<Node> done) {
        return dependencies.links(data).stream().flatMap(link -> {
            var target = content.apply(link);
            return !isForTime(target) ? Stream.of(link) : done.add(link.graph()) ? structure(target, content, done) : Stream.empty();
        });
    }

    /** The data for a time for which somebody made an input topology. */
    private List<WorkingData> timedData(WorkingData data, Function<Link, WorkingData> content) {
        return isInputTopology(data) ? dependencies.links(data).stream().map(content).filter(this::isForTime).toList() : List.of();
    }

    /** Add the data for a time that only a topology names. The scenario time of the context selects it, or the exact link. */
    private void timedData(boolean isExact) {
        for (var used : timed.stream().filter(item -> !chosen.containsKey(item.data().part().series())).toList()) {
            var data = isExact ? used.data() : best(used.data().part().series());
            if (data != null && !leftOut.containsKey(data.part().model())) {
                links(data, used.exact(), isExact, "used by " + data.part().model());
                choose(data, "the data for which somebody made the topology");
            }
        }
    }

    private boolean isInputTopology(WorkingData data) {
        return sources.roles().isInputTopology(dataset, commit, data);
    }

    /** The data applies only to some times, or it replaces such data. */
    private boolean isForTime(WorkingData data) {
        return data != null && (TimeSlots.hasTime(data) || slots.isSubstitute(data));
    }

    /** The best data of a series at the scenario time, or null. */
    private WorkingData best(String series) {
        return newest.values().stream().filter(item -> item.part().series().equals(series) && slots.covers(item, time)).max(TimeSlots.best(time)).orElse(null);
    }

    /** The newest content. If somebody deleted the data, its old content still tells which equipment it used. */
    private WorkingData content(Link link) {
        return newest.containsKey(link.graph()) ? newest.get(link.graph()) : at(link);
    }

    // [impl->dsn~study-known-versions~2]
    private boolean isInSource(Link link) {
        return link.revision() != null && newest.containsKey(link.graph()) && !sources.store().exists(dataset, link.revision());
    }

    private WorkingData at(Link link) {
        var current = newest.get(link.graph());
        return current != null && current.revision().equals(link.revision()) ? current : sources.cache().of(dataset, link.revision(), link.graph());
    }

    private void choose(WorkingData data, String reason) {
        var known = chosen.get(data.part().series());
        if (known != null) {
            if (known.data().part().equals(data.part()) && known.data().revision().equals(data.revision())) {
                return;
            }
            throw new VersionException(Code.MODEL_CONFLICT, "The context needs two versions of the same data: " + text(known.data()) + " is " + known.reason()
                    + ", and " + text(data) + " is " + reason + ". Select fewer authorities, or one start for the context. If one of the two is a boundary or common data, import it again and select this content.");
        }
        chosen.put(data.part().series(), new Chosen(data, isNewest(data), isResult(data), false, reason, null, null));
        shared.missing(data, time).forEach(id -> missing.add(new Missing(data, id)));
    }

    private String text(WorkingData data) {
        if (!canRead(data)) {
            return "data that you do not have the permission for";
        }
        var version = data.receivedHeader().isEmpty() ? "" : data.importedVersion() == null ? "" : ", version " + data.importedVersion();
        return data.part().profile() + " of " + (data.authority() == null ? data.part().owner() : data.authority()) + version
                + " (commit " + data.revision() + ")";
    }

    private boolean isNewest(WorkingData data) {
        var current = newest.get(data.part().model());
        return current != null && current.revision().equals(data.revision());
    }

    // Data that must agree with the selected data

    /** Add the data whose links agree with the context. The sequence is not known, thus try again after each success. */
    private void addResults(List<WorkingData> candidates) {
        var waiting = new ArrayList<>(candidates);
        waiting.removeIf(this::isChosen);
        var reasons = new HashMap<WorkingData, String>();
        for (boolean progress = true; progress && !waiting.isEmpty(); ) {
            progress = false;
            for (var data : List.copyOf(waiting)) {
                var addition = new LinkedHashMap<String, WorkingData>();
                var problem = disagreement(data, addition);
                if (problem == null) {
                    addition.values().forEach(item -> choose(item, item == data ? "a result that agrees with the inputs" : "used by " + data.part().model()));
                    waiting.remove(data);
                    progress = true;
                } else {
                    reasons.put(data, problem);
                }
            }
        }
        waiting.forEach(data -> {
            var known = chosen.get(data.part().series());
            if (known == null) {
                leaveOut(data, reasons.get(data), isResult(data));
            } else {
                leaveOut(data, "The context contains " + text(known.data()) + ": " + known.reason() + ".", false);
            }
        });
    }

    private boolean isChosen(WorkingData data) {
        var known = chosen.get(data.part().series());
        return known != null && known.data().part().equals(data.part()) && known.data().revision().equals(data.revision());
    }

    /** One step of the search. The same data can have different exact commits below it. */
    private record Step(Node graph, UUID revision, Map<Node, UUID> exact) {
    }

    /** Find the reason why some data does not agree with the context. The data and all data that it uses must agree. */
    private String disagreement(WorkingData data, Map<String, WorkingData> addition) {
        var visited = new LinkedHashMap<Step, WorkingData>();
        var problem = disagreement(data, Map.of(), addition, visited);
        // A result usually names all of its inputs. If only a topology names it, the result used this data.
        var named = visited.values().stream().map(item -> item.part().series()).collect(Collectors.toSet());
        for (var step : List.copyOf(visited.entrySet())) {
            var exact = step.getKey().exact();
            for (var item : timedData(step.getValue(), link -> at(Dependencies.exact(link, exact)))) {
                if (problem == null && !named.contains(item.part().series())) {
                    problem = disagreement(item, exact, addition, visited);
                }
            }
        }
        return problem;
    }

    /**
     * Find the reason why some data does not agree with the context.
     *
     * @param fromUser the exact commits that the user of this data gives
     * @param addition the data that the context then also needs
     * @return null if the data agrees
     */
    private String disagreement(WorkingData data, Map<Node, UUID> fromUser, Map<String, WorkingData> addition, Map<Step, WorkingData> visited) {
        var exact = Dependencies.exact(data, fromUser);
        if (visited.putIfAbsent(new Step(data.part().model(), data.revision(), exact), data) != null) {
            return null;
        }
        var known = chosen.get(data.part().series());
        if (known != null && !isChosen(data)) {
            return "It uses " + text(data) + ", and the context contains " + text(known.data()) + ".";
        }
        if (known == null && !isNewest(data)) {
            return "It uses " + text(data) + (!canRead(data) ? ", and this data does not agree." : newest.containsKey(data.part().model()) ? ", and there is newer data." : ", and the dataset does not contain this data now.");
        }
        var other = addition.get(data.part().series());
        if (other != null && !other.part().equals(data.part())) {
            return "It uses " + text(data) + " and also " + text(other) + ".";
        }
        var unknown = shared.missing(data, time);
        if (!unknown.isEmpty() && isResult(data)) {
            return "It needs a model that the server does not know: " + unknown + ".";
        }
        // Also examine the links of the selected data. A result is incorrect if one of its indirect inputs changed.
        for (var used : links(data, link -> at(Dependencies.exact(link, exact)))) {
            if (shared.contains(used)) {
                continue;
            }
            var link = Dependencies.exact(used, exact);
            var target = at(link);
            if (target == null) {
                return "It uses " + link.graph() + " from the commit " + link.revision() + ", and the server does not have it.";
            }
            var problem = disagreement(target, exact, addition, visited);
            if (problem != null) {
                return problem;
            }
        }
        // A different version of a boundary does not make a result incorrect. The context only needs the valid one.
        for (var target : sharedBy(data)) {
            if (!isChosen(target)) {
                var problem = disagreement(target, exact, addition, visited);
                if (problem != null) {
                    return problem;
                }
            }
        }
        if (known != null) {
            return null;
        }
        addition.put(data.part().series(), data);
        return null;
    }

    /**
     * Common data that belongs to some grids, for example a diagram of more than one authority. It is useful only together with them.
     * Its links must not add a different version of a grid to the context.
     */
    // [impl->dsn~shared-data~1]
    private boolean isForGrids(WorkingData data) {
        return dependencies.isForGrids(data);
    }

    /** If the user cannot read a linked grid, the context must not show if this grid exists. */
    private boolean isReadable(WorkingData shared) {
        return dependencies.links(shared).stream().allMatch(link -> access.canRead(link.part().model()));
    }

    private boolean hasAllLinks(WorkingData data) {
        return dependencies.links(data).stream().allMatch(link -> {
            var target = chosen.get(link.part().series());
            return target != null && (shared.contains(link) || target.data().part().equals(link.part()));
        });
    }

    /** Add data without a scenario time of its own that refers to the grids in the context, for example contingencies. */
    // [impl->dsn~context-neighbours~2]
    private void addNeighbours() {
        boolean progress = true;
        while (progress) {
            progress = false;
            var found = new LinkedHashMap<String, WorkingData>();
            newest.values().stream().filter(data -> isForGrids(data) && isReadable(data)
                            || data.part().kind() == Kind.GRID && data.hasPeriod() && slots.covers(data, time) && !isResult(data))
                    .filter(data -> !chosen.containsKey(data.part().series()) && !leftOut.containsKey(data.part().model()))
                    .filter(data -> dependencies.links(data).stream().anyMatch(link -> link.part().kind() == Kind.GRID))
                    .filter(this::hasAllLinks)
                    .sorted(TimeSlots.best(time))
                    .forEach(data -> found.put(data.part().series(), data));
            for (var data : found.values()) {
                choose(data, "data that refers to the selected data");
                progress = true;
            }
        }
    }

    /** Without a selected authority, the context also contains all boundaries and all common data that agrees with the grids. */
    private void addOtherKinds() {
        var found = new LinkedHashMap<String, WorkingData>();
        shared.at(time).forEach(data -> found.put(data.part().series(), data));
        newest.values().stream().filter(data -> isForGrids(data) && !chosen.containsKey(data.part().series()) && isReadable(data) && hasAllLinks(data))
                .sorted(TimeSlots.best(time))
                .forEach(data -> found.put(data.part().series(), data));
        found.values().forEach(data -> {
            if (!chosen.containsKey(data.part().series())) {
                links(data, Map.of(), false, "used by " + data.part().model());
                choose(data, "all " + data.part().kind().toString().toLowerCase(Locale.ROOT) + " data");
            }
        });
    }

    private void leaveOut(WorkingData data, String reason, boolean isResult) {
        leftOut.put(data.part().model(), new LeftOut(data, reason, isResult, false, null, null));
    }

    /** A link tells for which data somebody made its user. Thus the newer data does not replace it, but a person must know that it exists. */
    private void leaveOut(WorkingData data, Displacing link) {
        boolean isNewer = data.start() != null && link.target().start() != null && data.start().isAfter(link.target().start());
        var user = link.user().part().model();
        leftOut.put(data.part().model(), new LeftOut(data, user + " refers to " + link.target().part().model() + ", thus the context contains that data"
                + (isNewer ? " and not this newer data. To use the newer data, import a version of " + user + " that refers to it." : "."), false, isNewer, null, null));
    }

    // The exchanged models

    /** Add the exchanged model and the exact links to each item. */
    private List<Chosen> chosen() {
        var graphs = Stream.concat(chosen.values().stream().map(Chosen::data), leftOut.values().stream().map(LeftOut::data))
                .map(data -> data.part().model().getURI()).distinct().toList();
        var entries = sources.register().graphs(dataset, graphs).stream().filter(this::isKnown).collect(Collectors.groupingBy(Dependencies::link));
        completeRegister(entries);
        var current = new HashMap<Node, WorkingData>();
        chosen.values().forEach(item -> current.put(item.data().part().model(), item.data()));
        // A reference to a different version of a boundary or of common data leads to the version in the context.
        Stream.concat(chosen.values().stream().map(Chosen::data), leftOut.values().stream().map(LeftOut::data)).flatMap(data -> dependencies.links(data).stream()).filter(shared::contains)
                .forEach(link -> Optional.ofNullable(chosen.get(link.part().series())).ifPresent(item -> current.put(link.graph(), item.data())));
        leftOut.replaceAll((graph, item) -> {
            var model = entry(entries, item.data(), current);
            return new LeftOut(item.data(), item.reason(), item.isResult(), item.isNewer(), model, links(item.data(), model, current));
        });
        return chosen.values().stream().map(item -> {
            var model = entry(entries, item.data(), current);
            return new Chosen(item.data(), item.isNewest(), item.isResult(), slots.isSubstitute(item.data()) && sources.types().isStudy(dataset), item.reason(), model, links(item.data(), model, current));
        }).toList();
    }

    /** The exact links, and the data that the context uses in place of unknown models. */
    private Context.Links links(WorkingData data, Register.Entry model, Map<Node, WorkingData> current) {
        var links = Context.Links.of(dependencies, data, model, current);
        var known = links.uses().stream().map(Dependencies.Use::graph).collect(Collectors.toSet());
        var others = sharedBy(data).stream().filter(item -> isChosen(item) && !known.contains(item.part().model())).map(item -> new Dependencies.Use(item.part().model(), item.revision(), false)).toList();
        return others.isEmpty() ? links : new Context.Links(Stream.concat(links.uses().stream(), others.stream()).toList(), links.isOutdated());
    }

    /**
     * Write the missing entries of the register. An import first makes the commit, and then writes the register. If the server stopped
     * between these two steps, the commit contains the received headers, and this method completes the import. No other step writes data.
     * A validation before an action also reads a commit that no branch contains. If the rules reject it, the register must not contain its models.
     */
    private void completeRegister(Map<Link, List<Register.Entry>> entries) {
        var missing = new ArrayList<Register.Entry>();
        Stream.concat(chosen.values().stream().map(Chosen::data), leftOut.values().stream().map(LeftOut::data))
                .filter(data -> data.imported() != null && !entries.containsKey(new Link(data.part().model(), data.revision())))
                .forEach(data -> data.receivedHeader().ifPresent(header -> missing.add(Register.Entry.of(NodeFactory.createURI(data.imported()),
                        data.part(), data.revision(), Instant.now(), ExchangeLog.Type.IMPORT, header))));
        if (!missing.isEmpty()) {
            var permanent = missing.stream().map(Register.Entry::revision).distinct().filter(commit -> sources.store().origin(dataset, commit).isPresent()).collect(Collectors.toSet());
            sources.register().add(dataset, missing.stream().filter(entry -> permanent.contains(entry.revision())).toList());
            missing.forEach(entry -> entries.put(Dependencies.link(entry), List.of(entry)));
        }
    }

    /** The last exchanged model with the content. A model whose dependencies agree with the context is better. */
    private Register.Entry entry(Map<Link, List<Register.Entry>> entries, WorkingData data, Map<Node, WorkingData> current) {
        var known = entries.getOrDefault(new Link(data.part().model(), data.revision()), List.of());
        if (known.size() > 1) {
            return known.stream().filter(entry -> dependencies.models(entry.values(form -> form.dependency())).values().stream().allMatch(other -> {
                var link = Dependencies.link(other);
                var used = shared.contains(link) ? null : current.get(link.graph());
                return used == null || used.revision().equals(other.revision());
            })).findFirst().orElse(known.getFirst());
        }
        return known.isEmpty() ? null : known.getFirst();
    }
}
