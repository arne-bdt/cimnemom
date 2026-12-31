package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.nmm.model.Study;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Selector;
import org.apache.jena.graph.Graph;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;

/**
 * Decides if a dataset is master data or a study. All other classes ask this one, thus they always have the same answer.
 *
 * <p>The table with the sources knows a study before its copy starts. A dataset of an old version of this service can be absent there. Then the
 * graph with the origin tells it.
 */
// [impl->dsn~dataset-types~1]
@Component
public class DatasetTypes {

    private final DatasetSources sources;
    private final StoreClient store;

    public DatasetTypes(DatasetSources sources, StoreClient store) {
        this.sources = sources;
        this.store = store;
    }

    /** An error of the store tells that the dataset does not exist, or that nobody can know its type now. */
    public DatasetType of(String dataset) {
        var recorded = sources.get(dataset);
        if (recorded.isPresent() && !recorded.get().equalsIgnoreCase(dataset)) {
            return DatasetType.STUDY;
        }
        try {
            // The name of a deleted source is free again. A study with this name has itself as its source.
            return origin(dataset).isEmpty() ? DatasetType.MASTER_DATA : DatasetType.STUDY;
        } catch (StoreException | ResourceAccessException e) {
            // An operator can unload the data, or the store does not answer.
            if (recorded.isEmpty() || e instanceof StoreException error && error.status() == 404) {
                throw e;
            }
            return DatasetType.MASTER_DATA;
        }
    }

    /** The same for a page that must also show a dataset that is absent or not in memory. */
    public boolean isKnownStudy(String dataset) {
        try {
            return of(dataset) == DatasetType.STUDY;
        } catch (StoreException e) {
            if (isAbsent(e)) {
                return false;
            }
            throw e;
        }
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

    /** Tell if a user made this study. After a failed copy, the data does not contain its creator. */
    public boolean isMadeBy(String dataset, String user) {
        return Study.isCreator(origin(dataset), user);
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
