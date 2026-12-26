package io.github.arnebdt.cimnemom.nmm.cache;

import de.soptim.opencgmes.cimxml.prof.ProfProfile;
import io.github.arnebdt.cimnemom.nmm.model.ProfileCatalog;
import io.github.arnebdt.cimnemom.nmm.model.ProfileDescription;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.springframework.stereotype.Component;

/** Supplies the profiles and the shapes of a commit. Many commits have the same ones, and the analysis needs approximately one second. */
// [impl->dsn~profile-analysis~1]
@Component
public class ProfileCache {

    private static final int MAX_SIZE = 8;

    private record Key(String dataset, SchemaCache.Key schemas, UUID commit, List<Node> graphs) {
    }

    private final StoreClient store;
    private final SchemaCache schemas;
    private final Map<Key, ProfileCatalog> catalogs = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, ProfileCatalog> eldest) {
            return size() > MAX_SIZE;
        }
    };

    public ProfileCache(StoreClient store, SchemaCache schemas) {
        this.store = store;
        this.schemas = schemas;
    }

    public static boolean hasShapes(RemoteState state) {
        return state.graphNames().stream().anyMatch(name -> name.toString().startsWith(ProfileCatalog.SHAPES));
    }

    public ProfileCatalog of(RemoteState state) {
        var starts = List.of(ProfileCatalog.SHAPES, ProfileDescription.START);
        var graphs = state.graphNames().stream().filter(name -> starts.stream().anyMatch(name.toString()::startsWith))
                .sorted((a, b) -> a.toString().compareTo(b.toString())).toList();
        var key = new Key(state.dataset(), schemas.key(state), graphs.isEmpty() ? null : store.lastChange(state.dataset(), state.commit(), graphs), graphs);
        synchronized (catalogs) {
            var known = catalogs.get(key);
            if (known != null) {
                return known;
            }
        }
        var descriptions = new TreeMap<String, ProfProfile>();
        var shapes = new TreeMap<String, Graph>();
        store.graphsWith(state.dataset(), state.commit(), starts).forEach((name, graph) -> {
            if (name.toString().startsWith(ProfileCatalog.SHAPES)) {
                shapes.put(name.toString(), graph);
            } else {
                ProfileDescription.read(graph).forEach(item -> descriptions.put(item.token(), item));
            }
        });
        var catalog = new ProfileCatalog(schemas.of(state).schemas(), descriptions.values(), shapes);
        synchronized (catalogs) {
            catalogs.put(key, catalog);
        }
        return catalog;
    }
}
