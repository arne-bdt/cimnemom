package io.github.arnebdt.cimnemom.version;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.settings.WorkSettings;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.IntStream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.ValueSource;

// [utest->dsn~graph-tasks~2]
@ParameterizedClass(name = "{0} threads")
@ValueSource(ints = {1, 2, 8, 64})
class GraphTasksTest {

    private static final List<Integer> ITEMS = IntStream.range(0, 50).boxed().toList();

    @Parameter
    private int threads;

    @AfterAll
    static void useDefaults() {
        GraphTasks.configure(WorkSettings.defaults());
    }

    @BeforeEach
    void configure() {
        GraphTasks.configure(new WorkSettings(threads, null, null, null, null, null));
    }

    @Test
    void theFirstGraphOfEachSeriesComesFirst() {
        var names = IntStream.range(10, 40).boxed().flatMap(day -> List.of("urn:a", "urn:b").stream()
                .map(series -> NodeFactory.createURI(series + ":202601" + day + "T000000Z"))).toList();
        var order = new ConcurrentLinkedQueue<Node>();
        GraphTasks.forEachSeries(names, 4, order::addAll);
        assertThat(order).containsExactlyInAnyOrderElementsOf(names);
        assertThat(order.stream().limit(2)).containsExactlyInAnyOrder(names.get(0), names.get(1));
    }

    @Test
    void tasksCanStartTasks() {
        var count = new AtomicInteger();
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(20),
                () -> GraphTasks.forEach(ITEMS, one -> GraphTasks.forEach(ITEMS, two -> count.incrementAndGet())));
        assertThat(count).hasValue(2500);
    }

    @Test
    void throwsTheExceptionOfATask() {
        var error = new VersionException(Code.INVALID, "x");
        assertThatThrownBy(() -> GraphTasks.forEach(ITEMS, item -> {
            if (item == 7) {
                throw error;
            }
        })).isSameAs(error);
    }

    /** The JAR file of a service has its own class loader. */
    @Test
    void aTaskFindsTheLibraries() {
        assertThat(GraphTasks.start(() -> Thread.currentThread().getContextClassLoader()).join()).isSameAs(GraphTasks.class.getClassLoader());
    }

    private static int most(Runnable all, AtomicInteger now, AtomicInteger most) {
        all.run();
        assertThat(now).hasValue(0);
        return most.get();
    }

    @Test
    void theSettingsLimitTheThreads() {
        var now = new AtomicInteger();
        var most = new AtomicInteger();
        Runnable all = () -> GraphTasks.forEach(IntStream.range(0, 500).boxed().toList(), item -> {
            most.accumulateAndGet(now.incrementAndGet(), Math::max);
            LockSupport.parkNanos(1_000_000);
            now.decrementAndGet();
        });
        assertThat(most(all, now, most)).isLessThanOrEqualTo(threads);
        most.set(0);
        assertThat(most(() -> GraphTasks.inBackground(all), now, most)).isLessThanOrEqualTo(GraphTasks.settings().backgroundThreads());
    }

    /** Many requests start work with more tasks at the same time, in the background too. */
    @Test
    void manyUsersDoNotBlockEachOther() {
        var count = new AtomicInteger();
        var users = IntStream.range(0, 40).mapToObj(user -> CompletableFuture.runAsync(() -> {
            Runnable work = () -> GraphTasks.forEach(ITEMS, one -> GraphTasks.forEach(ITEMS, two -> count.incrementAndGet()));
            if (user % 2 == 0) {
                work.run();
            } else {
                GraphTasks.inBackground(work);
            }
        }, task -> Thread.ofVirtual().start(task))).toArray(CompletableFuture[]::new);
        assertThat(CompletableFuture.allOf(users)).succeedsWithin(Duration.ofSeconds(30));
        assertThat(count).hasValue(40 * 2500);
    }
}
