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

    // [utest->dsn~workflow-checks~1]
    @Test
    void eachReplyOfACheckHasAKind() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        var reply = new AtomicReference<>("");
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
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(Integer.parseInt(parts[0]), bytes.length == 0 ? -1 : bytes.length);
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
            // The connection ends without a reply.
            reply.set("none");
            assertThat(client.check("m", request).kind()).isEqualTo(Kind.SILENCE);
            assertThat(client.check("off", request).kind()).isEqualTo(Kind.SILENCE);
            reply.set("slow");
            assertThat(client.check("m", request).kind()).isEqualTo(Kind.TOO_LATE);
        } finally {
            server.stop(0);
        }
    }
}
