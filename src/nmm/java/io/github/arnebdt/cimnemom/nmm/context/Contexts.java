package io.github.arnebdt.cimnemom.nmm.context;

import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.apache.jena.graph.Node;
import org.springframework.stereotype.Component;

/** Selects the working data for a request. */
// [impl->dsn~context-resolution~3]
@Component
public class Contexts {

    private final Users users;
    private final ContextResolution.Sources sources;

    public Contexts(StoreClient store, WorkingDataCache cache, Register register, NmmSettings settings, Users users) {
        this.users = users;
        this.sources = new ContextResolution.Sources(store, cache, register, Set.copyOf(settings.resultProfiles()));
    }

    /** Test if a calculation makes data with this profile. */
    public boolean isResult(WorkingData data) {
        return sources.isResult(data);
    }

    /** The context for the user of the request. It contains only data that the user can read. */
    // [impl->dsn~permission-enforcement~1]
    public Context resolve(String dataset, ContextRequest request) {
        var access = users.forReading(dataset);
        var commit = sources.store().resolve(dataset, request.selector());
        return new ContextResolution(sources, dataset, request, commit, dependencies(dataset, request.selector()), false, access).resolve().visible(access);
    }

    /** The context at a commit of the selected branch, for a user with these permissions. */
    // [impl->dsn~permission-enforcement~1]
    public Context resolve(String dataset, ContextRequest request, UUID commit, Access access) {
        return new ContextResolution(sources, dataset, request, commit, dependencies(dataset, request.selector()), false, access).resolve().visible(access);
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
        var times = new ContextResolution(sources, dataset, request, commit, dependencies(dataset, request.selector()), false, access).scenarioTimes();
        return times.size() < 2 ? request
                : new ContextRequest(request.selector(), request.authorities(), times.getLast(), request.start(), request.version(), request.models());
    }

    /** The context with all data, for work in the background. */
    public Context resolveAll(String dataset, ContextRequest request) {
        return resolve(dataset, request, sources.store().resolve(dataset, request.selector()));
    }

    public Context resolve(String dataset, ContextRequest request, UUID commit) {
        return new ContextResolution(sources, dataset, request, commit, dependencies(dataset, request.selector()), false, Access.ALL).resolve();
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
    // [impl->dsn~scenario-copy~3]
    public Selection between(String dataset, Selector selector, UUID commit, List<String> authorities, Instant start, Instant end) {
        var access = users.forReading(dataset);
        var newest = sources.cache().of(dataset, commit);
        var slots = sources.cache().slots(dataset, commit);
        var times = new TreeSet<Instant>(List.of(start));
        newest.values().stream().flatMap(slots::changes).filter(time -> time.isAfter(start) && time.isBefore(end)).forEach(times::add);
        var selection = new Selection(new LinkedHashMap<>(), newest, dependencies(dataset, selector));
        for (var time : times) {
            var request = new ContextRequest(selector, authorities, time, null, null, List.of());
            for (var data : new ContextResolution(sources, dataset, request, commit, selection.dependencies(), true, access).select()) {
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
    // [impl->dsn~scenario-export~1]
    public Context period(String dataset, Selector selector, UUID commit, List<String> authorities, Instant start, Instant end) {
        var selection = between(dataset, selector, commit, authorities, start, end);
        return new Context(commit, null, selection.data().values().stream()
                .map(data -> new Chosen(data, selection.isNewest(data), "a part of the period", null, null)).toList(), List.of(), List.of(), false);
    }

    private Dependencies dependencies(String dataset, Selector selector) {
        // Without the parameter asOf, the register contains the complete knowledge.
        return new Dependencies(ids -> {
            var found = sources.register().models(dataset, ids);
            found.values().removeIf(entry -> !ContextResolution.isKnown(entry, selector));
            return found;
        });
    }
}
