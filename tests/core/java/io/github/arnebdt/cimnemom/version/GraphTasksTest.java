package io.github.arnebdt.cimnemom.version;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.junit.jupiter.api.Test;

// [utest->dsn~graph-tasks~1]
class GraphTasksTest {

    private static final List<Integer> ITEMS = IntStream.range(0, 50).boxed().toList();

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

    /** A slow answer of a different process must not stop the work of others. */
    @Test
    void otherTasksContinueWhileAllThreadsWaitForAnAnswer() {
        var answer = new CompletableFuture<Integer>();
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            var waiting = IntStream.range(0, 20).mapToObj(i -> GraphTasks.start(() -> GraphTasks.waitFor(answer::join))).toList();
            GraphTasks.forEach(ITEMS, item -> { });
            answer.complete(7);
            assertThat(waiting).allSatisfy(task -> assertThat(task.join()).isEqualTo(7));
        });
    }

    /** The JAR file of a service has its own class loader. */
    @Test
    void aTaskFindsTheLibraries() {
        assertThat(GraphTasks.start(() -> Thread.currentThread().getContextClassLoader()).join()).isSameAs(GraphTasks.class.getClassLoader());
    }
}
