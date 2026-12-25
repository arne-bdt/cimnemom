package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.data.GraphCopies;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.store.log.EventLog;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.jena.graph.Node;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * All datasets of the server. Each dataset has its own event log. The server opens a dataset at the first request, or
 * if it has a branch that must be in memory. Thus the number of the stored datasets has no effect on the memory.
 */
// [impl->dsn~datasets~4]
public class Datasets {

    private static final Logger LOG = LoggerFactory.getLogger(Datasets.class);
    /** Paths of the services that are not datasets. */
    private static final Pattern RESERVED = Pattern.compile("datasets|error|actuator", Pattern.CASE_INSENSITIVE);

    private static final Duration TIME_BEFORE_NEXT_TRY = Duration.ofSeconds(30);

    /** The list of the commits of a dataset without a loaded branch can leave the memory after this time. */
    private static final Duration TIME_BEFORE_CLOSE = Duration.ofMinutes(10);

    private static final int MAX_ATTEMPTS = 3;

    private static final class Open {
        private final VersionStore store;
        private volatile long lastUse = System.nanoTime();

        private Open(VersionStore store) {
            this.store = store;
        }
    }

    private final EventLogs logs;
    private final Clock clock;
    private final StoreSettings settings;
    private final ConcurrentSkipListMap<String, Open> stores = new ConcurrentSkipListMap<>(String.CASE_INSENSITIVE_ORDER);
    /** The damaged datasets, with the time of the next try. */
    private final ConcurrentSkipListMap<String, Instant> damaged = new ConcurrentSkipListMap<>(String.CASE_INSENSITIVE_ORDER);

    public Datasets(EventLogs logs, Clock clock, StoreSettings settings) {
        this.logs = logs;
        this.clock = clock;
        this.settings = settings;
    }

    private synchronized Open open(String name) {
        var known = stores.get(name);
        if (known != null) {
            return known;
        }
        if (clock.instant().isBefore(damaged.getOrDefault(name, Instant.MIN))) {
            throw new IllegalStateException("The server could not read the dataset " + name + " and tries again later.");
        }
        var log = VersionStore.isName(name) ? logs.open(name) : null;
        if (log == null) {
            throw new VersionException(Code.NOT_FOUND, "There is no dataset " + name);
        }
        return open(name, log);
    }

    private Open open(String name, EventLog log) {
        try {
            var open = new Open(new VersionStore(log, clock, settings.vocabulary()));
            stores.put(name, open);
            damaged.remove(name);
            return open;
        } catch (DatabaseException e) {
            throw e;
        } catch (RuntimeException e) {
            damaged.put(name, clock.instant().plus(TIME_BEFORE_NEXT_TRY));
            throw new IllegalStateException("The server could not read the dataset " + name + " and tries again later.", e);
        }
    }

    /** Get the changes of other servers, and load the branches that a user wants in memory. This also occurs after the start. */
    // [impl->dsn~more-servers~2]
    // [impl->dsn~loaded-branches~1]
    @Scheduled(fixedDelayString = "${store.refresh-interval:1s}")
    public void refresh() {
        var loaded = logs.loaded();
        loaded.keySet().forEach(name -> repeatLater(name, () -> {
            if (!stores.containsKey(name) && !clock.instant().isBefore(damaged.getOrDefault(name, Instant.MIN))) {
                open(name);
            }
        }));
        var newest = logs.newest(stores.values().stream().map(open -> open.store.log()).toList());
        stores.forEach((name, open) -> repeatLater(name, () -> {
            var number = newest.get(open.store.log());
            if (number == null) {
                // A different server deleted the dataset, or this server opened it a moment ago.
                if (logs.newest(List.of(open.store.log())).isEmpty()) {
                    stores.remove(name, open);
                }
                return;
            }
            if (open.store.lastEvent() < number) {
                open.store.refreshIfFree();
            }
            open.store.load(find(loaded, name));
            open.store.discardUnused(settings.temporaryBranchTimeout());
            if (open.store.loaded().isEmpty() && !open.store.hasTemporaryBranches() && System.nanoTime() - open.lastUse >= TIME_BEFORE_CLOSE.toNanos()) {
                stores.remove(name, open);
            }
        }));
    }

    private static Set<String> find(Map<String, Set<String>> loaded, String name) {
        return loaded.entrySet().stream().filter(entry -> entry.getKey().equalsIgnoreCase(name)).map(Map.Entry::getValue).findFirst().orElse(Set.of());
    }

    /** One damaged dataset must not stop the other datasets. The next refresh tries it again. */
    private static void repeatLater(String name, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            LOG.error("The server cannot get the changes of the dataset {}", name, e);
        }
    }

    // [impl->dsn~snapshots~3]
    @Scheduled(fixedDelay = 1, initialDelay = 1, timeUnit = TimeUnit.HOURS)
    public void deleteOldSnapshots() {
        int number = logs.deleteSnapshots(clock.instant().minus(settings.snapshotRetention()));
        LOG.info("The server deleted {} old snapshots.", number);
        DatasetState.clean();
    }

    /** A search did not find a graph in the database. The next request calculates it from the changes. */
    // [impl->dsn~graph-files~1]
    public void forgetMissing() {
        stores.values().forEach(open -> open.store.forgetMissing());
    }

    public List<String> names() {
        return logs.names();
    }

    public VersionStore get(String name) {
        var open = stores.get(name);
        if (open == null) {
            open = open(name);
        }
        open.lastUse = System.nanoTime();
        return open.store;
    }

    public synchronized void create(String name) {
        if (!VersionStore.isName(name) || RESERVED.matcher(name).matches()) {
            throw new VersionException(Code.INVALID, "This name is not permitted for a dataset: " + name);
        }
        var log = logs.create(name);
        if (log == null) {
            throw new VersionException(Code.EXISTS, "The dataset " + name + " exists.");
        }
        open(name, log);
    }

    /**
     * Copy complete graphs of a dataset into a different dataset, and make other changes in the same commit.
     *
     * @param id the identifier of the new commit, or null if the store selects it
     */
    // [impl->dsn~graph-copies~1]
    public Commit copy(String target, String branch, UUID expected, UUID id, Commit.Info info, GraphCopies request) {
        for (int attempt = 1; ; attempt++) {
            var source = get(request.source());
            var copies = new HashMap<Node, VersionStore.Copy>();
            request.graphs().entrySet().stream().collect(Collectors.groupingBy(Map.Entry::getValue, Collectors.mapping(Map.Entry::getKey, Collectors.toList())))
                    .forEach((commit, names) -> copies.putAll(source.copies(commit, names)));
            try {
                return get(target).commitCopies(branch, expected, id, info, copies, request.changes());
            } catch (EventLog.MissingCopyException e) {
                if (attempt == MAX_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    /** Delete a dataset with all its versions. Nobody can read them again. */
    // [impl->dsn~delete-data~1]
    public synchronized void delete(String name) {
        if (!logs.delete(name)) {
            throw new VersionException(Code.NOT_FOUND, "There is no dataset " + name);
        }
        stores.remove(name);
        damaged.remove(name);
    }
}
