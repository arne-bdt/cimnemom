package io.github.arnebdt.cimnemom.store;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.ToLongFunction;

/**
 * Searches in the graph of the commits. Each commit has a larger number than its parents. Thus a search from new to old finds all children of
 * a commit before the commit itself, and it does not read the older history.
 */
// [impl->dsn~merge-search~1]
final class MergeBases {

    private static final int OURS = 1;
    private static final int THEIRS = 2;
    private static final int COMMON = OURS | THEIRS;
    /** A different common commit contains this commit. */
    private static final int OLDER = 4;

    private final ToLongFunction<UUID> numbers;
    private final Function<UUID, List<UUID>> parents;

    /**
     * @param numbers the number of a commit
     * @param parents the parents of a commit
     */
    MergeBases(ToLongFunction<UUID> numbers, Function<UUID, List<UUID>> parents) {
        this.numbers = numbers;
        this.parents = parents;
    }

    private record Entry(UUID id, long number) {
    }

    private static PriorityQueue<Entry> fromNewToOld() {
        return new PriorityQueue<>(Comparator.comparingLong(Entry::number).reversed());
    }

    /** Find the common commits that are not in the history of a different common commit. The result has the sequence of the identifiers. */
    List<UUID> find(UUID ours, UUID theirs) {
        var marks = new HashMap<UUID, Integer>();
        var next = fromNewToOld();
        var bases = new ArrayList<UUID>();
        // The number of the waiting commits that can still lead to a result.
        int open = mark(ours, OURS, marks, next) + mark(theirs, THEIRS, marks, next);
        while (open > 0) {
            var id = next.remove().id();
            int mark = marks.get(id);
            if ((mark & OLDER) == 0) {
                open--;
                if (mark == COMMON) {
                    bases.add(id);
                    mark |= OLDER;
                }
            }
            for (var parent : parents.apply(id)) {
                open += mark(parent, mark, marks, next);
            }
        }
        return bases.stream().sorted().toList();
    }

    /** @return the change of the number of open commits */
    private int mark(UUID id, int mark, HashMap<UUID, Integer> marks, PriorityQueue<Entry> next) {
        var before = marks.get(id);
        int now = before == null ? mark : before | mark;
        marks.put(id, now);
        if (before == null) {
            next.add(new Entry(id, numbers.applyAsLong(id)));
            return (now & OLDER) == 0 ? 1 : 0;
        }
        return (before & OLDER) == 0 && (now & OLDER) != 0 ? -1 : 0;
    }

    /** Test if one of the versions contains a commit. A commit is also in its own history. */
    boolean contains(Collection<UUID> versions, UUID id) {
        long number = numbers.applyAsLong(id);
        var known = new HashSet<UUID>();
        var next = new ArrayList<UUID>(versions);
        while (!next.isEmpty()) {
            var commit = next.removeLast();
            if (commit.equals(id)) {
                return true;
            }
            if (numbers.applyAsLong(commit) > number && known.add(commit)) {
                next.addAll(parents.apply(commit));
            }
        }
        return false;
    }
}
