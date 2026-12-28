package io.github.arnebdt.cimnemom.nmm.context;

import io.github.arnebdt.cimnemom.nmm.access.InternalProfiles;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.context.Context.Chosen;
import io.github.arnebdt.cimnemom.nmm.model.Part.Kind;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;
import org.apache.jena.graph.Node;
import org.springframework.stereotype.Component;

/** Selects the working data for a request. */
// [impl->dsn~context-resolution~4]
@Component
public class Contexts {

    /** Internal data is a part of the context for users. */
    private static final Predicate<String> NONE = profile -> false;

    private final Users users;
    private final InternalProfiles internal;
    private final ContextResolution.Sources sources;

    public Contexts(StoreClient store, WorkingDataCache cache, Register register, Roles roles, Users users, InternalProfiles internal) {
        this.internal = internal;
        this.users = users;
        this.sources = new ContextResolution.Sources(store, cache, register, roles);
    }

    /** The context for the user of the request. It contains only data that the user can read. */
    // [impl->dsn~permission-enforcement~1]
    public Context resolve(String dataset, ContextRequest request) {
        return users.current().isModule() ? resolveForModule(dataset, request)
                : resolve(dataset, request, sources.store().resolve(dataset, request.selector()), users.forReading(dataset));
    }

    /** The context for a calculation. Internal data has no effect on it, also not on the selection of the other data. */
    // [impl->dsn~calculation-keys~3]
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
    // [impl->dsn~context-events~2]
    public ContextRequest atNewestTime(String dataset, ContextRequest request, UUID commit, Access access) {
        if (request.scenarioTime() != null || !request.models().isEmpty()) {
            return request;
        }
        var times = new ContextResolution(sources, dataset, request, commit, dependencies(dataset, request.selector()), false, access, NONE).scenarioTimes();
        return times.size() < 2 ? request
                : new ContextRequest(request.selector(), request.authorities(), times.getLast(), request.start(), request.version(), request.models());
    }

    /** The scenario times of an authority, from old to new. They contain only data that the user can read. */
    // [impl->dsn~gate-interface~1]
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
    // [impl->dsn~scenario-copy~4]
    public Selection between(String dataset, Selector selector, UUID commit, List<String> authorities, Instant start, Instant end) {
        var access = users.forReading(dataset);
        var newest = sources.cache().of(dataset, commit);
        var slots = sources.cache().slots(dataset, commit);
        var times = new TreeSet<Instant>(List.of(start));
        newest.values().stream().flatMap(slots::changes).filter(time -> time.isAfter(start) && time.isBefore(end)).forEach(times::add);
        var selection = new Selection(new LinkedHashMap<>(), newest, dependencies(dataset, selector));
        for (var time : times) {
            var request = new ContextRequest(selector, authorities, time, null, null, List.of());
            for (var data : new ContextResolution(sources, dataset, request, commit, selection.dependencies(), true, access, NONE).select()) {
                var other = selection.data().putIfAbsent(data.part().model(), data);
                if (other != null && !other.revision().equals(data.revision())) {
                    throw new VersionException(Code.MODEL_CONFLICT, "The scenario needs two versions of the same data: " + data.part().model()
                            + " from the commits " + other.revision() + " and " + data.revision() + ".");
                }
            }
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

    /** All data of a period as one context. It can contain the same data for more than one time. */
    // [impl->dsn~scenario-export~3]
    public Context period(String dataset, Selector selector, UUID commit, List<String> authorities, Instant start, Instant end) {
        var selection = between(dataset, selector, commit, authorities, start, end);
        return new Context(commit, null, selection.data().values().stream()
                .map(data -> new Chosen(data, selection.isNewest(data), sources.roles().isResult(dataset, commit, data), "a part of the period", null, null)).toList(), List.of(), List.of(), false);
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
