package io.github.arnebdt.cimnemom.nmm.cache;

import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.ProfileTypes;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.springframework.stereotype.Component;

/** Supplies the {@link WorkingData information} about the working data of a commit. A commit never changes. */
// [impl->dsn~working-data~3]
@Component
public class WorkingDataCache {

    private record Commit(String dataset, UUID id) {
    }

    /** The information of one commit. */
    private record Content(Map<Node, WorkingData> data, TimeSlots slots) {
    }

    private record Revision(String dataset, UUID commit, Node graph) {
    }

    private static final class Recent<K, V> extends LinkedHashMap<K, V> {
        private final int limit;

        private Recent(int limit) {
            super(16, 0.75f, true);
            this.limit = limit;
        }

        @Override
        protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
            return size() > limit;
        }
    }

    private final StoreClient store;
    private final Map<Commit, Content> commits;
    private final Map<Revision, WorkingData> revisions;

    public WorkingDataCache(StoreClient store, NmmSettings settings) {
        this.store = store;
        this.commits = new Recent<>(settings.cache().commits());
        this.revisions = new Recent<>(settings.cache().revisions());
    }

    /** All working data of a commit. The keys are the names of the graphs with the objects. */
    public Map<Node, WorkingData> of(String dataset, UUID commit) {
        return content(dataset, commit).data();
    }

    public TimeSlots slots(String dataset, UUID commit) {
        return content(dataset, commit).slots();
    }

    private Content content(String dataset, UUID commit) {
        var key = new Commit(dataset, commit);
        synchronized (commits) {
            var known = commits.get(key);
            if (known != null) {
                return known;
            }
        }
        var found = new TreeMap<Node, WorkingData>(Comparator.comparing(Node::toString));
        var graphs = store.graphsWith(dataset, commit, Stream.concat(Part.INFOS.stream(), Stream.of(TimeSlots.GRAPH.getURI(), ProfileTypes.GRAPH.getURI())).toList());
        graphs.forEach((name, graph) ->
                Part.of(name).flatMap(part -> WorkingData.of(part, graph)).ifPresent(data -> found.put(data.part().model(), data)));
        var settings = graphs.get(TimeSlots.GRAPH);
        var types = graphs.get(ProfileTypes.GRAPH);
        var content = new Content(found, (settings == null ? TimeSlots.NONE : TimeSlots.of(settings)).with(types == null ? ProfileTypes.NONE : ProfileTypes.of(types)));
        synchronized (commits) {
            commits.put(key, content);
        }
        return content;
    }

    /** The information about one graph at an older commit, or null if the commit does not contain it. */
    public WorkingData of(String dataset, UUID commit, Node graph) {
        var key = new Revision(dataset, commit, graph);
        synchronized (revisions) {
            var known = revisions.get(key);
            if (known != null) {
                return known;
            }
        }
        var part = Part.of(graph).orElseThrow();
        var data = WorkingData.of(part, store.graphOrEmpty(dataset, commit, part.info())).orElse(null);
        if (data != null) {
            synchronized (revisions) {
                revisions.put(key, data);
            }
        }
        return data;
    }
}
