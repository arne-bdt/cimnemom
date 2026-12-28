package io.github.arnebdt.cimnemom.nmm;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A module for calculations that never comes to an end. */
final class TestModule {

    private static final String DESCRIPTION = "{\"title\":\"Test\",\"version\":\"1\",\"functions\":[\"POWER_FLOW\"],\"parameters\":[]}";

    private final HttpServer server;
    /** The requests of the service. They contain the keys. */
    final BlockingQueue<JsonNode> started = new LinkedBlockingQueue<>();

    TestModule() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/", exchange -> {
            var body = exchange.getRequestBody().readAllBytes();
            boolean isStart = exchange.getRequestMethod().equals("PUT");
            if (isStart) {
                started.add(JsonMapper.shared().readTree(body));
            }
            var path = exchange.getRequestURI().getPath();
            var text = path.equals("/description") ? DESCRIPTION : "{\"id\":\"" + path.replaceFirst(".*/", "") + "\",\"status\":\"CALCULATING\"}";
            var bytes = text.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(isStart ? 202 : 200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    String address() {
        return "http://localhost:" + server.getAddress().getPort();
    }
}
