package io.github.arnebdt.cimnemom;

import io.github.arnebdt.cimnemom.exchange.ExchangeLog;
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
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** All datasets of the server. Each dataset has its own directory. */
// [impl->dsn~datasets~2]
@Component
public class Datasets {

    private static final Logger LOG = LoggerFactory.getLogger(Datasets.class);
    /** Paths of the server that are not datasets, and names that Windows uses for devices. */
    private static final Pattern RESERVED = Pattern.compile("datasets|error|(con|prn|aux|nul|com\\d|lpt\\d)([.].*)?",
            Pattern.CASE_INSENSITIVE);

    private final Path directory;
    private final ConcurrentSkipListMap<String, VersionStore> stores = new ConcurrentSkipListMap<>(String.CASE_INSENSITIVE_ORDER);

    private final Map<String, ExchangeLog> exchangeLogs = new ConcurrentHashMap<>();
    private final Set<String> damaged = new ConcurrentSkipListSet<>(String.CASE_INSENSITIVE_ORDER);

    public Datasets(ServerSettings settings) throws IOException {
        directory = Files.createDirectories(settings.dataDirectory());
        List<Path> found;
        try (var files = Files.list(directory)) {
            found = files.filter(Files::isDirectory).filter(d -> VersionStore.isName(d.getFileName().toString())).toList();
        }
        for (var file : found) {
            var name = file.getFileName().toString();
            try {
                stores.put(name, new VersionStore(file, Clock.systemUTC()));
            } catch (IOException | RuntimeException e) {
                // One damaged dataset must not stop the other datasets.
                LOG.error("The server cannot read the dataset {}", name, e);
                damaged.add(name);
            }
        }
    }

    public List<String> names() {
        return List.copyOf(stores.keySet());
    }

    public VersionStore get(String name) {
        var store = stores.get(name);
        if (store == null && damaged.contains(name)) {
            throw new IllegalStateException("The server could not read the dataset " + name + " at its start.");
        }
        if (store == null) {
            throw new VersionException(Code.NOT_FOUND, "There is no dataset " + name);
        }
        return store;
    }

    /** The list of imports and exports of a dataset. */
    public ExchangeLog exchangeLog(String name) {
        get(name);
        // The name in the request can have different upper-case letters than the directory.
        return exchangeLogs.computeIfAbsent(stores.ceilingKey(name), key -> new ExchangeLog(directory.resolve(key)));
    }

    public synchronized void create(String name) {
        if (!VersionStore.isName(name) || RESERVED.matcher(name).matches()) {
            throw new VersionException(Code.INVALID, "This name is not permitted for a dataset: " + name);
        }
        if (stores.containsKey(name) || damaged.contains(name)) {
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
