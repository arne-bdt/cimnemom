package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.version.DatasetState;
import java.util.Collection;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The states of a dataset that are in memory now. The database can supply each of them again. */
// [impl->dsn~old-states~3]
final class States {

    private static final int OLD_STATES = 16;

    private static final class Held {
        private final DatasetState state;
        /** The time of the last use, from {@link System#nanoTime}. */
        private volatile long lastUse = System.nanoTime();

        private Held(DatasetState state) {
            this.state = state;
        }
    }

    private final Map<UUID, Held> states = new ConcurrentHashMap<>();

    /** Get a state for a request, or null. */
    DatasetState get(UUID commit) {
        var held = states.get(commit);
        if (held == null) {
            return null;
        }
        held.lastUse = System.nanoTime();
        return held.state;
    }

    /** Keep a state. Of the states that no branch points to, only the last used ones stay. */
    void put(UUID commit, DatasetState state, Collection<UUID> heads) {
        states.put(commit, new Held(state));
        keepHeads(heads);
    }

    void keepHeads(Collection<UUID> heads) {
        if (states.size() <= OLD_STATES) {
            return;
        }
        long now = System.nanoTime();
        states.entrySet().stream().filter(entry -> !heads.contains(entry.getKey()))
                .sorted(Comparator.comparingLong(entry -> now - entry.getValue().lastUse))
                .skip(OLD_STATES).map(Map.Entry::getKey).toList().forEach(states::remove);
    }

    void remove(Collection<UUID> commits) {
        commits.forEach(states::remove);
    }

    void removeMissing() {
        states.values().removeIf(held -> held.state.isMissingGraph());
    }

    /** Keep only the states of these commits. */
    void keepOnly(Collection<UUID> commits) {
        states.keySet().retainAll(commits);
    }

    boolean contains(UUID commit) {
        return states.containsKey(commit);
    }

    boolean isEmpty() {
        return states.isEmpty();
    }
}
