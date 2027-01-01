package io.github.arnebdt.cimnemom.core.store;

import static io.github.arnebdt.cimnemom.core.store.Graphs.graph;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Scenario 2 without its check: two people save at the same moment, 1,000 times. */
class SameMomentTest {

    private static final String BOTH_CLOSED = ":l1 :open false . :l2 :open false .";

    private static Entries entries(UUID version) {
        return Entries.of(List.of(new Entry("SSH", Instant.MIN, Instant.MAX, version)));
    }

    private static UUID write(Store store, String turtle) {
        var id = UUID.randomUUID();
        store.write(new NewVersion(id, "SSH", graph(turtle), Set.of(), null));
        return id;
    }

    @Test
    void onePersonIsFirst(@TempDir Path folder) throws Exception {
        var database = TestDatabase.create();
        try (var source = database.connect(); var store = new Store(source, folder, ForkJoinPool.commonPool()); var people = Executors.newFixedThreadPool(2)) {
            var start = entries(write(store, BOTH_CLOSED));
            var ada = entries(write(store, BOTH_CLOSED.replace(":l1 :open false", ":l1 :open true")));
            var ben = entries(write(store, BOTH_CLOSED.replace(":l2 :open false", ":l2 :open true")));
            var barrier = new CyclicBarrier(2);
            int adaWasFirst = 0;
            for (int round = 0; round < 1000; round++) {
                var history = UUID.randomUUID();
                store.save(store.newest(history), start, UUID.randomUUID(), "Ines", "", Store.Addition.NONE);
                var before = store.newest(history);
                var results = people.invokeAll(List.of(save(store, before, ada, "Ada", barrier), save(store, before, ben, "Ben", barrier)));
                var adaNumber = results.getFirst().get();
                var benNumber = results.getLast().get();
                assertThat(Set.of(adaNumber, benNumber)).as("one save succeeds, and the other person sees its state").isEqualTo(Set.of(2, -2));
                adaWasFirst += adaNumber == 2 ? 1 : 0;

                // The second person merges again. Now both breakers are open.
                var merge = Merge.of(start, store.newest(history).entries(), adaNumber == 2 ? ben : ada, store::graph, Map.of());
                assertThat(merge.conflicts()).isEmpty();
                assertThat(merge.versions()).singleElement().satisfies(version -> assertThat(version.graph().isIsomorphicWith(graph(BOTH_CLOSED.replace("false", "true")))).isTrue());
                assertThat(store.changes(history)).hasSize(2);
            }
            assertThat(adaWasFirst).as("the test has real races").isBetween(1, 999);
        }
    }

    /** The result is the number of the change, or the negative number of the newest state if it was too late. */
    private static Callable<Integer> save(Store store, State before, Entries after, String who, CyclicBarrier barrier) {
        return () -> {
            barrier.await();
            try {
                return store.save(before, after, UUID.randomUUID(), who, "", Store.Addition.NONE).number();
            } catch (OutdatedException e) {
                return -e.newest().number();
            }
        };
    }
}
