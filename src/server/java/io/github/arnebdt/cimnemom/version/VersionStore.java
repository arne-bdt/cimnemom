package io.github.arnebdt.cimnemom.version;

import io.github.arnebdt.cimnemom.version.CommitLog.Event;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException.Conflict;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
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
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;

/**
 * All versions of one dataset. Each change makes a commit. Commits never change.
 *
 * <p>Many threads can read at the same time, also during a change. Only one thread at a time can make a change.
 */
public final class VersionStore implements AutoCloseable {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,254}");
    private static final int OLD_STATES_IN_MEMORY = 16;

    private final CommitLog log;
    private final Clock clock;
    private final Map<UUID, Commit> commits = new ConcurrentHashMap<>();
    private volatile SortedMap<String, UUID> branches = new TreeMap<>();
    private volatile SortedMap<String, UUID> tags = new TreeMap<>();
    /** For each branch, the commit that it pointed to after each event. */
    private final Map<String, ConcurrentSkipListMap<Instant, UUID>> moves = new ConcurrentHashMap<>();
    private Instant lastTime = Instant.EPOCH;
    private final Map<UUID, DatasetState> headStates = new ConcurrentHashMap<>();
    private final Map<UUID, DatasetState> oldStates = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, DatasetState> eldest) {
            return size() > OLD_STATES_IN_MEMORY;
        }
    };

    public VersionStore(Path directory, Clock clock) throws IOException {
        this.clock = clock;
        this.log = new CommitLog(directory);
        log.events().forEach(this::publish);
        if (branches.isEmpty() && commits.isEmpty()) {
            var first = newCommit(List.of(), new Commit.Info("cimnemom", "Create the dataset"), new Changes());
            store(Event.Type.BRANCH, Selector.MAIN, first, new Changes(), DatasetState.EMPTY);
        }
        branches.values().forEach(this::state);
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
        if (commit == null) {
            throw new VersionException(Code.NOT_FOUND, "There is no commit " + id);
        }
        return commit;
    }

    /** Find the commit that the selector points to. */
    // [impl->dsn~version-selection~2]
    public Commit resolve(Selector selector) {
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
    // [impl->dsn~old-states~1]
    public DatasetState state(UUID id) {
        var patches = new ArrayDeque<UUID>();
        DatasetState state = null;
        for (var commit = commit(id); commit != null && state == null; commit = firstParent(commit)) {
            state = cached(commit.id());
            if (state == null) {
                patches.push(commit.id());
            }
        }
        if (patches.isEmpty()) {
            return state;
        }
        state = state == null ? DatasetState.EMPTY : state;
        for (var commit : patches) {
            state = state.apply(log.readPatch(commit));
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
        return log.readPatch(commit(id).id());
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
    public synchronized Optional<Commit> commit(String branch, UUID expected, Commit.Info info,
                                                Function<DatasetState, Changes> edit) {
        var head = target(branches, "branch", branch);
        checkExpected(branch, expected, head);
        return commit(branch, List.of(head), info, edit.apply(state(head)));
    }

    private static void checkExpected(String branch, UUID expected, UUID head) {
        if (expected != null && !expected.equals(head)) {
            throw new VersionException(Code.PRECONDITION_FAILED,
                    "The newest commit of the branch " + branch + " is " + head + ", and not " + expected);
        }
    }

    private Optional<Commit> commit(String branch, List<UUID> parents, Commit.Info info, Changes changes) {
        var before = state(parents.getFirst());
        var effective = before.effective(changes);
        if (effective.isEmpty() && parents.size() == 1) {
            return Optional.empty();
        }
        ModelHeaders.update(before, effective, now());
        effective = before.effective(effective);
        var commit = newCommit(parents, info, effective);
        store(Event.Type.BRANCH, branch, commit, effective, before.apply(effective));
        return Optional.of(commit);
    }

    /** Times never go back, also when the clock of the computer goes back. */
    private Instant now() {
        var now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        return now.isBefore(lastTime) ? lastTime : now;
    }

    private Commit newCommit(List<UUID> parents, Commit.Info info, Changes changes) {
        var time = now();
        var graphs = changes.graphs().keySet().stream().map(Node::toString).toList();
        return new Commit(Uuid7.create(time), parents, time, info.author(), info.message(), graphs,
                changes.additions(), changes.deletions());
    }

    private void store(Event.Type type, String name, Commit commit, Changes changes, DatasetState state) {
        var event = new Event(type, name, commit.id(), commit, commit.time(), commit.author());
        log.append(event, changes);
        headStates.put(commit.id(), state);
        publish(event);
    }

    /** Make an event visible to readers. */
    private void publish(Event event) {
        if (event.commit() != null) {
            commits.put(event.commit().id(), event.commit());
        }
        lastTime = event.time().isAfter(lastTime) ? event.time() : lastTime;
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
        // The states of all branches stay in memory. The other states can go.
        headStates.forEach((id, state) -> {
            if (!names.containsValue(id)) {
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
        log.append(event, null);
        publish(event);
        if (type == Event.Type.BRANCH && target != null) {
            headStates.put(target, state(target));
        }
    }

    public synchronized Commit createBranch(String name, Selector from, String author) {
        return createName(Event.Type.BRANCH, branches, name, from, author);
    }

    public synchronized Commit createTag(String name, Selector target, String author) {
        return createName(Event.Type.TAG, tags, name, target, author);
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

    public synchronized void deleteBranch(String name, String author) {
        target(branches, "branch", name);
        if (name.equals(Selector.MAIN)) {
            throw new VersionException(Code.INVALID, "You cannot delete the branch main.");
        }
        setName(Event.Type.BRANCH, name, null, author);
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

    /** Merge a version into a branch. If there are conflicts, the branch does not change. */
    public synchronized Merged merge(String into, Selector from, UUID expected, Commit.Info info) {
        var ours = target(branches, "branch", into);
        checkExpected(into, expected, ours);
        var theirs = resolve(from).id();
        var bases = mergeBases(ours, theirs);
        if (bases.contains(theirs)) {
            return new Merged(MergeResult.NOTHING_TO_DO, commit(ours));
        }
        if (bases.contains(ours)) {
            setName(Event.Type.BRANCH, into, theirs, info.author());
            return new Merged(MergeResult.MOVED_BRANCH, commit(theirs));
        }
        var conflicts = new ArrayList<Conflict>();
        Changes changes = null;
        for (var base : bases) {
            var result = state(ours).effective(Merge.merge(state(base), state(ours), state(theirs), conflicts));
            changes = changes == null ? result : Merge.combine(state(ours), changes, result, conflicts);
        }
        rejectConflicts("The two versions changed the same data in different ways.", conflicts);
        return new Merged(MergeResult.NEW_COMMIT, commit(into, List.of(ours, theirs), info, changes).orElseThrow());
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
    public synchronized Optional<Commit> revert(String branch, UUID id, UUID expected, Commit.Info info) {
        var head = target(branches, "branch", branch);
        checkExpected(branch, expected, head);
        var commit = commit(id);
        if (commit.parents().isEmpty() || !ancestors(head).contains(id)) {
            throw new VersionException(Code.INVALID, "The branch " + branch + " does not contain changes of the commit " + id);
        }
        var conflicts = new ArrayList<Conflict>();
        var before = state(commit.parents().getFirst());
        var changes = Merge.merge(state(id), state(head), before, conflicts);
        rejectConflicts("Later commits changed the same data.", conflicts);
        return commit(branch, List.of(head), info, changes);
    }

    /** A graph name from a request. */
    public static Node graphName(String iri) {
        if (iri == null || !iri.matches("[A-Za-z][A-Za-z0-9+.-]*:[^\\s<>\"{}|\\\\^`]+")) {
            throw new VersionException(Code.INVALID, "The name of a graph must be an absolute IRI: " + iri);
        }
        return NodeFactory.createURI(iri);
    }

    @Override
    public synchronized void close() throws IOException {
        log.close();
    }
}
