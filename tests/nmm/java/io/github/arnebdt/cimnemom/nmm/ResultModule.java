package io.github.arnebdt.cimnemom.nmm;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A module that stores a small result for each scenario time. It sends the same requests as a real module. */
final class ResultModule {

    enum Behavior {
        DONE, FAILED,
        /** The module started again and does not know its calculations. */
        FORGOTTEN,
        ENDLESS,
        /** The calculation is complete without a result in the model, for example for outages. */
        REPORT
    }

    private static final String DESCRIPTION = "{\"title\":\"Test\",\"version\":\"1\",\"functions\":[\"POWER_FLOW\",\"OUTAGES\"],\"parameters\":[]}";
    private static final String RESULT = "{\"converged\":true,\"values\":[],\"violations\":[{\"object\":\"urn:x\",\"name\":\"L\",\"kind\":\"OVERLOAD\",\"value\":1,\"limit\":1,\"unit\":\"A\",\"percent\":%s}]%s,\"milliseconds\":{}}";

    private final HttpServer server;
    private final HttpClient client = HttpClient.newHttpClient();
    private final ExecutorService threads = Executors.newFixedThreadPool(4, Thread.ofPlatform().daemon().factory());
    private final Map<String, String> states = new ConcurrentHashMap<>();
    private final Map<String, Map<String, JsonNode>> waiting = new HashMap<>();
    /** The address of the service. */
    volatile String service;
    volatile Function<JsonNode, Behavior> behavior;
    volatile boolean isAway;
    /** The module does the first request for a start only after the service sent it again. */
    volatile boolean isLate;
    private final Set<String> late = ConcurrentHashMap.newKeySet();
    /** The replies to the questions of a workflow: the status, a space and the content. Without a reply, the connection ends. */
    volatile Function<JsonNode, String> check;
    /** The identifiers of the models that a result used */
    volatile Function<JsonNode, String[]> uses;
    volatile UnaryOperator<String> edit;
    final List<JsonNode> checked = new CopyOnWriteArrayList<>();
    final List<JsonNode> started = new CopyOnWriteArrayList<>();
    final List<String> stopped = new CopyOnWriteArrayList<>();

    ResultModule() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> {
            try (exchange) {
                var body = exchange.getRequestBody().readAllBytes();
                if (isAway) {
                    return;
                }
                var path = exchange.getRequestURI().getPath();
                var id = path.replaceFirst(".*/", "");
                var text = DESCRIPTION;
                int status = 200;
                if (path.equals("/checks")) {
                    var request = JsonMapper.shared().readTree(body);
                    checked.add(request);
                    var reply = check.apply(request);
                    if (reply == null) {
                        return;
                    }
                    status = Integer.parseInt(reply.substring(0, 3));
                    text = reply.substring(4);
                } else if (exchange.getRequestMethod().equals("PUT")) {
                    if (isLate && late.add(id)) {
                        return;
                    }
                    var request = JsonMapper.shared().readTree(body);
                    states.put(id, state(id, "CALCULATING", null, ""));
                    started.add(request);
                    threads.execute(() -> calculate(id, request));
                    text = "{}";
                    if (late.contains(id)) {
                        status = 409;
                        text = "{\"detail\":\"There is already a calculation " + id + ".\"}";
                    }
                } else if (exchange.getRequestMethod().equals("DELETE")) {
                    stopped.add(id);
                    text = "{}";
                } else if (!path.equals("/description")) {
                    text = states.get(id);
                    if (text != null && text.contains("CALCULATING")) {
                        Thread.sleep(20);
                        text = states.get(id);
                    }
                }
                var bytes = (text == null ? "{}" : text).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(text == null ? 404 : status, bytes.length);
                exchange.getResponseBody().write(bytes);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
    }

    void reset() {
        behavior = request -> Behavior.DONE;
        isAway = false;
        isLate = false;
        late.clear();
        check = request -> "200 {\"answer\":\"yes\"}";
        uses = request -> new String[0];
        edit = text -> text;
        checked.clear();
        started.clear();
        stopped.clear();
    }

    String address() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    private static String state(String id, String status, String message, String result) {
        return "{\"id\":\"" + id + "\",\"status\":\"" + status + "\"" + (message == null ? "" : ",\"message\":\"" + message + "\"") + (result.isEmpty() ? "" : ",\"result\":" + result) + "}";
    }

    private void calculate(String id, JsonNode request) {
        switch (behavior.apply(request)) {
            case DONE -> {
                boolean isFirst;
                synchronized (waiting) {
                    waiting.computeIfAbsent(request.get("branch").asString(), branch -> new LinkedHashMap<>()).put(id, request);
                    isFirst = waiting.get(request.get("branch").asString()).size() == 1;
                }
                if (isFirst) {
                    threads.execute(() -> store(request));
                }
            }
            case REPORT -> states.put(id, state(id, "DONE", null, RESULT.formatted("90", ",\"outages\":[]")));
            case FAILED -> states.put(id, state(id, "FAILED", "The power flow has no solution.", ""));
            case FORGOTTEN -> states.remove(id);
            case ENDLESS -> { }
        }
    }

    /** The results that wait go together into one upload, because two uploads into one branch at the same time disturb each other. */
    private synchronized void store(JsonNode request) {
        Map<String, JsonNode> items;
        synchronized (waiting) {
            items = waiting.remove(request.get("branch").asString());
        }
        String problem;
        try {
            var documents = items.values().stream().map(item -> GridTestBase.model(UUID.randomUUID().toString(), "StateVariables", GridTestBase.NORTH, item.path("scenarioTime").asString(), 1, "good result", uses.apply(item))).map(edit)
                    .toArray(String[]::new);
            var path = "/" + request.get("dataset").asString() + "/cimxml?branch=" + URLEncoder.encode(request.get("branch").asString(), StandardCharsets.UTF_8);
            var answer = client.send(HttpRequest.newBuilder(URI.create(service + path)).header("Cimnemom-Calculation", request.get("key").asString()).header("Content-Type", "application/zip")
                    .header("SPARQL-VC-Message", URLEncoder.encode(request.get("message").asString(), StandardCharsets.UTF_8).replace("+", "%20"))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(ServerTestBase.zip(documents))).build(), HttpResponse.BodyHandlers.ofString());
            problem = answer.statusCode() < 300 ? null : "The service answered " + answer.statusCode();
        } catch (IOException | InterruptedException e) {
            problem = "The service does not answer.";
        }
        for (var id : items.keySet()) {
            states.put(id, problem == null ? state(id, "DONE", null, RESULT.formatted("120.5", "")) : state(id, "FAILED", problem, ""));
        }
    }
}
