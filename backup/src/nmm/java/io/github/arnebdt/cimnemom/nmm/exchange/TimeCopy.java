package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.InternalProfiles;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.context.Roles;
import io.github.arnebdt.cimnemom.nmm.model.ModelHeaders;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.store.CommitOptions;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Access;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.springframework.stereotype.Component;

/** Copies the inputs of a context to a different scenario time, for example for a grid of the future or for the next day. */
// [impl->dsn~time-copy~3]
@Component
public class TimeCopy {

    private final Users users;
    private final StoreClient store;
    private final Contexts contexts;
    private final Roles roles;
    private final WorkingDataCache workingData;
    private final ModelChanges changes;
    private final InternalProfiles internal;
    private final DatasetTypes types;

    TimeCopy(Users users, StoreClient store, Contexts contexts, Roles roles, WorkingDataCache workingData, ModelChanges changes, InternalProfiles internal, DatasetTypes types) {
        this.types = types;
        this.internal = internal;
        this.users = users;
        this.store = store;
        this.contexts = contexts;
        this.roles = roles;
        this.workingData = workingData;
        this.changes = changes;
    }

    /** @param leftOut the internal profiles that the user can read but not copy */
    public record Copied(ModelChanges.Result result, List<String> leftOut) {
    }

    /** @param to the scenario time of the copy */
    public Copied copy(String dataset, Version version, ContextRequest request, Instant to) {
        if (request.start() != null || request.version() != null || !request.models().isEmpty()) {
            throw new VersionException(Code.INVALID, "A copy operates only with the newest data. Do not use the parameters start, version and model.");
        }
        if (types.hasNoTimes(dataset)) {
            throw new VersionException(Code.INVALID, "Master data has no times, thus it has no copy for a different one. Use a project for a later date, or a study for a time of the operation.");
        }
        var branch = version.branch();
        var leftOut = new TreeSet<String>();
        var commit = ModelChanges.repeat(dataset, version.branch(), version.expected() != null, () -> {
            var state = version.start(store, dataset);
            var head = state.commit();
            var known = workingData.of(dataset, head);
            var slots = workingData.slots(dataset, head);
            // The user sees only the readable data. The store examines the right to add the copies.
            var inputs = contexts.resolve(dataset, request, head, users.forReading(dataset)).chosen().stream().map(item -> item.data())
                    .filter(data -> data.part().kind() == Part.Kind.GRID && !roles.isResult(dataset, head, data)).toList();
            if (inputs.isEmpty()) {
                throw new VersionException(Code.NOT_FOUND, "The context contains no grid data.");
            }
            // Some data already applies at the new time, for example an EQ that applies to all times.
            var missing = inputs.stream().filter(data -> !slots.covers(data, to)).toList();
            // Without a permission that names an internal profile, the user can still copy the other data.
            var access = users.forChange(dataset, branch);
            var copied = missing.stream().filter(data -> !internal.contains(data.part().profile())
                    || access.operations(data.part().at(to).model().getURI()).contains(Access.Operation.CREATE)).toList();
            leftOut.clear();
            missing.stream().filter(data -> !copied.contains(data)).forEach(data -> leftOut.add(data.part().profile()));
            var names = new LinkedHashMap<Node, Part>();
            copied.forEach(data -> names.put(data.part().model(), data.part().at(to)));
            for (var data : copied) {
                known.values().stream().filter(other -> !other.part().equals(data.part()) && other.part().series().equals(data.part().series()) && slots.covers(other, to) && !slots.isSubstitute(other))
                        .findFirst().ifPresent(other -> {
                            throw new VersionException(Code.EXISTS, "There is already data for this time: " + other.part().model());
                        });
            }
            if (copied.isEmpty()) {
                throw new VersionException(Code.EXISTS, "The data already applies at this time: " + to);
            }
            var result = new Changes();
            for (var data : copied) {
                var part = names.get(data.part().model());
                result.graphs().putAll(Changes.replace(state, part.model(), state.graph(data.part().model())).graphs());
                result.graphs().putAll(Changes.replace(state, part.info(), info(data, part, to, names)).graphs());
            }
            var id = Uuid7.create(Instant.now());
            ModelHeaders.update(state, result, id, Set.of());
            var text = copied.stream().map(data -> data.part().profile()).distinct().sorted().collect(Collectors.joining(", "));
            return changes.commit(dataset, branch, head, version.info("Copy the data to " + to + ": " + text), result, CommitOptions.NONE.withId(id));
        });
        return new Copied(commit, List.copyOf(leftOut));
    }

    /** The copy is new data. It has no exchanged version, and it uses the other copies. */
    private static Graph info(WorkingData data, Part part, Instant to, LinkedHashMap<Node, Part> names) {
        var info = data.newHeader(part.model());
        setTime(info, part.model(), data.form().start(), to);
        if (data.end() != null) {
            setTime(info, part.model(), data.form().end(), to.plus(Duration.between(data.start(), data.end())));
        }
        data.links().forEach(link -> info.add(part.model(), WorkingData.USES,
                names.containsKey(link.graph()) ? names.get(link.graph()).model() : link.node()));
        data.missing().forEach(id -> info.add(part.model(), WorkingData.MISSING, NodeFactory.createURI(id)));
        return info;
    }

    private static void setTime(Graph info, Node subject, Node property, Instant time) {
        for (var old : List.copyOf(info.find(subject, property, Node.ANY).toList())) {
            info.delete(old);
            info.add(subject, property, old.getObject().isLiteral() ? NodeFactory.createLiteralDT(time.toString(), old.getObject().getLiteralDatatype())
                    : NodeFactory.createLiteralString(time.toString()));
        }
    }
}
