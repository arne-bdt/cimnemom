package io.github.arnebdt.cimnemom.nmm.calculation;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.CheckRequest;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient.Reply.Kind;
import io.github.arnebdt.cimnemom.nmm.config.TestSettings;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

class ModuleClientTest {

    @Test
    void aModuleWithoutADescriptionDoesNotStopTheList() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            var settings = TestSettings.with(Map.of("nmm.modules.empty", "http://127.0.0.1:" + server.getAddress().getPort(), "nmm.modules.off", "http://127.0.0.1:1"));
            assertThat(new ModuleClient(settings, RestClient.builder()).all()).hasSize(2);
        } finally {
            server.stop(0);
        }
    }

    /** A person writes the first own module with few lines. The two missing members are not an error. */
    // [utest->dsn~calculation-module-interface~11]
    @Test
    void aDescriptionNeedsFewMembers() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            var body = "{\"title\":\"Loads\",\"version\":\"1\",\"functions\":[\"CHECK\"],\"parameters\":[{\"name\":\"limit\",\"title\":\"Limit\",\"type\":\"NUMBER\"}]}".getBytes(StandardCharsets.UTF_8);
            // There is no Content-Type.
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            var found = new ModuleClient(TestSettings.with(Map.of("nmm.modules.m", "http://127.0.0.1:" + server.getAddress().getPort())), RestClient.builder()).describe("m");
            assertThat(found.available()).isTrue();
            assertThat(found.parameters()).singleElement().satisfies(parameter -> {
                assertThat(parameter.name()).isEqualTo("limit");
                assertThat(parameter.advanced()).isFalse();
            });
        } finally {
            server.stop(0);
        }
    }

    // [utest->dsn~workflow-checks~1]
    @Test
    void eachReplyOfACheckHasAKind() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        var reply = new AtomicReference<>("");
        var type = new AtomicReference<>("application/json");
        var bodies = new LinkedBlockingQueue<String>();
        var lengths = new LinkedBlockingQueue<String>();
        server.createContext("/checks", exchange -> {
            try (exchange) {
                var body = exchange.getRequestBody().readAllBytes();
                bodies.add(new String(body, StandardCharsets.UTF_8));
                lengths.add(exchange.getRequestHeaders().getFirst("Content-Length") + " " + body.length);
                var parts = reply.get().split(" ", 2);
                if (parts[0].equals("slow")) {
                    Thread.sleep(3000);
                }
                if (parts.length == 2) {
                    var bytes = parts[1].getBytes(StandardCharsets.UTF_8);
                    if (!type.get().isEmpty()) {
                        exchange.getResponseHeaders().add("Content-Type", type.get());
                    }
                    exchange.sendResponseHeaders(Integer.parseInt(parts[0]), bytes.length == 0 ? -1 : bytes.length);
                    if (parts[1].contains("slow")) {
                        exchange.getResponseBody().write(bytes, 0, 5);
                        exchange.getResponseBody().flush();
                        Thread.sleep(3000);
                        return;
                    }
                    exchange.getResponseBody().write(bytes);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        try {
            var client = new ModuleClient(TestSettings.with(Map.of("nmm.modules.m", "http://127.0.0.1:" + server.getAddress().getPort(), "nmm.modules.off", "http://127.0.0.1:1",
                    "nmm.calculations.check-timeout", "1s")), RestClient.builder());
            var request = new CheckRequest("grid", "c1", List.of("http://a"), List.of(Instant.parse("2026-01-01T00:30:00Z")), Map.of("p", "1"), "key");
            reply.set("200 {\"answer\":\"yes\",\"text\":\"T\",\"values\":[{\"name\":\"N\",\"value\":\"1\",\"unit\":null}],\"new\":1}");
            var answer = client.check("m", request);
            assertThat(answer.kind()).isEqualTo(Kind.ANSWER);
            assertThat(answer.answer().answer()).isEqualTo("yes");
            assertThat(answer.answer().values().getFirst().value()).isEqualTo("1");
            assertThat(JsonMapper.shared().readTree(bodies.take())).isEqualTo(JsonMapper.shared().readTree(
                    "{\"dataset\":\"grid\",\"commit\":\"c1\",\"authorities\":[\"http://a\"],\"scenarioTimes\":[\"2026-01-01T00:30:00Z\"],\"parameters\":{\"p\":\"1\"},\"key\":\"key\"}"));
            // A small server cannot read a body without its length.
            assertThat(lengths.take()).matches("(\\d+) \\1");

            for (var row : List.of(List.of("200 {}", Kind.ERROR, "without the member answer"), List.of("200 {", Kind.ERROR, "not correct"), List.of("400 {\"detail\":\"No.\"}", Kind.REJECTED, "No."),
                    List.of("404 ", Kind.REJECTED, "the status 404"), List.of("500 {\"detail\":\"Oh.\"}", Kind.ERROR, "Oh."), List.of("503 <html>", Kind.ERROR, "the status 503"))) {
                reply.set((String) row.get(0));
                var found = client.check("m", request);
                assertThat(found.kind()).as("%s", row).isEqualTo(row.get(1));
                assertThat(found.detail()).as("%s", row).contains((String) row.get(2));
            }
            // A module with few lines often sends no type, or a different one.
            reply.set("200 {\"answer\":\"yes\"}");
            for (var other : List.of("", "text/plain", "text/html; charset=utf-8", "text/json", "x")) {
                type.set(other);
                assertThat(client.check("m", request).answer()).as(other).isEqualTo(new ModuleClient.Answer("yes", null, null));
            }
            reply.set("200 yes");
            assertThat(client.check("m", request)).satisfies(found -> {
                assertThat(found.kind()).isEqualTo(Kind.ERROR);
                assertThat(found.detail()).contains("must be a JSON object with the member answer");
            });
            // The answer has a limit, with a success and with an error.
            for (var start : List.of("200 {\"answer\":\"yes\",\"text\":\"", "400 {\"detail\":\"", "500 {\"detail\":\"")) {
                int rest = 20 * 1024 - start.length() + 4 - 2;
                reply.set(start + "x".repeat(rest) + "\"}");
                assertThat(client.check("m", request).kind()).as(start).isIn(Kind.ANSWER, Kind.REJECTED, Kind.ERROR);
                reply.set(start + "x".repeat(rest + 1) + "\"}");
                assertThat(client.check("m", request).kind()).as(start).isEqualTo(Kind.TOO_LARGE);
            }
            // The connection ends without a reply.
            reply.set("none");
            assertThat(client.check("m", request).kind()).isEqualTo(Kind.SILENCE);
            assertThat(client.check("off", request).kind()).isEqualTo(Kind.SILENCE);
            for (var slow : List.of("slow", "200 {\"answer\":\"slow\"}")) {
                reply.set(slow);
                assertThat(client.check("m", request).kind()).as(slow).isEqualTo(Kind.TOO_LATE);
            }
        } finally {
            server.stop(0);
        }
    }
}
