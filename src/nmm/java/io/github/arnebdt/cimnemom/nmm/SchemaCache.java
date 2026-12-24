package io.github.arnebdt.cimnemom.nmm;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.jena.graph.Node;
import org.springframework.stereotype.Component;

/** Supplies the reader for the schemas of a commit. Many commits have the same schemas, and large schemas need some time. */
// [impl->dsn~schemas~1]
@Component
class SchemaCache {

    private static final int MAX_SIZE = 16;

    /** The newest commit that changed one of the schemas identifies their content. */
    record Key(UUID commit, List<Node> graphs) {
    }

    private final StoreClient store;
    private final CimXml empty = new CimXml(Schemas.EMPTY);
    private final Map<Key, CimXml> readers = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, CimXml> eldest) {
            return size() > MAX_SIZE;
        }
    };

    SchemaCache(StoreClient store) {
        this.store = store;
    }

    /** Two commits with the same key have the same schemas. */
    Key key(RemoteState state) {
        var graphs = Schemas.graphs(state);
        return new Key(graphs.isEmpty() ? null : store.lastChange(state.dataset(), state.commit(), graphs), graphs);
    }

    synchronized CimXml of(RemoteState state) {
        var key = key(state);
        if (key.commit() == null) {
            return empty;
        }
        var reader = readers.get(key);
        if (reader == null) {
            reader = new CimXml(Schemas.of(state));
            readers.put(key, reader);
        }
        return reader;
    }
}
