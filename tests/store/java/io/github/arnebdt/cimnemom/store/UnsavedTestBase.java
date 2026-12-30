package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.data.Database;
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
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.FileSystemUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** A database, its servers and results for the tests of temporary branches. */
@Testcontainers
abstract class UnsavedTestBase {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine")
            .withTmpFs(Map.of("/small", "rw,size=1m,uid=70"));

    static final Commit.Info INFO = new Commit.Info("Ada", "");
    static final Duration LONG = Duration.ofHours(1);
    static final int STATEMENTS = 1500;

    @TempDir
    Path directory;
    Database database;
    final List<GraphFiles> files = new ArrayList<>();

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
        // A thread can still make the file of a new graph. JUnit cannot delete the directory at the same time.
        await(() -> {
            try {
                for (int i = 0; i < files.size(); i++) {
                    FileSystemUtils.deleteRecursively(directory.resolve("" + i));
                }
                return true;
            } catch (IOException e) {
                return false;
            }
        });
    }

    PostgresEventLogs server(Duration timeout, Duration grace) {
        return server(new Limits(Long.MAX_VALUE, timeout, grace));
    }

    PostgresEventLogs server(Limits limits) {
        var own = new GraphFiles(directory.resolve("" + files.size()), 1L << 30, List.of("cgmes:model:SV:"), 1000, Duration.ZERO);
        files.add(own);
        return new PostgresEventLogs(database, own, limits);
    }

    static VersionStore store(PostgresEventLogs logs) {
        return store(logs, TemporaryLimits.DEFAULT);
    }

    static VersionStore store(PostgresEventLogs logs, TemporaryLimits limits) {
        return new VersionStore(logs.open("one"), Clock.systemUTC(), "", Duration.ofSeconds(30), new SaveLimit(10_000_000), Duration.ofMillis(5), limits);
    }

    static Node name(int hour) {
        return NodeFactory.createURI("cgmes:model:SV:example:20260101T" + (10 + hour) + "0000Z");
    }

    /** The values of different hours have nothing in common. Thus each graph is a complete content. */
    static Set<Triple> content(int hour, int size) {
        var triples = new HashSet<Triple>();
        for (int i = 0; i < size; i++) {
            triples.add(Triple.create(NodeFactory.createURI("urn:d" + i), NodeFactory.createURI("urn:v"), NodeFactory.createLiteralString(hour + "." + i)));
        }
        return triples;
    }

    static Changes result(int hour) {
        return result(name(hour), content(hour, STATEMENTS));
    }

    /** The changes have the form that a client sends. */
    static Changes result(Node name, Set<Triple> triples) {
        var graph = GraphMemFactory.createDefaultGraphSameTerm();
        triples.forEach(graph::add);
        var changes = new Changes();
        changes.create(name, graph, new Changes.Created(null, new GraphChange(triples, Set.of())));
        var out = new ByteArrayOutputStream();
        Blobs.writeChanges(changes, out);
        return Blobs.readFinalChanges(new ByteArrayInputStream(out.toByteArray()));
    }

    static Commit add(VersionStore store, String branch, int hour) {
        return store.commit(branch, null, INFO, state -> result(hour)).orElseThrow();
    }

    static Selector branch(String name) {
        return new Selector(name, null, null, null);
    }

    static Set<Triple> read(VersionStore store, String branch, int hour) {
        return new HashSet<>(store.state(branch(branch)).graph(name(hour)).find().toList());
    }

    long count(String query) {
        return database.read(connection -> {
            try (var rows = connection.createStatement().executeQuery("SELECT " + query)) {
                rows.next();
                return rows.getLong(1);
            }
        });
    }

    long contents() {
        return count("count(*) FROM content");
    }

    long unsaved() {
        return count("count(*) FROM unsaved_content");
    }

    /** What the store does regularly. This server did not lose its contents. */
    static void keep(PostgresEventLogs logs) {
        logs.giveSign(() -> {
            throw new AssertionError("The contents of an active server disappeared.");
        });
        logs.cleanUnsaved();
    }

    static void assertBusy(org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(VersionException.Code.BUSY)).hasMessageContaining("is lost");
    }

    static void await(java.util.function.BooleanSupplier condition) {
        long end = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).isLessThan(end);
            java.util.concurrent.locks.LockSupport.parkNanos(50_000_000);
        }
    }
}
