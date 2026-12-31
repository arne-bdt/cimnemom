package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.store.StoreApplication;
import io.github.arnebdt.cimnemom.web.ServiceClient;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** Starts the two services, and sends HTTP requests to them. */
abstract class ServerTestBase {

    static final String G = "/data?graph=http%3A%2F%2Fexample.org%2Fg";
    static final String TURTLE = "text/turtle";

    /** The NMM service sends its requests to this store. */
    private static ConfigurableApplicationContext store;
    @LocalServerPort
    int port;
    final HttpClient client = new ServiceClient();
    String dataset;
    /** The access token of the user, or null. */
    String token;

    /** The settings of a test class that are different from the ones below. */
    private static final Map<String, Supplier<Object>> OWN = new LinkedHashMap<>();

    /** A test class uses this in its own method for settings. Spring calls that method before the one of this class. */
    static void set(String name, Supplier<Object> value) {
        OWN.put(name, value);
    }

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        // All test classes use the same store. It stops together with the process.
        // Some tests wait for this limit. All others must stay below it, also on a computer with much other work.
        store = store != null ? store : startStore("--store.query-timeout=5s");
        registry.add("nmm.store-url", () -> "http://localhost:" + storePort());
        registry.add("nmm.database.url", () -> "memory:");
        registry.add("nmm.max-import-size", () -> "4MB");
        registry.add("nmm.event-interval", () -> "100ms");
        registry.add("nmm.project-interval", () -> "500ms");
        OWN.forEach(registry::add);
        OWN.clear();
    }

    static ConfigurableApplicationContext startStore(String... settings) {
        return startStore(StoreApplication.application(), settings);
    }

    static ConfigurableApplicationContext startStore(SpringApplicationBuilder application, String... settings) {
        // The store has no login. Only this process contains the libraries for the login of the other service.
        var excluded = Stream.of("SecurityAutoConfiguration", "UserDetailsServiceAutoConfiguration", "actuate.web.servlet.ManagementWebSecurityAutoConfiguration",
                        "web.servlet.SecurityFilterAutoConfiguration", "web.servlet.ServletWebSecurityAutoConfiguration")
                .map(name -> "org.springframework.boot.security.autoconfigure." + name).collect(Collectors.joining(","));
        return application.run(Stream.concat(Stream.of("--server.port=0", "--store.database.url=memory:", "--spring.autoconfigure.exclude=" + excluded),
                Stream.of(settings)).toArray(String[]::new));
    }

    static int portOf(ConfigurableApplicationContext service) {
        return ((WebServerApplicationContext) service).getWebServer().getPort();
    }

    /** The type of the dataset for each test. Most tests use operating data or times, and only a study can have them. */
    String type() {
        return "STUDY";
    }

    @BeforeEach
    void createDataset() throws Exception {
        make(type());
    }

    void make(String type) throws Exception {
        dataset = "d" + UUID.randomUUID();
        assertThat(send("PUT", "/datasets/" + dataset + "?type=" + type, null).statusCode()).isEqualTo(201);
    }

    /** Permit profiles in master data that usually contain operating data. A test thus has data with different profiles, for example for the permissions. */
    void permitInMasterData(String... profiles) throws Exception {
        var types = Stream.of(profiles).map(profile -> "\"" + profile + "\":\"structural\"").collect(Collectors.joining(","));
        assertThat(send("PUT", "/" + dataset + "/profile-types", "{\"profiles\":{" + types + "}}", "Content-Type", "application/json").statusCode()).isEqualTo(201);
    }

    HttpResponse<String> send(String method, String path, String body, String... headers) throws Exception {
        return client.send(request(method, path, body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8), headers),
                HttpResponse.BodyHandlers.ofString());
    }

    /** Delete a branch in the store. The NMM service does not know this. */
    void discardInStore(String branch) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + storePort() + "/" + dataset + "/version/branches/" + branch)).DELETE().build();
        assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
    }

    static int storePort() {
        return portOf(store);
    }

    /** Send a request to the store, without the NMM service. */
    HttpResponse<String> sendToStore(String path, String... headers) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + storePort() + path));
        if (headers.length > 0) {
            request.headers(headers);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    HttpRequest request(String method, String path, byte[] body, String... headers) {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, HttpRequest.BodyPublishers.ofByteArray(body));
        if (headers.length > 0) {
            request.headers(headers);
        }
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request.build();
    }

    HttpResponse<String> put(String turtle, String... more) throws Exception {
        var headers = new ArrayList<>(List.of("Content-Type", TURTLE));
        headers.addAll(List.of(more));
        return send("PUT", "/" + dataset + G, "PREFIX : <http://example.org/> " + turtle, headers.toArray(String[]::new));
    }

    static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    String query(String query, String parameters) throws Exception {
        var response = send("GET", "/" + dataset + "/sparql?query=" + encode("PREFIX : <http://example.org/> " + query) + parameters,
                null, "Accept", "text/csv");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.body().replace("\r\n", "\n");
    }

    static String id(HttpResponse<?> response) {
        return response.headers().firstValue("ETag").orElseThrow().replace("\"", "");
    }

    HttpResponse<String> update(String update) throws Exception {
        return send("POST", "/" + dataset + "/update", "PREFIX : <http://example.org/> " + update, "Content-Type", "application/sparql-update");
    }

    static void assertProblem(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).contains("application/problem+json");
        assertThat(response.body()).contains("\"code\":\"" + code + "\"");
    }

    static byte[] zip(String... documents) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            for (int i = 0; i < documents.length; i++) {
                zip.putNextEntry(new ZipEntry("folder/" + i + ".xml"));
                zip.write(documents[i].getBytes(StandardCharsets.UTF_8));
            }
        }
        return out.toByteArray();
    }

    HttpResponse<String> load(byte[] body, String type) throws Exception {
        return load(body, type, "");
    }

    HttpResponse<String> load(byte[] body, String type, String parameters) throws Exception {
        return client.send(request("POST", "/" + dataset + "/cimxml?" + parameters, body, "Content-Type", type), HttpResponse.BodyHandlers.ofString());
    }

    /** Write the rule sets directly into the store, as a different program can do it. The service rejects incorrect rule sets. */
    void storeRuleSets(String turtle) throws Exception {
        storeGraph("cgmes:rule-sets", turtle);
    }

    /** Write a graph directly into the store. */
    void storeGraph(String name, String turtle) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + storePort() + "/" + dataset + "/data?graph=" + encode(name))).header("Content-Type", TURTLE)
                .PUT(HttpRequest.BodyPublishers.ofString(turtle)).build();
        assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(201);
    }
}
