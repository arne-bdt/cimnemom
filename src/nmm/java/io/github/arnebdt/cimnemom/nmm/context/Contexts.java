package io.github.arnebdt.cimnemom.nmm.context;

import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.InternalProfiles;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Context.Chosen;
import io.github.arnebdt.cimnemom.nmm.model.Part.Kind;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.springframework.stereotype.Component;

/** Selects the working data for a request. */
// [impl->dsn~context-resolution~5]
@Component
public class Contexts {

    /** Internal data is a part of the context for users. */
    private static final Predicate<String> NONE = profile -> false;

    private final Users users;
    private final InternalProfiles internal;
    private final ContextResolution.Sources sources;
    private final List<String> inputProfiles;

    public Contexts(StoreClient store, WorkingDataCache cache, Register register, Roles roles, Users users, InternalProfiles internal, DatasetTypes types, NmmSettings settings) {
        this.internal = internal;
        this.inputProfiles = settings.inputProfiles();
        this.users = users;
        this.sources = new ContextResolution.Sources(store, cache, register, roles, types, settings.boundaryUsers());
    }

    /** The context for the user of the request. It contains only data that the user can read. */
    // [impl->dsn~permission-enforcement~1]
    public Context resolve(String dataset, ContextRequest request) {
        return users.current().isModule() ? resolveForModule(dataset, request)
                : resolve(dataset, request, sources.store().resolve(dataset, request.selector()), users.forReading(dataset));
    }

    /** The context for a calculation. Internal data has no effect on it, also not on the selection of the other data. */
    // [impl->dsn~calculation-keys~5]
    public Context resolveForModule(String dataset, ContextRequest request) {
        var access = internal.hide(users.forReading(dataset), List.of());
        var commit = sources.store().resolve(dataset, request.selector());
        return new ContextResolution(sources, dataset, request, commit, dependencies(dataset, request.selector()), false, access, internal::contains).resolve().visible(access).withoutLinks(dependencies(dataset, request.selector()));
    }

    /**
     * The data of a context for an export.
     *
     * @param shown the internal profiles that the export contains
     */
    // [impl->dsn~internal-profiles~1]
    public Context withoutInternal(String dataset, Context context, Collection<String> shown) {
        if (internal.names().isEmpty()) {
            return context;
        }
        var dependencies = new Dependencies(ids -> sources.register().models(dataset, ids), profile -> internal.contains(profile) && !shown.contains(profile));
        return context.visible(internal.hide(Access.ALL, shown)).withoutLinks(dependencies);
    }

    /** The context at a commit of the selected branch, for a user with these permissions. */
    // [impl->dsn~permission-enforcement~1]
    public Context resolve(String dataset, ContextRequest request, UUID commit, Access access) {
        return new ContextResolution(sources, dataset, request, commit, dependencies(dataset, request.selector()), false, access, NONE).resolve().visible(access);
    }

    /**
     * The same request with the newest scenario time, if the client gave none and the data has more than one. A client that shows the
     * newest data uses this.
     */
    // [impl->dsn~context-events~3]
    public ContextRequest atNewestTime(String dataset, ContextRequest request, UUID commit, Access access) {
        if (request.scenarioTime() != null || !request.models().isEmpty()) {
            return request;
        }
        var times = new ContextResolution(sources, dataset, request, commit, dependencies(dataset, request.selector()), false, access, NONE).scenarioTimes();
        return times.size() < 2 ? request
                : new ContextRequest(request.selector(), request.authorities(), times.getLast(), request.start(), request.version(), request.models());
    }

    /** The scenario times of an authority, from old to new. They contain only data that the user can read. */
    // [impl->dsn~gate-interface~2]
    public List<Instant> scenarioTimes(String dataset, UUID commit, String authority, Access access) {
        var selector = new Selector(null, commit, null, null);
        return new ContextResolution(sources, dataset, new ContextRequest(selector, List.of(authority), null, null, null, List.of()), commit, dependencies(dataset, selector), false,
                access, NONE).scenarioTimes();
    }

    /** The context with all data, for work in the background. */
    public Context resolveAll(String dataset, ContextRequest request) {
        return resolve(dataset, request, sources.store().resolve(dataset, request.selector()));
    }

    public Context resolve(String dataset, ContextRequest request, UUID commit) {
        return new ContextResolution(sources, dataset, request, commit, dependencies(dataset, request.selector()), false, Access.ALL, NONE).resolve();
    }

    /**
     * The data for a period.
     *
     * @param data         the data, by the names of the graphs
     * @param newest       all working data at the commit of the request
     * @param dependencies the links between the data
     */
    public record Selection(Map<Node, WorkingData> data, Map<Node, WorkingData> newest, Dependencies dependencies) {

        /** Test if the commit of the request contains this content. */
        public boolean isNewest(WorkingData item) {
            var current = newest.get(item.part().model());
            return current != null && current.revision().equals(item.revision());
        }
    }

    /**
     * Find the data of all contexts between two times.
     *
     * @param end the first time after the period
     */
    // [impl->dsn~study-copy~8]
    public Selection between(String dataset, Selector selector, UUID commit, List<String> authorities, Instant start, Instant end) {
        return between(dataset, selector, commit, authorities, start, end, context -> { });
    }

    /** @param action gets the context of each time */
    private Selection between(String dataset, Selector selector, UUID commit, List<String> authorities, Instant start, Instant end, Consumer<ContextResolution> action) {
        var access = users.forReading(dataset);
        var newest = sources.cache().of(dataset, commit);
        var slots = sources.cache().slots(dataset, commit);
        var times = new TreeSet<Instant>(List.of(start));
        newest.values().stream().flatMap(slots::changes).filter(time -> time.isAfter(start) && time.isBefore(end)).forEach(times::add);
        var selection = new Selection(new LinkedHashMap<>(), newest, dependencies(dataset, selector));
        for (var time : times) {
            var request = new ContextRequest(selector, authorities, time, null, null, List.of());
            var context = new ContextResolution(sources, dataset, request, commit, selection.dependencies(), true, access, NONE);
            for (var data : context.select()) {
                var other = selection.data().putIfAbsent(data.part().model(), data);
                if (other != null && !other.revision().equals(data.revision())) {
                    throw new VersionException(Code.MODEL_CONFLICT, "The study needs two versions of the same data: " + data.part().model()
                            + " from the commits " + other.revision() + " and " + data.revision() + ".");
                }
            }
            action.accept(context);
        }
        selection.data().values().removeIf(data -> !access.canRead(data.part().model()));
        var found = selection.data().values().stream().filter(data -> data.part().kind() == Kind.GRID).toList();
        for (var authority : authorities) {
            if (found.stream().noneMatch(data -> authority.equals(data.authority()))) {
                throw new VersionException(Code.NOT_FOUND, "The authority " + authority + " has no data from " + start + " to " + end + ".");
            }
        }
        if (found.isEmpty()) {
            throw new VersionException(Code.NOT_FOUND, "The dataset has no grid data from " + start + " to " + end + ".");
        }
        return selection;
    }

    /** The number of scenario times with data that the user can read. */
    public long times(String dataset, UUID commit) {
        var access = internal.hide(users.forReading(dataset), List.of());
        return sources.cache().of(dataset, commit).values().stream().filter(data -> TimeSlots.hasTime(data) && access.canRead(data.part().model())).map(WorkingData::start).distinct().count();
    }

    /**
     * The times of a period for which a calculation can give different results. At each of them, a different set of inputs applies. A
     * profile can have its own steps, thus this does not assume a day, an hour or equal steps.
     *
     * @param end the first time after the period
     */
    // [impl->dsn~workflow-tasks~3]
    public List<Instant> inputTimes(String dataset, UUID commit, List<String> authorities, Instant start, Instant end) {
        var access = internal.hide(users.forReading(dataset), List.of());
        var slots = sources.cache().slots(dataset, commit);
        var newest = sources.cache().of(dataset, commit);
        var inputs = newest.values().stream().filter(data -> data.part().kind() == Kind.GRID && (authorities.isEmpty() || authorities.contains(data.authority()))
                && access.canRead(data.part().model()) && !sources.roles().isResult(dataset, commit, data)).toList();
        // Data without a time alone does not make a time. If only a part of the profiles that each calculation reads has data, for example in a gap of the hourly data,
        // the service proposes no calculation. Other data with a time proposes one, and the user then sees what is missing.
        var timed = inputs.stream().filter(TimeSlots::hasTime).toList();
        var needed = timed.stream().map(data -> data.part().profile()).filter(inputProfiles::contains).collect(Collectors.toSet());
        // The time selects the boundaries and the common data. Thus a new version is a change of the inputs.
        // [impl->dsn~shared-versions~1]
        var shared = new SharedVersions(newest.values(), dependencies(dataset, new Selector(null, commit, null, null)), sources.boundaryUsers());
        var others = shared.changes().filter(time -> time.isAfter(start) && time.isBefore(end)).collect(Collectors.toCollection(TreeSet::new));
        var series = Stream.concat(Stream.of(start), others.stream()).flatMap(time -> (authorities.isEmpty() ? shared.at(time) : shared.below(inputs, newest, time)).stream())
                .filter(data -> access.canRead(data.part().model())).map(data -> data.part().series()).collect(Collectors.toSet());
        var starts = timed.stream().map(WorkingData::start).collect(Collectors.toSet());
        var changes = Stream.concat(Stream.of(start), Stream.concat(timed.stream().flatMap(slots::changes), others.stream())).filter(time -> !time.isBefore(start) && time.isBefore(end)).distinct().sorted().toList();
        var result = new ArrayList<Instant>();
        Set<Node> before = Set.of();
        for (var time : changes) {
            var valid = timed.stream().filter(data -> slots.covers(data, time)).map(WorkingData::part).toList();
            var profiles = valid.stream().map(Part::profile).collect(Collectors.toSet());
            var now = valid.stream().map(Part::model).collect(Collectors.toSet());
            if (profiles.isEmpty() || needed.containsAll(profiles) && !profiles.containsAll(needed)) {
                before = Set.of();
                continue;
            }
            series.stream().map(name -> shared.at(name, time)).filter(Objects::nonNull).forEach(data -> now.add(data.part().model()));
            if (!now.equals(before)) {
                result.add(time);
            } else if (starts.contains(time) && !starts.contains(result.getLast())) {
                // The same inputs apply from the start of the slot. But the files have their time in the middle of the hour.
                result.set(result.size() - 1, time);
            }
            before = now;
        }
        return result;
    }

    /** All data of a period as one context. It can contain the same data for more than one time. */
    // [impl->dsn~study-export~5]
    public Context period(String dataset, Selector selector, UUID commit, List<String> authorities, Instant start, Instant end) {
        // The versions of a boundary for all times. Different times can use different ones.
        var used = new LinkedHashMap<Context.Note, Set<WorkingData>>();
        var selection = between(dataset, selector, commit, authorities, start, end, context -> context.notes()
                .forEach(note -> used.computeIfAbsent(new Context.Note(note.user(), note.named(), note.revision(), List.of()), key -> new LinkedHashSet<>()).addAll(note.used())));
        var notes = used.entrySet().stream().filter(item -> selection.data().containsKey(item.getKey().user().part().model())).map(item -> new Context.Note(
                selection.data().get(item.getKey().user().part().model()), item.getKey().named(), item.getKey().revision(), List.copyOf(item.getValue()))).toList();
        return new Context(commit, null, selection.data().values().stream()
                .map(data -> new Chosen(data, selection.isNewest(data), sources.roles().isResult(dataset, commit, data), false, "a part of the period", null, null)).toList(), List.of(), List.of(), notes, List.of(), false);
    }

    private Dependencies dependencies(String dataset, Selector selector) {
        // Without the parameter asOf, the register contains the complete knowledge.
        return new Dependencies(ids -> {
            var found = sources.register().models(dataset, ids);
            found.values().removeIf(entry -> !ContextResolution.isKnown(entry, selector));
            return found;
        }, internal::contains);
    }
}
