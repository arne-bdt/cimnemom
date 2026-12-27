package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.PostgresEventLogs;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.data.GraphCopies;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import java.time.Clock;
import java.time.Duration;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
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

    Database database;

    @Override
    EventLogs logs() {
        database = Database.open(new Database.Settings(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 4, null), "store")
                .orElseThrow();
        database.write(connection -> connection.createStatement()
                .execute("TRUNCATE dataset, event, delta, snapshot, content, loaded_branch"));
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
        var datasets = new Datasets(logs, Clock.systemUTC(), new StoreSettings(null, null, null, Duration.ZERO, Duration.ofHours(1), "", null, 32, null));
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
        try (var migrated = Database.open(new Database.Settings(url, POSTGRES.getUsername(), POSTGRES.getPassword(), 2, null), "store").orElseThrow()) {
            assertThat(new PostgresEventLogs(migrated).loaded()).isEqualTo(Map.of("grid", Set.of("main", "study")));
            var changes = new PostgresEventLogs(migrated).open("grid").changes(UUID.fromString("01a2aa12-4837-7883-adf1-3bdf5c63ee8d"));
            assertThat(changes.graphs().get(OLD.getSubject()).additions()).containsExactly(OLD);
            assertThat(changes.deletions()).isZero();
        }
    }

    // [utest->dsn~database-setting~2]
    @Test
    void aStatementHasATimeLimit() {
        var limit = database.read(connection -> {
            try (var rows = connection.createStatement().executeQuery("SHOW statement_timeout")) {
                rows.next();
                return rows.getString(1);
            }
        });
        assertThat(limit).isEqualTo("5min");
        try (var fast = Database.open(new Database.Settings(url(), user(), password(), 1, java.time.Duration.ofMillis(300)), "store").orElseThrow()) {
            assertThatThrownBy(() -> fast.read(connection -> connection.createStatement().execute("SELECT pg_sleep(20)"))).hasMessageContaining("timeout");
            // The connection stays usable.
            assertThat(fast.isReady()).isTrue();
        }
    }

    // [utest->dsn~database-setting~2]
    @Test
    void aLostConnectionHasATimeLimit() throws Exception {
        try (var proxy = new SilentProxy(POSTGRES.getHost(), POSTGRES.getMappedPort(5432));
             var lost = Database.open(new Database.Settings(url().replaceFirst("//[^/]+/", "//localhost:" + proxy.port() + "/") + "&socketTimeout=1", user(), password(), 1, null), "store").orElseThrow()) {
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
