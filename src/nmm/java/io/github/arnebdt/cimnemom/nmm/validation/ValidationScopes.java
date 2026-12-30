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
import org.apache.jena.graph.Node;
import org.springframework.stereotype.Component;

/** Finds the data that a validation must examine. */
// [impl->dsn~validation-queue~1]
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

    /** The authorities and the times whose data changed between two commits. */
    public List<Scope> changed(String dataset, UUID before, UUID commit) {
        var old = workingData.of(dataset, before);
        return scopes(workingData.of(dataset, commit), workingData.of(dataset, commit).values().stream()
                .filter(data -> old.get(data.part().model()) == null || !Objects.equals(old.get(data.part().model()).revision(), data.revision())).toList());
    }

    /** The authorities and the times of all data. */
    public List<Scope> all(String dataset, UUID commit) {
        var all = workingData.of(dataset, commit);
        return scopes(all, all.values());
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
        return new Readable(scopes(readable, readable.values()), all.values().stream().anyMatch(data -> data.part().kind() == Part.Kind.GRID && !access.canRead(data.part().model())));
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
