package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.store.log.Encoded;
import io.github.arnebdt.cimnemom.store.log.Event;
import io.github.arnebdt.cimnemom.store.log.EventLog;
import io.github.arnebdt.cimnemom.store.log.EventLog.Stored;
import io.github.arnebdt.cimnemom.store.log.EventLog.OutdatedException;
import io.github.arnebdt.cimnemom.store.log.UnsavedContents;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.GraphContent;
import io.github.arnebdt.cimnemom.version.GraphState;
import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.version.Replacement;
import io.github.arnebdt.cimnemom.version.RevertChoice;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.Vocabulary;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException.Conflict;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.Set;
import java.util.UUID;
import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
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
    private static final int MAX_ATTEMPTS = 20;
    /** The database has an index of the graph names. */
    private static final int MAX_GRAPH_NAME = 600;
    private static final byte[] NO_BYTES = new byte[0];

    private static final class Temporary {
        private volatile UUID head;
        /** The time of the last use, from {@link System#nanoTime}. */
        private volatile long lastUse = System.nanoTime();
        /** Who edits here, or null if this is not an edit. */
        private final Edit edit;

        private Temporary(UUID head, Edit edit) {
            this.head = head;
            this.edit = edit;
        }
    }

    /**
     * The limits for the commits of temporary branches.
     *
     * @param minStatements a new graph of this size goes into the database immediately
     * @param branch        the maximum number of the bytes in the database that the unsaved commits of one branch need
     */
    // [impl->dsn~temporary-limits~1]
    record TemporaryLimits(int minStatements, long branch) {
        static final TemporaryLimits DEFAULT = new TemporaryLimits(1000, Long.MAX_VALUE);
    }

    /**
     * @param number the position in the sequence of all unsaved commits. A parent has a smaller number.
     * @param size   the number of the bytes of its contents in the database, or null if the commit is only in memory
     */
    private record Unsaved(Changes changes, boolean beside, long number, Long size) {
    }

    private final EventLog log;
    private final Clock clock;
    private final Map<UUID, Commit> commits = new ConcurrentHashMap<>();
    /** The position of each commit in the sequence in which this server got them. A parent has a smaller number. */
    private final Map<UUID, Long> numbers = new ConcurrentHashMap<>();
    private long lastNumber;
    private final MergeBases search = new MergeBases(this::number, id -> commit(id).parents());
    private volatile SortedMap<String, UUID> branches = new TreeMap<>();
    private volatile SortedMap<String, UUID> tags = new TreeMap<>();
    /** For each branch, the commit that it pointed to after each event. */
    private final Map<String, ConcurrentSkipListMap<Instant, UUID>> moves = new ConcurrentHashMap<>();
    private Instant lastTime = Instant.EPOCH;
    /** The number of the newest event that this store knows. */
    private volatile long lastEvent;
    /** Only the owner can publish events. */
    private final ReentrantLock lock = new ReentrantLock();
    /** The operation of the present change, or null. Only the owner of the lock uses it. */
    private Operation operation;
    /** The branches that a user wants in memory. */
    private volatile Set<String> loaded = Set.of();
    private final AtomicBoolean loadsBranches = new AtomicBoolean();
    /** A version of a graph that needs a snapshot. */
    private record Pending(UUID commit, DatasetState state) {
    }

    /** Two branches can contain different versions of the same graph. */
    private record Waiting(String branch, Node graph) {
    }

    /** The graphs that wait for a snapshot. Of each graph and branch, only the newest version waits. */
    private final Map<Waiting, Pending> waiting = new LinkedHashMap<>();
    private boolean writesSnapshots;
    /** Only one thread at a time calculates a state. The other threads then find it in memory. */
    private final ReentrantLock loading = new ReentrantLock();
    private final States states = new States();
    /** The temporary branches. The database contains only their large new graphs. */
    private final Map<String, Temporary> temporary = new ConcurrentHashMap<>();
    /** The commits that are not in the database. */
    private final Map<UUID, Unsaved> unsaved = new ConcurrentHashMap<>();
    private long unsavedNumber;
    private final Loader loader;
    /** The longest time to wait for a different change of this server. */
    private final Duration patience;
    /** The commits that a different thread writes into the database. */
    private final SaveQueue saves;
    private final SaveLimit limit;
    private final TemporaryLimits temporaryLimits;

    public VersionStore(EventLog log, Clock clock) {
        this(log, clock, "");
    }

    /** @param vocabulary the start of the names of the graphs with schemas, or an empty text */
    public VersionStore(EventLog log, Clock clock, String vocabulary) {
        this(log, clock, vocabulary, Duration.ofMinutes(1));
    }

    VersionStore(EventLog log, Clock clock, String vocabulary, Duration patience) {
        this(log, clock, vocabulary, patience, new SaveLimit(Runtime.getRuntime().maxMemory() / 4), Duration.ofSeconds(1));
    }

    VersionStore(EventLog log, Clock clock, String vocabulary, Duration patience, SaveLimit limit, Duration pause) {
        this(log, clock, vocabulary, patience, limit, pause, TemporaryLimits.DEFAULT);
    }

    /**
     * @param limit the memory for unsaved commits. All datasets share it.
     * @param pause the time between the first two attempts to save a commit in the background
     */
    VersionStore(EventLog log, Clock clock, String vocabulary, Duration patience, SaveLimit limit, Duration pause, TemporaryLimits temporaryLimits) {
        this.temporaryLimits = temporaryLimits;
        this.patience = patience;
        this.limit = limit;
        this.saves = new SaveQueue(log, new SaveQueue.Owner() {
            @Override
            public long nextNumber() {
                refresh();
                return lastEvent + 1;
            }

            @Override
            public void saved(SaveQueue.Entry entry) {
                lastEvent++;
                writeSnapshots(entry.branch(), entry.commit(), entry.state(), entry.data().changes());
            }

            @Override
            public void lost(List<SaveQueue.Entry> entries) {
                forgetLost(entries);
            }
        }, lock, limit, patience, pause);
        this.clock = clock;
        this.log = log;
        this.loader = new Loader(log, vocabulary);
        write(() -> {
            if (commits.isEmpty()) {
                var first = newCommit(NewCommit.DEFAULT, List.of(), new Commit.Info("cimnemom", "Create the dataset"), new Changes(), DatasetState.EMPTY);
                store(Event.Type.BRANCH, Selector.MAIN, first, new Changes(), DatasetState.EMPTY);
            }
            return null;
        });
        loaded = log.loaded();
    }

    /** Get the events that other servers wrote. A change that waits for the database must not stop the readers without end. */
    // [impl->dsn~more-servers~2]
    // [impl->dsn~database-setting~3]
    public void refresh() {
        acquire();
        try {
            for (var event : log.read(lastEvent)) {
                read(event);
            }
        } finally {
            lock.unlock();
        }
    }

    /** Wait for the lock of the dataset, but not without end. Without the lock, nothing changed. */
    // [impl->dsn~database-setting~3]
    private void acquire() {
        try {
            if (!lock.tryLock(patience.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new VersionException(Code.BUSY, "A different change of the dataset needs much time. Try again later.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VersionException(Code.BUSY, "The server stops.");
        }
    }

    /** Use an event from the database. It can be a commit of this server that all users can read already. */
    // [impl->dsn~background-saving~2]
    private void read(Event event) {
        if (saves.isFirst(event)) {
            // The connection broke after the database accepted the transaction.
            saves.removeFirst();
            return;
        }
        if (event.type() == Event.Type.BRANCH || event.type() == Event.Type.PURGE) {
            // Without this, the next save would move the branch away from the commit of the other server.
            saves.discard(event.name(), "A different server changed the branch " + event.name() + " at the same time.");
        }
        publish(event);
        lastEvent++;
        if (event.commit() != null && unsaved.remove(event.commit().id()) != null) {
            // The database accepted the save of a temporary branch, but the connection broke before the answer. A discard of the branch must keep the commit.
            log.savedUnsaved(List.of(event.commit().id()));
        }
    }

    /** The commits that a different thread could not save. The branch goes back to its last saved commit. */
    // [impl->dsn~background-saving~2]
    private void forgetLost(List<SaveQueue.Entry> lost) {
        var branch = lost.getFirst().branch();
        for (var entry : lost.reversed()) {
            var history = moves.get(branch);
            history.remove(entry.commit().time());
            if (entry.before() != null) {
                // Two commits can have the same time.
                history.put(entry.before().getKey(), entry.before().getValue());
            }
        }
        var names = new TreeMap<>(branches);
        names.put(branch, lost.getFirst().commit().parents().getFirst());
        branches = names;
        forget(lost.stream().map(entry -> entry.commit().id()).collect(Collectors.toSet()));
    }

    /**
     * Get new events, but do not wait for a change of this server. The change does the same at its start.
     *
     * @return false if a change stopped this
     */
    public boolean refreshIfFree() {
        if (!lock.tryLock()) {
            return false;
        }
        try {
            refresh();
            return true;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Prepare a trial. It changes nothing, and the later commit examines the newest state again. Thus a trial waits for a change of this server
     * only if it needs a branch or a commit that this server does not know now. A different server possibly made it.
     *
     * @param from the source of a merge, or null. The later commit does not examine it. Thus the trial also waits if a different server moved it.
     */
    // [impl->dsn~trial~3]
    private void refreshForTrial(String branch, UUID expected, Selector from) {
        boolean isNew = refreshIfFree();
        if (!isBranch(branch) || expected != null && !commits.containsKey(expected) || !isNew && from != null && hasMoved(from)) {
            refresh();
        }
    }

    /** Tell if the database has an event about a branch that this server did not read. A tag never moves. */
    private boolean hasMoved(Selector selector) {
        var name = selector.branch();
        return name != null && log.read(lastEvent).stream().anyMatch(event -> name.equals(event.name()));
    }

    public long lastEvent() {
        return lastEvent;
    }

    /** Do a change on the newest events. If a different server is faster, do it again. */
    // [impl->dsn~more-servers~2]
    private <T> T write(Supplier<T> change) {
        acquire();
        try {
            return writeAlone(change);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Do a change of a branch that a client wants to save only one time.
     *
     * @param wait waits for other changes of the dataset. It can release the lock.
     */
    // [impl->dsn~named-operations~1]
    private <T> T write(Operation of, String branch, Runnable wait, Supplier<T> change) {
        return write(wait, () -> {
            if (of != null && temporary.containsKey(branch)) {
                throw new VersionException(Code.INVALID, "The commits of a temporary branch are only in memory. Thus its changes cannot have an operation.");
            }
            operation = of;
            try {
                return change.get();
            } finally {
                operation = null;
            }
        });
    }

    /** Do a change after a wait. The wait releases the lock. */
    private <T> T write(Runnable wait, Supplier<T> change) {
        acquire();
        try {
            wait.run();
            return writeAlone(change);
        } finally {
            lock.unlock();
        }
    }

    /** A change of a user must not start from an unsaved commit. If its precondition is wrong, it does not wait. */
    // [impl->dsn~background-saving~2]
    private void awaitSaves(String branch, UUID expected) {
        if (saves.isEmpty()) {
            return;
        }
        if (expected != null) {
            refresh();
            head(branch, expected);
        }
        saves.awaitEmpty();
    }

    /** Find a version, and wait until the database contains it. New commits on its branch do not make the wait longer. */
    // [impl->dsn~background-saving~2]
    private Selector awaitSaved(Selector selector) {
        refresh();
        while (true) {
            var id = resolve(selector).id();
            saves.awaitEnd(id);
            if (commits.containsKey(id)) {
                return new Selector(null, id, null, null);
            }
            // The server could not save this commit. The branch now points to an earlier one.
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

    /** Store an event. If it uses commits that are only in memory, the same transaction stores them also. */
    // [impl->dsn~temporary-branches~2]
    private void append(Event event, Changes changes, Collection<UUID> deleted) {
        append(event, changes, Map.of(), Map.of(), deleted);
    }

    private void append(Event event, Changes changes, Map<Node, GraphState> created, Map<Node, Copy> copies, Collection<UUID> deleted) {
        var entries = unsavedEntries(unsavedBefore(event), event.time());
        var stored = new HashMap<Node, Stored>();
        copies.forEach((name, copy) -> stored.put(name, copy.stored()));
        entries.add(new EventLog.Entry(event, changes, created, stored, stored(changes)));
        append(entries, deleted);
        if (event.commit() == null) {
            readLoaded();
        }
    }

    /** The commits that are only in memory, each without a name. */
    private List<EventLog.Entry> unsavedEntries(List<UUID> ids, Instant time) {
        var entries = new ArrayList<EventLog.Entry>();
        for (var id : ids) {
            var commit = commits.get(id);
            var changes = unsaved.get(id).changes();
            // The database contains the large graphs already, thus it gets only references to them.
            var known = changes.contents().entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> GraphState.of(entry.getValue())));
            entries.add(new EventLog.Entry(new Event(Event.Type.COMMIT, "", id, commit, time, commit.author()), changes, known, Map.of(), stored(changes)));
        }
        return entries;
    }

    private void append(List<EventLog.Entry> entries, Collection<UUID> deleted) {
        log.append(() -> lastEvent + 1, entries, deleted, operation);
        for (var entry : entries) {
            lastEvent++;
            publish(entry.event());
            unsaved.remove(entry.event().target() == null ? new UUID(0, 0) : entry.event().target());
        }
    }

    /**
     * Make a commit of a temporary branch permanent, together with the commits before it. No branch gets it. Thus the data of a calculated grid stays
     * available after its temporary branch disappeared. For a saved commit, this has no effect.
     */
    // [impl->dsn~kept-commits~1]
    public void keep(UUID id) {
        write(() -> {
            refresh();
            if (commits.containsKey(id)) {
                saves.awaitEnd(id);
            }
        }, () -> {
            var ids = unsavedBefore(new Event(Event.Type.COMMIT, "", commit(id).id(), null, now(), null));
            if (!ids.isEmpty()) {
                append(unsavedEntries(ids, now()), Set.of());
            }
            return null;
        });
    }

    /** The new contents of replaced graphs that the database contains already. A snapshot then needs no space. */
    // [impl->dsn~replaced-graphs~1]
    private Map<Node, GraphContent> stored(Changes changes) {
        var stored = new HashMap<Node, GraphContent>();
        if (changes != null) {
            changes.replacements().forEach((name, item) -> {
                if (item.after().size() > 0 && log.isStored(item.after())) {
                    stored.put(name, item.after());
                }
            });
        }
        return stored;
    }

    private List<UUID> unsavedBefore(Event event) {
        if (unsaved.isEmpty() || event.target() == null) {
            return List.of();
        }
        var found = new HashSet<UUID>();
        (event.commit() == null ? List.of(event.target()) : event.commit().parents()).forEach(id -> addAncestors(id, found));
        found.retainAll(unsaved.keySet());
        // The commits beside a branch belong to their parents.
        unsaved.forEach((id, commit) -> {
            if (commit.beside() && commits.get(id).parents().stream().anyMatch(found::contains)) {
                found.add(id);
            }
        });
        return found.stream().sorted(Comparator.comparingLong(id -> unsaved.get(id).number())).toList();
    }

    // Temporary branches

    /**
     * Make a branch that only this server knows. The database contains only its large new graphs, and not its commits. A merge into a
     * usual branch stores them.
     *
     * @return the name of the branch
     */
    // [impl->dsn~temporary-branches~2]
    public String createTemporaryBranch(Selector from) {
        return createEdit(from, null, null);
    }

    /**
     * A temporary branch with the edits of one user.
     *
     * @param into    the branch that gets the changes later
     * @param commit  the newest commit of the edit
     * @param created the time of the start
     */
    public record Edit(String branch, String into, String author, UUID commit, Instant created) {
    }

    /**
     * Make a temporary branch for the edits of a user. The user can find it again in {@link #edits}.
     *
     * @param into the usual branch that gets the changes later, or null if this is not an edit of a user
     */
    // [impl->dsn~own-edits~1]
    public String createEdit(Selector from, String into, String author) {
        var start = new Selector[1];
        return write(() -> start[0] = awaitSaved(from), () -> {
            if (into != null) {
                target(branches, "branch", into);
            }
            var commit = resolve(start[0]);
            state(commit.id());
            var now = clock.instant();
            var name = Selector.TEMPORARY + Uuid7.create(now);
            temporary.put(name, new Temporary(commit.id(), into == null ? null : new Edit(name, into, author, commit.id(), now)));
            return name;
        });
    }

    /** The edits of one user, with the newest one first. The list is not a use of the branches. */
    // [impl->dsn~own-edits~1]
    public List<Edit> edits(String author) {
        return temporary.values().stream().filter(branch -> branch.edit != null && branch.edit.author().equals(author))
                .map(branch -> new Edit(branch.edit.branch(), branch.edit.into(), author, branch.head, branch.edit.created()))
                .sorted(Comparator.comparing(Edit::created).thenComparing(Edit::branch).reversed()).toList();
    }

    public boolean isBranch(String name) {
        return branches.containsKey(name) || temporary.containsKey(name);
    }

    public boolean hasTemporaryBranches() {
        return !temporary.isEmpty();
    }

    /** Discard a temporary branch and its unsaved commits. */
    private Set<UUID> discard(String name) {
        var discarded = onlyIn(name, Set.of());
        temporary.remove(name);
        forget(discarded);
        return discarded;
    }

    /**
     * The unsaved commits that only one temporary branch contains.
     *
     * @param heads commits that must stay together with the commits before them
     */
    private Set<UUID> onlyIn(String name, Set<UUID> heads) {
        var kept = new HashSet<UUID>();
        heads.forEach(id -> addAncestors(id, kept));
        temporary.forEach((other, branch) -> {
            if (!other.equals(name)) {
                addAncestors(branch.head, kept);
            }
        });
        var discarded = ancestors(temporary.get(name).head);
        discarded.retainAll(unsaved.keySet());
        discarded.removeAll(kept);
        unsaved.forEach((id, commit) -> {
            if (commit.beside() && commits.get(id).parents().stream().anyMatch(discarded::contains)) {
                discarded.add(id);
            }
        });
        return discarded;
    }

    /** The commits that disappeared from a temporary branch, and its newest commit now. */
    public record DeletedSteps(Commit head, Set<UUID> commits) {
    }

    /**
     * Delete an unsaved commit of a temporary branch and all commits after it. Nobody can bring them back.
     *
     * @param expected the newest commit of the branch. It is necessary, because the client must know which commits disappear.
     */
    // [impl->dsn~delete-steps~1]
    public DeletedSteps deleteSteps(String name, UUID id, UUID expected) {
        return write(() -> {
            var head = branchHead(name);
            if (!temporary.containsKey(name)) {
                throw new VersionException(Code.INVALID, "The branch " + name + " is not temporary. Revert the commit.");
            }
            if (expected == null) {
                throw new VersionException(Code.INVALID, "The request needs the header If-Match with the newest commit of the branch.");
            }
            checkExpected(name, expected, head);
            var commit = commit(id);
            if (!unsaved.containsKey(id) || firstParents(commit(head), step -> step.id().equals(id), 1).isEmpty()) {
                throw new VersionException(Code.INVALID, "The commit " + id + " is not an unsaved step of the branch " + name + ". Revert the commit.");
            }
            var before = firstParent(commit);
            // If the data is not available, nothing changes.
            state(before.id());
            var deleted = onlyIn(name, Set.of(before.id()));
            temporary.get(name).head = before.id();
            forget(deleted);
            return new DeletedSteps(before, deleted);
        });
    }

    private void forget(Set<UUID> deleted) {
        log.discardUnsaved(deleted);
        commits.keySet().removeAll(deleted);
        numbers.keySet().removeAll(deleted);
        unsaved.keySet().removeAll(deleted);
        states.remove(deleted);
        temporary.values().removeIf(branch -> deleted.contains(branch.head));
    }

    /** The unsaved commits that a commit contains, and the commit itself if it is unsaved. */
    private Set<UUID> unsavedIn(UUID head) {
        var found = new HashSet<UUID>();
        var next = new ArrayDeque<>(List.of(head));
        while (!next.isEmpty()) {
            var id = next.pop();
            if (unsaved.containsKey(id) && found.add(id)) {
                next.addAll(commit(id).parents());
            }
        }
        return found;
    }

    /** Without this limit, the calculation of one user can use all space for the unsaved work of all users. */
    // [impl->dsn~temporary-limits~1]
    private void requireSpace(String branch, UUID head, long size) {
        long used = unsavedIn(head).stream().map(id -> unsaved.get(id).size()).filter(Objects::nonNull).mapToLong(bytes -> bytes).sum();
        if (used > temporaryLimits.branch() - size) {
            throw new VersionException(Code.NO_SPACE, "The unsaved work in the branch " + branch + " needs more space than the limit for one branch. Save or discard it, or calculate fewer times. "
                    + "The operator can increase store.temporary-data.branch-limit (now " + UnsavedContents.megabytes(temporaryLimits.branch()) + ").");
        }
    }

    /** A different server deleted the contents of the unsaved commits. The branches that use them have no data now. */
    // [impl->dsn~unsaved-contents~2]
    void discardLost() {
        lock.lock();
        try {
            temporary.entrySet().stream().filter(entry -> unsavedIn(entry.getValue().head).stream().anyMatch(id -> unsaved.get(id).size() != null))
                    .map(Map.Entry::getKey).toList().forEach(this::discard);
        } finally {
            lock.unlock();
        }
    }

    /** Discard the temporary branches that nobody used for this time. */
    // [impl->dsn~temporary-branches~2]
    void discardUnused(Duration limit) {
        if (temporary.isEmpty() || !lock.tryLock()) {
            return;
        }
        try {
            temporary.entrySet().stream().filter(entry -> System.nanoTime() - entry.getValue().lastUse >= limit.toNanos())
                    .map(Map.Entry::getKey).toList().forEach(this::discard);
        } finally {
            lock.unlock();
        }
    }

    private void add(Commit commit) {
        // A saved commit keeps its number, because its children can already have one.
        if (!numbers.containsKey(commit.id())) {
            numbers.put(commit.id(), ++lastNumber);
        }
        commits.put(commit.id(), commit);
    }

    private long number(UUID id) {
        commit(id);
        var number = numbers.get(id);
        if (number == null) {
            // Somebody deleted the commit at this moment.
            throw new VersionException(Code.NOT_FOUND, "There is no commit " + id);
        }
        return number;
    }

    /** @param created the graphs that the branch did not contain before */
    // [impl->dsn~unsaved-contents~2]
    private Commit storeInMemory(String branch, Commit commit, Changes changes, Map<Node, GraphState> created, DatasetState before, DatasetState state, boolean beside) {
        var large = new HashMap<Node, GraphContent>();
        // [impl->dsn~replaced-graphs~1]
        var replaced = log.canWriteUnsaved() ? state.replacements(before, changes, temporaryLimits.minStatements()) : Map.<Node, Replacement>of();
        if (log.canWriteUnsaved()) {
            created.forEach((name, graph) -> {
                if (graph.content().size() >= temporaryLimits.minStatements()) {
                    large.put(name, graph.content());
                }
            });
        }
        // Find an incorrect value now, and not at the end when the user saves the branch.
        Encoded.of(changes, Stream.concat(large.keySet().stream(), replaced.keySet().stream()).collect(Collectors.toSet()));
        Long size = null;
        if (!large.isEmpty() || !replaced.isEmpty()) {
            var bytes = new HashMap<GraphContent, byte[]>();
            large.forEach((name, content) -> addBytes(bytes, content, content.isComplete() ? changes.bytes(name) : null));
            replaced.forEach((name, item) -> {
                var known = changes.blobs(name);
                item.differences().forEach(content -> addBytes(bytes, content, known.map(content == item.added() ? Changes.Blobs::additions : Changes.Blobs::deletions).orElse(null)));
                if (item.after().size() > 0) {
                    addBytes(bytes, item.after(), null);
                }
            });
            bytes.replaceAll((content, known) -> known == NO_BYTES ? null : known);
            size = log.writeUnsaved(commit.id(), bytes, added -> requireSpace(branch, commit.parents().getFirst(), added));
        }
        unsaved.put(commit.id(), new Unsaved(size == null ? changes : changes.with(large, replaced), beside, ++unsavedNumber, size));
        add(commit);
        if (!beside) {
            temporary.get(branch).head = commit.id();
        }
        states.put(commit.id(), state, heads());
        return commit;
    }

    /** More than one graph can have the same content. */
    private static void addBytes(Map<GraphContent, byte[]> all, GraphContent content, byte[] known) {
        all.merge(content, known == null ? NO_BYTES : known, (one, other) -> one == NO_BYTES ? other : one);
    }

    /** The newest commits of all branches, also of the temporary branches. */
    private Set<UUID> heads() {
        var heads = new HashSet<>(branches.values());
        temporary.values().forEach(branch -> heads.add(branch.head));
        return heads;
    }

    private UUID branchHead(String name) {
        var branch = temporary.get(name);
        if (branch != null) {
            branch.lastUse = System.nanoTime();
            return branch.head;
        }
        return target(branches, "branch", name);
    }

    private static void checkName(String name) {
        if (!Selector.isName(name)) {
            throw new VersionException(Code.INVALID,
                    "A name must start with a letter or a digit, and contain only letters, digits, '.', '_' and '-': " + name);
        }
        if (Selector.isId(name)) {
            throw new VersionException(Code.INVALID, "A name must not have the form of a commit identifier: " + name);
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
        if (selector.branch() != null && !isBranch(selector.branch())
                || selector.tag() != null && !tags.containsKey(selector.tag())) {
            refresh();
        }
        if (selector.commit() != null) {
            return commit(selector.commit());
        }
        if (selector.tag() != null) {
            return commit(target(tags, "tag", selector.tag()));
        }
        var head = commit(branchHead(selector.branch()));
        if (selector.asOf() == null) {
            return head;
        }
        if (temporary.containsKey(selector.branch())) {
            return lastBefore(head, selector.asOf());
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
        return lastBefore(start, selector.asOf());
    }

    private Commit lastBefore(Commit start, Instant time) {
        return firstParents(start, commit -> !commit.time().isAfter(time), 1).stream().findFirst()
                .orElseThrow(() -> new VersionException(Code.NOT_FOUND, "The branch has no commit at " + time));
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

    /** Get the state of a commit. A state that is not in memory comes from the database. */
    // [impl->dsn~old-states~3]
    public DatasetState state(UUID id) {
        var commit = commit(id);
        var state = inMemory(id);
        if (state == null) {
            loading.lock();
            try {
                state = inMemory(id);
                if (state == null) {
                    checkLoaded(id);
                    state = load(commit);
                    states.put(id, state, heads());
                }
            } finally {
                loading.unlock();
            }
        }
        return state;
    }

    /** The database does not contain the state of an unsaved commit. Thus the queue keeps it. */
    private DatasetState inMemory(UUID id) {
        var state = states.get(id);
        return state != null ? state : saves.state(id);
    }

    private DatasetState load(Commit newest) {
        var path = new ArrayList<Commit>();
        // The newest commits of a temporary branch are not in the database.
        var last = new ArrayDeque<Changes>();
        var start = DatasetState.EMPTY;
        for (var commit = newest; commit != null; commit = firstParent(commit)) {
            var known = inMemory(commit.id());
            if (known != null) {
                start = known;
                break;
            }
            var inMemory = unsaved.get(commit.id());
            if (inMemory != null && path.isEmpty()) {
                last.push(inMemory.changes());
            } else {
                path.add(commit);
            }
        }
        var state = path.isEmpty() ? start : loader.load(start, path);
        for (var changes : last) {
            state = state.apply(changes);
        }
        return state;
    }

    /**
     * Load branches into the memory, or release them. The database keeps this decision and all data.
     *
     * @param branch the name of the branch, or null for all branches
     */
    // [impl->dsn~loaded-branches~2]
    public void setLoaded(String branch, boolean isLoaded, String author) {
        lock.lock();
        try {
            if (!isLoaded) {
                saves.awaitEmpty();
            }
            refresh();
            setLoadedNow(branch, isLoaded, author);
        } finally {
            lock.unlock();
        }
        if (isLoaded) {
            loadedHeads().forEach(this::state);
        }
    }

    private void setLoadedNow(String branch, boolean isLoaded, String author) {
        if (branch != null) {
            target(branches, "branch", branch);
        }
        log.setLoaded(branch == null ? branches.keySet() : List.of(branch), isLoaded, new Commit.Info(author, null).author());
        readLoaded();
    }

    /** The branches that must be in memory. */
    public Set<String> loaded() {
        return loaded;
    }

    private void readLoaded() {
        loaded = log.loaded();
        if (!loaded.containsAll(branches.keySet())) {
            // Commits of a branch that a user unloaded must not stay in memory.
            var allowed = new HashSet<UUID>();
            loadedHeads().forEach(id -> addAncestors(id, allowed));
            states.keepOnly(allowed);
        }
    }

    private List<UUID> loadedHeads() {
        return Stream.concat(branches.entrySet().stream().filter(entry -> loaded.contains(entry.getKey())).map(Map.Entry::getValue),
                temporary.values().stream().map(branch -> branch.head)).distinct().toList();
    }

    /** Use the decisions of a different server, and load all missing data in a different thread. */
    // [impl->dsn~loaded-branches~2]
    void load(Set<String> expected) {
        if (!loaded.equals(expected)) {
            readLoaded();
        }
        if (!loadedHeads().stream().allMatch(states::contains) && loadsBranches.compareAndSet(false, true)) {
            Thread.ofVirtual().name("load-branches").start(() -> {
                try {
                    loadedHeads().forEach(this::state);
                } catch (RuntimeException e) {
                    LOG.error("The server could not load a branch. It tries again.", e);
                } finally {
                    loadsBranches.set(false);
                }
            });
        }
    }

    /** Reject a commit that only unloaded branches contain. */
    private void checkLoaded(UUID commit) {
        if (isUnloaded(commit).isPresent()) {
            // Possibly a different server loaded the branch a moment ago.
            readLoaded();
            isUnloaded(commit).ifPresent(branch -> {
                throw new VersionException(Code.NOT_LOADED, "The branch " + branch + " is not in memory. Load it before you use its data.");
            });
        }
    }

    private Optional<String> isUnloaded(UUID commit) {
        if (loaded.containsAll(branches.keySet()) || search.contains(loadedHeads(), commit)) {
            return Optional.empty();
        }
        return branches.entrySet().stream().filter(entry -> !loaded.contains(entry.getKey()) && search.contains(List.of(entry.getValue()), commit))
                .map(Map.Entry::getKey).findFirst();
    }

    public boolean isLoaded() {
        return !states.isEmpty();
    }

    EventLog log() {
        return log;
    }

    /** The changes of a commit relative to its first parent. */
    public Changes changes(UUID id) {
        var queued = saves.entry(commit(id).id());
        if (queued != null) {
            return queued.data().changes();
        }
        var inMemory = unsaved.get(id);
        return inMemory != null ? inMemory.changes() : log.changes(id);
    }

    /**
     * The changes of a version since its newest common commit with a different version.
     *
     * @param base the common commit
     */
    public record Since(Commit version, Commit base, Changes changes) {
    }

    // [impl->dsn~changes-since~2]
    public Since changesSince(Selector version, Selector other, Predicate<Node> filter) {
        refresh();
        var commit = resolve(version);
        // The identifiers contain the time. After merges in the two directions, the newest base is sufficient for a report.
        var base = commit(mergeBases(commit.id(), resolve(other).id()).getLast());
        return new Since(commit, base, state(base.id()).changesTo(state(commit.id()), filter));
    }

    /**
     * All commits that a version contains and a different version does not contain, from new to old. This includes the commits
     * of merged branches.
     */
    // [impl->dsn~commits-since~1]
    public List<Commit> commitsSince(Selector version, Selector other, Predicate<Commit> filter) {
        refresh();
        var found = ancestors(resolve(version).id());
        found.removeAll(ancestors(resolve(other).id()));
        return found.stream().map(this::commit).filter(filter).sorted(Comparator.comparing(Commit::id).reversed()).toList();
    }

    /** A commit whose changes do not apply any more, and the commit that cancelled them. */
    public record Reverted(UUID commit, UUID by) {
    }

    /**
     * The commits that a version contains but whose changes it cancelled later. The revert of a merge also cancels all commits that came with
     * this merge, thus a revert among them has no effect any more.
     *
     * @param since the result contains only the effect of the reverts that this version does not contain
     */
    // [impl->dsn~revert-link~1]
    public List<Reverted> reverted(Selector version, Selector since) {
        var found = new LinkedHashMap<UUID, UUID>();
        // From new to old: a revert comes after all commits that it cancels.
        for (var revert : commitsSince(version, since, commit -> commit.reverts() != null)) {
            if (!found.containsKey(revert.id())) {
                broughtBy(commit(revert.reverts())).forEach(id -> found.putIfAbsent(id, revert.id()));
            }
        }
        return found.entrySet().stream().map(entry -> new Reverted(entry.getKey(), entry.getValue())).toList();
    }

    /** The commit, and for a merge also the commits that the branch did not contain before. */
    private Set<UUID> broughtBy(Commit commit) {
        if (commit.parents().size() < 2) {
            return Set.of(commit.id());
        }
        var result = ancestors(commit.id());
        result.removeAll(ancestors(commit.parents().getFirst()));
        return result;
    }

    // Write

    /**
     * Make a commit on a branch.
     *
     * @param expected the commit that the client expects as the newest commit of the branch, or null
     * @param edit makes the changes from the newest state
     * @return the new commit, or empty if the changes have no effect
     */
    // [impl->dsn~atomic-commits~3]
    public Optional<Commit> commit(String branch, UUID expected, Commit.Info info, Function<DatasetState, Changes> edit) {
        return commit(branch, expected, NewCommit.DEFAULT, info, edit);
    }

    /**
     * What a client decides about its new commit.
     *
     * @param id     the identifier, or null if the store selects it
     * @param merged the commit that the client merged into the branch, or null
     * @param beside if true, the branch does not move to the new commit. A client can read it with its identifier.
     * @param reverts the commit whose changes the client cancels, or null
     */
    // [impl->dsn~client-commits~1]
    public record NewCommit(UUID id, UUID merged, boolean beside, UUID reverts) {
        static final NewCommit DEFAULT = new NewCommit(null, null, false);

        public NewCommit(UUID id, UUID merged, boolean beside) {
            this(id, merged, beside, null);
        }

        public NewCommit {
            if (id != null && id.version() != 7) {
                throw new VersionException(Code.INVALID, "The identifier of a commit must be a UUID of version 7: " + id);
            }
        }
    }

    /** Tell if {@link #commitLater} applies to a commit. */
    // [impl->dsn~background-saving~2]
    public boolean canSaveLater(String branch, NewCommit options) {
        return !temporary.containsKey(branch) && !options.beside() && options.merged() == null && options.reverts() == null;
    }

    /**
     * Make a commit that all users can read immediately. A different thread saves it. It can start from a commit that the database does not
     * contain. The method can wait for memory.
     *
     * @param test examines the changes for the newest state of the branch. An exception rejects the commit.
     */
    // [impl->dsn~background-saving~2]
    public Optional<Commit> commitLater(String branch, UUID expected, NewCommit options, Commit.Info info, Changes changes, Consumer<DatasetState> test) {
        if (expected != null) {
            refresh();
            head(branch, expected);
        }
        // An incorrect value would later delete all commits after this one, also the commits of other users.
        Blobs.requireCorrect(changes);
        int space = limit.claim(changes.statementsInMemory(), patience);
        boolean isQueued = false;
        try {
            var commit = write(saves::awaitTurn, () -> {
                saves.requireOpen();
                if (!canSaveLater(branch, options)) {
                    throw new VersionException(Code.INVALID, "The server cannot save this commit in the background.");
                }
                return change(branch, expected, options, info, state -> {
                    test.accept(state);
                    return changes;
                }, space);
            });
            isQueued = commit.isPresent();
            return commit;
        } finally {
            if (!isQueued) {
                limit.release(space);
            }
        }
    }

    /** Make a commit on a branch, or beside it. */
    public Optional<Commit> commit(String branch, UUID expected, NewCommit options, Commit.Info info,
                                   Function<DatasetState, Changes> edit) {
        return commit(branch, expected, options, info, null, edit);
    }

    /** @param operation the operation of the client, or null */
    public Optional<Commit> commit(String branch, UUID expected, NewCommit options, Commit.Info info, Operation operation,
                                   Function<DatasetState, Changes> edit) {
        if (operation != null && options.beside()) {
            throw new VersionException(Code.INVALID, "A commit beside a branch cannot have an operation.");
        }
        return write(operation, branch, () -> {
            boolean isInMemory = options.beside() ? temporary.containsKey(branch) && unsaved.containsKey(branchHead(branch))
                    || options.merged() != null && unsaved.containsKey(options.merged()) : temporary.containsKey(branch);
            // The first parent is the newest commit of the branch. For a usual branch, a different thread possibly still saves it.
            if (!isInMemory || !temporary.containsKey(branch)) {
                awaitSaves(branch, expected);
            } else if (options.merged() != null) {
                saves.awaitEnd(options.merged());
            }
        }, () -> change(branch, expected, options, info, edit, null));
    }

    /** @param space the claimed memory if a different thread saves the commit, or null */
    private Optional<Commit> change(String branch, UUID expected, NewCommit options, Commit.Info info, Function<DatasetState, Changes> edit, Integer space) {
        var merged = options.merged();
        var head = head(branch, expected);
        if (options.id() != null && commits.containsKey(options.id())) {
            throw new VersionException(Code.EXISTS, "The commit " + options.id() + " exists.");
        }
        if (merged != null && search.contains(List.of(head), merged)) {
            throw new VersionException(Code.INVALID, "The branch " + branch + " contains the commit " + merged);
        }
        if (options.reverts() != null) {
            requireContains(branch, head, options.reverts());
        }
        return commit(branch, merged == null ? List.of(head) : List.of(head, merged), options, info, edit.apply(state(head)), space);
    }

    /**
     * A graph of a different dataset.
     *
     * @param state  a state that contains the graph
     * @param stored its complete copy in the database
     */
    // [impl->dsn~graph-copies~2]
    record Copy(DatasetState state, Stored stored) {
    }

    /**
     * The change of a large graph between two commits, for a client that knows only the numbers of its statements.
     *
     * @param from the commit that the client expects as the newest commit of the branch
     */
    // [impl->dsn~replaced-graphs~1]
    public GraphChange replacement(UUID from, UUID to, Node name, int deletions, int additions) {
        var change = state(from).state(name).changesTo(state(to).state(name));
        if (change.isEmpty() || change.deletions().size() != deletions || change.additions().size() != additions) {
            throw new VersionException(Code.INVALID, "The merged commit does not contain this change of the graph " + name + ".");
        }
        return change;
    }

    /** Prepare graphs of one commit for a different dataset. */
    // [impl->dsn~graph-copies~2]
    Map<Node, Copy> copies(UUID id, Collection<Node> names) {
        if (saves.entry(id) != null) {
            lock.lock();
            try {
                saves.awaitEnd(id);
            } finally {
                lock.unlock();
            }
        }
        if (unsaved.containsKey(id)) {
            throw new VersionException(Code.INVALID, "The commit " + id + " is only in a temporary branch.");
        }
        var state = state(id);
        names.stream().filter(name -> !state.contains(name)).findFirst().ifPresent(name -> {
            throw new VersionException(Code.NOT_FOUND, "The commit " + id + " does not contain the graph " + name);
        });
        var copies = new HashMap<Node, Copy>();
        loader.stored(state, firstParents(commit(id), commit -> true, Integer.MAX_VALUE), names)
                .forEach((name, stored) -> copies.put(name, new Copy(state, stored)));
        return copies;
    }

    /** Make a commit that adds graphs of other datasets. The database does not store their content again. */
    // [impl->dsn~graph-copies~2]
    Commit commitCopies(String branch, UUID expected, UUID id, Commit.Info info, Operation operation, Map<Node, Copy> copies, Changes changes) {
        return write(operation, branch, () -> awaitSaves(branch, expected), () -> {
            var head = head(branch, expected);
            if (temporary.containsKey(branch)) {
                throw new VersionException(Code.INVALID, "A temporary branch cannot get graphs of a different dataset.");
            }
            if (id != null && commits.containsKey(id)) {
                throw new VersionException(Code.EXISTS, "The commit " + id + " exists.");
            }
            var before = state(head);
            copies.keySet().stream().filter(name -> before.contains(name) || changes.graphs().containsKey(name)).findFirst().ifPresent(name -> {
                throw new VersionException(Code.EXISTS, "The dataset contains the graph " + name);
            });
            var effective = before.effective(changes);
            checkGraphNames(effective);
            var sources = new HashMap<Node, DatasetState>();
            copies.forEach((name, copy) -> sources.put(name, copy.state()));
            var changed = before.apply(effective);
            var state = changed.withCopies(sources);
            var own = newCommit(new NewCommit(id, null, false), List.of(head), info, effective, changed);
            var graphs = Stream.concat(own.graphs().stream(), copies.keySet().stream().map(Node::toString)).toList();
            var commit = new Commit(own.id(), own.parents(), own.time(), own.author(), own.message(), graphs,
                    own.additions() + copies.keySet().stream().mapToLong(state::size).sum(), own.deletions(), own.objects(), null);
            state.names().stream().filter(loader::isVocabulary).forEach(name -> Vocabulary.add(state.graph(name)));
            store(Event.Type.BRANCH, branch, commit, effective, created(before, effective, state), copies, state);
            return commit;
        });
    }

    /** The changes that a request would make, and the commit that they apply to. */
    public record Trial(Commit head, Changes changes) {
    }

    /** Calculate the changes of a request, but make no commit. */
    // [impl->dsn~trial~3]
    public Trial attempt(String branch, UUID expected, Function<DatasetState, Changes> edit) {
        refreshForTrial(branch, expected, null);
        var head = head(branch, expected);
        var state = state(head);
        var requested = edit.apply(state);
        requireNew(state, requested);
        var changes = state.effective(requested);
        checkGraphNames(changes);
        return new Trial(commit(head), changes);
    }

    /** The test of the permissions comes before this. Thus the message does not tell that a hidden graph exists. */
    // [impl->dsn~created-graphs~1]
    private static void requireNew(DatasetState before, Changes changes) {
        changes.newGraphs().stream().filter(before::contains).findFirst().ifPresent(name -> {
            throw new VersionException(Code.INVALID, "The branch contains the graph " + name + ", thus a commit cannot create it.");
        });
    }

    private void requireContains(String branch, UUID head, UUID id) {
        if (commit(id).parents().isEmpty() || !search.contains(List.of(head), id)) {
            throw new VersionException(Code.INVALID, "The branch " + branch + " does not contain changes of the commit " + id);
        }
    }

    private UUID head(String branch, UUID expected) {
        var head = branchHead(branch);
        checkExpected(branch, expected, head);
        return head;
    }

    private static void checkExpected(String branch, UUID expected, UUID head) {
        if (expected != null && !expected.equals(head)) {
            throw new VersionException(Code.PRECONDITION_FAILED,
                    "The newest commit of the branch " + branch + " is " + head + ", and not " + expected);
        }
    }

    private Optional<Commit> commit(String branch, List<UUID> parents, NewCommit options, Commit.Info info, Changes changes, Integer space) {
        var before = state(parents.getFirst());
        requireNew(before, changes);
        var effective = before.effective(changes);
        checkGraphNames(effective);
        if (effective.isEmpty() && parents.size() == 1) {
            return Optional.empty();
        }
        var state = before.apply(effective);
        var commit = newCommit(options, parents, info, effective, state);
        effective.graphs().keySet().stream().filter(loader::isVocabulary).forEach(name -> Vocabulary.add(state.graph(name)));
        // A commit beside a branch has no name. Alone, it must not save the steps before it, for example if the rules reject a merge.
        if (options.beside() ? parents.stream().anyMatch(unsaved::containsKey) : temporary.containsKey(branch)) {
            return Optional.of(storeInMemory(branch, commit, effective, created(before, effective, state), before, state, options.beside()));
        }
        if (space != null) {
            storeLater(branch, commit, effective, created(before, effective, state), state, space);
            return Optional.of(commit);
        }
        var stored = stored(effective).keySet();
        store(options.beside() ? Event.Type.COMMIT : Event.Type.BRANCH, options.beside() ? "" : branch, commit, effective,
                created(before, effective, state), Map.of(), state);
        stored.forEach(state::hasSnapshotNow);
        writeSnapshots(branch, commit, state, effective);
        return Optional.of(commit);
    }

    // [impl->dsn~background-saving~2]
    private void storeLater(String branch, Commit commit, Changes changes, Map<Node, GraphState> created, DatasetState state, int space) {
        var event = new Event(Event.Type.BRANCH, branch, commit.id(), commit, commit.time(), commit.author());
        saves.add(new SaveQueue.Entry(new EventLog.Entry(event, changes, created, Map.of(), Map.of()), state, moves.get(branch).floorEntry(event.time()), space));
        publish(event);
        states.put(commit.id(), state, heads());
    }

    /**
     * Tell if the database contains a commit.
     *
     * @param wait the time to wait for the end of the save
     */
    // [impl->dsn~saving-state~1]
    public SaveQueue.Saving saving(UUID id, Duration wait) {
        long end = System.nanoTime() + wait.toNanos();
        while (true) {
            var found = saves.find(id);
            if (found == null) {
                if (commits.containsKey(id) && unsaved.containsKey(id)) {
                    throw new VersionException(Code.INVALID, "The commit " + id + " is only in a temporary branch.");
                }
                return new SaveQueue.Saving(commit(id).id(), SaveQueue.State.SAVED, null);
            }
            if (found.state() != SaveQueue.State.SAVING || System.nanoTime() >= end) {
                return found;
            }
            // The request of the commit is possibly at its start, and has no entry in the queue. Thus there is no signal for this wait.
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(50));
        }
    }

    public SaveQueue saves() {
        return saves;
    }

    /** Somebody deleted the dataset. */
    // [impl->dsn~background-saving~2]
    void close() {
        lock.lock();
        try {
            saves.close("Somebody deleted the dataset.");
            log.discardUnsaved(unsaved.keySet());
        } finally {
            lock.unlock();
        }
    }

    /** Write the snapshots in a different thread. The commit is permanent without them. */
    // [impl->dsn~snapshots~4]
    private void writeSnapshots(String branch, Commit commit, DatasetState state, Changes changes) {
        var graphs = changes.graphs().keySet().stream().filter(state::needsSnapshot).toList();
        if (graphs.isEmpty()) {
            return;
        }
        synchronized (waiting) {
            graphs.forEach(name -> waiting.put(new Waiting(branch, name), new Pending(commit.id(), state)));
            if (!writesSnapshots) {
                writesSnapshots = true;
                Thread.ofVirtual().name("snapshots").start(this::writeWaitingSnapshots);
            }
        }
    }

    private void writeWaitingSnapshots() {
        while (true) {
            Map.Entry<Waiting, Pending> next;
            synchronized (waiting) {
                var first = waiting.entrySet().iterator();
                if (!first.hasNext()) {
                    writesSnapshots = false;
                    return;
                }
                next = Map.entry(first.next().getKey(), waiting.values().iterator().next());
                waiting.remove(next.getKey());
            }
            var commit = next.getValue().commit();
            var state = next.getValue().state();
            try {
                log.writeSnapshot(commit, next.getKey().graph(), state.state(next.getKey().graph()));
                state.hasSnapshotNow(next.getKey().graph());
            } catch (RuntimeException | Error e) {
                // The other graphs must get their snapshots, for example also after a lack of memory.
                LOG.warn("The server did not write a snapshot of the commit {}", commit, e);
            }
        }
    }

    /** Forget the states that cannot get a graph from the database. The next request calculates them again. */
    // [impl->dsn~graph-files~3]
    void forgetMissing() {
        states.removeMissing();
    }

    /** Times never go back, also when the clock of the computer goes back. */
    private Instant now() {
        var now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        return now.isBefore(lastTime) ? lastTime : now;
    }

    /** @param state the state after the changes */
    private Commit newCommit(NewCommit options, List<UUID> parents, Commit.Info info, Changes changes, DatasetState state) {
        var objects = Summary.of(changes, state);
        var time = now();
        var graphs = changes.graphs().keySet().stream().map(node -> Quad.isDefaultGraph(node) ? Commit.DEFAULT_GRAPH : node.toString()).toList();
        return new Commit(options.id() == null ? Uuid7.create(time) : options.id(), parents, time, info.author(), info.message(), graphs,
                changes.additions(), changes.deletions(), objects, options.reverts());
    }

    private static Map<Node, GraphState> created(DatasetState before, Changes changes, DatasetState after) {
        return changes.graphs().keySet().stream().filter(name -> !before.contains(name)).collect(Collectors.toMap(name -> name, after::state));
    }

    private void store(Event.Type type, String name, Commit commit, Changes changes, DatasetState state) {
        store(type, name, commit, changes, Map.of(), Map.of(), state);
    }

    private void store(Event.Type type, String name, Commit commit, Changes changes, Map<Node, GraphState> created, Map<Node, Copy> copies,
                       DatasetState state) {
        var event = new Event(type, name, commit.id(), commit, commit.time(), commit.author());
        var heads = heads();
        heads.add(commit.id());
        states.put(commit.id(), state, heads);
        try {
            append(event, changes, created, copies, Set.of());
        } catch (RuntimeException e) {
            states.remove(List.of(commit.id()));
            throw e;
        }
    }

    /** Make an event visible to readers. */
    private void publish(Event event) {
        if (event.commit() != null) {
            add(event.commit());
        }
        lastTime = event.time().isAfter(lastTime) ? event.time() : lastTime;
        if (event.type() == Event.Type.COMMIT) {
            states.keepHeads(heads());
            return;
        }
        if (event.type() == Event.Type.PURGE) {
            var deleted = commitsOnlyIn(event.name());
            forget(deleted);
        }
        if (event.type() != Event.Type.TAG && event.target() == null) {
            moves.remove(event.name());
        } else if (event.type() == Event.Type.BRANCH) {
            moves.computeIfAbsent(event.name(), name -> new ConcurrentSkipListMap<>()).put(event.time(), event.target());
        }
        var names = new TreeMap<>(event.type() == Event.Type.TAG ? tags : branches);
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
        states.keepHeads(heads());
    }

    /** The commits that a server can delete together with a branch, because no other branch and no tag contains them. */
    // [impl->dsn~delete-data~3]
    private Set<UUID> commitsOnlyIn(String branch) {
        var kept = new HashSet<UUID>();
        Stream.concat(branches.entrySet().stream().filter(entry -> !entry.getKey().equals(branch)), tags.entrySet().stream())
                .forEach(entry -> addAncestors(entry.getValue(), kept));
        var deleted = ancestors(branches.get(branch));
        deleted.removeAll(kept);
        // A commit without a name can have a deleted parent. The server cannot calculate its data later.
        var others = new ArrayList<>(commits.values());
        others.removeIf(commit -> kept.contains(commit.id()));
        while (others.removeIf(commit -> deleted.contains(commit.id()) || commit.parents().stream().anyMatch(deleted::contains) && deleted.add(commit.id()))) {
            // Repeat until there is no such commit.
        }
        return deleted;
    }

    private void setName(Event.Type type, String name, UUID target, String author) {
        if (type == Event.Type.BRANCH && temporary.containsKey(name)) {
            temporary.get(name).head = target;
            return;
        }
        var event = new Event(type, name, target, null, now(),
                new Commit.Info(author, null).author());
        append(event, null, Set.of());
    }

    public Commit createBranch(String name, Selector from, String author) {
        return write(saves::awaitEmpty, () -> createName(Event.Type.BRANCH, branches, name, from, author));
    }

    public Commit createTag(String name, Selector target, String author) {
        return write(saves::awaitEmpty, () -> createName(Event.Type.TAG, tags, name, target, author));
    }

    private Commit createName(Event.Type type, Map<String, UUID> names, String name, Selector selector, String author) {
        checkName(name);
        if (name.startsWith(Selector.TEMPORARY)) {
            throw new VersionException(Code.INVALID, "Only the server can make a name that starts with " + Selector.TEMPORARY);
        }
        if (names.containsKey(name)) {
            throw new VersionException(Code.EXISTS, "The name " + name + " exists.");
        }
        var commit = resolve(selector);
        setName(type, name, commit.id(), author);
        return commit;
    }

    /**
     * Delete a branch. A temporary branch always disappears with its data.
     *
     * @param withData if true, also delete all commits that no other branch and no tag contains. Nobody can read them again.
     * @return the deleted commits
     */
    public Set<UUID> deleteBranch(String name, boolean withData, String author) {
        return deleteBranch(name, withData, false, author);
    }

    /** @param withUnsaved if true, also delete the unsaved work that needs the deleted commits. If not, such work stops the deletion. */
    // [impl->dsn~delete-data~3]
    public Set<UUID> deleteBranch(String name, boolean withData, boolean withUnsaved, String author) {
        return write(() -> {
            if (!temporary.containsKey(name)) {
                saves.awaitEmpty();
            }
        }, () -> {
            if (temporary.containsKey(name)) {
                return discard(name);
            }
            target(branches, "branch", name);
            if (name.equals(Selector.MAIN)) {
                throw new VersionException(Code.INVALID, "You cannot delete the branch main.");
            }
            if (!withData) {
                setName(Event.Type.BRANCH, name, null, author);
                return Set.of();
            }
            var deleted = commitsOnlyIn(name);
            if (!withUnsaved) {
                requireNoUnsavedWork(name, deleted);
            }
            append(new Event(Event.Type.PURGE, name, null, null, now(), new Commit.Info(author, null).author()), null, deleted);
            return deleted;
        });
    }

    /** A branch without unsaved commits contains no work. Thus it does not stop the deletion. */
    // [impl->dsn~delete-data~3]
    private void requireNoUnsavedWork(String name, Set<UUID> deleted) {
        var edits = temporary.values().stream().filter(edit -> unsaved.containsKey(edit.head) && deleted.contains(edit.head)).toList();
        if (!edits.isEmpty()) {
            long last = edits.stream().mapToLong(edit -> System.nanoTime() - edit.lastUse).min().orElseThrow();
            throw new VersionException(Code.IN_USE, "The deletion would destroy unsaved work in " + edits.size() + (edits.size() == 1 ? " temporary branch" : " temporary branches")
                    + ". The last use was " + Duration.ofNanos(last).toMinutes() + " minutes ago. Save or discard this work first. The server discards it after a longer time without a use."
                    + " The parameter unsaved=true deletes the branch " + name + " together with this work.");
        }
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

    /**
     * The changes of a merge or a revert that the client can complete.
     *
     * @param kept the graphs that both sides changed in different ways, and that the client must merge
     */
    public record MergeTrial(MergeResult result, Commit head, Commit from, List<UUID> bases, Changes changes, Set<Node> kept) {
    }

    /** Merge a version into a branch. If there are conflicts, the branch does not change. */
    public Merged merge(String into, Selector from, UUID expected, Commit.Info info) {
        return merge(into, from, expected, info, null);
    }

    /** @param operation the operation of the client, or null */
    public Merged merge(String into, Selector from, UUID expected, Commit.Info info, Operation operation) {
        var version = new Selector[] {from};
        return write(operation, into, () -> {
            if (temporary.containsKey(into)) {
                version[0] = awaitSaved(from);
            } else {
                awaitSaves(into, expected);
            }
        }, () -> {
            var trial = calculateMerge(into, version[0], expected, List.of());
            return switch (trial.result()) {
                case NOTHING_TO_DO -> new Merged(trial.result(), trial.head());
                case MOVED_BRANCH -> {
                    var inMemory = unsaved.get(trial.from().id());
                    setName(Event.Type.BRANCH, into, trial.from().id(), info.author());
                    if (inMemory != null && !temporary.containsKey(into)) {
                        writeSnapshots(into, trial.from(), state(trial.from().id()), inMemory.changes());
                    }
                    yield new Merged(trial.result(), trial.from());
                }
                case NEW_COMMIT -> new Merged(trial.result(),
                        commit(into, List.of(trial.head().id(), trial.from().id()), NewCommit.DEFAULT, info, trial.changes(), null).orElseThrow());
            };
        });
    }

    /**
     * Calculate a merge, but do not change the branch.
     *
     * @param ours the start of graph names. If both sides changed such a graph, the merge keeps the graph of the
     *             branch and reports no conflict. The client must find the correct content.
     */
    // [impl->dsn~trial~3]
    public MergeTrial attemptMerge(String into, Selector from, UUID expected, List<String> ours) {
        refreshForTrial(into, expected, from);
        return calculateMerge(into, from, expected, ours);
    }

    private MergeTrial calculateMerge(String into, Selector from, UUID expected, List<String> ours) {
        var head = head(into, expected);
        var theirs = resolve(from);
        var bases = mergeBases(head, theirs.id());
        // A user saves a temporary branch as one step. Thus the history and a revert do not show each unsaved commit.
        var inMemory = unsaved.get(theirs.id());
        // A client can make this one step itself: a merge beside the branch.
        boolean isOneStep = inMemory != null && inMemory.beside() && theirs.parents().size() > 1 && theirs.parents().getFirst().equals(head);
        boolean saves = inMemory != null && !isOneStep && !temporary.containsKey(into);
        if (bases.contains(theirs.id()) || bases.contains(head) && !saves) {
            var result = bases.contains(theirs.id()) ? MergeResult.NOTHING_TO_DO : MergeResult.MOVED_BRANCH;
            return new MergeTrial(result, commit(head), theirs, bases, new Changes(), Set.of());
        }
        var conflicts = new ArrayList<Conflict>();
        Merge.Result merged = null;
        for (var base : bases) {
            var result = Merge.merge(state(base), state(head), state(theirs.id()), ours, conflicts);
            merged = merged == null ? result : Merge.combine(merged, result, conflicts);
        }
        rejectConflicts("The two versions changed the same data in different ways.", conflicts);
        return new MergeTrial(MergeResult.NEW_COMMIT, commit(head), theirs, bases, merged.changes(), merged.kept());
    }

    private static void rejectConflicts(String message, List<Conflict> conflicts) {
        if (!conflicts.isEmpty()) {
            throw new VersionException(Code.MERGE_CONFLICT, message, conflicts.stream().distinct().toList());
        }
    }

    /** Find the common ancestors that are not ancestors of a different common ancestor. */
    private List<UUID> mergeBases(UUID a, UUID b) {
        var bases = search.find(a, b);
        if (bases.isEmpty()) {
            throw new VersionException(Code.INVALID, "The two versions have no common commit.");
        }
        return bases;
    }

    /** Test if a commit is in the history of a version. A commit is also in its own history. */
    public boolean contains(Selector version, UUID id) {
        return search.contains(List.of(resolve(version).id()), id);
    }

    /**
     * Find the branch for which somebody made a commit. This is the first branch that had it in its own line of commits. Other branches can get the
     * same commit later: they start from it, or a merge only moves them.
     *
     * @return the branch, or an empty result if no branch that exists now has the commit in its own line
     */
    // [impl->dsn~commit-origin~1]
    public Optional<String> origin(UUID id) {
        var commit = commit(id);
        return moves.entrySet().stream().map(entry -> Map.entry(entry.getKey(), firstMove(entry.getValue().tailMap(commit.time(), true), commit)))
                .filter(entry -> entry.getValue().isPresent())
                .min(Comparator.<Map.Entry<String, Optional<Instant>>, Instant>comparing(entry -> entry.getValue().orElseThrow()).thenComparing(Map.Entry::getKey)).map(Map.Entry::getKey);
    }

    /** The first time at which the line of a branch contained a commit. */
    private Optional<Instant> firstMove(SortedMap<Instant, UUID> moves, Commit commit) {
        var known = new HashSet<UUID>();
        for (var move : moves.entrySet()) {
            for (var next = commits.get(move.getValue()); next != null && known.add(next.id()); next = firstParent(next)) {
                if (next.id().equals(commit.id())) {
                    return Optional.of(move.getKey());
                }
                if (next.time().isBefore(commit.time())) {
                    break;
                }
            }
        }
        return Optional.empty();
    }

    /** Test if a commit is in the history of one of the branches. */
    public boolean isInBranch(UUID id) {
        return search.contains(branches.values(), id);
    }

    private HashSet<UUID> ancestors(UUID start) {
        var found = new HashSet<UUID>();
        addAncestors(start, found);
        return found;
    }

    private void addAncestors(UUID start, Set<UUID> found) {
        var next = new ArrayDeque<UUID>(List.of(start));
        while (!next.isEmpty()) {
            var id = next.pop();
            if (found.add(id)) {
                next.addAll(commit(id).parents());
            }
        }
    }

    /** Undo the changes of one commit with a new commit. */
    // [impl->dsn~revert-link~1]
    public Optional<Commit> revert(String branch, UUID id, UUID expected, Commit.Info info, List<RevertChoice> choices) {
        return write(() -> {
            if (!temporary.containsKey(branch)) {
                awaitSaves(branch, expected);
            }
        }, () -> {
            var trial = calculateRevert(branch, id, expected, List.of(), choices);
            return commit(branch, List.of(trial.head().id()), new NewCommit(null, null, false, id), info, trial.changes(), null);
        });
    }

    /** Calculate a revert, but do not change the branch. The parameter "ours" has the same meaning as for a merge. */
    // [impl->dsn~trial~3]
    public MergeTrial attemptRevert(String branch, UUID id, UUID expected, List<String> ours, List<RevertChoice> choices) {
        refreshForTrial(branch, expected, null);
        return calculateRevert(branch, id, expected, ours, choices);
    }

    private MergeTrial calculateRevert(String branch, UUID id, UUID expected, List<String> ours, List<RevertChoice> choices) {
        var head = head(branch, expected);
        requireContains(branch, head, id);
        var before = firstParent(commit(id));
        var conflicts = new ArrayList<Conflict>();
        var result = Merge.revert(state(id), state(head), state(before.id()), ours, choices, conflicts);
        rejectConflicts("Later commits changed the same data.", conflicts);
        return new MergeTrial(MergeResult.NEW_COMMIT, commit(head), before, List.of(id), result.changes(), result.kept());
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
