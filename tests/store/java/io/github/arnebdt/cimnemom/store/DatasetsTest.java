package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import io.github.arnebdt.cimnemom.store.log.EventLog;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.MemoryEventLogs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;

class DatasetsTest {

    private final MemoryEventLogs logs = new MemoryEventLogs();

    private Datasets server(EventLogs logs) {
        return new Datasets(logs, Clock.systemUTC(), Duration.ofHours(1));
    }

    // [utest->dsn~datasets~3]
    @Test
    void aDamagedDatasetDoesNotStopTheOthers() {
        var first = server(logs);
        first.create("good");
        first.create("bad");
        var datasets = server(new EventLogs() {
            @Override
            public Map<String, Long> names() {
                return logs.names();
            }

            @Override
            public EventLog open(String name) {
                if (name.equals("bad")) {
                    throw new IllegalStateException("damaged");
                }
                return logs.open(name);
            }

            @Override
            public EventLog create(String name) {
                throw new AssertionError();
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void close() {
                logs.close();
            }
        });
        datasets.refresh();
        assertThat(datasets.names()).containsExactly("good");
        assertThatThrownBy(() -> datasets.get("bad")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> datasets.create("bad")).hasMessageContaining("exists");
    }

    // [utest->dsn~unload~1]
    @Test
    void anUnusedDatasetLeavesTheMemoryAndComesBack() {
        var datasets = new Datasets(logs, Clock.systemUTC(), Duration.ZERO);
        datasets.create("grid");
        var grid = datasets.get("grid");
        grid.commit(Selector.MAIN, null, new Commit.Info("Ada", ""), state -> change());
        assertThat(grid.isLoaded()).isTrue();
        datasets.refresh();
        assertThat(grid.isLoaded()).isFalse();
        assertThat(grid.state(Selector.DEFAULT).size()).isEqualTo(1);
        assertThat(grid.isLoaded()).isTrue();

        // A dataset in use stays in memory. After a start, the first request loads the data.
        var server = server(logs);
        assertThat(server.get("grid").isLoaded()).isFalse();
        server.get("grid").state(Selector.DEFAULT);
        server.refresh();
        assertThat(server.get("grid").isLoaded()).isTrue();
    }

    // [utest->dsn~more-servers~1]
    @Test
    void aServerFindsTheChangesOfADifferentServer() {
        var one = server(logs);
        var two = server(logs);
        one.create("grid");
        assertThat(two.get("grid").branches()).containsKey("main");
        one.get("grid").createTag("v1", Selector.DEFAULT, "Ada");
        // A request finds the new commit also before the next refresh.
        var head = one.get("grid").commit(Selector.MAIN, null, new Commit.Info("Ada", ""), state -> change()).orElseThrow();
        assertThat(two.get("grid").attempt(Selector.MAIN, head.id(), state -> change()).head()).isEqualTo(head);
        two.refresh();
        assertThat(two.get("GRID").tags()).containsKey("v1");
        assertThat(two.get("grid").history(Selector.DEFAULT, c -> true, 9)).extracting(Commit::message).containsExactly("", "Create the dataset");
    }

    private static Changes change() {
        var node = NodeFactory.createURI("urn:x:a");
        var changes = new Changes();
        changes.in(node).add(Triple.create(node, node, node));
        return changes;
    }

    // [utest->dsn~more-servers~1]
    @Test
    void aLongChangeDoesNotStopTheRefreshOfOtherDatasets() throws Exception {
        var one = server(logs);
        var two = server(logs);
        one.create("a");
        one.create("b");
        two.refresh();
        var started = new CountDownLatch(1);
        var end = new CountDownLatch(1);
        var thread = Thread.startVirtualThread(() -> two.get("a").commit(Selector.MAIN, null, new Commit.Info("Ada", ""), state -> {
            started.countDown();
            try {
                end.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return change();
        }));
        started.await();
        one.get("a").createTag("v1", Selector.DEFAULT, "Ada");
        one.get("b").createTag("v1", Selector.DEFAULT, "Ada");
        assertTimeoutPreemptively(Duration.ofSeconds(5), two::refresh);
        assertThat(two.get("b").tags()).containsKey("v1");
        end.countDown();
        thread.join();
        assertThat(two.get("a").tags()).containsKey("v1");
    }
}
