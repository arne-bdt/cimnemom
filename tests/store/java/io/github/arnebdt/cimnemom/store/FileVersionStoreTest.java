package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.store.log.EventLog;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.PostgresEventLogs;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.GraphFiles;
import io.github.arnebdt.cimnemom.version.MissingGraphException;
import io.github.arnebdt.cimnemom.version.Selector;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs all tests of the version store with a PostgreSQL database and with files for all graphs, also for the smallest ones. */
// [utest->dsn~graph-files~3]
class FileVersionStoreTest extends PostgresVersionStoreTest {

    private static final Commit.Info INFO = new Commit.Info("Ada", "");
    private static final Node SV = NodeFactory.createURI("cgmes:model:SV:example:20260101T000000Z");

    @TempDir
    private Path directory;
    private final List<GraphFiles> files = new ArrayList<>();

    @Override
    PostgresEventLogs newLogs() {
        return newLogs(List.of(""), 0);
    }

    private PostgresEventLogs newLogs(List<String> names, int minTriples) {
        var next = new GraphFiles(directory.resolve("" + files.size()), 1L << 30, names, minTriples, Duration.ZERO);
        files.add(next);
        return new PostgresEventLogs(database, next);
    }

    /** The cleanup of a server keeps the snapshots that it uses. */
    @Override
    EventLogs otherServer() {
        return newLogs();
    }

    @AfterEach
    void closeFiles() {
        files.forEach(GraphFiles::close);
    }

    private long count(int server) throws IOException {
        try (var found = Files.list(directory.resolve("" + server))) {
            return found.filter(file -> file.toString().endsWith(".graph")).count();
        }
    }

    private static Changes values(DatasetState state, int number) {
        var graph = GraphMemFactory.createDefaultGraphSameTerm();
        content(number).forEach(graph::add);
        return Changes.replace(state, SV, graph);
    }

    private static Set<Triple> content(int number) {
        var triples = new HashSet<Triple>();
        for (int i = 0; i < 3000; i++) {
            triples.add(Triple.create(NodeFactory.createURI("urn:d" + i), NodeFactory.createURI("urn:v"), NodeFactory.createLiteralString(number + "." + i)));
        }
        return triples;
    }

    private static void assertContent(DatasetState state, int number) {
        assertThat(new HashSet<>(state.graph(SV).find().toList())).isEqualTo(content(number));
    }

    private VersionStore open(PostgresEventLogs logs) {
        return new VersionStore(logs.open("one"), Clock.systemUTC());
    }

    private int snapshots() {
        return database.read(connection -> {
            try (var rows = connection.createStatement().executeQuery("SELECT count(*) FROM snapshot")) {
                rows.next();
                return rows.getInt(1);
            }
        });
    }

    private void waitForSnapshots(int number) throws InterruptedException {
        for (int i = 0; i < 200 && snapshots() < number; i++) {
            Thread.sleep(50);
        }
        assertThat(snapshots()).isEqualTo(number);
    }

    @Test
    void readsAGraphOnlyForASearch() throws IOException {
        logs().create("one");
        var logs = newLogs(List.of("cgmes:model:SV:"), 1000);
        int server = files.size() - 1;
        var store = open(logs);
        store.commit("main", null, INFO, state -> values(state, 0));
        var state = store.state(Selector.DEFAULT);
        assertThat(state.state(SV).content().usesFile()).isTrue();
        assertThat(state.size(SV)).isEqualTo(3000);
        assertThat(count(server)).isZero();
        assertContent(state, 0);
        assertThat(count(server)).isEqualTo(1);

        // A database from an earlier version does not contain the hash values.
        database.write(connection -> connection.createStatement().executeUpdate("UPDATE content SET hash = NULL, triples = NULL"));
        var again = open(newLogs(List.of("cgmes:model:SV:"), 1000)).state(Selector.DEFAULT);
        assertThat(again.size(SV)).isEqualTo(3000);
        assertThat(count(server + 1)).isZero();
        assertContent(again, 0);
    }

    /** The program must use the settings. A program without files gives the same results, thus only the files show the difference. */
    @Test
    void theProgramUsesTheDirectoryOfTheSettings() throws IOException {
        var graphs = directory.resolve("program");
        for (int start = 0; start < 2; start++) {
            try (var program = StoreApplication.application().run("--server.port=0", "--store.database.url=" + url(), "--store.database.user=" + user(),
                    "--store.database.password=" + password(), "--store.files.directory=" + graphs)) {
                var datasets = program.getBean(Datasets.class);
                if (start == 0) {
                    datasets.create("program");
                    datasets.get("program").commit("main", null, INFO, state -> values(state, 5));
                }
                assertContent(datasets.get("program").state(Selector.DEFAULT), 5);
            }
            try (var found = Files.list(graphs)) {
                assertThat(found.filter(file -> file.toString().endsWith(".graph"))).hasSize(1);
            }
        }
    }

    @Test
    void aReplacedGraphLeavesTheMemoryAfterItsSnapshot() throws Exception {
        var logs = logs();
        logs.create("one");
        var store = open((PostgresEventLogs) logs);
        for (int i = 0; i < 4; i++) {
            int number = i;
            store.commit("main", null, INFO, state -> values(state, number));
            waitForSnapshots(i);
        }
        var state = store.state(Selector.DEFAULT);
        for (int i = 0; i < 100 && !state.state(SV).content().usesFile(); i++) {
            Thread.sleep(20);
        }
        assertThat(state.state(SV).content().usesFile()).isTrue();
        assertContent(state, 3);
        assertThat(store.changes(store.branches().get("main")).additions()).isEqualTo(3000);
    }

    @Test
    void calculatesAGraphAgainIfADifferentServerDeletedItsSnapshot() throws Exception {
        var logs = (PostgresEventLogs) logs();
        logs.create("one");
        var store = open(logs);
        store.commit("main", null, INFO, state -> values(state, 0));
        store.commit("main", null, INFO, state -> values(state, 1));
        var old = store.branches().get("main");
        waitForSnapshots(1);

        // This server uses the first snapshot, but it did not read the triples.
        var other = newLogs();
        var datasets = new Datasets(other, Clock.systemUTC(), new StoreSettings(null, null, null, Duration.ZERO, Duration.ofHours(1), "", null, TestSettings.temporaryData(), 32, null, null, null, 10_000, null, null, Duration.ZERO, null, null));
        var state = datasets.get("one").state(old);
        store.commit("main", null, INFO, before -> values(before, 2));
        waitForSnapshots(2);
        // The cleanup of a server keeps the graphs that it uses itself.
        assertThat(other.deleteSnapshots(Instant.now().plusSeconds(60))).isZero();
        assertThat(newLogs().deleteSnapshots(Instant.now().plusSeconds(60))).isEqualTo(1);
        assertThatThrownBy(() -> state.graph(SV).find()).isInstanceOf(MissingGraphException.class);
        datasets.forgetMissing();
        assertContent(datasets.get("one").state(old), 1);
        datasets.refresh();
        assertContent(datasets.get("one").state(Selector.DEFAULT), 2);
    }

    /** The register of the similar graphs still contains the missing graph. The calculation must not use it. */
    @Test
    void aMissingGraphIsNoBaseForItsOwnCalculation() throws Exception {
        var logs = (PostgresEventLogs) logs();
        logs.create("one");
        var datasets = new Datasets(logs, Clock.systemUTC(), new StoreSettings(null, null, null, Duration.ZERO, Duration.ofHours(1), "", null, TestSettings.temporaryData(), 32, null, null, null, 10_000, null, null, Duration.ZERO, null, null));
        var store = datasets.get("one");
        store.commit("main", null, INFO, state -> values(state, 0));
        store.commit("main", null, INFO, state -> values(state, 1));
        waitForSnapshots(1);
        var state = store.state(Selector.DEFAULT);
        for (int i = 0; i < 100 && !state.state(SV).content().usesFile(); i++) {
            Thread.sleep(20);
        }
        database.write(connection -> connection.createStatement().executeUpdate("DELETE FROM snapshot"));
        database.write(connection -> connection.createStatement().executeUpdate(
                "DELETE FROM content WHERE NOT EXISTS (SELECT 1 FROM delta WHERE additions = content.id OR deletions = content.id)"));
        assertThatThrownBy(() -> state.graph(SV).find()).isInstanceOf(MissingGraphException.class);
        datasets.forgetMissing();
        assertContent(store.state(Selector.DEFAULT), 1);
        assertThat(state.state(SV).content().isMissing()).isTrue();
    }

    @Test
    void aDamagedSnapshotIsNotUsed() throws Exception {
        var logs = (PostgresEventLogs) logs();
        logs.create("one");
        var store = open(logs);
        store.commit("main", null, INFO, state -> values(state, 0));
        store.commit("main", null, INFO, state -> values(state, 1));
        waitForSnapshots(1);
        database.write(connection -> connection.createStatement().executeUpdate(
                "UPDATE content SET data = substring(data FROM 1 FOR 500) WHERE id IN (SELECT content FROM snapshot)"));
        var datasets = new Datasets(newLogs(), Clock.systemUTC(), new StoreSettings(null, null, null, Duration.ZERO, Duration.ofHours(1), "", null, TestSettings.temporaryData(), 32, null, null, null, 10_000, null, null, Duration.ZERO, null, null));
        var state = datasets.get("one").state(Selector.DEFAULT);
        assertThatThrownBy(() -> state.graph(SV).find()).isInstanceOf(MissingGraphException.class);
        datasets.forgetMissing();
        assertContent(datasets.get("one").state(Selector.DEFAULT), 1);
    }

    @Test
    void eachBranchGetsItsSnapshots() throws Exception {
        var logs = (PostgresEventLogs) logs();
        logs.create("one");
        var store = open(logs);
        store.commit("main", null, INFO, state -> values(state, 0));
        store.createBranch("b", Selector.DEFAULT, "Ada");
        // The first snapshot waits for the lock. Thus the other graphs wait for the first snapshot.
        try (var connection = java.sql.DriverManager.getConnection(url(), user(), password())) {
            connection.setAutoCommit(false);
            connection.createStatement().execute("LOCK TABLE store.snapshot IN SHARE MODE");
            store.commit("main", null, INFO, state -> values(state, 1));
            Thread.sleep(500);
            store.commit("main", null, INFO, state -> values(state, 2));
            store.commit("b", null, INFO, state -> values(state, 3));
            connection.rollback();
        }
        waitForSnapshots(3);
    }

    @Test
    void anErrorDoesNotStopTheNextSnapshots() throws Exception {
        var log = logs().create("one");
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var failing = (EventLog) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {EventLog.class}, (proxy, method, arguments) -> {
            if (method.getName().equals("writeSnapshot") && calls.incrementAndGet() == 1) {
                throw new OutOfMemoryError("test");
            }
            return method.invoke(log, arguments);
        });
        var store = new VersionStore(failing, Clock.systemUTC());
        store.commit("main", null, INFO, state -> values(state, 0));
        store.commit("main", null, INFO, state -> values(state, 1));
        for (int i = 0; i < 100 && calls.get() == 0; i++) {
            Thread.sleep(20);
        }
        store.commit("main", null, INFO, state -> values(state, 2));
        waitForSnapshots(1);
    }

    @Test
    void theCleanupDeletesTheFilesOfADeletedDataset() throws IOException {
        var logs = (PostgresEventLogs) logs();
        logs.create("one");
        var store = open(logs);
        store.commit("main", null, INFO, state -> values(state, 0));
        assertContent(store.state(Selector.DEFAULT), 0);
        int server = files.size() - 1;
        logs.deleteSnapshots(Instant.now());
        assertThat(count(server)).isEqualTo(1);
        logs.delete("one");
        logs.deleteSnapshots(Instant.now());
        assertThat(count(server)).isZero();
    }
}
