package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.nmm.access.DatasetSources.Entry;
import io.github.arnebdt.cimnemom.nmm.model.DatasetType;
import io.github.arnebdt.cimnemom.nmm.model.Study;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.Optional;
import org.apache.jena.graph.Graph;
import org.springframework.stereotype.Component;

/** Knows if a dataset is master data or a study. All other classes ask this one. The type never changes. */
// [impl->dsn~dataset-types~4]
@Component
public class DatasetTypes {

    private final DatasetSources sources;
    private final StoreClient store;

    public DatasetTypes(DatasetSources sources, StoreClient store) {
        this.sources = sources;
        this.store = store;
    }

    public DatasetType of(String dataset) {
        return find(dataset).orElseThrow(() -> new VersionException(Code.NOT_FOUND, "The dataset " + dataset + " does not exist."));
    }

    /** @return empty if this service did not make the dataset */
    public Optional<DatasetType> find(String dataset) {
        return sources.find(dataset).map(Entry::type);
    }

    /** Tell if the data of a dataset must not have times. This is the only place that decides it. */
    // [impl->dsn~master-data-names~1]
    public boolean hasNoTimes(String dataset) {
        return of(dataset) == DatasetType.MASTER_DATA;
    }

    public boolean isStudy(String dataset) {
        return find(dataset).filter(type -> type == DatasetType.STUDY).isPresent();
    }

    /**
     * The first source of a dataset. Its permissions apply to all studies that come from it.
     *
     * @return null if this service did not make the dataset
     */
    // [impl->dsn~dataset-permissions~2]
    String source(String dataset) {
        return sources.find(dataset).map(Entry::source).orElse(null);
    }

    /**
     * Tell if a user made this study. After a failed copy, only the table knows it. This is sufficient only while the dataset is empty, because later
     * it can contain the data of a different person.
     */
    public boolean isMadeBy(String dataset, String user) {
        return isStudy(dataset) && (Study.isCreator(origin(dataset), user) || isRecordedCreator(dataset, user) && store.isEmpty(dataset));
    }

    /** Tell if the table contains this user as the creator of the study. */
    public boolean isRecordedCreator(String dataset, String user) {
        return sources.find(dataset).filter(entry -> entry.creator() != null && entry.creator().equals(user)).isPresent();
    }

    /** Tell if a dataset is a copy of a different one, also if the copy failed. */
    public boolean isCopy(String dataset) {
        return sources.find(dataset).filter(entry -> entry.creator() != null).isPresent();
    }

    /** Tell if a change deletes the origin of a study. */
    public static boolean deletesOrigin(RemoteState head, Changes changes) {
        var study = changes.graphs().get(Study.GRAPH);
        return study != null && head.size(Study.GRAPH) > 0 && head.size(Study.GRAPH) + study.additions().size() == study.deletions().size();
    }

    private Graph origin(String dataset) {
        return store.graphOrEmpty(dataset, store.head(dataset, Selector.MAIN), Study.GRAPH);
    }
}
