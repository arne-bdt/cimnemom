package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.nmm.exchange.FileReading;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** With a login, each user and each workflow has its own places for imports. */
@Timeout(120)
@TestPropertySource(properties = {"nmm.max-imports=1", "nmm.page-imports=1", "nmm.parallel-imports=4", "nmm.import-wait=1s"})
class ImportPlacesTest extends PermissionTestBase {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    private static final ResultModule MODULE = new ResultModule();
    private static final String OTHER = LOGIN.token("mia", List.of("model-manager"));
    private static final String WORKFLOW = "{\"format\":1,\"name\":\"w\",\"title\":\"Prepare\",\"appliesTo\":\"STUDY\",\"triggers\":[{\"type\":\"NEW_STUDY\"}],\"steps\":["
            + "{\"id\":\"copy\",\"title\":\"Copy\",\"task\":\"service/COPY\"},{\"id\":\"flow\",\"title\":\"Power flow\",\"task\":\"test/POWER_FLOW\",\"after\":[{\"step\":\"copy\"}]}]}";

    @Autowired
    private FileReading reading;

    @Override
    String type() {
        return "STUDY";
    }

    @DynamicPropertySource
    static void services(DynamicPropertyRegistry registry) {
        POSTGRES.start();
        set("nmm.database.url", POSTGRES::getJdbcUrl);
        set("nmm.database.user", POSTGRES::getUsername);
        set("nmm.database.password", POSTGRES::getPassword);
        set("nmm.modules.test", MODULE::address);
    }

    /** An import whose client stops in the middle of the file until the test continues it */
    private final class HeldImport implements AutoCloseable {

        private final CountDownLatch isStarted = new CountDownLatch(1);
        private final CountDownLatch canEnd = new CountDownLatch(1);
        private final CompletableFuture<HttpResponse<String>> answer;

        private HeldImport(String user, String model) throws InterruptedException {
            var body = new FilterInputStream(new ByteArrayInputStream(model.getBytes(StandardCharsets.UTF_8))) {
                @Override
                public int read(byte[] buffer, int offset, int length) throws IOException {
                    if (available() < model.length() - 200) {
                        isStarted.countDown();
                        try {
                            canEnd.await();
                        } catch (InterruptedException e) {
                            throw new IOException(e);
                        }
                    }
                    return super.read(buffer, offset, Math.min(length, 100));
                }
            };
            answer = HttpClient.newHttpClient().sendAsync(HttpRequest.newBuilder(uri("/" + dataset + "/cimxml")).header("Authorization", "Bearer " + user)
                    .header("Content-Type", "application/xml").POST(HttpRequest.BodyPublishers.ofInputStream(() -> body)).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(isStarted.await(20, TimeUnit.SECONDS)).isTrue();
            // The client can send the first bytes before the service gives a place to this import.
            for (int i = 0; (Integer) ReflectionTestUtils.invokeMethod(reading, "freePlaces") != 3; i++) {
                assertThat(i).as("The service does not start the import.").isLessThan(400);
                Thread.sleep(50);
            }
        }

        private HttpResponse<String> end() throws Exception {
            canEnd.countDown();
            return answer.get(60, TimeUnit.SECONDS);
        }

        @Override
        public void close() {
            canEnd.countDown();
        }
    }

    private HttpResponse<String> load(String user, String model) throws Exception {
        return as(user, "POST", "/" + dataset + "/cimxml", model, "Content-Type", "application/xml");
    }

    private static String equipment(char id, String authority) {
        return model(id(id), "CoreEquipment", "http://example.org/" + authority, T1, 1, authority);
    }

    // [utest->dsn~import-places~1]
    @Test
    void anImportOfAUserDoesNotStopTheOthers() throws Exception {
        MODULE.reset();
        MODULE.service = "http://localhost:" + port;
        grant(entries(entry("user:boss", "*", "*", ALL, true), entry("role:model-manager", "*", "EQ", ALL, true), entry("workflow:w", "*", "*", ALL, false)));
        loadSecret();
        json(as(ADMIN, "PUT", "/" + dataset + "/workflows/w", WORKFLOW, "Content-Type", JSON));
        var definition = json(as(ADMIN, "GET", "/" + dataset + "/workflows", null)).get("workflows").valueStream().filter(item -> item.get("name").asString().equals("w"))
                .findFirst().orElseThrow().get("access").get("definition").asString();
        assertThat(as(ADMIN, "PUT", "/" + dataset + "/workflows/w/approval", "{\"definition\":\"" + definition + "\"}", "Content-Type", JSON).statusCode()).isEqualTo(204);
        try (var held = new HeldImport(MANAGER, equipment('5', "west"))) {
            var second = load(MANAGER, equipment('6', "east"));
            assertProblem(second, 429, "too_many");
            assertThat(second.body()).contains("nmm.max-imports");
            assertThat(load(OTHER, equipment('7', "island")).statusCode()).isEqualTo(201);
            // The module of the workflow also sends an import.
            var run = json(as(MANAGER, "POST", "/" + dataset + "/studies", "{\"name\":\"s-" + UUID.randomUUID()
                    + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"2026-01-01T01:00:00Z\",\"workflow\":\"w\"}", "Content-Type", JSON));
            for (int i = 0; !run.get("status").asString().matches("DONE|FAILED"); i++) {
                assertThat(i).as(run.toPrettyString()).isLessThan(600);
                Thread.sleep(50);
                run = json(as(MANAGER, "GET", "/runs/" + run.get("id").asString(), null));
            }
            assertThat(run.get("status").asString()).as(run.toPrettyString()).isEqualTo("DONE");
            assertThat(MODULE.started).isNotEmpty();
            assertThat(held.answer.isDone()).isFalse();
            assertThat(held.end().statusCode()).as(held.end().body()).isEqualTo(201);
        }
        assertThat(load(MANAGER, equipment('6', "east")).statusCode()).isEqualTo(201);
    }
}
