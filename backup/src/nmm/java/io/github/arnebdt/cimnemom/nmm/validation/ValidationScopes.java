package io.github.arnebdt.cimnemom.nmm.validation;

import de.soptim.opencgmes.cimvocabcheck.core.prof.InstanceGraphs;
import de.soptim.opencgmes.cimxml.CimHeaderVocabulary;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Context;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.model.ModelHeaders;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.web.Access;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.springframework.stereotype.Component;

/** Finds the data that a validation must examine. */
// [impl->dsn~validation-queue~3]
@Component
public class ValidationScopes {

    /** The data for one validation: some authorities at one time. */
    public record Scope(List<String> mas, Instant time) {

        ContextRequest request(UUID commit) {
            return new ContextRequest(new Selector(null, commit, null, null), mas, time, null, null, List.of());
        }
    }

    private final WorkingDataCache workingData;
    private final SchemaCache schemas;
    private final String solution;

    public ValidationScopes(WorkingDataCache workingData, SchemaCache schemas, NmmSettings settings) {
        this.workingData = workingData;
        this.schemas = schemas;
        this.solution = settings.solutionProfile();
    }

    /** The authorities and the times whose data changed between two commits. A deletion is also a change. */
    // [impl->dsn~validation-gate~3]
    public List<Scope> changed(String dataset, UUID before, UUID commit) {
        var old = workingData.of(dataset, before);
        var all = workingData.of(dataset, commit);
        var deleted = old.entrySet().stream().filter(entry -> !all.containsKey(entry.getKey())).map(Map.Entry::getValue).toList();
        return scopes(all, all.values().stream()
                .filter(data -> old.get(data.part().model()) == null || !Objects.equals(old.get(data.part().model()).revision(), data.revision())).toList(),
                deleted, workingData.slots(dataset, commit));
    }

    /** The scopes that have data at a commit. A later change can delete all data of a scope. */
    List<Scope> withData(String dataset, UUID commit, Collection<Scope> scopes) {
        var grids = grids(workingData.of(dataset, commit));
        var slots = workingData.slots(dataset, commit);
        return scopes.stream().filter(scope -> scope.mas().stream().allMatch(authority -> hasData(grids, slots, authority, scope.time()))).toList();
    }

    /** The authorities and the times of all data. */
    public List<Scope> all(String dataset, UUID commit) {
        var all = workingData.of(dataset, commit);
        return scopes(all, all.values(), List.of(), workingData.slots(dataset, commit));
    }

    /**
     * The authorities and the times of the data that a user can read.
     *
     * @param isLimited true if the version contains data of a grid that the user cannot read
     */
    public record Readable(List<Scope> scopes, boolean isLimited) {
    }

    // [impl->dsn~workflow-rights~3]
    public Readable readable(String dataset, UUID commit, Access access) {
        var all = workingData.of(dataset, commit);
        var readable = all.entrySet().stream().filter(entry -> access.canRead(entry.getValue().part().model())).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        return new Readable(scopes(readable, readable.values(), List.of(), workingData.slots(dataset, commit)), all.values().stream().anyMatch(data -> data.part().kind() == Part.Kind.GRID && !access.canRead(data.part().model())));
    }

    private static List<WorkingData> grids(Map<Node, WorkingData> all) {
        return all.values().stream().filter(data -> data.part().kind() == Part.Kind.GRID && data.authority() != null).toList();
    }

    private static boolean hasData(List<WorkingData> grids, TimeSlots slots, String authority, Instant time) {
        return grids.stream().anyMatch(data -> data.authority().equals(authority) && slots.covers(data, time));
    }

    private static Instant newest(List<WorkingData> grids, String authority) {
        return grids.stream().filter(item -> item.authority().equals(authority)).map(WorkingData::start).filter(Objects::nonNull).max(Instant::compareTo).orElse(null);
    }

    /**
     * @param all     the data after the change
     * @param changed the new and the changed data. It is a part of all data.
     * @param deleted the data that existed only before the change
     */
    private static List<Scope> scopes(Map<Node, WorkingData> all, Collection<WorkingData> changed, Collection<WorkingData> deleted, TimeSlots slots) {
        var times = new TreeMap<String, Set<Instant>>();
        var grids = grids(all);
        // A boundary has an effect on each grid.
        boolean isShared = Stream.concat(changed.stream(), deleted.stream()).anyMatch(data -> data.part().kind() != Part.Kind.GRID);
        for (var data : isShared ? grids : changed.stream().filter(grids::contains).toList()) {
            var newest = newest(grids, data.authority());
            var own = times.computeIfAbsent(data.authority(), name -> new HashSet<>());
            // The data of one hour has an effect only on this hour. All other changes are also visible in the newest data.
            if (changed.contains(data) && data.start() != null) {
                own.add(data.start());
            }
            if (newest != null && (isShared || data.start() == null)) {
                own.add(newest);
            }
        }
        addDeleted(times, all, grids, deleted, slots);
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

    /** Many deleted times can leave the same data, for example only an EQ for all times. Then one validation is sufficient. */
    // [impl->dsn~validation-queue~3]
    private static void addDeleted(Map<String, Set<Instant>> times, Map<Node, WorkingData> all, List<WorkingData> grids, Collection<WorkingData> deleted, TimeSlots slots) {
        var shared = all.values().stream().filter(data -> data.part().kind() != Part.Kind.GRID).toList();
        var owners = grids.stream().collect(Collectors.groupingBy(WorkingData::authority));
        // Without other data of its authority, there is nothing to examine.
        deleted.stream().filter(data -> data.part().kind() == Part.Kind.GRID && data.authority() != null && owners.containsKey(data.authority()))
                .collect(Collectors.groupingBy(WorkingData::authority)).forEach((authority, lost) -> {
                    var rest = owners.get(authority);
                    var newest = newest(rest, authority);
                    var newestData = usedData(shared, rest, slots, newest);
                    var own = times.computeIfAbsent(authority, name -> new HashSet<>());
                    var known = new HashSet<Set<Node>>();
                    // Newer data can use the deleted data.
                    boolean needsNewest = newest != null && lost.stream().anyMatch(data -> slots.covers(data, newest));
                    for (var time : lost.stream().map(WorkingData::start).filter(Objects::nonNull).collect(Collectors.toCollection(TreeSet::new))) {
                        var data = hasData(rest, slots, authority, time) ? usedData(shared, rest, slots, time) : newestData;
                        boolean isInNewest = newestData.containsAll(data);
                        needsNewest |= isInNewest;
                        if (!isInNewest && known.add(data)) {
                            own.add(time);
                        }
                    }
                    if (newest != null && (needsNewest || own.isEmpty())) {
                        own.add(newest);
                    }
                });
    }

    /** The graphs that apply at a time: of each series the best one, as in a context. */
    private static Set<Node> usedData(List<WorkingData> shared, List<WorkingData> own, TimeSlots slots, Instant time) {
        return Stream.concat(shared.stream(), own.stream().filter(data -> slots.covers(data, time)))
                .collect(Collectors.groupingBy(data -> data.part().series(), Collectors.maxBy(TimeSlots.best(time))))
                .values().stream().map(data -> data.orElseThrow().part().model()).collect(Collectors.toSet());
    }

    /** The graphs of a context, by the profiles whose shapes apply to them. */
    InstanceGraphs graphs(Context context, RemoteState state) {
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
}
