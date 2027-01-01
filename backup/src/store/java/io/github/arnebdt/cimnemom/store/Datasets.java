package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.data.GraphCopies;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.store.log.EventLog;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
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
// [impl->dsn~datasets~5]
public class Datasets {

    private static final Logger LOG = LoggerFactory.getLogger(Datasets.class);
    /** Paths of the services that are not datasets. */
    private static final Pattern RESERVED = Pattern.compile("datasets|error|actuator", Pattern.CASE_INSENSITIVE);

    private static final Duration TIME_BEFORE_NEXT_TRY = Duration.ofSeconds(30);

    /** The list of the commits of a dataset without a loaded branch can leave the memory after this time. */
    private static final Duration TIME_BEFORE_CLOSE = Duration.ofMinutes(10);

    private static final int MAX_ATTEMPTS = 3;
    /** A client must not use the name of an operation later. Thus this time only limits the size of the table. */
    private static final Duration OPERATIONS = Duration.ofDays(365);
    /** The longest time to wait for other changes of the dataset. */
    private static final Duration PATIENCE = Duration.ofMinutes(1);
    private static final Duration TIME_BEFORE_NEXT_SAVE = Duration.ofSeconds(1);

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
    private final SaveLimit limit;
    private final ConcurrentSkipListMap<String, Open> stores = new ConcurrentSkipListMap<>(String.CASE_INSENSITIVE_ORDER);
    /** Only the locks that a thread uses. */
    private final ConcurrentHashMap<String, Lock> locks = new ConcurrentHashMap<>();
    /** The damaged datasets, with the time of the next try. */
    private final ConcurrentSkipListMap<String, Instant> damaged = new ConcurrentSkipListMap<>(String.CASE_INSENSITIVE_ORDER);

    public Datasets(EventLogs logs, Clock clock, StoreSettings settings) {
        this.logs = logs;
        this.clock = clock;
        this.settings = settings;
        this.limit = new SaveLimit(settings.unsavedLimit().toBytes());
    }

    /** The lock of one dataset, and the number of the threads that use it or wait for it. */
    private static final class Lock extends ReentrantLock {
        private int threads;
    }

    /** Opening a dataset reads its complete history. Thus each dataset has its own lock, and the others do not wait. */
    private <T> T alone(String name, Supplier<T> action) {
        var key = name.toLowerCase(Locale.ROOT);
        var lock = locks.compute(key, (same, known) -> {
            var used = known == null ? new Lock() : known;
            used.threads++;
            return used;
        });
        lock.lock();
        try {
            return action.get();
        } finally {
            lock.unlock();
            locks.compute(key, (same, used) -> --used.threads == 0 ? null : used);
        }
    }

    private Open open(String name) {
        return alone(name, () -> openAlone(name));
    }

    private Open openAlone(String name) {
        var known = stores.get(name);
        if (known != null) {
            return known;
        }
        if (clock.instant().isBefore(damaged.getOrDefault(name, Instant.MIN))) {
            throw new IllegalStateException("The server could not read the dataset " + name + " and tries again later.");
        }
        var log = Selector.isName(name) ? logs.open(name) : null;
        if (log == null) {
            throw new VersionException(Code.NOT_FOUND, "There is no dataset " + name);
        }
        return open(name, log);
    }

    private Open open(String name, EventLog log) {
        try {
            var open = new Open(new VersionStore(log, clock, settings.vocabulary(), PATIENCE, limit, TIME_BEFORE_NEXT_SAVE,
                    new VersionStore.TemporaryLimits(settings.temporaryData().minStatements(), settings.temporaryData().branchLimit().toBytes())));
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
    // [impl->dsn~loaded-branches~2]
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
                    open.store.close();
                }
                return;
            }
            if (open.store.lastEvent() < number) {
                open.store.refreshIfFree();
            }
            open.store.load(find(loaded, name));
            open.store.discardUnused(settings.temporaryBranchTimeout());
            if (open.store.loaded().isEmpty() && !open.store.hasTemporaryBranches() && open.store.saves().size() == 0 && System.nanoTime() - open.lastUse >= TIME_BEFORE_CLOSE.toNanos()) {
                stores.remove(name, open);
            }
        }));
    }

    /** Tell the other servers that this one operates. */
    // [impl->dsn~unsaved-contents~2]
    void giveSign() {
        logs.giveSign(() -> stores.values().forEach(open -> open.store.discardLost()));
    }

    // [impl->dsn~unsaved-contents~2]
    void cleanUnsaved() {
        logs.cleanUnsaved();
    }

    /** The bytes of the temporary data in the database. */
    // [impl->dsn~temporary-limits~1]
    double temporarySize() {
        return logs.unsavedSize();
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

    // [impl->dsn~snapshots~4]
    @Scheduled(fixedDelay = 1, initialDelay = 1, timeUnit = TimeUnit.HOURS)
    public void deleteOldSnapshots() {
        int number = logs.deleteSnapshots(clock.instant().minus(settings.snapshotRetention()));
        LOG.info("The server deleted {} old snapshots.", number);
        logs.deleteOperations(clock.instant().minus(OPERATIONS));
        DatasetState.clean();
    }

    /** A search did not find a graph in the database. The next request calculates it from the changes. */
    // [impl->dsn~graph-files~3]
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

    /** @param operation the operation of the client. If it made this dataset before, nothing changes. */
    // [impl->dsn~named-operations~1]
    public void create(String name, Operation operation) {
        checkName(name);
        alone(name, () -> logs.create(name, operation).map(log -> open(name, log)));
    }

    private static void checkName(String name) {
        if (!Selector.isName(name) || RESERVED.matcher(name).matches()) {
            throw new VersionException(Code.INVALID, "This name is not permitted for a dataset: " + name);
        }
    }

    /**
     * Open an operation for an attempt. This does not use the dataset: a large import can have its lock, or it does not exist.
     *
     * @return the commit of the operation, or empty
     */
    // [impl->dsn~named-operations~1]
    public Optional<UUID> openOperation(String dataset, Operation operation) {
        return logs.openOperation(dataset, operation);
    }

    /** Test if an operation made the present dataset. */
    // [impl->dsn~named-operations~1]
    public boolean isMadeBy(String dataset, String operation) {
        return logs.isMadeBy(dataset, operation);
    }

    public void create(String name) {
        checkName(name);
        alone(name, () -> {
            var log = logs.create(name);
            if (log == null) {
                throw new VersionException(Code.EXISTS, "The dataset " + name + " exists.");
            }
            return open(name, log);
        });
    }

    /**
     * Copy complete graphs of other datasets into a different dataset, and make other changes in the same commit.
     *
     * @param id the identifier of the new commit, or null if the store selects it
     */
    // [impl->dsn~graph-copies~2]
    public Commit copy(String target, String branch, UUID expected, UUID id, Commit.Info info, GraphCopies request) {
        return copy(target, branch, expected, id, info, null, request);
    }

    /** @param operation the operation of the client, or null */
    public Commit copy(String target, String branch, UUID expected, UUID id, Commit.Info info, Operation operation, GraphCopies request) {
        for (int attempt = 1; ; attempt++) {
            var copies = new HashMap<Node, VersionStore.Copy>();
            for (var item : request.sources()) {
                var source = get(item.dataset());
                item.graphs().entrySet().stream().collect(Collectors.groupingBy(Map.Entry::getValue, Collectors.mapping(Map.Entry::getKey, Collectors.toList())))
                        .forEach((commit, names) -> copies.putAll(source.copies(commit, names)));
            }
            try {
                return get(target).commitCopies(branch, expected, id, info, operation, copies, request.changes());
            } catch (EventLog.MissingCopyException e) {
                if (attempt == MAX_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    /** Delete a dataset with all its versions. Nobody can read them again. */
    // [impl->dsn~delete-data~3]
    public void delete(String name) {
        alone(name, () -> {
            if (!logs.delete(name)) {
                throw new VersionException(Code.NOT_FOUND, "There is no dataset " + name);
            }
            damaged.remove(name);
            var open = stores.remove(name);
            if (open != null) {
                // Not before the deletion. If the deletion fails, the imports must stay.
                open.store.close();
            }
            return open;
        });
    }

    /** The number of the commits that the database does not contain. */
    // [impl->dsn~background-saving~2]
    int unsaved() {
        return stores.values().stream().mapToInt(open -> open.store.saves().size()).sum();
    }

    /** The age of the oldest one of these commits in seconds, or zero. */
    // [impl->dsn~background-saving~2]
    double unsavedAge() {
        return stores.values().stream().map(open -> open.store.saves().age()).max(Duration::compareTo).orElse(Duration.ZERO).toMillis() / 1000.0;
    }

    /** Save all commits before the process ends. */
    // [impl->dsn~background-saving~2]
    void stop() {
        var end = Instant.now().plus(settings.stopTimeout());
        // One dataset with a problem must not use the time of the others.
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            stores.forEach((name, open) -> threads.execute(() -> stop(name, open.store.saves(), end)));
        }
    }

    private static void stop(String name, SaveQueue saves, Instant end) {
        int number = saves.size();
        if (number > 0) {
            LOG.info("The server saves {} commits of the dataset {} before it stops.", number, name);
        }
        var lost = saves.stop(end);
        if (!lost.isEmpty()) {
            LOG.error("The server stops, and the database does not contain these commits of the dataset {}: {}", name, lost);
        }
    }
}
