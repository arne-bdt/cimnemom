package io.github.arnebdt.cimnemom;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionStore;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListMap;
import org.springframework.stereotype.Component;

/** All datasets of the server. Each dataset has its own directory. */
// [impl->dsn~datasets~1]
@Component
public class Datasets {

    /** Paths of the server that are not datasets. */
    private static final Set<String> RESERVED = Set.of("datasets", "error");

    private final Path directory;
    private final ConcurrentSkipListMap<String, VersionStore> stores = new ConcurrentSkipListMap<>(String.CASE_INSENSITIVE_ORDER);

    public Datasets(ServerSettings settings) throws IOException {
        directory = Files.createDirectories(settings.dataDirectory());
        List<Path> found;
        try (var files = Files.list(directory)) {
            found = files.filter(Files::isDirectory).filter(d -> VersionStore.isName(d.getFileName().toString())).toList();
        }
        for (var file : found) {
            stores.put(file.getFileName().toString(), new VersionStore(file, Clock.systemUTC()));
        }
    }

    public List<String> names() {
        return List.copyOf(stores.keySet());
    }

    public VersionStore get(String name) {
        var store = stores.get(name);
        if (store == null) {
            throw new VersionException(Code.NOT_FOUND, "There is no dataset " + name);
        }
        return store;
    }

    public synchronized void create(String name) {
        if (!VersionStore.isName(name) || RESERVED.contains(name.toLowerCase())) {
            throw new VersionException(Code.INVALID, "This name is not permitted for a dataset: " + name);
        }
        if (stores.containsKey(name)) {
            throw new VersionException(Code.EXISTS, "The dataset " + name + " exists.");
        }
        try {
            stores.put(name, new VersionStore(directory.resolve(name), Clock.systemUTC()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @PreDestroy
    void close() throws IOException {
        for (var store : stores.values()) {
            store.close();
        }
    }
}
