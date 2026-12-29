package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.data.Blobs;
import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.store.log.PostgresEventLogs;
import io.github.arnebdt.cimnemom.version.Selector;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.util.UUID;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** A database from before the change of the name "scenario" to "study". */
// [utest->dsn~study-names~1]
@Testcontainers
class StudyNamesTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    private static final Node OLD = NodeFactory.createURI("cgmes:scenario");
    private static final Node NEW = NodeFactory.createURI("cgmes:study");
    private static final Node OTHER = NodeFactory.createURI("cgmes:model:EQ");
    private static final UUID FIRST = UUID.fromString("01a2aa12-4837-7883-adf1-3bdf5c63ee8d");
    private static final UUID SECOND = UUID.fromString("01a2aa12-4838-7883-adf1-3bdf5c63ee8d");

    private static Triple fact(Node subject, String value) {
        return Triple.create(subject, NodeFactory.createURI("urn:p"), NodeFactory.createLiteralString(value));
    }

    private static void insert(Connection connection, String sql, Object... values) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            statement.executeUpdate();
        }
    }

    private static void content(Connection connection, long id, Long base, Triple added, Triple removed) throws SQLException {
        var data = Blobs.write(Stream.of(added));
        // Only complete contents have a hash.
        insert(connection, "INSERT INTO store.content (id, base, data, removed, hash, triples) OVERRIDING SYSTEM VALUE VALUES (?, ?::bigint, ?, ?, CASE WHEN ?::bigint IS NULL THEN sha256(?) END, 1)",
                id, base, data, removed == null ? null : Blobs.write(Stream.of(removed)), base, data);
    }

    private static void event(Connection connection, int number, UUID id, String parents, String graphs, String objects) throws SQLException {
        insert(connection, "INSERT INTO store.event VALUES (1, ?, now(), ?::jsonb)", number, """
                {"type":"BRANCH","name":"main","target":"%s","time":"2026-01-01T00:00:00Z","author":"Ada","commit":{"id":"%s","parents":[%s],"time":"2026-01-01T00:00:00Z","author":"Ada",
                "message":"Make a scenario from grid","graphs":%s%s}}""".formatted(id, id, parents, graphs, objects));
    }

    @Test
    void theUpdateStopsIfADatasetHasBothGraphs() throws Exception {
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            connection.createStatement().execute("CREATE DATABASE two_names");
        }
        var url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/two_names");
        var flyway = Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()).schemas("store").createSchemas(true).locations("classpath:db/store");
        flyway.target("6").load().migrate();
        try (var connection = DriverManager.getConnection(url, POSTGRES.getUsername(), POSTGRES.getPassword())) {
            insert(connection, "INSERT INTO store.dataset (name) VALUES ('tomorrow'), ('today')");
            content(connection, 1, null, fact(OLD, "a"), null);
            var delta = "INSERT INTO store.delta (dataset, commit, graph, additions) VALUES (?, ?, ?, 1)";
            insert(connection, delta, 1, FIRST, "cgmes:scenario");
            insert(connection, delta, 1, SECOND, "cgmes:study");
            insert(connection, delta, 2, FIRST, "cgmes:scenario");
        }
        var newest = flyway.target("latest").load();
        assertThatThrownBy(newest::migrate).hasStackTraceContaining("these datasets contain both graphs: tomorrow.");
        try (var connection = DriverManager.getConnection(url, POSTGRES.getUsername(), POSTGRES.getPassword());
                var rows = connection.createStatement().executeQuery("SELECT count(*) FROM store.delta WHERE graph = 'cgmes:scenario'")) {
            rows.next();
            assertThat(rows.getInt(1)).isEqualTo(2);
        }
    }

    @Test
    void allCommitsGetTheNewName() throws Exception {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()).schemas("store").createSchemas(true)
                .locations("classpath:db/store").target("6").load().migrate();
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            insert(connection, "INSERT INTO store.dataset (name) VALUES ('tomorrow')");
            content(connection, 1, null, fact(OLD, "a"), null);
            // The other graph can contain the old name as a value. It is not the origin of a study, thus it stays.
            content(connection, 2, null, fact(OTHER, "cgmes:scenario"), null);
            content(connection, 3, null, fact(OLD, "b"), null);
            // The complete graph of the second commit is relative to a graph that only this content uses.
            content(connection, 4, null, fact(OLD, "base"), null);
            content(connection, 5, 4L, fact(OLD, "b"), fact(OLD, "base"));
            var delta = "INSERT INTO store.delta (dataset, commit, graph, additions, deletions) VALUES (1, ?, ?, ?::bigint, ?::bigint)";
            insert(connection, delta, FIRST, "cgmes:scenario", 1L, null);
            insert(connection, delta, FIRST, "cgmes:model:EQ", 2L, null);
            insert(connection, delta, SECOND, "cgmes:scenario", 3L, 1L);
            insert(connection, "INSERT INTO store.snapshot (dataset, commit, graph, content) VALUES (1, ?, 'cgmes:scenario', 5)", SECOND);
            insert(connection, "INSERT INTO store.loaded_branch (dataset, branch, author) VALUES (1, 'main', 'Ada')");
            event(connection, 1, FIRST, "", "[\"cgmes:model:EQ\",\"cgmes:scenario\"]",
                    ",\"objects\":[{\"graph\":\"cgmes:scenario\",\"added\":1,\"changed\":0,\"deleted\":0},{\"graph\":\"cgmes:model:EQ\",\"added\":1,\"changed\":0,\"deleted\":0}]");
            // The store did not count the objects of this commit.
            event(connection, 2, SECOND, "\"" + FIRST + "\"", "[\"cgmes:scenario\"]", "");
        }
        try (var database = Database.open(Database.Settings.of(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), 2), "store").orElseThrow()) {
            var log = new PostgresEventLogs(database).open("tomorrow");
            var commits = log.read(0).stream().map(event -> event.commit()).toList();
            assertThat(commits.get(0).graphs()).containsExactly("cgmes:model:EQ", "cgmes:study");
            assertThat(commits.get(0).objects()).extracting(count -> count.graph()).containsExactly("cgmes:study", "cgmes:model:EQ");
            assertThat(commits.get(1).graphs()).containsExactly("cgmes:study");
            assertThat(commits.get(1).objects()).isNull();
            // The message is the text of a user or of that time.
            assertThat(commits.get(0).message()).isEqualTo("Make a scenario from grid");

            var first = log.changes(FIRST).graphs();
            assertThat(first).containsOnlyKeys(NEW, OTHER);
            assertThat(first.get(NEW).additions()).containsExactly(fact(NEW, "a"));
            assertThat(first.get(OTHER).additions()).containsExactly(fact(OTHER, "cgmes:scenario"));
            var second = log.changes(SECOND).graphs().get(NEW);
            assertThat(second.additions()).containsExactly(fact(NEW, "b"));
            assertThat(second.deletions()).containsExactly(fact(NEW, "a"));
            assertThat(log.snapshots().get(SECOND)).containsExactly(NEW);

            var state = new VersionStore(log, Clock.systemUTC()).state(Selector.DEFAULT);
            assertThat(state.graph(NEW).find().toList()).containsExactly(fact(NEW, "b"));
            assertThat(state.graph(OLD).isEmpty()).isTrue();
            int[] counts = database.read(connection -> {
                try (var rows = connection.createStatement().executeQuery("SELECT count(*) FILTER (WHERE hash IS NOT NULL), count(*) FILTER (WHERE hash <> sha256(data)) FROM content")) {
                    rows.next();
                    return new int[] {rows.getInt(1), rows.getInt(2)};
                }
            });
            assertThat(counts).containsExactly(4, 0);
        }
    }
}
