package io.github.arnebdt.cimnemom.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Uses the program only through HTTP, as the pages do. */
public final class Person {

    public static final String SVEDALA = "http://svedala.sd/CGMES";
    public static final String NOON = "2031-05-01T12:00:00Z";
    static final String CIM = "http://iec.ch/TC57/CIM100#";
    /** The files of the small grid. */
    static final List<String> FILES = List.of("schemas/61970-600-2_Equipment-AP-Voc-RDFS2020.rdf", "schemas/61970-600-2_SteadyStateHypothesis-AP-Voc-RDFS2020.rdf", "hammarvattnet/SSH.xml",
            "hammarvattnet/EQ.xml");

    /** An answer with its status. */
    public record Answer(int status, JsonNode json) {
    }

    private static final JsonMapper JSON = JsonMapper.shared();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    /** The identifiers of the names, which are the same in all studies. */
    private final Map<String, String> objects = new ConcurrentHashMap<>();
    private final int port;
    private final String name;

    Person(int port, String name) {
        this.port = port;
        this.name = name;
    }

    HttpRequest.Builder request(String path) {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        return name == null ? request : request.header("Cookie", "user=" + name);
    }

    private static Answer send(HttpRequest request) {
        try {
            var response = HTTP.send(request, BodyHandlers.ofString());
            return new Answer(response.statusCode(), response.body().isEmpty() ? null : JSON.readTree(response.body()));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    public Answer ask(String method, String path, Object body) {
        var content = body == null ? BodyPublishers.noBody() : BodyPublishers.ofString(body instanceof String text ? text : JSON.writeValueAsString(body));
        return send(request(path).header("Content-Type", "application/json").method(method, content).build());
    }

    private static JsonNode successful(Answer answer) {
        assertThat(answer.status()).as(String.valueOf(answer.json())).isEqualTo(200);
        return answer.json();
    }

    public JsonNode get(String path) {
        return successful(ask("GET", path, null));
    }

    public JsonNode post(String path, Object body) {
        return successful(ask("POST", path, body));
    }

    public JsonNode put(String path, Object body) {
        return successful(ask("PUT", path, body));
    }

    static String encoded(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    String upload(String resource) {
        return upload(resource, TestServer.resource(resource));
    }

    String upload(String fileName, byte[] content) {
        return successful(send(request("/api/files?name=" + encoded(fileName)).POST(BodyPublishers.ofByteArray(content)).build())).get("id").asString();
    }

    static Map<String, String> newStudy(String title) {
        return Map.of("title", title, "from", "2031-05-01T00:00:00Z", "until", "2031-05-02T00:00:00Z", "zone", "Europe/Stockholm");
    }

    /** Decide how long the files of both profiles apply, which the import needs. */
    public void setProfiles() {
        put("/api/admin/profiles", List.of(Map.of("profile", "EQ", "applies", "study"), Map.of("profile", "SSH", "applies", "hour")));
    }

    /** Import the small grid into a new study, and save it. The result is the address of the study. */
    public String importSmallGrid() {
        setProfiles();
        var job = finished(startImport("Week 18", UUID.randomUUID().toString()));
        assertThat(job.get("state").asString()).as(job.toString()).isEqualTo("done");
        return job.get("result").get("saved").get("grid").asString();
    }

    /** @param key the same key never imports two times */
    JsonNode startImport(String title, String key) {
        var files = FILES.stream().map(this::upload).toList();
        return post("/api/jobs", Map.of("kind", "import", "key", key, "input", Map.of("study", newStudy(title), "files", files, "save", true, "text", "The data of Svedala")));
    }

    JsonNode finished(JsonNode job) {
        var present = job;
        while (present.get("state").asString().equals("running")) {
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            present = get("/api/jobs/" + job.get("id").asString());
        }
        return present;
    }

    /** The identifier of the object with this name at noon. It never changes. */
    public String object(String grid, String objectName) {
        return objects.computeIfAbsent(objectName, text -> find(grid, text));
    }

    private String find(String grid, String objectName) {
        var found = get("/api/grids/" + grid + "/objects?at=" + NOON + "&text=" + encoded(objectName)).get("objects");
        return found.valueStream().filter(object -> objectName.equals(object.get("name").asString(null))).findFirst().orElseThrow().get("id").asString();
    }

    /** The present values of a property in SSH at noon. */
    public List<String> values(String grid, String objectName, String property) {
        var object = get("/api/grids/" + grid + "/object?at=" + NOON + "&id=" + encoded(object(grid, objectName)));
        return object.get("parts").valueStream().filter(part -> part.get("part").get("profile").asString().equals("SSH")).flatMap(part -> part.get("properties").valueStream())
                .filter(line -> line.get("property").get("name").asString().equals(property)).flatMap(line -> line.get("values").valueStream()).map(value -> value.get("text").asString()).toList();
    }

    /** A person has one unsaved change for each study. The result is its address. */
    public String draft(String grid) {
        return "/api/drafts/" + post("/api/drafts", Map.of("grid", grid)).get("id").asString();
    }

    /** Set a property in SSH for the hour after noon. */
    public Answer set(String grid, String draft, String objectName, String property, String... values) {
        return ask("POST", draft + "/edits", Map.of("part", Map.of("authority", SVEDALA, "profile", "SSH"), "from", NOON, "until", "2031-05-01T13:00:00Z", "object", object(grid, objectName), "property",
                CIM + property, "values", List.of(values)));
    }

    /** The same with the value that the page showed. */
    Answer replace(String grid, String draft, String objectName, String property, String old, String value) {
        return ask("POST", draft + "/edits", Map.of("part", Map.of("authority", SVEDALA, "profile", "SSH"), "from", NOON, "until", "2031-05-01T13:00:00Z", "object", object(grid, objectName), "property",
                CIM + property, "values", List.of(value), "old", List.of(old)));
    }

    public Answer save(String draft, int preview, String text) {
        return ask("POST", draft + "/save", Map.of("text", text, "preview", preview));
    }

    /** Look at the preview and save. */
    public Answer save(String draft, String text) {
        return save(draft, get(draft + "/preview").get("number").asInt(), text);
    }
}
