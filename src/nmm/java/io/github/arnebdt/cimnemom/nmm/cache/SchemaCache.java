package io.github.arnebdt.cimnemom.nmm.cache;

import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.apache.jena.graph.Node;
import org.springframework.stereotype.Component;

/** Supplies the reader for the schemas of a commit. Many commits have the same schemas, and large schemas need some time. */
// [impl->dsn~schemas~2]
@Component
public class SchemaCache {

    /** The newest commit that changed one of the schemas identifies their content. */
    public record Key(UUID commit, List<Node> graphs) {
    }

    private final StoreClient store;
    private final int maximum;
    private final CimXml empty = new CimXml(Schemas.EMPTY);
    /** The readers, also those that a request makes at this time. The other requests for the same schemas wait for it. */
    private final Map<Key, CompletableFuture<CimXml>> readers = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, CompletableFuture<CimXml>> eldest) {
            return size() > maximum;
        }
    };

    public SchemaCache(StoreClient store, NmmSettings settings) {
        this.maximum = settings.cache().schemas();
        this.store = store;
    }

    /** Two commits with the same key have the same schemas. */
    public Key key(RemoteState state) {
        var graphs = Schemas.graphs(state);
        return new Key(graphs.isEmpty() ? null : store.lastChange(state.dataset(), state.commit(), graphs), graphs);
    }

    public CimXml of(RemoteState state) {
        var key = key(state);
        if (key.commit() == null) {
            return empty;
        }
        while (true) {
            var own = new CompletableFuture<CimXml>();
            CompletableFuture<CimXml> known;
            synchronized (readers) {
                known = readers.get(key);
                if (known == null) {
                    readers.put(key, own);
                }
            }
            if (known == null) {
                return read(key, state, own);
            }
            try {
                return known.join();
            } catch (CompletionException e) {
                // The other request had an error, and the entry disappeared. This request tries it itself.
            }
        }
    }

    /** Read the schemas without the lock. A slow answer of the store must not stop the requests for other schemas. */
    private CimXml read(Key key, RemoteState state, CompletableFuture<CimXml> end) {
        try {
            var reader = new CimXml(Schemas.of(state));
            end.complete(reader);
            return reader;
        } catch (RuntimeException | Error e) {
            synchronized (readers) {
                readers.remove(key, end);
            }
            end.completeExceptionally(e);
            throw e;
        }
    }
}
