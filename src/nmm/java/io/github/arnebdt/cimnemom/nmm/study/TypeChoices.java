package io.github.arnebdt.cimnemom.nmm.study;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.access.DatasetType;
import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.OfficialDatasets;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.ProfileType;
import io.github.arnebdt.cimnemom.nmm.model.ProfileTypes;
import io.github.arnebdt.cimnemom.nmm.model.TypeProposals;
import io.github.arnebdt.cimnemom.nmm.model.TypeProposals.Proposal;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/** The types of a dataset and of its profiles: what the service proposes, and what an administrator can select. */
// [impl->dsn~dataset-type-choice~2]
// [impl->dsn~profile-types~3]
@Component
public class TypeChoices {

    /**
     * The type of a dataset.
     *
     * @param type     the selected type, or null
     * @param proposal the type that the service proposes, or null if there is a type or if none fits
     * @param reason   the reason for the proposal, or for its absence. If there is a type, it tells how to correct a wrong selection, or it is null.
     *                 It names no data, because the administrator possibly cannot read it.
     * @param problems why a type is not possible. This applies also to a change of the present type.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record State(DatasetType type, DatasetType proposal, String reason, Map<DatasetType, String> problems) {
    }

    private static final String NOT_YET = "The type master data is not available yet. Use a dataset without a type.";
    private static final String OFFICIAL = "The dataset contains official data, and a study must not contain it.";
    private static final String LOAD_FIRST = "Load all branches first. The service must examine their data.";

    /** What the branches of a dataset contain. */
    private record Content(boolean hasModels, boolean hasTimes, boolean hasOperatingData) {
    }

    private final DatasetTypes types;
    private final OfficialDatasets official;
    private final StoreClient store;
    private final SchemaCache schemas;
    private final TypeProposals proposals;
    private final boolean hasMasterData;

    TypeChoices(DatasetTypes types, OfficialDatasets official, StoreClient store, SchemaCache schemas, NmmSettings settings) {
        this.types = types;
        this.official = official;
        this.store = store;
        this.schemas = schemas;
        this.hasMasterData = settings.masterDataType();
        this.proposals = new TypeProposals(TypeProposals.known("nmm.profile-types", settings.profileTypes()),
                Stream.concat(settings.resultProfiles().stream(), Stream.of(settings.solutionProfile())).toList());
    }

    // The type of a dataset

    /** The types that a dataset can get now. Before an import keeps the times out of master data, a dataset with this type would contain data that contradicts it. */
    public List<DatasetType> permitted() {
        return Stream.of(DatasetType.values()).filter(type -> hasMasterData || type != DatasetType.MASTER_DATA).toList();
    }

    public void requirePermitted(DatasetType type) {
        if (!permitted().contains(type)) {
            throw new VersionException(Code.INVALID, NOT_YET);
        }
    }

    /** @param hasProjects true if the dataset has projects, also closed ones */
    public State of(String dataset, boolean hasProjects) {
        var type = types.selected(dataset);
        var found = content(dataset);
        if (found.isEmpty()) {
            // Without the data, no change is possible.
            var problems = new EnumMap<DatasetType, String>(DatasetType.class);
            Stream.of(DatasetType.values()).filter(other -> type.isPresent() && type.get() != other).forEach(other -> problems.put(other, LOAD_FIRST));
            return new State(type.orElse(null), null, type.isPresent() ? null : LOAD_FIRST, problems);
        }
        var content = found.get();
        var problems = problems(dataset, type.orElse(null), content);
        if (type.isPresent()) {
            return new State(type.get(), null, problems.containsValue(NOT_YET) ? "The dataset is empty. If this type is wrong, delete the dataset on the page \"Studies\" and make it again." : null, problems);
        }
        if (!problems.containsKey(DatasetType.MASTER_DATA)) {
            return new State(null, DatasetType.MASTER_DATA, "The dataset contains no operating data and no times.", problems);
        }
        if (content.hasOperatingData() && !hasProjects && !problems.containsKey(DatasetType.STUDY)) {
            return new State(null, DatasetType.STUDY, "The dataset contains operating data and no projects.", problems);
        }
        var other = problems.containsKey(DatasetType.STUDY) ? problems.get(DatasetType.STUDY)
                : hasProjects ? "The dataset has projects, and a study cannot have new ones." : "The dataset contains no operating data, thus it is probably no study.";
        return new State(null, null, problems.get(DatasetType.MASTER_DATA) + " " + other, problems);
    }

    /** Record the type that an administrator selected. */
    public void select(String dataset, DatasetType type) {
        // An error of the store tells that the dataset does not exist.
        var content = content(dataset).orElseThrow(() -> new VersionException(Code.INVALID, "Load all branches of the dataset first. The service must examine their data."));
        var problem = problems(dataset, types.selected(dataset).orElse(null), content).get(type);
        if (problem != null) {
            throw new VersionException(Code.INVALID, problem);
        }
        types.select(dataset, type);
    }

    /** @param present the type of the dataset, or null */
    private Map<DatasetType, String> problems(String dataset, DatasetType present, Content content) {
        var result = new EnumMap<DatasetType, String>(DatasetType.class);
        if (present != null) {
            // The selection of the same type changes nothing.
            var other = present == DatasetType.STUDY ? DatasetType.MASTER_DATA : DatasetType.STUDY;
            if (content.hasModels()) {
                result.put(other, "The dataset contains data, thus its type cannot change. Its type is " + present.text() + ".");
            } else if (present == DatasetType.STUDY && types.isCopy(dataset)) {
                result.put(other, "The dataset is a copy of a different one, thus it is always a study.");
            } else if (!permitted().contains(other)) {
                result.put(other, NOT_YET);
            } else if (other == DatasetType.STUDY && official.contains(dataset)) {
                result.put(other, OFFICIAL);
            }
            return result;
        }
        if (content.hasOperatingData()) {
            result.put(DatasetType.MASTER_DATA, "The dataset contains operating data, and master data must not contain it.");
        } else if (content.hasTimes()) {
            result.put(DatasetType.MASTER_DATA, "The models of the dataset have times, and master data has none.");
        } else if (!permitted().contains(DatasetType.MASTER_DATA)) {
            result.put(DatasetType.MASTER_DATA, NOT_YET);
        }
        if (official.contains(dataset)) {
            result.put(DatasetType.STUDY, OFFICIAL);
        }
        return result;
    }

    /** @return empty if a branch is not in memory */
    private Optional<Content> content(String dataset) {
        var branches = store.branches(dataset).values();
        if (branches.stream().anyMatch(branch -> Boolean.FALSE.equals(branch.loaded()))) {
            return Optional.empty();
        }
        return Optional.of(branches.stream().map(StoreClient.Ref::commit).distinct().map(commit -> content(new RemoteState(store, dataset, commit)))
                .reduce(new Content(false, false, false), (one, other) -> new Content(one.hasModels() || other.hasModels(), one.hasTimes() || other.hasTimes(),
                        one.hasOperatingData() || other.hasOperatingData())));
    }

    private Content content(RemoteState state) {
        var parts = parts(state);
        if (parts.isEmpty()) {
            return new Content(false, false, false);
        }
        var selected = selected(state);
        var proposed = proposals(state);
        return new Content(true, parts.stream().anyMatch(part -> !part.time().isEmpty()), parts.stream().filter(part -> part.kind() == Part.Kind.GRID).map(Part::profile).distinct()
                .anyMatch(profile -> isOperating(selected.of(profile) != null || !proposed.containsKey(profile) ? selected.of(profile) : proposed.get(profile).type())));
    }

    private static Collection<Part> parts(RemoteState state) {
        return state.graphNames().stream().flatMap(name -> Part.of(name).stream()).distinct().toList();
    }

    private static boolean isOperating(ProfileType type) {
        return type != null && type != ProfileType.STRUCTURAL;
    }

    // The types of the profiles

    public SortedMap<String, Proposal> proposals(RemoteState state) {
        return proposals.of(schemas.of(state).schemas());
    }

    public ProfileTypes selected(RemoteState state) {
        return ProfileTypes.of(store.graphOrEmpty(state.dataset(), state.commit(), ProfileTypes.GRAPH));
    }

    /** The changes that replace all types of the profiles. The data in the dataset must agree with each type that differs from the present type or its proposal. */
    public Changes change(RemoteState state, ProfileTypes wanted) {
        var type = types.selected(state.dataset()).orElseThrow(() -> new VersionException(Code.INVALID, "Select the type of the dataset first."));
        var known = proposals(state);
        var before = selected(state);
        var parts = parts(state).stream().filter(part -> part.kind() == Part.Kind.GRID).toList();
        var profiles = new TreeSet<>(before.profiles().keySet());
        profiles.addAll(wanted.profiles().keySet());
        profiles.forEach(profile -> {
            var proposal = known.get(profile);
            if (proposal == null) {
                if (wanted.of(profile) == null) {
                    return;
                }
                throw schemas.of(state).schemas().missing("the profile " + profile);
            }
            // Without an entry, the proposal is the type again.
            var next = wanted.of(profile) == null ? proposal.type() : wanted.of(profile);
            if (proposal.isFixed() && next != proposal.type()) {
                throw new VersionException(Code.INVALID, "The profile " + profile + " must have the type " + proposal.type() + ". " + proposal.reason());
            }
            // The confirmation of a proposal changes nothing. Thus data that is already there cannot prevent it.
            var present = before.of(profile) == null ? proposal.type() : before.of(profile);
            // In master data, a proposal is not sufficient for data that is already there.
            // [impl->dsn~master-data-rule~1]
            if (type == DatasetType.MASTER_DATA && wanted.of(profile) == null && !proposal.isFixed() && parts.stream().anyMatch(part -> part.profile().equals(profile))) {
                throw new VersionException(Code.INVALID, "The dataset contains data with the profile " + profile + ", and master data needs its type.");
            }
            if (next != present) {
                requireFit(type, profile, next, parts.stream().filter(part -> part.profile().equals(profile)).toList());
            }
        });
        return Changes.replace(state, ProfileTypes.GRAPH, wanted.graph());
    }

    /** In a study, structural data can have a time, because a study can contain more than one version of it. */
    private static void requireFit(DatasetType dataset, String profile, ProfileType type, List<Part> data) {
        if (!isOperating(type)) {
            return;
        }
        if (dataset == DatasetType.MASTER_DATA && !data.isEmpty()) {
            throw new VersionException(Code.INVALID, "The dataset contains data with the profile " + profile + ", and master data contains only structural data.");
        }
        if (data.stream().anyMatch(part -> part.time().isEmpty())) {
            throw new VersionException(Code.INVALID, "The dataset contains data with the profile " + profile + " and without a time. The type " + type + " needs times.");
        }
    }
}
