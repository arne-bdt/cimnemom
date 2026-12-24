package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ConcurrentSkipListMap;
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

    private static final Duration TIME_BEFORE_NEXT_TRY = Duration.ofSeconds(30);

    private final EventLogs logs;
    private final Clock clock;
    private final Duration unloadAfter;
    private final ConcurrentSkipListMap<String, VersionStore> stores = new ConcurrentSkipListMap<>(String.CASE_INSENSITIVE_ORDER);
    /** The damaged datasets, with the time of the next try. */
    private final ConcurrentSkipListMap<String, Instant> damaged = new ConcurrentSkipListMap<>(String.CASE_INSENSITIVE_ORDER);

    public Datasets(EventLogs logs, Clock clock, Duration unloadAfter) {
        this.logs = logs;
        this.clock = clock;
        this.unloadAfter = unloadAfter;
        logs.names().keySet().forEach(this::open);
    }

    private synchronized void open(String name) {
        if (stores.containsKey(name)) {
            return;
        }
        try {
            stores.put(name, new VersionStore(logs.open(name), clock));
            damaged.remove(name);
        } catch (RuntimeException e) {
            // One damaged dataset must not stop the other datasets.
            LOG.error("The server cannot read the dataset {}. It tries again later.", name, e);
            damaged.put(name, clock.instant().plus(TIME_BEFORE_NEXT_TRY));
        }
    }

    /** Get the changes and the new datasets of other servers. */
    // [impl->dsn~more-servers~1]
    @Scheduled(fixedDelayString = "${store.refresh-interval:1s}")
    public void refresh() {
        logs.names().forEach((name, lastEvent) -> {
            try {
                var store = stores.get(name);
                if (store != null && store.lastEvent() < lastEvent) {
                    store.refreshIfFree();
                } else if (store == null && !clock.instant().isBefore(damaged.getOrDefault(name, Instant.MIN))) {
                    open(name);
                }
            } catch (RuntimeException e) {
                LOG.error("The server cannot get the changes of the dataset {}", name, e);
            }
        });
        // The database operates, because the names came from it. Thus it can supply the data again.
        stores.values().forEach(store -> store.unloadIfUnused(unloadAfter));
    }

    public List<String> names() {
        return List.copyOf(stores.keySet());
    }

    public VersionStore get(String name) {
        var store = stores.get(name);
        if (store == null && !damaged.containsKey(name) && VersionStore.isName(name) && contains(name)) {
            // A different server made this dataset a moment ago.
            open(name);
            store = stores.get(name);
        }
        if (store == null && damaged.containsKey(name)) {
            throw new IllegalStateException("The server could not read the dataset " + name + " and tries again later.");
        }
        if (store == null) {
            throw new VersionException(Code.NOT_FOUND, "There is no dataset " + name);
        }
        return store;
    }

    private boolean contains(String name) {
        return logs.names().keySet().stream().anyMatch(name::equalsIgnoreCase);
    }

    public synchronized void create(String name) {
        if (!VersionStore.isName(name) || RESERVED.matcher(name).matches()) {
            throw new VersionException(Code.INVALID, "This name is not permitted for a dataset: " + name);
        }
        if (stores.containsKey(name) || damaged.containsKey(name)) {
            throw new VersionException(Code.EXISTS, "The dataset " + name + " exists.");
        }
        stores.put(name, new VersionStore(logs.create(name), clock));
    }
}
