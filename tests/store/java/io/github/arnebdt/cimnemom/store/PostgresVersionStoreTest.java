package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.settings.WorkSettings;
import io.github.arnebdt.cimnemom.store.log.EventLog;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.PostgresEventLogs;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.data.GraphCopies;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import io.github.arnebdt.cimnemom.version.Selector;
import java.time.Clock;
import java.time.Duration;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Runs all tests of the version store with a PostgreSQL database. */
// [utest->dsn~event-log~2]
// [utest->dsn~jelly-blobs~1]
@Testcontainers
class PostgresVersionStoreTest extends VersionStoreTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    private static final Node NAME = NodeFactory.createURI("http://example.org/g");
    private static final Triple OLD = Triple.create(NAME, NAME, NAME);

    private static final Commit.Info INFO = new Commit.Info("Ada", "");

    Database database;

    @Override
    EventLogs logs() {
        database = Database.open(Database.Settings.of(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 4), "store")
                .orElseThrow();
        database.write(connection -> connection.createStatement()
                .execute("TRUNCATE dataset, event, delta, snapshot, content, loaded_branch, server, unsaved_content"));
        return newLogs();
    }

    /** Make the logs of one more server. */
    PostgresEventLogs newLogs() {
        return new PostgresEventLogs(database);
    }

    static String url() {
        return POSTGRES.getJdbcUrl();
    }

    static String user() {
        return POSTGRES.getUsername();
    }

    static String password() {
        return POSTGRES.getPassword();
    }

    @AfterEach
    void close() {
        database.close();
    }

    @Override
    long contents(long expected) {
        return database.read(connection -> {
            try (var rows = connection.createStatement().executeQuery("SELECT count(*) FROM content")) {
                rows.next();
                return rows.getLong(1);
            }
        });
    }

    /** The complete contents, the contents with a base, and the size of all data. */
    private List<Long> sizes() {
        return database.read(connection -> {
            try (var rows = connection.createStatement().executeQuery("SELECT count(*) FILTER (WHERE base IS NULL), count(base), "
                    + "coalesce(sum(length(data) + coalesce(length(removed), 0)), 0) FROM content")) {
                rows.next();
                return List.of(rows.getLong(1), rows.getLong(2), rows.getLong(3));
            }
        });
    }

    private static Changes hours(int first, int last) {
        var changes = new Changes();
        for (int hour = first; hour < last; hour++) {
            var change = changes.in(NodeFactory.createURI("urn:SSH:20260101T" + (10 + hour) + "0000Z"));
            for (int device = 0; device < 3000; device++) {
                change.add(Triple.create(NodeFactory.createURI("urn:d" + device), NAME, NodeFactory.createLiteralString(device % 50 == 0 ? hour + "." + device : "x")));
            }
        }
        return changes;
    }

    /** The additions and deletions of all contents in the database. The sequence of the statements in the binary data has no meaning. */
    private Set<List<Set<Triple>>> data() {
        return database.read(connection -> {
            try (var rows = connection.createStatement().executeQuery("SELECT data, removed FROM content")) {
                var all = new HashSet<List<Set<Triple>>>();
                while (rows.next()) {
                    var removed = rows.getBytes(2);
                    all.add(List.of(Blobs.readTriples(rows.getBytes(1)), removed == null ? Set.of() : Blobs.readTriples(removed)));
                }
                return all;
            }
        });
    }

    // [utest->dsn~graph-tasks~2]
    @Test
    void theNumberOfThreadsDoesNotChangeTheResult() {
        var results = new ArrayList<Set<List<Set<Triple>>>>();
        try {
            for (int threads : new int[] {1, 2, 64}) {
                GraphTasks.configure(new WorkSettings(threads, null, null, null, null, null));
                close();
                // More threads than connections
                var one = new VersionStore(logs().create("one"), Clock.systemUTC());
                one.commit("main", null, INFO, state -> hours(0, 12));
                one.commit("main", null, INFO, state -> hours(12, 13));
                results.add(data());
                var again = new VersionStore(newLogs().open("one"), Clock.systemUTC());
                var state = again.state(Selector.DEFAULT);
                hours(0, 13).graphs().forEach((name, change) -> assertThat(Set.copyOf(state.graph(name).find().toList())).isEqualTo(change.additions()));
            }
        } finally {
            GraphTasks.configure(WorkSettings.defaults());
        }
        assertThat(results.getFirst()).hasSize(13);
        assertThat(results).allMatch(results.getFirst()::equals);
    }

    // [utest->dsn~content-base~1]
    @Test
    void storesOnlyTheDifferencesOfSimilarGraphs() {
        var logs = newLogs();
        var one = new VersionStore(logs.create("one"), Clock.systemUTC());
        var info = new Commit.Info("Ada", "");
        one.commit("main", null, info, state -> hours(0, 5));
        assertThat(sizes().subList(0, 2)).containsExactly(1L, 4L);
        long size = sizes().get(2);
        one.commit("main", null, info, state -> hours(5, 10));
        assertThat(sizes().subList(0, 2)).containsExactly(1L, 9L);
        assertThat(sizes().get(2)).isLessThan(2 * size);

        // Different servers read the same data. One server reads it only one time for all datasets.
        for (var server : List.of(logs, newLogs())) {
            var store = new VersionStore(server.open("one"), Clock.systemUTC());
            var state = store.state(Selector.DEFAULT);
            hours(0, 10).graphs().forEach((name, change) -> assertThat(Set.copyOf(state.graph(name).find().toList())).isEqualTo(change.additions()));
            assertThat(store.changes(store.branches().get("main")).additions()).isEqualTo(15_000);
            var again = new VersionStore(server.open("one"), Clock.systemUTC()).state(Selector.DEFAULT);
            assertThat(state.names()).allMatch(name -> state.state(name).content() == again.state(name).content());
        }

        // The base stays in the database while a different graph uses it.
        var datasets = new Datasets(logs, Clock.systemUTC(), new StoreSettings(null, null, null, Duration.ZERO, Duration.ofHours(1), "", null, TestSettings.temporaryData(), 32, null, null, null, 10_000, null, null, Duration.ZERO, null, null));
        datasets.create("two");
        var last = NodeFactory.createURI("urn:SSH:20260101T190000Z");
        datasets.copy("two", "main", null, null, info, new GraphCopies("one", Map.of(last, one.branches().get("main")), new Changes()));
        datasets.delete("one");
        assertThat(sizes().subList(0, 2)).containsExactly(1L, 1L);
        var copy = new VersionStore(newLogs().open("two"), Clock.systemUTC()).state(Selector.DEFAULT);
        assertThat(copy.size(last)).isEqualTo(3000);
        // A server writes the base again if the database does not contain it.
        datasets.delete("two");
        assertThat(sizes().getFirst()).isZero();
        var three = new VersionStore(logs.create("three"), Clock.systemUTC());
        three.commit("main", null, info, state -> hours(3, 4));
        var read = new VersionStore(newLogs().open("three"), Clock.systemUTC()).state(Selector.DEFAULT);
        assertThat(Set.copyOf(read.graph(NodeFactory.createURI("urn:SSH:20260101T130000Z")).find().toList())).isEqualTo(hours(3, 4).graphs().values().iterator().next().additions());
        assertThat(one.state(Selector.DEFAULT).names()).hasSize(10);
    }

    // [utest->dsn~created-graphs~1]
    // [utest->dsn~content-base~1]
    @Test
    void theDatabaseContainsNewGraphsWithTheirBase() {
        var logs = newLogs();
        var info = new Commit.Info("Ada", "");
        var one = new VersionStore(logs.create("one"), Clock.systemUTC());
        one.commit("main", null, info, state -> createdHours(0, 5));
        assertThat(sizes().subList(0, 2)).containsExactly(1L, 4L);
        // The last hour is the complete one.
        long complete = database.read(connection -> {
            try (var rows = connection.createStatement().executeQuery("SELECT count(*) FROM delta d JOIN content c ON c.id = d.additions "
                    + "WHERE c.base IS NULL AND d.graph LIKE '%T140000Z'")) {
                rows.next();
                return rows.getLong(1);
            }
        });
        assertThat(complete).isEqualTo(1);
        // Two datasets share the equal graph.
        var two = new VersionStore(logs.create("two"), Clock.systemUTC());
        two.commit("main", null, info, state -> createdHours(3, 5));
        assertThat(sizes().subList(0, 2)).containsExactly(1L, 5L);
        // The base stays while a different dataset uses it.
        logs.delete("one");
        assertThat(sizes().subList(0, 2)).containsExactly(1L, 1L);
        var read = new VersionStore(newLogs().open("two"), Clock.systemUTC()).state(Selector.DEFAULT);
        createdHours(3, 5).graphs().forEach((name, change) -> assertThat(Set.copyOf(read.graph(name).find().toList())).isEqualTo(change.additions()));
    }

    // [utest->dsn~loaded-branches~2]
    @Test
    void theBranchesOfAnOldDatabaseStayInMemory() throws Exception {
        try (var connection = POSTGRES.createConnection(""); var statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE old");
        }
        var url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/old");
        Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()).schemas("store").createSchemas(true)
                .locations("classpath:db/store").target("1").load().migrate();
        try (var connection = DriverManager.getConnection(url, POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.createStatement()) {
            statement.execute("INSERT INTO store.dataset (name) VALUES ('grid')");
            try (var insert = connection.prepareStatement("INSERT INTO store.delta VALUES (1, ?, 'http://example.org/g', ?, ?)")) {
                insert.setObject(1, UUID.fromString("01a2aa12-4837-7883-adf1-3bdf5c63ee8d"));
                insert.setBytes(2, Blobs.write(Stream.of(OLD)));
                insert.setBytes(3, Blobs.write(Stream.of()));
                insert.executeUpdate();
            }
            var id = "\"01a2aa12-4837-7883-adf1-3bdf5c63ee8d\"";
            int number = 0;
            for (var event : List.of("BRANCH main " + id, "BRANCH study " + id, "BRANCH gone " + id, "TAG t " + id, "BRANCH gone null")) {
                var parts = event.split(" ");
                statement.execute("INSERT INTO store.event VALUES (1, " + ++number + ", now(), '{\"type\":\"" + parts[0] + "\",\"name\":\"" + parts[1]
                        + "\",\"target\":" + parts[2] + "}')");
            }
        }
        try (var migrated = Database.open(Database.Settings.of(url, POSTGRES.getUsername(), POSTGRES.getPassword(), 2), "store").orElseThrow()) {
            assertThat(new PostgresEventLogs(migrated).loaded()).isEqualTo(Map.of("grid", Set.of("main", "study")));
            var changes = new PostgresEventLogs(migrated).open("grid").changes(UUID.fromString("01a2aa12-4837-7883-adf1-3bdf5c63ee8d"));
            assertThat(changes.graphs().get(OLD.getSubject()).additions()).containsExactly(OLD);
            assertThat(changes.deletions()).isZero();
        }
    }

    private static Changes one(int number) {
        var changes = new Changes();
        changes.in(NAME).add(Triple.create(NAME, NAME, NodeFactory.createLiteralString("" + number)));
        return changes;
    }

    private long count(String condition) {
        return database.read(connection -> {
            try (var rows = connection.createStatement().executeQuery("SELECT count(*) FROM " + condition)) {
                rows.next();
                return rows.getLong(1);
            }
        });
    }

    /** With a part of the history, the server would show incorrect data. */
    // [utest->dsn~event-log~2]
    // [utest->dsn~datasets~5]
    @Test
    void anIncompleteHistoryIsNotReadable() {
        var datasets = datasets(newLogs());
        datasets.create("one");
        datasets.create("two");
        for (int i = 0; i < 3; i++) {
            int number = i;
            datasets.get("one").commit("main", null, INFO, state -> one(number));
        }
        database.write(connection -> connection.createStatement().executeUpdate("DELETE FROM event WHERE number = 3"));
        var other = datasets(newLogs());
        assertThatThrownBy(() -> other.get("one")).hasMessageContaining("dataset one").hasRootCauseMessage("The event 3 is missing.");
        other.refresh();
        assertThat(other.get("two").branches()).containsKey("main");
        assertThat(count("event WHERE number = 4")).isEqualTo(1);
    }

    /** A different server uses a content at the same moment in which this server deletes it. */
    // [utest->dsn~graph-copies~1]
    // [utest->dsn~delete-data~3]
    @Test
    void aDeletionKeepsAContentThatADifferentTransactionStartsToUse() throws Exception {
        var datasets = datasets(newLogs());
        datasets.create("one");
        datasets.create("two");
        datasets.get("one").commit("main", null, INFO, state -> one(1));
        assertThat(contents(1)).isEqualTo(1);
        try (var connection = DriverManager.getConnection(url(), user(), password()); var statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.executeUpdate("INSERT INTO store.delta (dataset, commit, graph, additions) SELECT (SELECT id FROM store.dataset WHERE name = 'two'), commit, graph, additions FROM store.delta");
            var deletion = CompletableFuture.runAsync(() -> datasets.delete("one"));
            for (int i = 0; i < 500 && count("pg_locks WHERE NOT granted") == 0; i++) {
                Thread.sleep(10);
            }
            assertThat(count("pg_locks WHERE NOT granted")).isPositive();
            assertThat(deletion).isNotDone();
            connection.commit();
            deletion.get(20, TimeUnit.SECONDS);
        }
        assertThat(datasets.names()).containsExactly("Grid", "two");
        assertThat(contents(1)).isEqualTo(1);
        assertThat(count("delta d JOIN content c ON c.id = d.additions")).isEqualTo(1);
        // Without its last user, the content disappears.
        datasets.delete("two");
        assertThat(contents(0)).isZero();
    }

    /** A cleanup deletes the snapshot of the source after the store selected it for the copy. */
    // [utest->dsn~graph-copies~1]
    @Test
    void aCopyTriesAgainIfItsSourceDisappears() {
        var failures = new AtomicInteger();
        var original = newLogs();
        var datasets = datasets((EventLogs) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {EventLogs.class}, (proxy, method, arguments) -> {
            var result = method.invoke(original, arguments);
            return result instanceof EventLog log && arguments[0].equals("two") ? disturbed(log, failures) : result;
        }));
        datasets.create("one");
        datasets.create("two");
        datasets.get("one").commit("main", null, INFO, state -> one(1));
        var source = datasets.get("one").commit("main", null, INFO, state -> one(2)).orElseThrow();
        var start = datasets.get("two").branches().get("main");
        var request = new GraphCopies("one", Map.of(NAME, source.id()), new Changes());

        failures.set(100);
        assertThatThrownBy(() -> datasets.copy("two", "main", null, null, INFO, request)).isInstanceOf(EventLog.MissingCopyException.class);
        assertThat(datasets.get("two").branches()).containsEntry("main", start);
        assertThat(datasets.get("two").state(Selector.DEFAULT).names()).isEmpty();

        failures.set(1);
        assertThat(datasets.copy("two", "main", start, null, INFO, request).additions()).isEqualTo(2);
        assertThat(failures).hasValue(0);
        assertThat(datasets(newLogs()).get("two").state(Selector.DEFAULT).size(NAME)).isEqualTo(2);
    }

    /** Deletes all snapshots before some of the next events. */
    private EventLog disturbed(EventLog log, AtomicInteger failures) {
        return (EventLog) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {EventLog.class}, (proxy, method, arguments) -> {
            if (method.getName().equals("append") && failures.getAndUpdate(number -> Math.max(0, number - 1)) > 0) {
                database.write(connection -> connection.createStatement().executeUpdate("DELETE FROM snapshot"));
            }
            try {
                return method.invoke(log, arguments);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }

    // [utest->dsn~database-setting~3]
    @Test
    void aStatementHasATimeLimit() {
        var limit = database.read(connection -> {
            try (var rows = connection.createStatement().executeQuery("SHOW statement_timeout")) {
                rows.next();
                return rows.getString(1);
            }
        });
        assertThat(limit).isEqualTo("5min");
        assertThatThrownBy(() -> Database.open(Database.Settings.of(url(), user(), password(), 1, Duration.ZERO), "store")).hasMessageContaining("The setting store.database.timeout has the value 0s. It must be from 1ms to 1d.");
        try (var fast = Database.open(Database.Settings.of(url(), user(), password(), 1, java.time.Duration.ofMillis(300)), "store").orElseThrow()) {
            assertThatThrownBy(() -> fast.read(connection -> connection.createStatement().execute("SELECT pg_sleep(20)"))).hasMessageContaining("timeout");
            // The connection stays usable.
            assertThat(fast.isReady()).isTrue();
        }
    }

    // [utest->dsn~database-setting~3]
    @Test
    void aRequestWaitsForAFreeConnection() {
        var values = Map.of("d.url", url(), "d.user", user(), "d.password", password(), "d.pool", "1", "d.pool-wait", "300ms", "d.min-idle", "0", "d.idle", "10s", "d.connect-timeout", "3s");
        var settings = new Binder(new MapConfigurationPropertySource(values)).bind("d", Database.Settings.class).get();
        assertThat(settings.timeout()).isEqualTo(Duration.ofMinutes(5));
        try (var small = Database.open(settings, "store").orElseThrow()) {
            var start = System.nanoTime();
            small.read(first -> {
                // The health examination does not wait for a free connection.
                assertThat(small.isReady()).isTrue();
                assertThatThrownBy(() -> small.read(second -> second.isValid(1))).hasMessageContaining("not available");
                return null;
            });
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isBetween(Duration.ofMillis(250), Duration.ofSeconds(10));
            assertThat(small.isReady()).isTrue();
        }
    }

    // [utest->dsn~database-limits~1]
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void theLogTellsThatTheDatabaseHasTooFewConnections(CapturedOutput output) {
        Database.open(Database.Settings.of(url(), user(), password(), 20), "store").orElseThrow().close();
        assertThat(output).doesNotContain("max_connections");
        // The pool opens its connections in the background, thus this pool does not open many of them.
        var settings = Database.Settings.of(url(), user(), password(), 1);
        var large = new Database.Settings(settings.url(), settings.user(), settings.password(), 101, settings.timeout(), settings.connectTimeout(), settings.answerReserve(), settings.poolWait(), 0,
                settings.idle(), settings.lifetime(), settings.readyTimeout());
        Database.open(large, "store").orElseThrow().close();
        assertThat(output).contains("The setting store.database.pool permits 101 connections").contains("Increase max_connections");
    }

    // [utest->dsn~database-setting~3]
    @Test
    void aLostConnectionHasATimeLimit() throws Exception {
        try (var proxy = new SilentProxy(POSTGRES.getHost(), POSTGRES.getMappedPort(5432));
             var lost = Database.open(Database.Settings.of(url().replaceFirst("//[^/]+/", "//localhost:" + proxy.port() + "/") + "&socketTimeout=1", user(), password(), 1), "store").orElseThrow()) {
            assertThat(lost.isReady()).isTrue();
            proxy.silence();
            var start = System.nanoTime();
            assertThatThrownBy(() -> lost.read(connection -> connection.createStatement().execute("SELECT 1"))).isInstanceOf(Database.DatabaseException.class);
            assertThat(java.time.Duration.ofNanos(System.nanoTime() - start)).isLessThan(java.time.Duration.ofSeconds(40));
        }
    }

    /** Loses all data without a message, as a network with an error. */
    private static final class SilentProxy implements AutoCloseable {
        private final java.net.ServerSocket server = new java.net.ServerSocket(0, 50, java.net.InetAddress.getLoopbackAddress());
        private volatile boolean isSilent;

        SilentProxy(String host, int port) throws java.io.IOException {
            Thread.startVirtualThread(() -> {
                while (!server.isClosed()) {
                    try {
                        var client = server.accept();
                        var target = new java.net.Socket(host, port);
                        Thread.startVirtualThread(() -> copy(client, target));
                        Thread.startVirtualThread(() -> copy(target, client));
                    } catch (java.io.IOException e) {
                        return;
                    }
                }
            });
        }

        int port() {
            return server.getLocalPort();
        }

        void silence() {
            isSilent = true;
        }

        private void copy(java.net.Socket from, java.net.Socket to) {
            var buffer = new byte[8192];
            try {
                for (int n = from.getInputStream().read(buffer); n >= 0; n = from.getInputStream().read(buffer)) {
                    if (!isSilent) {
                        to.getOutputStream().write(buffer, 0, n);
                        to.getOutputStream().flush();
                    }
                }
                to.close();
            } catch (java.io.IOException e) {
                // The other side closed the connection.
            }
        }

        @Override
        public void close() throws java.io.IOException {
            server.close();
        }
    }
}
