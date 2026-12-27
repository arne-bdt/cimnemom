package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class MergeBasesTest {

    /** The parents of each commit. The position in the list is the number of the commit. */
    private final Map<UUID, List<UUID>> parents = new HashMap<>();
    private final List<UUID> commits = new ArrayList<>();
    private final Map<UUID, Long> numbers = new HashMap<>();
    private final AtomicInteger reads = new AtomicInteger();
    private final MergeBases search = new MergeBases(numbers::get, id -> {
        reads.incrementAndGet();
        return parents.get(id);
    });

    private UUID add(UUID id, List<UUID> before) {
        numbers.put(id, (long) commits.size());
        commits.add(id);
        parents.put(id, before);
        return id;
    }

    private Set<UUID> ancestors(UUID start) {
        var found = new HashSet<UUID>();
        var next = new ArrayDeque<>(List.of(start));
        while (!next.isEmpty()) {
            var id = next.pop();
            if (found.add(id)) {
                next.addAll(parents.get(id));
            }
        }
        return found;
    }

    /** The simple calculation that reads the complete history. */
    private List<UUID> complete(UUID a, UUID b) {
        var common = ancestors(a);
        common.retainAll(ancestors(b));
        var bases = new HashSet<>(common);
        common.forEach(id -> parents.get(id).forEach(bases::remove));
        return bases.stream().sorted().toList();
    }

    // [utest->dsn~merge-search~1]
    @Test
    void theResultIsTheSameAsWithTheCompleteHistory() {
        int several = 0;
        for (int seed = 0; seed < 400; seed++) {
            var random = new Random(seed);
            parents.clear();
            commits.clear();
            numbers.clear();
            // The identifiers have no sequence. A client can select them.
            int size = 2 + random.nextInt(60);
            int width = 1 + random.nextInt(12);
            for (int i = 0; i < size; i++) {
                var before = new HashSet<UUID>();
                for (int n = i == 0 ? 0 : random.nextInt(3) == 0 ? 2 : 1; n > 0; n--) {
                    before.add(commits.get(Math.max(0, i - 1 - random.nextInt(width))));
                }
                add(new UUID(random.nextLong(), random.nextLong()), List.copyOf(before));
            }
            for (int i = 0; i < 60; i++) {
                var a = commits.get(random.nextInt(size));
                var b = commits.get(random.nextInt(size));
                var expected = complete(a, b);
                several += expected.size() > 1 ? 1 : 0;
                assertThat(search.find(a, b)).as("seed " + seed).isEqualTo(expected);
                assertThat(search.contains(List.of(a), b)).as("seed " + seed).isEqualTo(ancestors(a).contains(b));
            }
        }
        // Without such cases, the comparison proves too little.
        assertThat(several).isGreaterThan(300);
    }

    // [utest->dsn~merge-search~1]
    @Test
    void theSearchDoesNotReadTheOldHistory() {
        var main = add(UUID.randomUUID(), List.of());
        for (int i = 0; i < 100_000; i++) {
            main = add(UUID.randomUUID(), List.of(main));
        }
        var base = main;
        var study = add(UUID.randomUUID(), List.of(base));
        for (int i = 0; i < 10; i++) {
            main = add(UUID.randomUUID(), List.of(main));
        }
        assertThat(search.find(main, study)).containsExactly(base);
        assertThat(search.contains(List.of(main), base)).isTrue();
        assertThat(search.contains(List.of(main), study)).isFalse();
        assertThat(reads.get()).isLessThan(50);
    }
}
