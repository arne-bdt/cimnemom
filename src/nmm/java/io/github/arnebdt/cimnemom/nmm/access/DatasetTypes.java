package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.nmm.access.DatasetSources.Entry;
import io.github.arnebdt.cimnemom.nmm.model.Study;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.Optional;
import org.apache.jena.graph.Graph;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;

/**
 * Decides if a dataset is master data or a study. All other classes ask this one, thus they always have the same answer.
 *
 * <p>The table contains the type that a user selected. A dataset of an old version of this service can have none. Then the graph with the origin
 * can still tell that it is a study.
 */
// [impl->dsn~dataset-types~3]
@Component
public class DatasetTypes {

    private final DatasetSources sources;
    private final StoreClient store;

    public DatasetTypes(DatasetSources sources, StoreClient store) {
        this.sources = sources;
        this.store = store;
    }

    /** The type that applies. Without a selected type, a dataset operates as master data. An error of the store tells that nobody can know its type now. */
    public DatasetType of(String dataset) {
        var recorded = sources.find(dataset);
        try {
            return recorded.map(Entry::type).or(() -> fromOrigin(dataset)).orElse(DatasetType.MASTER_DATA);
        } catch (StoreException | ResourceAccessException e) {
            // An operator can unload the data, or the store does not answer.
            if (recorded.isEmpty() || e instanceof StoreException error && error.status() == 404) {
                throw e;
            }
            return DatasetType.MASTER_DATA;
        }
    }

    /** The type that a user selected, or that the origin tells. It is empty if nobody selected a type, or if nobody can know it now. */
    public Optional<DatasetType> selected(String dataset) {
        var recorded = sources.find(dataset);
        try {
            return recorded.map(Entry::type).or(() -> fromOrigin(dataset));
        } catch (StoreException | ResourceAccessException e) {
            if (recorded.isPresent() || e instanceof StoreException error && isAbsent(error)) {
                return Optional.empty();
            }
            throw e;
        }
    }

    /**
     * Tell if the data of a dataset must not have times. This is the only place that decides it. Without a selected type, a dataset operates as before,
     * thus the function {@link #of} does not answer this question.
     */
    // [impl->dsn~master-data-names~1]
    public boolean hasNoTimes(String dataset) {
        return sources.find(dataset).filter(entry -> entry.type() == DatasetType.MASTER_DATA).isPresent();
    }

    /** Record the decision of a user. */
    public void select(String dataset, DatasetType type) {
        // A dataset of an old version of this service possibly has no entry.
        if (source(dataset) == null) {
            throw new VersionException(Code.INVALID, "The source of the dataset " + dataset + " is not known. Load its branch main first.");
        }
        sources.setType(dataset, type);
    }

    private Optional<DatasetType> fromOrigin(String dataset) {
        return origin(dataset).isEmpty() ? Optional.empty() : Optional.of(DatasetType.STUDY);
    }

    /** Tell if a dataset is a study. A page must also show a dataset that is absent or not in memory. */
    public boolean isKnownStudy(String dataset) {
        return selected(dataset).filter(type -> type == DatasetType.STUDY).isPresent();
    }

    /**
     * The first source of a dataset. Its permissions apply to all studies that come from it.
     *
     * @return null if nobody knows the source at this time
     */
    // [impl->dsn~dataset-permissions~1]
    String source(String dataset) {
        var known = sources.get(dataset);
        if (known.isPresent()) {
            return known.get();
        }
        // An earlier version of this service made the dataset.
        try {
            var next = Study.source(origin(dataset));
            var source = next == null ? dataset : next.equalsIgnoreCase(dataset) ? null : source(next);
            if (source != null) {
                sources.add(dataset, source);
            }
            return source;
        } catch (StoreException e) {
            if (isAbsent(e)) {
                return null;
            }
            throw e;
        }
    }

    /**
     * Tell if a user made this study. After a failed copy, only the table knows it. This is sufficient only while the dataset is empty, because later
     * it can contain the data of a different person.
     */
    public boolean isMadeBy(String dataset, String user) {
        return (Study.isCreator(origin(dataset), user) || isRecordedCreator(dataset, user) && store.isEmpty(dataset)) && of(dataset) == DatasetType.STUDY;
    }

    /** Tell if the table contains this user as the creator of the study. */
    public boolean isRecordedCreator(String dataset, String user) {
        return sources.find(dataset).filter(entry -> entry.creator() != null && entry.creator().equals(user)).isPresent();
    }

    /** Tell if a dataset is a copy of a different one, also if the copy failed. Nobody can make master data from it. */
    public boolean isCopy(String dataset) {
        return sources.find(dataset).filter(entry -> entry.creator() != null || !entry.source().equalsIgnoreCase(dataset)).isPresent() || !origin(dataset).isEmpty();
    }

    /** Tell if a change deletes the origin of a study. */
    public static boolean deletesOrigin(RemoteState head, Changes changes) {
        var study = changes.graphs().get(Study.GRAPH);
        return study != null && head.size(Study.GRAPH) > 0 && head.size(Study.GRAPH) + study.additions().size() == study.deletions().size();
    }

    private Graph origin(String dataset) {
        return store.graphOrEmpty(dataset, store.head(dataset, Selector.MAIN), Study.GRAPH);
    }

    /** The dataset does not exist, or it is not in memory. */
    private static boolean isAbsent(StoreException e) {
        return e.status() == 404 || e.status() == 409;
    }
}
