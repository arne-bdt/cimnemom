package io.github.arnebdt.cimnemom.nmm.cache;

import de.soptim.opencgmes.cimxml.prof.ProfProfile;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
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
// [impl->dsn~profile-analysis~2]
@Component
public class ProfileCache {

    private static final List<String> STARTS = List.of(ProfileCatalog.SHAPES, ProfileDescription.START);

    private record Key(String dataset, SchemaCache.Key schemas, UUID commit, List<Node> graphs) {
    }

    private final StoreClient store;
    private final SchemaCache schemas;
    private final int maximum;
    private final Map<Key, ProfileCatalog> catalogs = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, ProfileCatalog> eldest) {
            return size() > maximum;
        }
    };

    public ProfileCache(StoreClient store, SchemaCache schemas, NmmSettings settings) {
        this.maximum = settings.cache().profiles();
        this.store = store;
        this.schemas = schemas;
    }

    public static boolean hasShapes(RemoteState state) {
        return state.graphNames().stream().anyMatch(name -> name.toString().startsWith(ProfileCatalog.SHAPES));
    }

    /** A value that is equal for all versions with the same schemas, shapes and descriptions. */
    public Object version(RemoteState state) {
        return key(state);
    }

    /** The same information as a text. It stays the same after a restart, and it does not contain the name of the dataset. */
    // [impl->dsn~quality-gates~3]
    public String fingerprint(RemoteState state) {
        var key = key(state);
        return String.join(" ", String.valueOf(key.schemas().commit()), key.schemas().graphs().toString(), String.valueOf(key.commit()), key.graphs().toString());
    }

    private Key key(RemoteState state) {
        var graphs = state.graphNames().stream().filter(name -> STARTS.stream().anyMatch(name.toString()::startsWith))
                .sorted((a, b) -> a.toString().compareTo(b.toString())).toList();
        return new Key(state.dataset(), schemas.key(state), graphs.isEmpty() ? null : store.lastChange(state.dataset(), state.commit(), graphs), graphs);
    }

    public ProfileCatalog of(RemoteState state) {
        var key = key(state);
        synchronized (catalogs) {
            var known = catalogs.get(key);
            if (known != null) {
                return known;
            }
        }
        var descriptions = new TreeMap<String, ProfProfile>();
        var shapes = new TreeMap<String, Graph>();
        store.graphsWith(state.dataset(), state.commit(), STARTS).forEach((name, graph) -> {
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
