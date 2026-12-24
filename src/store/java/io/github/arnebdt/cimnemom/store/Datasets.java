package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/** All datasets of the server. Each dataset has its own event log. */
// [impl->dsn~datasets~3]
public class Datasets {

    private static final Logger LOG = LoggerFactory.getLogger(Datasets.class);
    /** Paths of the services that are not datasets. */
    private static final Pattern RESERVED = Pattern.compile("datasets|error|actuator", Pattern.CASE_INSENSITIVE);

    private final EventLogs logs;
    private final Clock clock;
    private final ConcurrentSkipListMap<String, VersionStore> stores = new ConcurrentSkipListMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Set<String> damaged = new ConcurrentSkipListSet<>(String.CASE_INSENSITIVE_ORDER);

    public Datasets(EventLogs logs, Clock clock) {
        this.logs = logs;
        this.clock = clock;
        logs.names().keySet().forEach(this::open);
    }

    private void open(String name) {
        try {
            stores.put(name, new VersionStore(logs.open(name), clock));
        } catch (RuntimeException e) {
            // One damaged dataset must not stop the other datasets.
            LOG.error("The server cannot read the dataset {}", name, e);
            damaged.add(name);
        }
    }

    /** Get the changes and the new datasets of other servers. */
    // [impl->dsn~more-servers~1]
    @Scheduled(fixedDelayString = "${store.refresh-interval:1s}")
    public void refresh() {
        logs.names().forEach((name, lastEvent) -> {
            var store = stores.get(name);
            if (store == null && !damaged.contains(name)) {
                synchronized (this) {
                    if (!stores.containsKey(name)) {
                        open(name);
                    }
                }
            } else if (store != null && store.lastEvent() < lastEvent) {
                store.refresh();
            }
        });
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

    public synchronized void create(String name) {
        if (!VersionStore.isName(name) || RESERVED.matcher(name).matches()) {
            throw new VersionException(Code.INVALID, "This name is not permitted for a dataset: " + name);
        }
        if (stores.containsKey(name) || damaged.contains(name)) {
            throw new VersionException(Code.EXISTS, "The dataset " + name + " exists.");
        }
        stores.put(name, new VersionStore(logs.create(name), clock));
    }
}
