package io.github.arnebdt.cimnemom.nmm;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.apache.jena.graph.Node;
import org.springframework.stereotype.Component;

/** Supplies the {@link WorkingData information} about the working data of a commit. A commit never changes. */
// [impl->dsn~working-data~1]
@Component
class WorkingDataCache {

    private static final int MAX_COMMITS = 16;
    private static final int MAX_REVISIONS = 10_000;

    private record Commit(String dataset, UUID id) {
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
    private final Map<Commit, Map<Node, WorkingData>> commits = new Recent<>(MAX_COMMITS);
    private final Map<Revision, WorkingData> revisions = new Recent<>(MAX_REVISIONS);

    WorkingDataCache(StoreClient store) {
        this.store = store;
    }

    /** All working data of a commit. The keys are the names of the graphs with the objects. */
    Map<Node, WorkingData> of(String dataset, UUID commit) {
        var key = new Commit(dataset, commit);
        synchronized (commits) {
            var known = commits.get(key);
            if (known != null) {
                return known;
            }
        }
        var found = new TreeMap<Node, WorkingData>(Comparator.comparing(Node::toString));
        store.graphsWith(dataset, commit, Part.INFOS).forEach((name, graph) ->
                Part.of(name).flatMap(part -> WorkingData.of(part, graph)).ifPresent(data -> found.put(data.part().model(), data)));
        synchronized (commits) {
            commits.put(key, found);
        }
        return found;
    }

    /** The information about one graph at an older commit, or null if the commit does not contain it. */
    WorkingData of(String dataset, UUID commit, Node graph) {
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
