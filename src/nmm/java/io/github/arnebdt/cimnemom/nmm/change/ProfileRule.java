package io.github.arnebdt.cimnemom.nmm.change;

import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.AppliesTo;
import io.github.arnebdt.cimnemom.nmm.model.ProfileChoices;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Access;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.springframework.stereotype.Component;

/**
 * Makes sure that the data of a dataset agrees with the choices of its administrators. Master data has no times, and contains only the permitted profiles. In a
 * study, data of a profile whose files apply to the whole study has no time. This class examines the result of a change, and not the function that made it. It
 * reads only names, choices and the information about the data, thus the size of the models is not important.
 */
// [impl->dsn~master-data-rule~3]
@Component
public class ProfileRule {

    private static final String PAGE = " on the page \"Datasets\".";
    private static final String WHOLE = "One file of this profile applies to the whole study, ";

    private final DatasetTypes types;

    ProfileRule(DatasetTypes types) {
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

    /** The choices after a change, and what they apply to. */
    private record Rules(boolean isMasterData, ProfileChoices choices, RemoteState head, Changes changes) {

        private String deciding(Part part) {
            return ProfileChoices.deciding(part.kind(), part.profile(), name -> {
                var schema = NodeFactory.createURI(Schemas.START + name);
                return head.contains(schema) || changes.graphs().containsKey(schema);
            });
        }

        private boolean hasNoTime(Part part) {
            return isMasterData || choices.appliesTo(deciding(part)) == AppliesTo.WHOLE_STUDY;
        }

        private boolean agrees(Part part) {
            return isMasterData ? Boolean.TRUE.equals(choices.inMasterData(deciding(part))) : part.time().isEmpty() || !hasNoTime(part);
        }
    }

    private Rules rules(RemoteState head, Changes changes) {
        return new Rules(types.hasNoTimes(head.dataset()), ProfileChoices.after(head, changes), head, changes);
    }

    /** Examine only the names of the changed graphs. */
    void requireNames(RemoteState head, Changes changes, Supplier<Access> access) {
        var timed = parts(changed(changes).stream()).stream().filter(part -> !part.time().isEmpty()).toList();
        if (!timed.isEmpty()) {
            var rules = rules(head, changes);
            timed.stream().filter(part -> size(head, part.model(), changes) > 0 || size(head, part.info(), changes) > 0).flatMap(part -> timeOf(part, rules).stream()).findFirst().ifPresent(problem -> {
                throw error(problem, access.get());
            });
        }
    }

    /**
     * Examine the graphs that a new commit changes. The data of the commit before it is correct, thus only a new choice can make other data incorrect.
     *
     * @param head   the state before the commit
     * @param access what the user can read. An error names no other data.
     */
    void requireAgreement(RemoteState head, Changes changes, Supplier<Access> access) {
        var changed = changed(changes);
        boolean hasChoices = changed.contains(ProfileChoices.GRAPH);
        // Most changes of settings end here, without a request to the database.
        if (!hasChoices && changed.stream().noneMatch(graph -> Part.of(graph).isPresent())) {
            return;
        }
        var rules = rules(head, changes);
        // A deletion is always possible.
        var parts = parts(changed.stream().filter(graph -> size(head, graph, changes) > 0));
        parts.stream().flatMap(part -> timeOf(part, rules).or(() -> timeIn(part, rules)).stream()).findFirst().or(() -> parts.stream().filter(part -> !rules.agrees(part)).findFirst().map(part -> profileOf(part, rules)))
                .ifPresent(problem -> {
                    throw error(problem, access.get());
                });
        if (hasChoices) {
            requireOldData(parts(head.graphNames().stream().filter(graph -> size(head, graph, changes) > 0)).stream().filter(part -> !rules.agrees(part)).toList(), rules, access);
        }
    }

    /** A new choice must agree with all data. The error names all of it, because the user must delete it or keep the choice. */
    private static void requireOldData(List<Part> wrong, Rules rules, Supplier<Access> access) {
        if (wrong.isEmpty()) {
            return;
        }
        var readable = access.get();
        var named = wrong.stream().map(part -> part.model().getURI()).filter(readable::canRead).collect(Collectors.joining(", "));
        var data = named.isEmpty() ? "data that you cannot read" : wrong.stream().allMatch(part -> readable.canRead(part.model())) ? named : named + " and data that you cannot read";
        throw new VersionException(Code.WRONG_PROFILE, rules.isMasterData() ? "The master data contains " + data + ". Delete this data first, or keep its profile in the master data."
                : "The study contains data with times: " + data + ". Delete this data first, or keep the time to which one file of its profile applies.");
    }

    private static List<Node> changed(Changes changes) {
        return changes.graphs().entrySet().stream().filter(entry -> !entry.getValue().isEmpty()).map(Map.Entry::getKey).toList();
    }

    private static Collection<Part> parts(Stream<Node> graphs) {
        return graphs.flatMap(graph -> Part.of(graph).stream()).distinct().sorted(Comparator.comparing(part -> part.model().getURI())).toList();
    }

    private static long size(RemoteState head, Node graph, Changes changes) {
        var change = changes.graphs().get(graph);
        return head.size(graph) + (change == null ? 0 : change.additions().size() - change.deletions().size());
    }

    private static Optional<Problem> timeOf(Part part, Rules rules) {
        if (part.time().isEmpty() || !rules.hasNoTime(part)) {
            return Optional.empty();
        }
        var use = "Use the name " + part.withoutTime().model();
        return Optional.of(rules.isMasterData() ? new Problem(part, Code.INVALID, "Master data has no times, but the name " + part.model() + " contains one. " + use + ", or use a study.",
                "Master data has no times, but a name in the change contains one. Use a name without a time, or use a study.")
                : new Problem(part, Code.INVALID, WHOLE + "but the name " + part.model() + " contains a time. " + use + ".", WHOLE + "but a name in the change contains a time. Use a name without a time."));
    }

    /** Only new statements can bring a time into the information. The received header of a model has a different subject. */
    private static Optional<Problem> timeIn(Part part, Rules rules) {
        var change = rules.changes().graphs().get(part.info());
        if (change == null || change.additions().stream().noneMatch(t -> t.getSubject().equals(part.model()) && WorkingData.TIMES.contains(t.getPredicate())) || !rules.hasNoTime(part)) {
            return Optional.empty();
        }
        var start = rules.isMasterData() ? "Master data has no times, " : WHOLE;
        var solution = " Delete the scenario time or the period from the description" + (rules.isMasterData() ? ", or use a study." : ".");
        return Optional.of(new Problem(part, Code.INVALID, start + "but the description of " + part.model() + " contains a time." + solution,
                start + "but a description in the change contains a time." + solution));
    }

    private static Problem profileOf(Part part, Rules rules) {
        var profile = rules.deciding(part);
        var isUndecided = rules.choices().inMasterData(profile) == null;
        return new Problem(part, Code.WRONG_PROFILE, text(profile, isUndecided),
                isUndecided ? "Nobody decided if the master data contains a profile of the change. An administrator can decide it" + PAGE
                        : "A profile of the change is not in the master data of this dataset. Use a study for it, or ask an administrator to permit it" + PAGE);
    }

    /** Why master data cannot contain some data. */
    public static String text(String profile, boolean isUndecided) {
        return isUndecided ? "Nobody decided if the master data of this dataset contains the profile " + profile + ". An administrator can decide it" + PAGE
                : "The profile " + profile + " is not in the master data of this dataset. Use a study for it, or ask an administrator to permit it" + PAGE;
    }

    private static VersionException error(Problem problem, Access access) {
        return new VersionException(problem.code(), access.canRead(problem.part().model()) ? problem.text() : problem.hidden());
    }
}
