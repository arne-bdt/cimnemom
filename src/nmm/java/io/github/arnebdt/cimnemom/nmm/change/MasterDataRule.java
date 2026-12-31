package io.github.arnebdt.cimnemom.nmm.change;

import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.ProfileType;
import io.github.arnebdt.cimnemom.nmm.model.ProfileTypes;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Access;
import java.util.Collection;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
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
    private static final String ADD = " An administrator can add its schema on the page \"Datasets and branches\".";

    private final DatasetTypes types;

    MasterDataRule(DatasetTypes types) {
        this.types = types;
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
                throw error(problem, access.get());
            });
        }
    }

    /**
     * Examine the graphs that a new commit changes. The data of the commit before it is correct, thus only a new type can make other data incorrect.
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
        parts.stream().flatMap(part -> timeOf(part).or(() -> timeIn(part, changes)).stream()).findFirst()
                .or(() -> typeOf(hasTypes ? parts(Stream.concat(head.graphNames().stream(), changed.stream()).filter(graph -> size(head, graph, changes) > 0)) : parts, typesAfter(head, changes)))
                .ifPresent(problem -> {
                    throw error(problem, access.get());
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

    private static Optional<Problem> typeOf(Collection<Part> parts, ProfileTypes types) {
        // Boundaries and common data always describe the grid.
        return parts.stream().filter(part -> part.kind() == Part.Kind.GRID && types.of(part.profile()) != ProfileType.STRUCTURAL).findFirst().map(part -> {
            var type = types.of(part.profile());
            return type == null ? new Problem(part, Code.WRONG_TYPE, "The profile " + part.profile() + " has no type, and master data needs it." + ADD, "A profile in the change has no type, and master data needs it." + ADD)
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

    private static VersionException error(Problem problem, Access access) {
        return new VersionException(problem.code(), access.canRead(problem.part().model()) ? problem.text() : problem.hidden());
    }
}
