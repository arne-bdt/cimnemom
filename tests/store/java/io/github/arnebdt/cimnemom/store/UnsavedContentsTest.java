package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.store.VersionStore.TemporaryLimits;
import io.github.arnebdt.cimnemom.store.log.PostgresEventLogs;
import io.github.arnebdt.cimnemom.store.log.UnsavedContents.Limits;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.GraphFiles;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** The large new graphs of temporary branches in the database. */
// [utest->dsn~unsaved-contents~1]
@Testcontainers
class UnsavedContentsTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine")
            .withTmpFs(Map.of("/small", "rw,size=1m,uid=70"));

    private static final Commit.Info INFO = new Commit.Info("Ada", "");
    private static final Duration LONG = Duration.ofHours(1);
    private static final int STATEMENTS = 1500;

    @TempDir
    private Path directory;
    private Database database;
    private final List<GraphFiles> files = new ArrayList<>();

    @BeforeEach
    void open() {
        database = Database.open(Database.Settings.of(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 4), "store").orElseThrow();
        database.write(connection -> connection.createStatement()
                .execute("TRUNCATE dataset, event, delta, snapshot, content, loaded_branch, server, unsaved_content"));
        server(LONG, Duration.ZERO).create("one");
    }

    @AfterEach
    void close() {
        files.forEach(GraphFiles::close);
        database.close();
    }

    private PostgresEventLogs server(Duration timeout, Duration grace) {
        return server(new Limits(Long.MAX_VALUE, timeout, grace));
    }

    private PostgresEventLogs server(Limits limits) {
        var own = new GraphFiles(directory.resolve("" + files.size()), 1L << 30, List.of("cgmes:model:SV:"), 1000, Duration.ZERO);
        files.add(own);
        return new PostgresEventLogs(database, own, limits);
    }

    private static VersionStore store(PostgresEventLogs logs) {
        return store(logs, TemporaryLimits.DEFAULT);
    }

    private static VersionStore store(PostgresEventLogs logs, TemporaryLimits limits) {
        return new VersionStore(logs.open("one"), Clock.systemUTC(), "", Duration.ofSeconds(30), new SaveLimit(10_000_000), Duration.ofMillis(5), limits);
    }

    private static Node name(int hour) {
        return NodeFactory.createURI("cgmes:model:SV:example:20260101T" + (10 + hour) + "0000Z");
    }

    /** The values of different hours have nothing in common. Thus each graph is a complete content. */
    private static Set<Triple> content(int hour, int size) {
        var triples = new HashSet<Triple>();
        for (int i = 0; i < size; i++) {
            triples.add(Triple.create(NodeFactory.createURI("urn:d" + i), NodeFactory.createURI("urn:v"), NodeFactory.createLiteralString(hour + "." + i)));
        }
        return triples;
    }

    private static Changes result(int hour) {
        return result(name(hour), content(hour, STATEMENTS));
    }

    /** The changes have the form that a client sends. */
    private static Changes result(Node name, Set<Triple> triples) {
        var graph = GraphMemFactory.createDefaultGraphSameTerm();
        triples.forEach(graph::add);
        var changes = new Changes();
        changes.create(name, graph, new Changes.Created(null, new GraphChange(triples, Set.of())));
        var out = new ByteArrayOutputStream();
        Blobs.writeChanges(changes, out);
        return Blobs.readFinalChanges(new ByteArrayInputStream(out.toByteArray()));
    }

    private static Commit add(VersionStore store, String branch, int hour) {
        return store.commit(branch, null, INFO, state -> result(hour)).orElseThrow();
    }

    private static Selector branch(String name) {
        return new Selector(name, null, null, null);
    }

    private static Set<Triple> read(VersionStore store, String branch, int hour) {
        return new HashSet<>(store.state(branch(branch)).graph(name(hour)).find().toList());
    }

    private long count(String query) {
        return database.read(connection -> {
            try (var rows = connection.createStatement().executeQuery("SELECT " + query)) {
                rows.next();
                return rows.getLong(1);
            }
        });
    }

    private long contents() {
        return count("count(*) FROM content");
    }

    private long unsaved() {
        return count("count(*) FROM unsaved_content");
    }

    @Test
    void theSaveOfAResultWritesOnlyReferences() {
        var logs = server(LONG, Duration.ZERO);
        var store = store(logs);
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        add(store, branch, 0);
        add(store, branch, 1);
        assertThat(contents()).isEqualTo(2);
        assertThat(unsaved()).isEqualTo(2);
        assertThat(count("sum(size) FROM unsaved_content")).isEqualTo(count("sum(length(data)) FROM content")).isEqualTo(logs.unsavedSize());
        // The graph and the changes of the commit are not in memory.
        assertThat(store.state(branch(branch)).state(name(0)).content().usesFile()).isTrue();
        assertThat(store.changes(store.resolve(branch(branch)).id()).contents().get(name(1)).usesFile()).isTrue();
        assertThat(read(store, branch, 0)).isEqualTo(content(0, STATEMENTS));

        var merged = store.merge("main", branch(branch), null, INFO).commit();
        assertThat(contents()).isEqualTo(2);
        assertThat(unsaved()).isZero();
        assertThat(logs.unsavedSize()).isZero();
        assertThat(merged.additions()).isEqualTo(2 * STATEMENTS);
        store.deleteBranch(branch, false, "Ada");
        logs.keepUnsaved();

        var other = store(server(LONG, Duration.ZERO));
        assertThat(read(other, "main", 0)).isEqualTo(content(0, STATEMENTS));
        assertThat(read(other, "main", 1)).isEqualTo(content(1, STATEMENTS));
        assertThat(other.changes(merged.id()).graphs()).containsOnlyKeys(name(0), name(1));
        assertThat(new HashSet<>(other.changes(merged.parents().getLast()).graphs().get(name(1)).additions())).isEqualTo(content(1, STATEMENTS));
    }

    @Test
    void aSmallGraphAndAChangeStayInMemory() {
        var store = store(server(LONG, Duration.ZERO), new TemporaryLimits(STATEMENTS + 1, Long.MAX_VALUE));
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        add(store, branch, 0);
        assertThat(contents()).isZero();
        store.merge("main", branch(branch), null, INFO);
        assertThat(read(store(server(LONG, Duration.ZERO)), "main", 0)).isEqualTo(content(0, STATEMENTS));
    }

    /** Two unsaved commits can use the same content. */
    @Test
    void aContentStaysUntilNoCommitUsesIt() {
        var logs = server(LONG, Duration.ZERO);
        var store = store(logs);
        var first = store.createTemporaryBranch(Selector.DEFAULT);
        var second = store.createTemporaryBranch(Selector.DEFAULT);
        var commit = add(store, first, 0);
        store.commit(second, null, INFO, state -> {
            var changes = new Changes();
            changes.adopt(name(0), store.state(commit.id()).state(name(0)).content());
            return changes;
        });
        assertThat(contents()).isEqualTo(1);
        assertThat(unsaved()).isEqualTo(2);
        long size = logs.unsavedSize();
        store.deleteBranch(first, false, "Ada");
        logs.keepUnsaved();
        assertThat(unsaved()).isEqualTo(1);
        assertThat(logs.unsavedSize()).isEqualTo(size);
        assertThat(read(store, second, 0)).isEqualTo(content(0, STATEMENTS));
        store.deleteBranch(second, false, "Ada");
        logs.keepUnsaved();
        assertThat(contents()).isZero();
        assertThat(logs.unsavedSize()).isZero();
    }

    /** A query that runs during the discard comes to its end, also if it did not open all graphs before. */
    @Test
    void aQueryCanContinueAfterADiscard() {
        var logs = server(LONG, Duration.ofMillis(1500));
        var store = store(logs);
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        add(store, branch, 0);
        var state = store.state(branch(branch));
        store.deleteBranch(branch, false, "Ada");
        assertThat(logs.unsavedSize()).isZero();
        logs.keepUnsaved();
        assertThat(contents()).isEqualTo(1);
        files.getLast().clean(Set::copyOf);
        assertThat(new HashSet<>(state.graph(name(0)).find().toList())).isEqualTo(content(0, STATEMENTS));
        await(() -> {
            logs.keepUnsaved();
            return contents() == 0;
        });
        assertThat(unsaved()).isZero();
    }

    @Test
    void deletedStepsAndUnusedBranchesReleaseTheirContents() {
        var logs = server(LONG, Duration.ZERO);
        var store = store(logs);
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        add(store, branch, 0);
        var second = add(store, branch, 1);
        store.deleteSteps(branch, second.id(), second.id());
        logs.keepUnsaved();
        assertThat(contents()).isEqualTo(1);
        store.discardUnused(Duration.ZERO);
        logs.keepUnsaved();
        assertThat(contents()).isZero();
    }

    @Test
    void theDeletionOfADatasetDeletesTheUnsavedContentsOfAllServers() {
        var logs = server(LONG, Duration.ZERO);
        var store = store(logs);
        add(store, store.createTemporaryBranch(Selector.DEFAULT), 0);
        assertThat(server(LONG, Duration.ZERO).delete("one")).isTrue();
        assertThat(contents()).isZero();
        store.close();
        logs.keepUnsaved();
        assertThat(logs.unsavedSize()).isZero();
    }

    /** A server that stopped with "kill" is a server that gives no sign of life. */
    @Test
    void aServerDeletesOnlyTheContentsOfAStoppedServer() {
        var timeout = Duration.ofSeconds(2);
        var stopped = server(timeout, Duration.ZERO);
        var active = server(timeout, Duration.ZERO);
        var own = server(timeout, Duration.ZERO);
        var lost = store(stopped);
        add(lost, lost.createTemporaryBranch(Selector.DEFAULT), 0);
        var kept = store(active);
        var branch = kept.createTemporaryBranch(Selector.DEFAULT);
        add(kept, branch, 1);
        await(() -> {
            assertThat(active.keepUnsaved()).isTrue();
            own.keepUnsaved();
            return contents() == 1;
        });
        assertThat(count("count(*) FROM server")).isEqualTo(1);
        assertThat(read(kept, branch, 1)).isEqualTo(content(1, STATEMENTS));

        // The stopped server continues, for example after a long pause of its computer.
        await(() -> !stopped.keepUnsaved());
        lost.discardLost();
        assertThat(lost.hasTemporaryBranches()).isFalse();
        assertThat(stopped.unsavedSize()).isZero();
        var next = lost.createTemporaryBranch(Selector.DEFAULT);
        add(lost, next, 2);
        assertThat(read(lost, next, 2)).isEqualTo(content(2, STATEMENTS));
        assertThat(count("count(*) FROM server")).isEqualTo(2);
    }

    /** After a pause of the database, no server gave a sign. This must not delete the data of a server that runs. */
    @Test
    void aGapBetweenTheChecksDeletesNothing() throws InterruptedException {
        var timeout = Duration.ofMillis(600);
        var active = server(timeout, Duration.ZERO);
        var other = server(timeout, Duration.ZERO);
        var store = store(active);
        add(store, store.createTemporaryBranch(Selector.DEFAULT), 0);
        other.keepUnsaved();
        Thread.sleep(700);
        other.keepUnsaved();
        assertThat(contents()).isEqualTo(1);
        assertThat(active.keepUnsaved()).isTrue();
    }

    /** The row of the server is missing before the next check. */
    @Test
    void aServerWithoutARowCannotWrite() {
        var logs = server(LONG, Duration.ZERO);
        var store = store(logs);
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        add(store, branch, 0);
        logs.keepUnsaved();
        database.write(connection -> connection.createStatement().execute("TRUNCATE server, unsaved_content"));
        assertThatThrownBy(() -> add(store, branch, 1)).isInstanceOf(DatabaseException.class);
        assertThat(logs.keepUnsaved()).isFalse();
        store.discardLost();
        assertThat(store.hasTemporaryBranches()).isFalse();
        add(store, store.createTemporaryBranch(Selector.DEFAULT), 1);
        assertThat(unsaved()).isEqualTo(1);
    }

    @Test
    void aStopDeletesTheContentsOfTheServer() {
        var logs = server(LONG, LONG);
        var store = store(logs);
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        add(store, branch, 0);
        store.merge("main", branch(branch), null, INFO);
        add(store, branch, 1);
        var discarded = store.createTemporaryBranch(Selector.DEFAULT);
        add(store, discarded, 2);
        store.deleteBranch(discarded, false, "Ada");
        logs.close();
        database = Database.open(Database.Settings.of(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 4), "store").orElseThrow();
        assertThat(contents()).isEqualTo(1);
        assertThat(count("count(*) FROM server")).isZero();
        assertThat(read(store(server(LONG, Duration.ZERO)), "main", 0)).isEqualTo(content(0, STATEMENTS));
    }

    private static void assertNoSpace(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, String setting) {
        assertThatThrownBy(action).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(VersionException.Code.NO_SPACE)).hasMessageContaining(setting);
    }

    // [utest->dsn~temporary-limits~1]
    @Test
    void theLimitAppliesToTheDataOfAllServers() {
        var probe = server(LONG, Duration.ZERO);
        var measured = store(probe);
        add(measured, measured.createTemporaryBranch(Selector.DEFAULT), 0);
        long size = probe.unsavedSize();

        var logs = server(new Limits(size * 5 / 2, LONG, Duration.ZERO));
        logs.keepUnsaved();
        var store = store(logs);
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        var commit = add(store, branch, 1);
        assertNoSpace(() -> add(store, branch, 2), "store.temporary-data.limit");
        assertThat(store.resolve(branch(branch)).id()).isEqualTo(commit.id());
        assertThat(contents()).isEqualTo(2);
        // The saved data does not count. The database keeps it.
        store.merge("main", branch(branch), null, INFO);
        add(store, branch, 2);
        assertNoSpace(() -> add(store, branch, 3), "store.temporary-data.limit");
        store.deleteBranch(branch, false, "Ada");
        add(store, store.createTemporaryBranch(Selector.DEFAULT), 3);
    }

    // [utest->dsn~temporary-limits~1]
    @Test
    void theLimitOfABranchDoesNotApplyToOtherBranches() {
        var logs = server(LONG, Duration.ZERO);
        var probe = store(logs);
        var first = probe.createTemporaryBranch(Selector.DEFAULT);
        add(probe, first, 0);
        long size = logs.unsavedSize();
        probe.deleteBranch(first, false, "Ada");
        var store = store(logs, new TemporaryLimits(1000, size * 5 / 2));
        var one = store.createTemporaryBranch(Selector.DEFAULT);
        add(store, one, 0);
        var second = add(store, one, 1);
        assertNoSpace(() -> add(store, one, 2), "store.temporary-data.branch-limit");
        add(store, store.createTemporaryBranch(Selector.DEFAULT), 2);
        store.deleteSteps(one, second.id(), second.id());
        add(store, one, 3);
    }

    /** If the disk is full, the result fails, but the server and all other data stay correct. */
    // [utest->dsn~temporary-limits~1]
    @Test
    void aFullDiskChangesNothing() {
        var logs = server(LONG, Duration.ZERO);
        var store = store(logs);
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        var before = add(store, branch, 0);
        try {
            sql("CREATE TABLESPACE small LOCATION '/small'");
            sql("ALTER TABLE content SET TABLESPACE small");
            // These statements do not become smaller with a compression.
            var large = random();
            assertThatThrownBy(() -> store.commit(branch, null, INFO, state -> result(name(1), large))).isInstanceOfSatisfying(DatabaseException.class,
                    e -> assertThat(e.isFull()).isTrue()).message().hasSizeLessThan(500);
            assertThat(store.resolve(branch(branch)).id()).isEqualTo(before.id());
            assertThat(logs.unsavedSize()).isEqualTo(count("sum(length(data)) FROM content"));
        } finally {
            sql("ALTER TABLE content SET TABLESPACE pg_default");
            sql("DROP TABLESPACE IF EXISTS small");
        }
        add(store, branch, 1);
        store.merge("main", branch(branch), null, INFO);
        assertThat(read(store, "main", 1)).isEqualTo(content(1, STATEMENTS));
    }

    private void sql(String statement) {
        database.read(connection -> connection.createStatement().execute(statement));
    }

    private static Set<Triple> random() {
        var random = new java.util.Random(1);
        var triples = new HashSet<Triple>();
        for (int i = 0; i < 100_000; i++) {
            triples.add(Triple.create(NodeFactory.createURI("urn:d" + i), NodeFactory.createURI("urn:v"), NodeFactory.createLiteralString(Long.toHexString(random.nextLong()))));
        }
        return triples;
    }

    /** Many calculations write at the same time as other clients discard their branches. */
    @Test
    void manyClientsKeepTheNumbersCorrect() {
        var logs = server(LONG, Duration.ZERO);
        var store = store(logs);
        var actions = new ArrayList<CompletableFuture<Void>>();
        for (int i = 0; i < 6; i++) {
            int hour = i;
            actions.add(CompletableFuture.runAsync(() -> {
                var branch = store.createTemporaryBranch(Selector.DEFAULT);
                add(store, branch, hour % 3);
                assertThat(read(store, branch, hour % 3)).isEqualTo(content(hour % 3, STATEMENTS));
                if (hour < 3) {
                    store.deleteBranch(branch, false, "Ada");
                }
            }));
            actions.add(CompletableFuture.runAsync(logs::keepUnsaved));
        }
        actions.forEach(CompletableFuture::join);
        logs.keepUnsaved();
        assertThat(logs.unsavedSize()).isEqualTo(count("coalesce(sum(length(data)), 0) FROM content"));
        store.discardUnused(Duration.ZERO);
        logs.keepUnsaved();
        assertThat(contents()).isZero();
        assertThat(logs.unsavedSize()).isZero();
    }

    /** Both parents of a merge can contain the same new graph, and a merge does not write it again. */
    @Test
    void aMergeOfTwoBranchesAndARevertUseTheSameContent() {
        var store = store(server(LONG, Duration.ZERO));
        var branch = store.createTemporaryBranch(Selector.DEFAULT);
        add(store, branch, 0);
        store.commit("main", null, INFO, state -> result(NodeFactory.createURI("urn:other"), content(9, 5)));
        long before = contents();
        var merged = store.merge("main", branch(branch), null, INFO).commit();
        assertThat(contents()).isEqualTo(before);
        var reverted = store.revert("main", merged.id(), null, INFO, List.of()).orElseThrow();
        assertThat(store.state(Selector.DEFAULT).contains(name(0))).isFalse();
        store.revert("main", reverted.id(), null, INFO, List.of());
        assertThat(read(store, "main", 0)).isEqualTo(content(0, STATEMENTS));
        assertThat(Map.of("rows", unsaved())).containsEntry("rows", 0L);
    }

    private static void await(java.util.function.BooleanSupplier condition) {
        long end = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).isLessThan(end);
            java.util.concurrent.locks.LockSupport.parkNanos(50_000_000);
        }
    }
}
