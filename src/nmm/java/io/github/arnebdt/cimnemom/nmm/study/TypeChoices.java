package io.github.arnebdt.cimnemom.nmm.study;

import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.ProfileType;
import io.github.arnebdt.cimnemom.nmm.model.ProfileTypes;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.model.TypeProposals;
import io.github.arnebdt.cimnemom.nmm.model.TypeProposals.Proposal;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/** The types of the profiles. A new profile gets the type that the service proposes, and an administrator can select a different one. */
// [impl->dsn~profile-types~5]
@Component
public class TypeChoices {

    private final DatasetTypes datasets;
    private final SchemaCache schemas;
    private final TypeProposals proposals;

    TypeChoices(DatasetTypes datasets, SchemaCache schemas, NmmSettings settings) {
        this.datasets = datasets;
        this.schemas = schemas;
        this.proposals = new TypeProposals(TypeProposals.known("nmm.profile-types", settings.profileTypes()),
                Stream.concat(settings.resultProfiles().stream(), Stream.of(settings.solutionProfile())).toList());
    }

    public SortedMap<String, Proposal> proposals(RemoteState state) {
        return proposals.of(schemas.of(state).schemas());
    }

    public static ProfileTypes types(RemoteState state) {
        return ProfileTypes.of(state.graph(ProfileTypes.GRAPH));
    }

    /**
     * Add the types of the new profiles to a change of the schemas. A profile that has a type keeps it, also with a new version of its schema.
     *
     * @param after the schemas after the change
     */
    public Changes withTypes(RemoteState state, Schemas after, Changes changes) {
        var types = new TreeMap<>(types(state).profiles());
        proposals.of(after).forEach((profile, proposal) -> types.putIfAbsent(profile, proposal.type()));
        changes.graphs().putAll(Changes.replace(state, ProfileTypes.GRAPH, new ProfileTypes(types).graph()).graphs());
        return changes;
    }

    /** The changes that replace all types. A profile without an entry gets its proposal again. */
    public Changes change(RemoteState state, ProfileTypes wanted) {
        var known = proposals(state);
        wanted.profiles().keySet().stream().filter(profile -> !known.containsKey(profile)).findFirst().ifPresent(profile -> {
            throw schemas.of(state).schemas().missing("the profile " + profile);
        });
        var before = types(state);
        // The rule for each change examines master data.
        boolean isStudy = datasets.isStudy(state.dataset());
        var types = new TreeMap<String, ProfileType>();
        known.forEach((profile, proposal) -> {
            var next = wanted.of(profile) == null ? proposal.type() : wanted.of(profile);
            if (proposal.isFixed() && next != proposal.type()) {
                throw new VersionException(Code.INVALID, "The profile " + profile + " must have the type " + proposal.type() + ". " + proposal.reason());
            }
            if (isStudy && next != before.of(profile) && next != ProfileType.STRUCTURAL) {
                requireTimes(state, profile, next);
            }
            types.put(profile, next);
        });
        return Changes.replace(state, ProfileTypes.GRAPH, new ProfileTypes(types).graph());
    }

    private static void requireTimes(RemoteState state, String profile, ProfileType type) {
        if (state.graphNames().stream().flatMap(name -> Part.of(name).stream()).anyMatch(part -> part.kind() == Part.Kind.GRID && part.profile().equals(profile) && part.time().isEmpty())) {
            throw new VersionException(Code.INVALID, "The dataset contains data with the profile " + profile + " and without a time. The type " + type + " needs times.");
        }
    }
}
