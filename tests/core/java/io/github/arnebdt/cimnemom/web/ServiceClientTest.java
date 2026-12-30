package io.github.arnebdt.cimnemom.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

// [utest->dsn~store-client~3]
class ServiceClientTest {

    private static final byte[] PART = new byte[64 * 1024];
    private static final int PARTS = 100;

    private final HttpClient client = new ServiceClient(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).proxy(HttpClient.Builder.NO_PROXY));
    private HttpServer server;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        // The answer is the port of the client. It is different for each connection.
        server.createContext("/port", exchange -> {
            exchange.getRequestBody().readAllBytes();
            var port = String.valueOf(exchange.getRemoteAddress().getPort()).getBytes();
            exchange.sendResponseHeaders(200, port.length);
            exchange.getResponseBody().write(port);
            exchange.close();
        });
        server.createContext("/large", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            for (int i = 0; i < PARTS; i++) {
                exchange.getResponseBody().write(PART);
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private HttpRequest request(String method, String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path)).method(method, HttpRequest.BodyPublishers.ofString("x")).build();
    }

    private String port(String method) throws Exception {
        return client.send(request(method, "/port"), HttpResponse.BodyHandlers.ofString()).body();
    }

    @Test
    void onlyAReadUsesAConnectionAgain() throws Exception {
        var read = port("GET");
        assertThat(port("GET")).isEqualTo(read);
        var write = port("POST");
        assertThat(port("PUT")).isNotIn(read, write);
        assertThat(write).isNotEqualTo(read);
        assertThat(client.sendAsync(request("DELETE", "/port"), HttpResponse.BodyHandlers.ofString()).get().body()).isNotIn(read, write);
        assertThat(client.sendAsync(request("GET", "/port"), HttpResponse.BodyHandlers.ofString()).get().body()).isEqualTo(read);
    }

    @Test
    void theAnswerOfAWriteCanBeAStream() throws Exception {
        try (var body = client.send(request("POST", "/large"), HttpResponse.BodyHandlers.ofInputStream()).body()) {
            body.readNBytes(PART.length);
            // The client of this request got its end before this time.
            Thread.sleep(200);
            assertThat(body.readAllBytes()).hasSize(PART.length * (PARTS - 1));
        }
    }

    @Test
    void aWriteWithoutAnAnswerIsNotRepeated() throws Exception {
        var requests = new AtomicInteger();
        try (var silent = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
            Thread.ofVirtual().start(() -> {
                while (!silent.isClosed()) {
                    try (var socket = silent.accept()) {
                        socket.getInputStream().read();
                        requests.incrementAndGet();
                    } catch (IOException e) {
                        // The test is at its end.
                    }
                }
            });
            var write = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + silent.getLocalPort())).POST(HttpRequest.BodyPublishers.noBody()).build();
            assertThatThrownBy(() -> client.send(write, HttpResponse.BodyHandlers.discarding())).isInstanceOf(IOException.class);
            Thread.sleep(200);
        }
        assertThat(requests).hasValue(1);
    }

    @Test
    void theClientHasTheSettingsOfItsBuilder() {
        assertThat(client.connectTimeout()).contains(Duration.ofSeconds(3));
        assertThat(client.proxy()).contains(HttpClient.Builder.NO_PROXY);
        assertThat(client.version()).isEqualTo(HttpClient.Version.HTTP_1_1);
        assertThat(client.followRedirects()).isEqualTo(HttpClient.Redirect.NEVER);
        assertThat(client.executor()).isPresent();
        assertThat(client.cookieHandler()).isEmpty();
        assertThat(client.authenticator()).isEmpty();
        assertThat(client.sslContext()).isNotNull();
        assertThat(client.sslParameters()).isNotNull();
    }
}
