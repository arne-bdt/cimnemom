package io.github.arnebdt.cimnemom.nmm.change;

import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.ProfileType;
import io.github.arnebdt.cimnemom.nmm.model.ProfileTypes;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Access;
import java.util.Collection;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.sparql.graph.GraphFactory;
import org.springframework.stereotype.Component;

/**
 * Keeps times and operating data out of master data. It examines the result of a change, and not the function that made it. It reads only names, types
 * and the information about the data, thus the size of the models is not important.
 */
// [impl->dsn~master-data-rule~1]
@Component
public class MasterDataRule {

    private static final String STUDY = " Use a study for it.";

    private final StoreClient store;
    private final DatasetTypes types;
    private final SchemaCache schemas;
    private final WorkingDataCache workingData;

    MasterDataRule(StoreClient store, DatasetTypes types, SchemaCache schemas, WorkingDataCache workingData) {
        this.store = store;
        this.types = types;
        this.schemas = schemas;
        this.workingData = workingData;
    }

    /**
     * The first problem of some data.
     *
     * @param part the data with the problem
     * @param text the text for a user who can read the data
     * @param hidden the text for all others
     */
    private record Problem(Part part, Code code, String text, String hidden) {
    }

    /** Examine only the names of the changed graphs. */
    void requireNames(RemoteState head, Changes changes, Supplier<Access> access) {
        var timed = parts(changes.graphs().entrySet().stream().filter(entry -> !entry.getValue().isEmpty()).map(Map.Entry::getKey)).stream().filter(part -> !part.time().isEmpty()).toList();
        if (!timed.isEmpty() && types.hasNoTimes(head.dataset())) {
            timed.stream().filter(part -> size(head, part.model(), changes) > 0 || size(head, part.info(), changes) > 0).findFirst().flatMap(MasterDataRule::timeOf).ifPresent(problem -> {
                throw error(problem, "", access.get());
            });
        }
    }

    /**
     * Examine the graphs that a new commit changes.
     *
     * @param head   the state before the commit
     * @param access what the user can read. An error names no other data.
     */
    void requireStructure(RemoteState head, Changes changes, Supplier<Access> access) {
        var changed = changes.graphs().entrySet().stream().filter(entry -> !entry.getValue().isEmpty()).map(Map.Entry::getKey).toList();
        boolean hasTypes = changed.contains(ProfileTypes.GRAPH);
        // Most changes of settings end here, without a request to the database.
        if (!hasTypes && changed.stream().noneMatch(graph -> Part.of(graph).isPresent()) || !types.hasNoTimes(head.dataset())) {
            return;
        }
        // A deletion is always possible.
        var parts = parts(changed.stream().filter(graph -> size(head, graph, changes) > 0));
        var problem = parts.stream().flatMap(part -> timeOf(part).or(() -> timeIn(part, changes)).stream()).findFirst().or(() -> {
            var confirmed = typesAfter(head, changes);
            var wrong = typeOf(parts, confirmed, head);
            if (wrong.isPresent() || !hasTypes) {
                return wrong;
            }
            // A change of the types must not make correct data incorrect. Data that is not correct before must not stop the confirmation of the types.
            var before = ProfileTypes.of(head.graph(ProfileTypes.GRAPH));
            return typeOf(parts(head.graphNames().stream().filter(graph -> size(head, graph, changes) > 0)).stream().filter(part -> before.of(part.profile()) == ProfileType.STRUCTURAL).toList(), confirmed, head);
        });
        problem.ifPresent(found -> {
            throw error(found, "", access.get());
        });
    }

    /** Examine all data of an existing commit before a branch gets it. It can come from a time when the dataset was not master data. */
    void requireStructure(String dataset, UUID id, Supplier<Access> access) {
        if (!types.hasNoTimes(dataset)) {
            return;
        }
        var commit = new RemoteState(store, dataset, id);
        var data = workingData.of(dataset, id);
        var parts = parts(commit.graphNames().stream());
        parts.stream().flatMap(part -> timeOf(part).or(() -> Optional.ofNullable(data.get(part.model())).filter(item -> item.start() != null || item.end() != null).map(item -> time(part))).stream())
                .findFirst().or(() -> typeOf(parts, workingData.slots(dataset, id).types(), commit)).ifPresent(problem -> {
                    throw error(problem, "The commit " + id + " is not correct master data, thus no branch can contain it. ", access.get());
                });
    }

    private static Collection<Part> parts(Stream<Node> graphs) {
        return graphs.flatMap(graph -> Part.of(graph).stream()).distinct().sorted(Comparator.comparing(part -> part.model().getURI())).toList();
    }

    private static long size(RemoteState head, Node graph, Changes changes) {
        var change = changes.graphs().get(graph);
        return head.size(graph) + (change == null ? 0 : change.additions().size() - change.deletions().size());
    }

    private static Optional<Problem> timeOf(Part part) {
        return part.time().isEmpty() ? Optional.empty() : Optional.of(new Problem(part, Code.INVALID, "Master data has no times, but the name " + part.model() + " contains one. Use the name "
                + part.withoutTime().model() + ", or use a study.", "Master data has no times, but a name in the change contains one. Use a name without a time, or use a study."));
    }

    /** Only new statements can bring a time into the information. The received header of a model has a different subject. */
    private static Optional<Problem> timeIn(Part part, Changes changes) {
        var change = changes.graphs().get(part.info());
        return change == null || change.additions().stream().noneMatch(t -> t.getSubject().equals(part.model()) && WorkingData.TIMES.contains(t.getPredicate())) ? Optional.empty() : Optional.of(time(part));
    }

    private static Problem time(Part part) {
        var solution = " Delete the scenario time or the period from the description, or use a study.";
        return new Problem(part, Code.INVALID, "Master data has no times, but the description of " + part.model() + " contains one." + solution,
                "Master data has no times, but a description in the change contains one." + solution);
    }

    private Optional<Problem> typeOf(Collection<Part> parts, ProfileTypes confirmed, RemoteState state) {
        // Boundaries and common data always describe the grid.
        var others = parts.stream().filter(part -> part.kind() == Part.Kind.GRID && confirmed.of(part.profile()) != ProfileType.STRUCTURAL).toList();
        if (others.isEmpty()) {
            return Optional.empty();
        }
        Schemas known = schemas.of(state).schemas();
        return others.stream().filter(part -> !known.isIndependent(part.profile())).findFirst().map(part -> {
            var type = confirmed.of(part.profile());
            return type == null ? new Problem(part, Code.WRONG_TYPE, "Nobody confirmed the type of the profile " + part.profile() + ", and master data needs it. An administrator can confirm it on the page \"Datasets\".",
                            "Nobody confirmed the type of a profile in the change, and master data needs it. An administrator can confirm it on the page \"Datasets\".")
                    : new Problem(part, Code.WRONG_TYPE, "Master data contains only structural data. The type of " + part.model() + " is " + type + "." + STUDY,
                            "Master data contains only structural data, but the change contains operating data." + STUDY);
        });
    }

    private static ProfileTypes typesAfter(RemoteState head, Changes changes) {
        var change = changes.graphs().get(ProfileTypes.GRAPH);
        var present = head.graph(ProfileTypes.GRAPH);
        if (change == null) {
            return ProfileTypes.of(present);
        }
        Graph after = GraphFactory.createDefaultGraph();
        present.find().filterDrop(change.deletions()::contains).forEach(after::add);
        change.additions().forEach(after::add);
        return ProfileTypes.of(after);
    }

    private static VersionException error(Problem problem, String start, Access access) {
        return new VersionException(problem.code(), start + (access.canRead(problem.part().model()) ? problem.text() : problem.hidden()));
    }
}
