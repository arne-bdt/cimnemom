package io.github.arnebdt.cimnemom.core.store;

import static io.github.arnebdt.cimnemom.core.store.Graphs.packed;
import static io.github.arnebdt.cimnemom.core.store.Graphs.triples;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StoreTest {

    private static final Instant NOON = Instant.parse("2027-01-01T12:00:00Z");

    private final UUID history = UUID.randomUUID();
    @TempDir
    private Path folder;
    private TestDatabase database;
    private HikariDataSource source;
    private Store store;

    @BeforeEach
    void start() {
        database = TestDatabase.create();
        source = database.connect();
        store = new Store(source, folder, ForkJoinPool.commonPool());
    }

    @AfterEach
    void stop() {
        store.close();
        source.close();
    }

    private void restart() {
        stop();
        source = database.connect();
        store = new Store(source, folder, ForkJoinPool.commonPool());
    }

    /** Each of the objects has one value. The first ones are different in each variant. */
    private static Graph values(int objects, int different, int variant) {
        var graph = Difference.newGraph();
        for (int i = 0; i < objects; i++) {
            graph.add(Triple.create(NodeFactory.createURI("urn:uuid:" + new UUID(7, i)), NodeFactory.createURI("urn:value"),
                    NodeFactory.createLiteralDT((i < different ? variant : 0) + "." + i, XSDDatatype.XSDfloat)));
        }
        return graph;
    }

    private UUID write(Graph graph, UUID similar) {
        var id = UUID.randomUUID();
        store.write(new NewVersion(id, "p", graph, Set.of(), similar));
        return id;
    }

    private SavedChange save(State before, UUID version) throws OutdatedException {
        return store.save(before, Entries.of(List.of(new Entry("p", Instant.MIN, Instant.MAX, version))), UUID.randomUUID(), "Ada", "Text", Store.Addition.NONE);
    }

    private long number(String query) {
        try (var connection = source.getConnection(); var statement = connection.createStatement(); var rows = statement.executeQuery(query)) {
            rows.next();
            return rows.getLong(1);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void deleteFiles(Path folder) throws IOException {
        try (var files = Files.newDirectoryStream(folder, "graphs-*")) {
            for (var file : files) {
                Files.delete(file);
            }
        }
    }

    /** The first graph has more than one block. */
    @Test
    void opensTheSameGraphsAfterARestartAndWithoutTheFiles() throws IOException {
        var expected = new ArrayList<Graph>(List.of(values(110_000, 0, 0)));
        var versions = new ArrayList<UUID>(List.of(write(expected.getFirst(), null)));
        for (int i = 1; i < 4; i++) {
            expected.add(values(110_000 + i, 1000, i));
            versions.add(write(expected.get(i), versions.getLast()));
        }
        expected.add(Difference.newGraph());
        versions.add(write(expected.getLast(), null));
        for (int start = 0; start < 3; start++) {
            for (int i = 0; i < versions.size(); i++) {
                var graph = store.graph(versions.get(i));
                assertThat(triples(graph)).isEqualTo(triples(expected.get(i)));
                assertThat(graph instanceof ChangedGraph).isEqualTo(i > 0 && i < 4);
            }
            assertThat(number("select sum(statements) from store.version")).isBetween(116_000L, 117_000L);
            stop();
            if (start == 1) {
                deleteFiles(folder);
            }
            restart();
        }
    }

    @Test
    void aVersionWithTheSameStatementsNeedsNoSpace() {
        var first = write(values(5000, 0, 0), null);
        var second = write(packed(values(5000, 0, 0)), first);
        assertThat(store.graph(second)).isSameAs(store.graph(first));
        assertThat(number("select statements from store.version where id = '" + second + "'")).isZero();
    }

    @Test
    void aVeryDifferentGraphIsANewBase() {
        var first = write(values(3000, 0, 0), null);
        var second = write(values(3000, 2000, 1), first);
        assertThat(store.graph(second)).isNotInstanceOf(ChangedGraph.class);
        assertThat(store.graph(write(values(3000, 2001, 1), second))).isInstanceOfSatisfying(ChangedGraph.class, graph -> assertThat(graph.root()).isSameAs(store.graph(second)));
    }

    /** Each day changes some more values. Without a new base, the last versions would have a large difference. */
    @Test
    void manyDailyVersionsStaySmall() {
        var last = write(values(10_000, 0, 0), null);
        for (int day = 1; day <= 200; day++) {
            last = write(values(10_000, day * 50, 1), last);
        }
        assertThat(number("select count(*) from store.version where base is null")).isBetween(2L, 20L);
        assertThat(number("select sum(statements) from store.version")).isLessThan(300_000);
    }

    @Test
    void writesAVersionOnlyOneTime() throws Exception {
        var version = new NewVersion(UUID.randomUUID(), "p", values(20_000, 0, 0), Set.of(history), null);
        try (var threads = Executors.newFixedThreadPool(8)) {
            for (var result : threads.invokeAll(Collections.nCopies(8, () -> store.write(version)))) {
                result.get();
            }
        }
        assertThat(store.inputs(version.id())).containsExactly(history);
        assertThat(number("select count(*) from store.version")).isOne();
        assertThat(triples(store.graph(version.id()))).isEqualTo(triples(version.graph()));
    }

    @Test
    void keepsEachStateAndEachPeriod() throws Exception {
        var a = write(values(10, 0, 0), null);
        var b = write(values(10, 1, 1), a);
        var states = new ArrayList<State>(List.of(store.newest(history)));
        assertThat(states.getFirst()).isEqualTo(new State(history, 0, Entries.NONE));
        for (var entries : List.of(Entries.of(List.of(new Entry("p", Instant.MIN, Instant.MAX, a))),
                Entries.of(List.of(new Entry("p", Instant.MIN, Instant.MAX, a), new Entry("p", NOON, NOON.plusMillis(1), b), new Entry("q", NOON, Instant.MAX, b))),
                Entries.NONE, Entries.of(List.of(new Entry("p", NOON, Instant.MAX, b))))) {
            store.save(states.getLast(), entries, UUID.randomUUID(), "Ada", "Text", Store.Addition.NONE);
            assertThat(store.newest(history).entries()).isEqualTo(entries);
            states.add(store.newest(history));
        }
        var changes = store.changes(history);
        assertThat(changes).extracting(SavedChange::number).containsExactly(4, 3, 2, 1);
        assertThat(changes).extracting(SavedChange::parts).containsExactly(Set.of("p"), Set.of("p", "q"), Set.of("p", "q"), Set.of("p"));
        restart();
        for (var state : states) {
            assertThat(store.state(history, state.number())).isEqualTo(state);
        }
        assertThat(store.changes(history)).isEqualTo(changes);
        assertThatThrownBy(() -> store.state(history, 5)).isInstanceOf(IllegalArgumentException.class);
        assertThat(number("select count(*) from store.entry")).as("an equal entry has no second row").isEqualTo(6);
    }

    @Test
    void aSaveNeedsTheNewestState() throws Exception {
        var version = write(values(10, 0, 0), null);
        var start = store.newest(history);
        save(start, version);
        assertThatThrownBy(() -> save(start, version)).isInstanceOfSatisfying(OutdatedException.class, e -> assertThat(e.newest()).isEqualTo(store.newest(history)));
    }

    @Test
    void aRepeatedSaveHasNoEffect() throws Exception {
        var version = write(values(10, 0, 0), null);
        var entries = Entries.of(List.of(new Entry("p", Instant.MIN, Instant.MAX, version)));
        var start = store.newest(history);
        var id = UUID.randomUUID();
        var change = store.save(start, entries, id, "Ada", "First", Store.Addition.NONE);
        assertThat(store.save(start, Entries.NONE, id, "Ada", "Second", connection -> {
            throw new IllegalStateException();
        })).isEqualTo(change);
        restart();
        assertThat(store.save(start, entries, id, "Ada", "Third", Store.Addition.NONE)).isEqualTo(change);
        assertThat(store.changes(history)).containsExactly(change);
    }

    @Test
    void theAdditionBelongsToTheTransaction() {
        var version = write(values(10, 0, 0), null);
        var entries = Entries.of(List.of(new Entry("p", Instant.MIN, Instant.MAX, version)));
        var start = store.newest(history);
        for (Store.Addition addition : List.<Store.Addition>of(connection -> {
            throw new IllegalStateException();
        }, connection -> connection.createStatement().execute("insert into unknown values (1)"))) {
            assertThatThrownBy(() -> store.save(start, entries, UUID.randomUUID(), "Ada", "Text", addition)).isInstanceOf(RuntimeException.class);
            assertThat(store.newest(history)).isEqualTo(start);
            assertThat(number("select count(*) from store.entry")).isZero();
        }
    }

    @Test
    void aSaveNeedsWrittenVersions() {
        assertThatThrownBy(() -> save(store.newest(history), UUID.randomUUID())).isInstanceOf(StoreException.class);
        assertThat(store.newest(history).number()).isZero();
        assertThatThrownBy(() -> store.graph(UUID.randomUUID())).isInstanceOf(NoSuchElementException.class);
    }

    /** The database saves the change, but its answer never comes. */
    @Test
    void findsTheChangeIfTheAnswerGetsLost() throws Exception {
        stop();
        try (var cut = new CutConnection(TestDatabase.SERVER.getHost(), TestDatabase.SERVER.getMappedPort(5432))) {
            source = TestDatabase.connect(database.url("localhost", cut.port()));
            store = new Store(source, folder, ForkJoinPool.commonPool());
            var version = write(values(10, 0, 0), null);
            for (int number = 1; number <= 3; number++) {
                var before = store.newest(history);
                // The save reads the change before its transaction. Only the commit with the change loses its answer.
                var change = store.save(before, Entries.of(List.of(new Entry("p" + number, Instant.MIN, Instant.MAX, version))), UUID.randomUUID(), "Ada", "Text", connection -> cut.loseNextCommit());
                assertThat(cut.didLoseCommit()).isTrue();
                assertThat(change.number()).isEqualTo(number);
                assertThat(store.newest(history).number()).isEqualTo(number);
            }
            assertThat(store.changes(history)).hasSize(3);
            stop();
        }
        source = database.connect();
        store = new Store(source, folder, ForkJoinPool.commonPool());
    }

    @Test
    void deletesOnlyVersionsThatNothingNames() throws Exception {
        var base = write(values(3000, 0, 0), null);
        var saved = write(values(3000, 5, 1), base);
        var unsaved = write(values(3000, 5, 2), base);
        var large = write(values(3000, 3000, 3), base);
        save(store.newest(history), saved);
        var open = store.graph(large);
        var expected = triples(store.graph(saved));
        assertThat(store.unnamed()).containsExactlyInAnyOrder(base, unsaved, large);
        store.delete(List.of(base, saved, unsaved, large, UUID.randomUUID()));
        assertThat(store.unnamed()).as("the base of a saved version stays").containsExactly(base);
        assertThatThrownBy(() -> store.graph(unsaved)).isInstanceOf(NoSuchElementException.class);
        assertThat(open.size()).as("a reader can continue").isEqualTo(3000);
        assertThat(open.stream().count()).isEqualTo(3000);
        for (int i = 0; i < 3; i++) {
            assertThat(triples(store.graph(saved))).isEqualTo(expected);
            restart();
            try (var files = Files.list(folder)) {
                assertThat(files).as("the start keeps only the necessary files").hasSize(2);
            }
        }
    }

    @Test
    void makesDamagedFilesAgain() throws IOException {
        var version = write(values(3000, 0, 0), null);
        stop();
        try (var files = Files.newDirectoryStream(folder, "graphs-*")) {
            for (var path : files) {
                try (var file = new RandomAccessFile(path.toFile(), "rw")) {
                    file.seek(2000);
                    file.write(99);
                }
            }
        }
        restart();
        assertThat(triples(store.graph(version))).isEqualTo(triples(values(3000, 0, 0)));
    }

    @Test
    void anInterruptedThreadDoesNotCloseTheFiles() throws Exception {
        var version = write(values(3000, 0, 0), null);
        stop();
        deleteFiles(folder);
        restart();
        var found = new ArrayList<Integer>();
        var reader = new Thread(() -> {
            Thread.currentThread().interrupt();
            try {
                found.add(store.graph(version).size());
            } catch (RuntimeException e) {
                // The interrupted thread itself can get an error.
            }
        });
        reader.start();
        reader.join();
        assertThat(store.graph(version).size()).isEqualTo(3000);
        assertThat(triples(store.graph(write(values(300, 0, 0), null)))).hasSize(300);
    }

    @Test
    void onlyOneProcessUsesADatabaseAndAFolder(@TempDir Path other) {
        try (var second = database.connect()) {
            assertThatThrownBy(() -> new Store(second, other, ForkJoinPool.commonPool())).isInstanceOf(IllegalStateException.class).hasMessageContaining("database");
        }
        try (var second = TestDatabase.create().connect()) {
            assertThatThrownBy(() -> new Store(second, folder, ForkJoinPool.commonPool())).isInstanceOf(IllegalStateException.class).hasMessageContaining("folder");
        }
        restart();
    }

    /** For example after a restart of the database. */
    @Test
    void getsItsLockAgain() throws Exception {
        var version = write(values(10, 0, 0), null);
        save(store.newest(history), version);
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            statement.execute("select pg_terminate_backend(pid) from pg_locks where locktype = 'advisory' and database = (select oid from pg_database where datname = current_database())");
        }
        save(store.newest(history), version);
        try (var second = database.connect()) {
            assertThatThrownBy(() -> new Store(second, folder, ForkJoinPool.commonPool())).isInstanceOf(IllegalStateException.class).hasMessageContaining("database");
        }
    }
}
