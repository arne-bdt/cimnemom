package io.github.arnebdt.cimnemom.nmm;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.IntSupplier;

/** Stands between the service and the store, and loses requests or answers. */
final class StoreProxy {

    enum Fault { NONE,
        /** The store does not get the request. */
        AWAY,
        /** The store does the request, but its answer gets lost. */
        LOST }

    interface Plan {
        /** @param request the method and the path with its parameters */
        Fault fault(String request) throws InterruptedException;
    }

    private static final Set<String> OWN = Set.of("host", "connection", "content-length", "transfer-encoding", "upgrade", "expect", "http2-settings", ":status");
    private static final Plan NOTHING = request -> Fault.NONE;

    private final HttpServer server;
    private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private final IntSupplier port;
    private volatile Plan plan = NOTHING;
    final List<String> faults = new CopyOnWriteArrayList<>();
    /** The requests that the store did, or null if nobody needs them. */
    volatile List<Traffic> traffic;

    /** @param request the method and the path with its parameters */
    record Traffic(String request, byte[] body, byte[] answer) {
    }

    StoreProxy(IntSupplier port) throws IOException {
        this.port = port;
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", this::handle);
        server.start();
    }

    String address() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    void plan(Plan next) {
        faults.clear();
        plan = next;
    }

    void reset() {
        traffic = null;
        plan(NOTHING);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            var body = exchange.getRequestBody().readAllBytes();
            var name = exchange.getRequestMethod() + " " + exchange.getRequestURI();
            var fault = plan.fault(name);
            if (fault != Fault.NONE) {
                faults.add(fault + " " + name);
            }
            if (fault == Fault.AWAY) {
                return;
            }
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port.getAsInt() + exchange.getRequestURI())).method(exchange.getRequestMethod(), HttpRequest.BodyPublishers.ofByteArray(body));
            exchange.getRequestHeaders().forEach((header, values) -> {
                if (!OWN.contains(header.toLowerCase(Locale.ROOT))) {
                    values.forEach(value -> request.header(header, value));
                }
            });
            var answer = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
            var seen = traffic;
            if (seen != null) {
                seen.add(new Traffic(name, body, answer.body()));
            }
            if (fault == Fault.LOST) {
                return;
            }
            answer.headers().map().forEach((header, values) -> {
                if (!OWN.contains(header.toLowerCase(Locale.ROOT))) {
                    values.forEach(value -> exchange.getResponseHeaders().add(header, value));
                }
            });
            exchange.sendResponseHeaders(answer.statusCode(), answer.body().length == 0 ? -1 : answer.body().length);
            exchange.getResponseBody().write(answer.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
