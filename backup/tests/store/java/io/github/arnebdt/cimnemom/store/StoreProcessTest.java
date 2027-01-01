package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.version.Uuid7;
import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Runs the store in its own process. The tests stop this process or the database during a save in the background. */
// [utest->dsn~background-saving~2]
// [utest->dsn~saving-state~1]
@Testcontainers
@Timeout(180)
class StoreProcessTest {

    private static final int DATABASE_PORT = freePort();
    /** The port must stay the same after a restart of the database. */
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    static {
        POSTGRES.setPortBindings(List.of("127.0.0.1:" + DATABASE_PORT + ":5432"));
    }

    @TempDir
    private Path directory;
    private final HttpClient client = HttpClient.newHttpClient();
    private final int port = freePort();
    private final String dataset = "d" + UUID.randomUUID();
    private Process store;

    /** A port that the operating system does not give to other programs. Otherwise a test in a different process can get it before the service uses it. */
    private static int freePort() {
        while (true) {
            int port = ThreadLocalRandom.current().nextInt(10_000, 32_768);
            try (var socket = new ServerSocket(port)) {
                return socket.getLocalPort();
            } catch (IOException e) {
                // A different program uses it.
            }
        }
    }

    @BeforeEach
    void start() throws Exception {
        var classes = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        var arguments = directory.resolve("arguments");
        Files.writeString(arguments, "-cp \"" + classes.replace(File.separator, "/") + "\"");
        store = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx400m", "-XX:TieredStopAtLevel=1", "@" + arguments, StoreApplication.class.getName(),
                "--server.port=" + port, "--store.database.url=jdbc:postgresql://127.0.0.1:" + DATABASE_PORT + "/" + POSTGRES.getDatabaseName(),
                "--store.database.user=" + POSTGRES.getUsername(), "--store.database.password=" + POSTGRES.getPassword())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(directory.resolve("store.log").toFile())).start();
        for (int i = 0; ; i++) {
            try {
                if (send("GET", "/actuator/health/readiness", null).statusCode() == 200) {
                    return;
                }
            } catch (IOException e) {
                // The service does not listen now.
            }
            if (i == 600 || !store.isAlive()) {
                throw new IllegalStateException(Files.readString(directory.resolve("store.log")));
            }
            Thread.sleep(100);
        }
    }

    @AfterEach
    void kill() throws InterruptedException {
        store.destroyForcibly().waitFor();
    }

    private HttpRequest request(String method, String path, String body) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(90)).header("Content-Type", "text/rdf-patch")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        return client.send(request(method, path, body), HttpResponse.BodyHandlers.ofString());
    }

    private static String patch(int value) {
        return "TX .\nA <urn:s> <urn:p> \"" + value + "\" <urn:g> .\nTC .\n";
    }

    private UUID importLater(int value) throws Exception {
        var id = Uuid7.create(Instant.now());
        var response = send("POST", "/" + dataset + "/version/commits?branch=main&save=background&id=" + id, patch(value));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        assertThat(response.headers().firstValue("Location")).contains("/" + dataset + "/version/commits/" + id + "/saving");
        return id;
    }

    private JsonNode saving(UUID id, int wait) throws Exception {
        var response = send("GET", "/" + dataset + "/version/commits/" + id + "/saving?wait=" + wait, null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JsonMapper.shared().readTree(response.body());
    }

    private String state(UUID id, int wait) throws Exception {
        return saving(id, wait).get("state").asString();
    }

    private String data() throws Exception {
        return send("GET", "/" + dataset + "/data?graph=urn:g", null).body();
    }

    private String head() throws Exception {
        return JsonMapper.shared().readTree(send("GET", "/" + dataset + "/version/branches/main", null).body()).get("commit").asString();
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection("jdbc:postgresql://127.0.0.1:" + DATABASE_PORT + "/" + POSTGRES.getDatabaseName(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    /** From now on, the transaction of a save waits in the database. */
    private static Connection stopSaves() throws SQLException {
        var connection = connection();
        connection.setAutoCommit(false);
        connection.createStatement().execute("LOCK TABLE store.event IN SHARE ROW EXCLUSIVE MODE");
        return connection;
    }

    /** Wait until the transaction of a save waits for the lock of {@link #stopSaves}. */
    private static void awaitSave() throws SQLException, InterruptedException {
        try (var connection = connection(); var statement = connection.createStatement()) {
            for (int i = 0; i < 300; i++) {
                try (var rows = statement.executeQuery("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'")) {
                    rows.next();
                    if (rows.getInt(1) > 0) {
                        return;
                    }
                }
                Thread.sleep(100);
            }
        }
        throw new IllegalStateException("The save did not start.");
    }

    private static List<Long> rows() throws SQLException {
        try (var connection = connection(); var rows = connection.createStatement().executeQuery(
                "SELECT (SELECT count(*) FROM store.event), (SELECT count(*) FROM store.delta), (SELECT count(*) FROM store.content)")) {
            rows.next();
            return List.of(rows.getLong(1), rows.getLong(2), rows.getLong(3));
        }
    }

    @Test
    void aCrashDuringTheSaveLeavesNothing() throws Exception {
        send("PUT", "/datasets/" + dataset, null);
        var saved = importLater(1);
        assertThat(state(saved, 60)).isEqualTo("SAVED");
        var before = rows();
        UUID lost;
        UUID next;
        try (var stop = stopSaves()) {
            lost = importLater(2);
            next = importLater(3);
            assertThat(state(lost, 1)).isEqualTo("SAVING");
            assertThat(data()).contains("\"2\"", "\"3\"");
            var edit = client.sendAsync(request("POST", "/" + dataset + "/version/commits?branch=main", patch(4)), HttpResponse.BodyHandlers.ofString());
            Thread.sleep(500);
            assertThat(edit).isNotDone();
            store.destroyForcibly().waitFor();
            // The client never got a confirmation of its edit.
            assertThatThrownBy(edit::get).hasCauseInstanceOf(IOException.class);
            stop.rollback();
        }
        start();
        assertThat(rows()).isEqualTo(before);
        assertThat(head()).isEqualTo(saved.toString());
        assertThat(data()).contains("\"1\"").doesNotContain("\"2\"", "\"3\"", "\"4\"");
        for (var id : List.of(lost, next)) {
            assertThat(send("GET", "/" + dataset + "/version/commits/" + id + "/saving", null).statusCode()).isEqualTo(404);
        }
        assertThat(state(importLater(2), 60)).isEqualTo("SAVED");
    }

    @Test
    void aStopOfTheDatabaseOnlyDelaysTheSave() throws Exception {
        send("PUT", "/datasets/" + dataset, null);
        var docker = POSTGRES.getDockerClient();
        UUID first;
        UUID last;
        try (var stop = stopSaves()) {
            assertThat(stop.isValid(5)).isTrue();
            first = importLater(1);
            last = importLater(2);
            // Without this, the save sometimes starts after the stop. Then it waits for a connection first, and tells the problem later.
            awaitSave();
            // This also closes all connections.
            docker.stopContainerCmd(POSTGRES.getContainerId()).withTimeout(20).exec();
        } catch (SQLException e) {
            // The connection of the test cannot close correctly.
            throw new IllegalStateException(e);
        }
        String problem = null;
        for (int i = 0; i < 100 && problem == null; i++) {
            var saving = saving(first, 0);
            assertThat(saving.get("state").asString()).isEqualTo("SAVING");
            problem = saving.has("problem") ? saving.get("problem").asString() : null;
            Thread.sleep(200);
        }
        assertThat(problem).contains("The database does not answer");
        assertThat(data()).contains("\"1\"", "\"2\"");
        docker.startContainerCmd(POSTGRES.getContainerId()).exec();
        assertThat(state(last, 60)).isEqualTo("SAVED");
        // From now on, a crash has no effect.
        kill();
        start();
        assertThat(head()).isEqualTo(last.toString());
        assertThat(data()).contains("\"1\"", "\"2\"");
        assertThat(state(first, 0)).isEqualTo("SAVED");
    }

    @Test
    void aNormalStopSavesTheQueue() throws Exception {
        send("PUT", "/datasets/" + dataset, null);
        UUID last;
        try (var stop = stopSaves()) {
            importLater(1);
            last = importLater(2);
            assertThat(send("GET", "/actuator/prometheus", null).body()).containsPattern("(?m)^cimnemom_commits_unsaved 2\\.0$").contains("cimnemom_commits_unsaved_age_seconds");
            // The process gets the same signal as from Docker.
            store.destroy();
            assertThat(store.waitFor(3, TimeUnit.SECONDS)).isFalse();
            stop.rollback();
        }
        assertThat(store.waitFor(60, TimeUnit.SECONDS)).isTrue();
        start();
        assertThat(head()).isEqualTo(last.toString());
        assertThat(state(last, 0)).isEqualTo("SAVED");
    }
}
