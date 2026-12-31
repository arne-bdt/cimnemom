package io.github.arnebdt.cimnemom.nmm.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.InternalProfiles;
import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Context;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.context.Differences;
import io.github.arnebdt.cimnemom.nmm.context.MissingObjects;
import io.github.arnebdt.cimnemom.nmm.context.Roles;
import io.github.arnebdt.cimnemom.nmm.context.SharedVersions;
import io.github.arnebdt.cimnemom.nmm.exchange.InternalData;
import io.github.arnebdt.cimnemom.nmm.exchange.TimeCopy;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The report of a context, and the list of all working data. */
// [impl->dsn~context-interface~5]
@RestController
class ContextController {

    private static final int MOST_ITEMS = 1000;

    private final Contexts contexts;
    private final Roles roles;
    private final Users users;
    private final StoreClient store;
    private final WorkingDataCache workingData;
    private final Register register;
    private final TimeCopy copies;
    private final Differences differences;
    private final InternalProfiles internal;
    private final MissingObjects missingObjects;
    private final List<String> boundaryUsers;
    private final DatasetTypes types;

    ContextController(Contexts contexts, Roles roles, StoreClient store, WorkingDataCache workingData, Register register, Users users, TimeCopy copies, Differences differences, InternalProfiles internal, MissingObjects missingObjects, NmmSettings settings,
                      DatasetTypes types) {
        this.types = types;
        this.internal = internal;
        this.differences = differences;
        this.missingObjects = missingObjects;
        this.boundaryUsers = settings.boundaryUsers();
        this.users = users;
        this.copies = copies;
        this.contexts = contexts;
        this.roles = roles;
        this.store = store;
        this.workingData = workingData;
        this.register = register;
    }

    @Needs(Right.READ)
    @GetMapping("/{dataset}/context")
    ResponseEntity<Context.Report> context(@PathVariable String dataset, HttpServletRequest request) {
        var context = contexts.resolve(dataset, ContextRequest.of(ContextRequest.parameters(request.getQueryString())));
        return ResponseEntity.ok().eTag("\"" + context.commit() + "\"").body(context.report(missingObjects.find(dataset, context)));
    }

    /** @param items the objects of the selected group, or null without a selection */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record DifferenceReport(UUID commit, UUID otherCommit, boolean limited, List<Differences.Compared> graphs, List<Differences.Group> groups, List<Differences.Item> items) {
    }

    /**
     * Compare the context of the request with a different context of the same dataset.
     *
     * @param with the encoded parameters of the other context
     * @param name the property or the class whose objects the client wants
     */
    // [impl->dsn~context-differences~3]
    @Needs(Right.READ)
    @GetMapping("/{dataset}/context/differences")
    ResponseEntity<DifferenceReport> differences(@PathVariable String dataset, @RequestParam String with, @RequestParam(required = false) String graph,
            @RequestParam(defaultValue = "VALUE") Differences.Kind kind, @RequestParam(required = false) String name,
            @RequestParam(defaultValue = "0") int offset, @RequestParam(defaultValue = "100") int limit, HttpServletRequest request) {
        if (offset < 0 || limit < 0 || limit > MOST_ITEMS || (graph == null) != (name == null)) {
            throw new VersionException(Code.INVALID, "Use the parameters graph and name together. The largest limit is " + MOST_ITEMS + ".");
        }
        var result = differences.between(dataset, ContextRequest.of(ContextRequest.parameters(request.getQueryString())), ContextRequest.of(ContextRequest.parameters(with)));
        return ResponseEntity.ok(new DifferenceReport(result.commit(), result.otherCommit(), result.isLimited(), result.graphs(), result.groups(),
                name == null ? null : result.items(graph, kind, name).stream().skip(offset).limit(limit).toList()));
    }

    /** @param scenarioTime the scenario time of the copy */
    record Copy(String scenarioTime) {
    }

    /** Copy the inputs of the context to a different scenario time of the same branch. */
    @Needs(Right.EDIT)
    @PostMapping("/{dataset}/context/copy")
    ResponseEntity<Commit> copy(@PathVariable String dataset, @RequestBody Copy copy, HttpServletRequest request) {
        if (copy.scenarioTime() == null) {
            throw new VersionException(Code.INVALID, "The member scenarioTime is missing.");
        }
        var copied = copies.copy(dataset, Version.of(request), ContextRequest.of(ContextRequest.parameters(request.getQueryString())), Part.parseTime(copy.scenarioTime()));
        var headers = new HttpHeaders();
        if (!copied.leftOut().isEmpty()) {
            headers.set(InternalData.HEADER, String.join(",", copied.leftOut()));
        }
        return Requests.response(dataset, copied.result(), headers);
    }

    /**
     * One exchanged model in the list.
     *
     * @param scenarioTime the scenario time or the start of the period in the header, or null
     */
    record Exchanged(String model, String version, Instant time, ExchangeLog.Type type, UUID revision, Instant scenarioTime) {
        /** All exchanged models of data with a time have this time. Only without it, the header is necessary. */
        // [impl->dsn~master-data-names~1]
        private static Exchanged of(Register.Entry entry, Instant time) {
            return new Exchanged(entry.model(), entry.version(), entry.time(), entry.type(), entry.revision(), time == null ? entry.scenarioTime() : time);
        }
    }

    /** @param used the data that is valid in place of the unknown model */
    record Unknown(String named, List<String> used) {
    }

    /**
     * Working data in the list.
     *
     * @param kind      grid, boundary or common
     * @param result    true if a calculation makes this data
     * @param period    true if the data is valid for a period, and not only for one time slot
     * @param applies   the times to which the data applies
     * @param missing   the models that this data needs and that the server does not know
     * @param notes     the unknown models in whose place a boundary or common data is valid
     * @param exchanged all exchanged models, from new to old
     */
    record Entry(Context.Item data, String kind, boolean result, boolean period, Instant end, TimeSlots.Applies applies, List<String> missing, List<Unknown> notes, List<Exchanged> exchanged) {
    }

    @Needs(Right.READ)
    @GetMapping("/{dataset}/models")
    ResponseEntity<List<Entry>> models(@PathVariable String dataset, HttpServletRequest request) {
        var parameters = ContextRequest.of(ContextRequest.parameters(request.getQueryString()));
        var commit = store.resolve(dataset, parameters.selector());
        var all = workingData.of(dataset, commit);
        var slots = workingData.slots(dataset, commit);
        var asOf = parameters.selector().asOf();
        var entries = register.graphs(dataset, all.keySet().stream().map(Node::toString).toList()).stream()
                .filter(entry -> asOf == null || !entry.time().isAfter(asOf))
                .collect(Collectors.groupingBy(Register.Entry::graph));
        // One request to the register is quicker than one for each entry.
        var dependencies = new Dependencies(ids -> {
            var found = register.models(dataset, ids);
            found.values().removeIf(entry -> asOf != null && entry.time().isAfter(asOf));
            return found;
        }, internal::contains);
        dependencies.models(Stream.concat(all.values().stream().flatMap(data -> data.missing().stream()),
                entries.values().stream().map(List::getFirst).filter(entry -> entry.type() == ExchangeLog.Type.EXPORT)
                        .flatMap(entry -> entry.values(form -> form.dependency()).stream())).toList());
        var shared = new SharedVersions(all.values(), dependencies, boundaryUsers);
        var result = new ArrayList<Entry>();
        var hasNoTimes = types.hasNoTimes(dataset);
        var access = users.forReading(dataset);
        all.forEach((graph, data) -> {
            if (!access.canRead(graph)) {
                return;
            }
            var exchanged = entries.getOrDefault(graph.toString(), List.of());
            var model = exchanged.stream().filter(entry -> entry.revision().equals(data.revision())).findFirst().orElse(null);
            var notes = dependencies.unknown(data).stream().map(id -> new Unknown(id, shared.inPlaceOf(data, id, data.start()).stream().map(item -> item.part().model()).filter(access::canRead)
                    .map(Node::getURI).toList())).filter(item -> !shared.missing(data, data.start()).contains(item.named())).toList();
            result.add(new Entry(Context.item(data, null, model, Context.Links.of(dependencies, data, model, all).visible(access)), data.part().kind().name().toLowerCase(Locale.ROOT),
                    roles.isResult(dataset, commit, data), !hasNoTimes && (data.hasPeriod() || slots.isGlobal(data)), data.end(), slots.applies(data), shared.missing(data, data.start()), notes, exchanged.stream()
                            .map(entry -> Exchanged.of(entry, data.start())).toList()));
        });
        return ResponseEntity.ok().eTag("\"" + commit + "\"").body(result);
    }
}
