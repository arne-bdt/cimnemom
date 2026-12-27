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
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.Test;

class DatasetsTest {

    private final MemoryEventLogs logs = new MemoryEventLogs();

    private Datasets server(EventLogs logs) {
        return new Datasets(logs, Clock.systemUTC(), new StoreSettings(null, null, null, Duration.ZERO, Duration.ofHours(1), "", null, 32, null));
    }

    // [utest->dsn~datasets~5]
    @Test
    void aDamagedDatasetDoesNotStopTheOthers() {
        var first = server(logs);
        first.create("good");
        first.create("bad");
        var datasets = server(new EventLogs() {
            @Override
            public List<String> names() {
                return logs.names();
            }

            @Override
            public Map<EventLog, Long> newest(Collection<EventLog> open) {
                return logs.newest(open);
            }

            @Override
            public Map<String, java.util.Set<String>> loaded() {
                return logs.loaded();
            }

            @Override
            public boolean delete(String name) {
                return logs.delete(name);
            }

            @Override
            public int deleteSnapshots(Instant before) {
                return 0;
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
                return logs.create(name);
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
        assertThatThrownBy(() -> datasets.get("bad")).isInstanceOf(IllegalStateException.class);
        assertThat(datasets.get("good").branches()).containsKey("main");
        assertThat(datasets.names()).containsExactly("bad", "good");
        assertThatThrownBy(() -> datasets.create("bad")).hasMessageContaining("exists");
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 200 && !condition.getAsBoolean(); i++) {
            Thread.sleep(20);
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }

    // [utest->dsn~loaded-branches~2]
    @Test
    void aUserDecidesWhichBranchesAreInMemory() throws Exception {
        var one = server(logs);
        var two = server(logs);
        one.create("grid");
        var grid = one.get("grid");
        var info = new Commit.Info("Ada", "");
        grid.createBranch("study", Selector.DEFAULT, "Ada");
        var main = grid.commit(Selector.MAIN, null, info, state -> change()).orElseThrow();
        var study = new Selector("study", null, null, null);
        assertThat(grid.loaded()).containsExactlyInAnyOrder("main", "study");

        grid.setLoaded("main", false, "Ada");
        assertThatThrownBy(() -> grid.state(Selector.DEFAULT)).hasMessageContaining("The branch main is not in memory");
        assertThatThrownBy(() -> grid.state(main.id())).hasMessageContaining("not in memory");
        assertThatThrownBy(() -> grid.commit(Selector.MAIN, null, info, state -> change())).hasMessageContaining("not in memory");
        assertThat(grid.history(Selector.DEFAULT, c -> true, 9)).hasSize(2);
        // The branch contains only the first commit. This commit is also in the branch that is not in memory.
        assertThat(grid.state(study).size()).isZero();

        // A different server and a server after a restart follow the decision without a request.
        two.refresh();
        waitUntil(() -> two.get("grid").isLoaded());
        assertThatThrownBy(() -> two.get("grid").state(Selector.DEFAULT)).hasMessageContaining("not in memory");
        grid.setLoaded(null, false, "Ada");
        assertThat(grid.isLoaded()).isFalse();
        two.refresh();
        assertThat(two.get("grid").isLoaded()).isFalse();
        two.get("grid").setLoaded("main", true, "Ada");
        assertThat(two.get("grid").isLoaded()).isTrue();
        assertThat(grid.state(Selector.DEFAULT).size()).isEqualTo(1);
        var restarted = server(logs);
        restarted.refresh();
        waitUntil(() -> restarted.get("grid").isLoaded());
        assertThat(restarted.get("grid").loaded()).containsExactly("main");
    }

    // [utest->dsn~delete-data~2]
    @Test
    void aDeletedDatasetDisappearsOnAllServers() {
        var one = server(logs);
        var two = server(logs);
        one.create("grid");
        one.get("grid").commit(Selector.MAIN, null, new Commit.Info("Ada", ""), state -> change());
        assertThat(two.get("grid").state(Selector.DEFAULT).size()).isEqualTo(1);
        one.delete("GRID");
        two.refresh();
        for (var server : List.of(one, two)) {
            assertThat(server.names()).isEmpty();
            assertThatThrownBy(() -> server.get("grid")).hasMessageContaining("no dataset");
        }
        assertThatThrownBy(() -> one.delete("grid")).hasMessageContaining("no dataset");
        two.create("grid");
        assertThat(one.get("grid").state(Selector.DEFAULT).size()).isZero();
    }

    // [utest->dsn~more-servers~2]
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

    // [utest->dsn~more-servers~2]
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

    // [utest->dsn~datasets~5]
    @Test
    void aSlowDatasetDoesNotStopTheOpeningOfOthers() throws Exception {
        server(logs).create("slow");
        server(logs).create("fast");
        var started = new CountDownLatch(1);
        var end = new CountDownLatch(1);
        var datasets = server((EventLogs) java.lang.reflect.Proxy.newProxyInstance(EventLogs.class.getClassLoader(), new Class<?>[] {EventLogs.class}, (proxy, method, arguments) -> {
            if (method.getName().equals("open") && arguments[0].equals("slow")) {
                started.countDown();
                end.await();
            }
            return method.invoke(logs, arguments);
        }));
        var slow = Thread.startVirtualThread(() -> datasets.get("slow"));
        started.await();
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> assertThat(datasets.get("fast").branches()).containsKey("main"));
        end.countDown();
        slow.join();
        assertThat(datasets.get("SLOW")).isSameAs(datasets.get("slow"));
    }
}
