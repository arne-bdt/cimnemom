package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.store.log.Event;
import io.github.arnebdt.cimnemom.store.log.EventLog;
import io.github.arnebdt.cimnemom.store.log.EventLog.OutdatedException;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException.Conflict;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.core.Quad;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * All versions of one dataset. Each change makes a commit. Commits never change.
 *
 * <p>Many threads can read at the same time, also during a change. Only one thread at a time can make a change.
 * Other servers can use the same event log. This store gets their changes before it makes its own change.
 */
public final class VersionStore {

    private static final Logger LOG = LoggerFactory.getLogger(VersionStore.class);
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,254}");
    private static final int OLD_STATES_IN_MEMORY = 16;
    private static final int MAX_ATTEMPTS = 20;
    /** The database has an index of the graph names. */
    private static final int MAX_GRAPH_NAME = 600;
    private static final int COMMITS_IN_ONE_READ = 50;
    private static final int COMMITS_FOR_SNAPSHOT = 500;
    private static final long CHANGES_FOR_SNAPSHOT = 50_000;

    private final EventLog log;
    private final Clock clock;
    private final Map<UUID, Commit> commits = new ConcurrentHashMap<>();
    private volatile SortedMap<String, UUID> branches = new TreeMap<>();
    private volatile SortedMap<String, UUID> tags = new TreeMap<>();
    /** For each branch, the commit that it pointed to after each event. */
    private final Map<String, ConcurrentSkipListMap<Instant, UUID>> moves = new ConcurrentHashMap<>();
    private Instant lastTime = Instant.EPOCH;
    /** The number of the newest event that this store knows. */
    private volatile long lastEvent;
    /** Only the owner can publish events. */
    private final ReentrantLock lock = new ReentrantLock();
    private final Set<UUID> snapshots = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean writesSnapshot = new AtomicBoolean();
    /** Only one thread at a time calculates a state. The other threads then find it in memory. */
    private final ReentrantLock loading = new ReentrantLock();
    /** The time of the last use of a state, from {@link System#nanoTime}. */
    private volatile long lastUse = System.nanoTime();
    private final Map<UUID, DatasetState> headStates = new ConcurrentHashMap<>();
    private final Map<UUID, DatasetState> oldStates = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, DatasetState> eldest) {
            return size() > OLD_STATES_IN_MEMORY;
        }
    };

    public VersionStore(EventLog log, Clock clock) {
        this.clock = clock;
        this.log = log;
        snapshots.addAll(log.snapshots());
        write(() -> {
            if (commits.isEmpty()) {
                var first = newCommit(null, List.of(), new Commit.Info("cimnemom", "Create the dataset"), new Changes());
                store(Event.Type.BRANCH, Selector.MAIN, first, new Changes(), DatasetState.EMPTY);
            }
            return null;
        });
    }

    /** Get the events that other servers wrote. */
    // [impl->dsn~more-servers~1]
    public void refresh() {
        lock.lock();
        try {
            for (var event : log.read(lastEvent)) {
                publish(event);
                lastEvent++;
            }
        } finally {
            lock.unlock();
        }
    }

    /** Get new events, but do not wait for a change of this server. The change does the same at its start. */
    public void refreshIfFree() {
        if (lock.tryLock()) {
            try {
                refresh();
            } finally {
                lock.unlock();
            }
        }
    }

    public long lastEvent() {
        return lastEvent;
    }

    /** Do a change on the newest events. If a different server is faster, do it again. */
    // [impl->dsn~more-servers~1]
    private <T> T write(Supplier<T> change) {
        lock.lock();
        try {
            return writeAlone(change);
        } finally {
            lock.unlock();
        }
    }

    private <T> T writeAlone(Supplier<T> change) {
        for (int attempt = 1; ; attempt++) {
            refresh();
            try {
                return change.get();
            } catch (OutdatedException e) {
                if (attempt == MAX_ATTEMPTS) {
                    throw e;
                }
                // Different times let one of the servers win.
                LockSupport.parkNanos(ThreadLocalRandom.current().nextLong(attempt * 2_000_000L));
            }
        }
    }

    private void append(Event event, Changes changes) {
        log.append(lastEvent + 1, event, changes);
        lastEvent++;
        publish(event);
    }

    public static boolean isName(String name) {
        return NAME.matcher(name).matches() && !name.endsWith(".");
    }

    private static void checkName(String name) {
        if (name == null || !isName(name)) {
            throw new VersionException(Code.INVALID,
                    "A name must start with a letter or a digit, and contain only letters, digits, '.', '_' and '-': " + name);
        }
    }

    // Read

    public SortedMap<String, UUID> branches() {
        return branches;
    }

    public SortedMap<String, UUID> tags() {
        return tags;
    }

    public Commit commit(UUID id) {
        var commit = commits.get(id);
        if (commit == null && !lock.isHeldByCurrentThread()) {
            // Possibly a different server made this commit a moment ago.
            refresh();
            commit = commits.get(id);
        }
        if (commit == null) {
            throw new VersionException(Code.NOT_FOUND, "There is no commit " + id);
        }
        return commit;
    }

    /** Find the commit that the selector points to. */
    // [impl->dsn~version-selection~2]
    public Commit resolve(Selector selector) {
        if (selector.branch() != null && !branches.containsKey(selector.branch())
                || selector.tag() != null && !tags.containsKey(selector.tag())) {
            refresh();
        }
        if (selector.commit() != null) {
            return commit(selector.commit());
        }
        if (selector.tag() != null) {
            return commit(target(tags, "tag", selector.tag()));
        }
        var head = commit(target(branches, "branch", selector.branch()));
        if (selector.asOf() == null) {
            return head;
        }
        var history = moves.get(selector.branch());
        if (history == null) {
            throw new VersionException(Code.NOT_FOUND, "There is no branch " + selector.branch());
        }
        var move = history.floorEntry(selector.asOf());
        if (move != null) {
            return commit(move.getValue());
        }
        // The branch did not exist at this time. Use the commits from before its start.
        var start = commit(history.firstEntry().getValue());
        return firstParents(start, commit -> !commit.time().isAfter(selector.asOf()), 1).stream().findFirst()
                .orElseThrow(() -> new VersionException(Code.NOT_FOUND, "The branch has no commit at " + selector.asOf()));
    }

    private static UUID target(Map<String, UUID> names, String kind, String name) {
        var id = names.get(name);
        if (id == null) {
            throw new VersionException(Code.NOT_FOUND, "There is no " + kind + " " + name);
        }
        return id;
    }

    /** The commits of a branch from new to old. After a merge, the list follows the branch and not the merged branch. */
    public List<Commit> history(Selector selector, Predicate<Commit> filter, int limit) {
        return firstParents(resolve(selector), filter, limit);
    }

    private List<Commit> firstParents(Commit start, Predicate<Commit> filter, int limit) {
        var result = new ArrayList<Commit>();
        for (var commit = start; commit != null && result.size() < limit; commit = firstParent(commit)) {
            if (filter.test(commit)) {
                result.add(commit);
            }
        }
        return result;
    }

    private Commit firstParent(Commit commit) {
        return commit.parents().isEmpty() ? null : commits.get(commit.parents().getFirst());
    }

    public DatasetState state(Selector selector) {
        return state(resolve(selector).id());
    }

    /** Get the state of a commit. An old state that is not in memory comes from the patches. */
    // [impl->dsn~old-states~2]
    public DatasetState state(UUID id) {
        var commit = commit(id);
        lastUse = System.nanoTime();
        var state = cached(id);
        if (state == null) {
            loading.lock();
            try {
                state = cached(id);
                if (state == null) {
                    state = load(commit);
                }
            } finally {
                loading.unlock();
                lastUse = System.nanoTime();
            }
        }
        return state;
    }

    /** Release the states in memory if nobody used them for this time. The database contains all data. */
    // [impl->dsn~unload~1]
    public void unloadIfUnused(Duration limit) {
        if (System.nanoTime() - lastUse >= limit.toNanos()) {
            headStates.clear();
            synchronized (oldStates) {
                oldStates.clear();
            }
        }
    }

    public boolean isLoaded() {
        synchronized (oldStates) {
            return !headStates.isEmpty() || !oldStates.isEmpty();
        }
    }

    private DatasetState load(Commit newest) {
        var id = newest.id();
        var patches = new ArrayDeque<UUID>();
        DatasetState state = null;
        for (var commit = newest; commit != null && state == null; commit = firstParent(commit)) {
            state = cached(commit.id());
            if (state == null && snapshots.contains(commit.id())) {
                state = log.snapshot(commit.id());
                if (commit.id().equals(id)) {
                    cache(id, state);
                }
            }
            if (state == null) {
                patches.push(commit.id());
            }
        }
        if (patches.isEmpty()) {
            return state;
        }
        state = state == null ? DatasetState.EMPTY : state;
        while (!patches.isEmpty()) {
            var next = new ArrayList<UUID>();
            while (!patches.isEmpty() && next.size() < COMMITS_IN_ONE_READ) {
                next.add(patches.pop());
            }
            for (var changes : log.changes(next)) {
                state = state.apply(changes);
            }
        }
        cache(id, state);
        return state;
    }

    private DatasetState cached(UUID id) {
        var state = headStates.get(id);
        if (state != null) {
            return state;
        }
        synchronized (oldStates) {
            return oldStates.get(id);
        }
    }

    private void cache(UUID id, DatasetState state) {
        if (branches.containsValue(id)) {
            headStates.put(id, state);
        } else {
            synchronized (oldStates) {
                oldStates.put(id, state);
            }
        }
    }

    /** The changes of a commit relative to its first parent. */
    public Changes changes(UUID id) {
        return log.changes(List.of(commit(id).id())).getFirst();
    }

    // Write

    /**
     * Make a commit on a branch.
     *
     * @param expected the commit that the client expects as the newest commit of the branch, or null
     * @param edit makes the changes from the newest state
     * @return the new commit, or empty if the changes have no effect
     */
    // [impl->dsn~atomic-commits~2]
    public Optional<Commit> commit(String branch, UUID expected, Commit.Info info, Function<DatasetState, Changes> edit) {
        return commit(branch, expected, NewCommit.DEFAULT, info, edit);
    }

    /**
     * What a client decides about its new commit.
     *
     * @param id     the identifier, or null if the store selects it
     * @param merged the commit that the client merged into the branch, or null
     * @param beside if true, the branch does not move to the new commit. A client can read it with its identifier.
     */
    // [impl->dsn~client-commits~1]
    public record NewCommit(UUID id, UUID merged, boolean beside) {
        static final NewCommit DEFAULT = new NewCommit(null, null, false);

        public NewCommit {
            if (id != null && id.version() != 7) {
                throw new VersionException(Code.INVALID, "The identifier of a commit must be a UUID of version 7: " + id);
            }
        }
    }

    /** Make a commit on a branch, or beside it. */
    public Optional<Commit> commit(String branch, UUID expected, NewCommit options, Commit.Info info,
                                   Function<DatasetState, Changes> edit) {
        var merged = options.merged();
        return write(() -> {
            var head = head(branch, expected);
            if (options.id() != null && commits.containsKey(options.id())) {
                throw new VersionException(Code.EXISTS, "The commit " + options.id() + " exists.");
            }
            if (merged != null && ancestors(head).contains(commit(merged).id())) {
                throw new VersionException(Code.INVALID, "The branch " + branch + " contains the commit " + merged);
            }
            return commit(branch, merged == null ? List.of(head) : List.of(head, merged), options, info, edit.apply(state(head)));
        });
    }

    /** The changes that a request would make, and the commit that they apply to. */
    public record Trial(Commit head, Changes changes) {
    }

    /** Calculate the changes of a request, but make no commit. */
    // [impl->dsn~trial~1]
    public Trial attempt(String branch, UUID expected, Function<DatasetState, Changes> edit) {
        refresh();
        var head = head(branch, expected);
        var state = state(head);
        var changes = state.effective(edit.apply(state));
        checkGraphNames(changes);
        return new Trial(commit(head), changes);
    }

    private UUID head(String branch, UUID expected) {
        var head = target(branches, "branch", branch);
        checkExpected(branch, expected, head);
        return head;
    }

    private static void checkExpected(String branch, UUID expected, UUID head) {
        if (expected != null && !expected.equals(head)) {
            throw new VersionException(Code.PRECONDITION_FAILED,
                    "The newest commit of the branch " + branch + " is " + head + ", and not " + expected);
        }
    }

    private Optional<Commit> commit(String branch, List<UUID> parents, NewCommit options, Commit.Info info, Changes changes) {
        var before = state(parents.getFirst());
        var effective = before.effective(changes);
        checkGraphNames(effective);
        if (effective.isEmpty() && parents.size() == 1) {
            return Optional.empty();
        }
        var commit = newCommit(options.id(), parents, info, effective);
        var state = before.apply(effective);
        store(options.beside() ? Event.Type.COMMIT : Event.Type.BRANCH, options.beside() ? "" : branch, commit, effective, state);
        if (needsSnapshot(commit, state) && writesSnapshot.compareAndSet(false, true)) {
            writeSnapshot(commit, state);
        }
        return Optional.of(commit);
    }

    /** Tell if the changes since the last snapshot are larger than two copies of the data. */
    // [impl->dsn~snapshots~1]
    private boolean needsSnapshot(Commit newest, DatasetState state) {
        long changes = 0;
        int number = 0;
        for (var commit = newest; commit != null && !snapshots.contains(commit.id()); commit = firstParent(commit)) {
            changes += commit.additions() + commit.deletions();
            if (++number > COMMITS_FOR_SNAPSHOT || changes > CHANGES_FOR_SNAPSHOT + 2 * state.size()) {
                return true;
            }
        }
        return false;
    }

    /** Write the snapshot in a different thread. The commit is permanent without it. */
    private void writeSnapshot(Commit commit, DatasetState state) {
        Thread.ofVirtual().name("snapshot-" + commit.id()).start(() -> {
            try {
                log.writeSnapshot(commit.id(), state);
                snapshots.add(commit.id());
            } catch (RuntimeException e) {
                LOG.warn("The server did not write the snapshot of the commit {}", commit.id(), e);
            } finally {
                writesSnapshot.set(false);
            }
        });
    }

    /** Times never go back, also when the clock of the computer goes back. */
    private Instant now() {
        var now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        return now.isBefore(lastTime) ? lastTime : now;
    }

    private Commit newCommit(UUID id, List<UUID> parents, Commit.Info info, Changes changes) {
        var time = now();
        var graphs = changes.graphs().keySet().stream().map(node -> Quad.isDefaultGraph(node) ? "default" : node.toString()).toList();
        return new Commit(id == null ? Uuid7.create(time) : id, parents, time, info.author(), info.message(), graphs,
                changes.additions(), changes.deletions());
    }

    private void store(Event.Type type, String name, Commit commit, Changes changes, DatasetState state) {
        var event = new Event(type, name, commit.id(), commit, commit.time(), commit.author());
        headStates.put(commit.id(), state);
        try {
            append(event, changes);
        } catch (RuntimeException e) {
            headStates.remove(commit.id());
            throw e;
        }
    }

    /** Make an event visible to readers. */
    private void publish(Event event) {
        if (event.commit() != null) {
            commits.put(event.commit().id(), event.commit());
        }
        lastTime = event.time().isAfter(lastTime) ? event.time() : lastTime;
        if (event.type() == Event.Type.COMMIT) {
            forgetOldStates();
            return;
        }
        if (event.type() == Event.Type.BRANCH && event.target() == null) {
            moves.remove(event.name());
        } else if (event.type() == Event.Type.BRANCH) {
            moves.computeIfAbsent(event.name(), name -> new ConcurrentSkipListMap<>()).put(event.time(), event.target());
        }
        var names = new TreeMap<>(event.type() == Event.Type.BRANCH ? branches : tags);
        if (event.target() == null) {
            names.remove(event.name());
        } else {
            names.put(event.name(), event.target());
        }
        if (event.type() == Event.Type.TAG) {
            tags = names;
            return;
        }
        branches = names;
        forgetOldStates();
    }

    /** The states of all branches stay in memory. The other states can go. */
    private void forgetOldStates() {
        headStates.forEach((id, state) -> {
            if (!branches.containsValue(id)) {
                synchronized (oldStates) {
                    oldStates.put(id, state);
                }
                headStates.remove(id);
            }
        });
    }

    private void setName(Event.Type type, String name, UUID target, String author) {
        var event = new Event(type, name, target, null, now(),
                new Commit.Info(author, null).author());
        append(event, null);
        if (type == Event.Type.BRANCH && target != null) {
            headStates.put(target, state(target));
        }
    }

    public Commit createBranch(String name, Selector from, String author) {
        return write(() -> createName(Event.Type.BRANCH, branches, name, from, author));
    }

    public Commit createTag(String name, Selector target, String author) {
        return write(() -> createName(Event.Type.TAG, tags, name, target, author));
    }

    private Commit createName(Event.Type type, Map<String, UUID> names, String name, Selector selector, String author) {
        checkName(name);
        if (names.containsKey(name)) {
            throw new VersionException(Code.EXISTS, "The name " + name + " exists.");
        }
        var commit = resolve(selector);
        setName(type, name, commit.id(), author);
        return commit;
    }

    public void deleteBranch(String name, String author) {
        write(() -> {
            target(branches, "branch", name);
            if (name.equals(Selector.MAIN)) {
                throw new VersionException(Code.INVALID, "You cannot delete the branch main.");
            }
            setName(Event.Type.BRANCH, name, null, author);
            return null;
        });
    }

    /** The result of a merge. */
    public enum MergeResult {
        /** The branch contained all commits before the merge. */
        NOTHING_TO_DO,
        /** The branch had no commits of its own. It now points to the merged commit. */
        MOVED_BRANCH,
        /** There is a new commit with two parents. */
        NEW_COMMIT
    }

    /** The result of a merge and the newest commit of the branch after it. */
    public record Merged(MergeResult result, Commit commit) {
    }

    /** The changes of a merge or a revert that the client can complete. */
    public record MergeTrial(MergeResult result, Commit head, Commit from, List<UUID> bases, Changes changes) {
    }

    /** Merge a version into a branch. If there are conflicts, the branch does not change. */
    public Merged merge(String into, Selector from, UUID expected, Commit.Info info) {
        return write(() -> {
            var trial = calculateMerge(into, from, expected, List.of());
            return switch (trial.result()) {
                case NOTHING_TO_DO -> new Merged(trial.result(), trial.head());
                case MOVED_BRANCH -> {
                    setName(Event.Type.BRANCH, into, trial.from().id(), info.author());
                    yield new Merged(trial.result(), trial.from());
                }
                case NEW_COMMIT -> new Merged(trial.result(),
                        commit(into, List.of(trial.head().id(), trial.from().id()), NewCommit.DEFAULT, info, trial.changes()).orElseThrow());
            };
        });
    }

    /**
     * Calculate a merge, but do not change the branch.
     *
     * @param ours the start of graph names. If both sides changed such a graph, the merge keeps the graph of the
     *             branch and reports no conflict. The client must find the correct content.
     */
    // [impl->dsn~trial~1]
    public MergeTrial attemptMerge(String into, Selector from, UUID expected, List<String> ours) {
        refresh();
        return calculateMerge(into, from, expected, ours);
    }

    private MergeTrial calculateMerge(String into, Selector from, UUID expected, List<String> ours) {
        var head = head(into, expected);
        var theirs = resolve(from);
        var bases = mergeBases(head, theirs.id());
        if (bases.contains(theirs.id()) || bases.contains(head)) {
            var result = bases.contains(theirs.id()) ? MergeResult.NOTHING_TO_DO : MergeResult.MOVED_BRANCH;
            return new MergeTrial(result, commit(head), theirs, bases, new Changes());
        }
        var conflicts = new ArrayList<Conflict>();
        Merge.Result merged = null;
        for (var base : bases) {
            var result = Merge.merge(state(base), state(head), state(theirs.id()), ours, conflicts);
            merged = merged == null ? result : Merge.combine(merged, result, conflicts);
        }
        rejectConflicts("The two versions changed the same data in different ways.", conflicts);
        return new MergeTrial(MergeResult.NEW_COMMIT, commit(head), theirs, bases, merged.changes());
    }

    private static void rejectConflicts(String message, List<Conflict> conflicts) {
        if (!conflicts.isEmpty()) {
            throw new VersionException(Code.MERGE_CONFLICT, message, conflicts.stream().distinct().toList());
        }
    }

    /** Find the common ancestors that are not ancestors of a different common ancestor. */
    private List<UUID> mergeBases(UUID a, UUID b) {
        var common = ancestors(a);
        common.retainAll(ancestors(b));
        var bases = new HashSet<>(common);
        common.forEach(id -> commit(id).parents().forEach(bases::remove));
        if (bases.isEmpty()) {
            throw new VersionException(Code.INVALID, "The two versions have no common commit.");
        }
        return bases.stream().sorted().toList();
    }

    /** Test if a commit is in the history of a version. A commit is also in its own history. */
    public boolean contains(Selector version, UUID id) {
        var start = resolve(version).id();
        commit(id);
        return ancestors(start).contains(id);
    }

    private HashSet<UUID> ancestors(UUID start) {
        var found = new HashSet<UUID>();
        var next = new ArrayDeque<UUID>(List.of(start));
        while (!next.isEmpty()) {
            var id = next.pop();
            if (found.add(id)) {
                next.addAll(commit(id).parents());
            }
        }
        return found;
    }

    /** Undo the changes of one commit with a new commit. */
    public Optional<Commit> revert(String branch, UUID id, UUID expected, Commit.Info info) {
        return write(() -> {
            var trial = calculateRevert(branch, id, expected, List.of());
            return commit(branch, List.of(trial.head().id()), NewCommit.DEFAULT, info, trial.changes());
        });
    }

    /** Calculate a revert, but do not change the branch. The parameter "ours" has the same meaning as for a merge. */
    // [impl->dsn~trial~1]
    public MergeTrial attemptRevert(String branch, UUID id, UUID expected, List<String> ours) {
        refresh();
        return calculateRevert(branch, id, expected, ours);
    }

    private MergeTrial calculateRevert(String branch, UUID id, UUID expected, List<String> ours) {
        var head = head(branch, expected);
        var commit = commit(id);
        if (commit.parents().isEmpty() || !ancestors(head).contains(id)) {
            throw new VersionException(Code.INVALID, "The branch " + branch + " does not contain changes of the commit " + id);
        }
        var before = firstParent(commit);
        var conflicts = new ArrayList<Conflict>();
        var result = Merge.merge(state(id), state(head), state(before.id()), ours, conflicts);
        rejectConflicts("Later commits changed the same data.", conflicts);
        return new MergeTrial(MergeResult.NEW_COMMIT, commit(head), before, List.of(id), result.changes());
    }

    private static void checkGraphNames(Changes changes) {
        for (var graph : changes.graphs().keySet()) {
            if (!Quad.isDefaultGraph(graph)) {
                graphName(graph.isURI() ? graph.getURI() : null);
            }
        }
    }

    /** A graph name from a request. */
    public static Node graphName(String iri) {
        if (iri == null || !iri.matches("[A-Za-z][A-Za-z0-9+.-]*:[^\\s<>\"{}|\\\\^`]+")) {
            throw new VersionException(Code.INVALID, "The name of a graph must be an absolute IRI: " + iri);
        }
        if (iri.length() > MAX_GRAPH_NAME) {
            throw new VersionException(Code.INVALID, "The name of a graph can have a maximum of " + MAX_GRAPH_NAME + " characters.");
        }
        return NodeFactory.createURI(iri);
    }
}
