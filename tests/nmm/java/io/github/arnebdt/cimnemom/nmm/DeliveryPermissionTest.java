package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.delivery.Files;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/** The HTTP interface of the delivery archives, with users that have different permissions. */
class DeliveryPermissionTest extends PermissionTestBase {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    private static final String ZIP = "application/zip";
    private static final String XML = "application/xml";
    private static final String T0 = "2026-01-01T00:30:00Z";
    private static final String CREATED = "2025-12-31T18:00:00Z";
    private static final String PERIOD = "?from=2026-01-01T00:00:00Z&to=2026-01-02T00:00:00Z";
    private static final String UPLOADER = LOGIN.token("uploader", List.of("modeler"));
    private String name;
    private String path;

    @DynamicPropertySource
    static void services(DynamicPropertyRegistry registry) {
        POSTGRES.start();
        set("nmm.database.url", POSTGRES::getJdbcUrl);
        set("nmm.database.user", POSTGRES::getUsername);
        set("nmm.database.password", POSTGRES::getPassword);
        set("nmm.archive.max-upload-size", () -> "6MB");
    }

    @BeforeEach
    void prepare() throws Exception {
        name = "a" + UUID.randomUUID();
        path = "/delivery-archives/" + name;
        grant(entries(entry("user:boss", "archive:" + name, "*", ALL, true), entry("user:uploader", "archive:" + name, "*", "[\"CREATE\",\"READ\"]", false),
                entry("user:rita", "archive:" + name, "EQ", "[\"READ\"]", false), entry("user:max", "archive:" + name, "EQ", ALL, false),
                entry("role:modeler", dataset, "*", ALL, false)));
        assertThat(json(as(ADMIN, "PUT", path, "{\"profiles\":[\"TP\",\"EQ\",\"SSH\"],\"longestSet\":\"PT1H\"}", "Content-Type", JSON)).toString())
                .isEqualTo("{\"name\":\"" + name + "\",\"profiles\":[\"EQ\",\"SSH\",\"TP\"],\"longestSet\":\"PT1H\"}");
    }

    private static byte[] archive(String... namesAndContents) throws Exception {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            for (int i = 0; i < namesAndContents.length; i += 2) {
                zip.putNextEntry(new ZipEntry(namesAndContents[i]));
                zip.write(namesAndContents[i + 1].getBytes(StandardCharsets.UTF_8));
            }
        }
        return out.toByteArray();
    }

    private static final String EQ_FILE = Files.full("e", NORTH, "EQ", "2025-01-01T00:00:00Z", CREATED, "equipment");
    private static final String SSH_FILE = Files.full("s", NORTH, "SSH", T0, CREATED, "top secret", "e");
    private static final String TP_FILE = Files.full("t", NORTH, "TP", T0, CREATED, "top secret", "e", "s");

    private static byte[] all() throws Exception {
        return archive("folder/eq.xml", EQ_FILE, "ssh.xml", SSH_FILE, "tp.xml", TP_FILE, "read me.txt", "text");
    }

    private HttpResponse<String> post(String user, String address, byte[] body, String type) throws Exception {
        token = user;
        return client.send(request("POST", address, body, "Content-Type", type), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode get(String user, String address) throws Exception {
        return json(as(user, "GET", address, null));
    }

    // [utest->dsn~archive-interface~1]
    // [utest->dsn~archive-upload~1]
    // [utest->dsn~archive-download~1]
    // [utest->dsn~archive-lists~1]
    @Test
    void importsAnArchiveWithOneRequest() throws Exception {
        var response = post(UPLOADER, path + "/runs?process=1D", all(), ZIP);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        var run = json(response);
        assertThat(response.headers().firstValue("Location")).contains(path + "/runs/" + run.get("id").asString());
        assertThat(run.get("otherTimes")).isEmpty();
        assertThat(run.get("files").valueStream().map(file -> file.get("file").asString() + " " + file.get("result").asString()))
                .containsExactly("folder/eq.xml NEW", "ssh.xml NEW", "tp.xml NEW", "read me.txt IGNORED");
        var details = get(UPLOADER, path + "/runs/" + run.get("id").asString());
        assertThat(details.get("run").get("status").asString()).isEqualTo("COMPLETE");
        assertThat(details.get("run").get("author").asString()).isEqualTo("uploader");
        assertThat(details.get("files")).hasSize(3);
        var set = get(UPLOADER, path + "/sets" + PERIOD + "&authority=" + encode(NORTH)).get(0);
        assertThat(set.get("status").asString()).isEqualTo("COMPLETE");
        assertThat(set.get("end").asString()).isEqualTo("2026-01-01T01:30:00Z");
        // The page names the files and the import of a set.
        assertThat(set.get("models").findValuesAsString("file")).containsExactly("folder/eq.xml", "ssh.xml", "tp.xml");
        assertThat(set.get("imports")).singleElement().satisfies(item -> assertThat(item.toString()).isEqualTo("{\"id\":\"" + run.get("id").asString() + "\",\"started\":\""
                + details.get("run").get("started").asString() + "\",\"author\":\"uploader\",\"process\":\"1D\"}"));
        // The start of the equipment is a year earlier. It does not tell the times of the import.
        assertThat(List.of(details.get("run").get("first").asString(), details.get("run").get("last").asString())).containsExactly(T0, T0);
        var overview = get(UPLOADER, path + "/overview" + PERIOD);
        assertThat(overview.get("authorities").get(0).get("states").asString()).isEqualTo("CP" + "-".repeat(22));
        assertThat(overview.get("authorities").get(0).get("sets").get(0).asLong()).isEqualTo(set.get("id").asLong());
        token = UPLOADER;
        var file = send("GET", path + "/models/" + set.get("models").get(0).get("id").asLong() + "/file", null);
        assertThat(file.body()).isEqualTo(EQ_FILE);
        assertThat(file.headers().firstValue("Content-Disposition")).contains("attachment; filename=\"eq.xml\"");
        assertThat(file.headers().firstValue("Content-Length")).contains(String.valueOf(EQ_FILE.length()));
        assertThat(file.headers().firstValue("ETag").orElseThrow()).matches("\"[0-9a-f]{64}\"");
        // The import changed no dataset.
        assertThat(as(ADMIN, "GET", "/" + dataset + "/version/log", null).body()).doesNotContain("uploader");
    }

    // [utest->dsn~archive-interface~1]
    // [utest->dsn~archive-runs~1]
    @Test
    void importsFilesWithManyRequests() throws Exception {
        var run = path + "/runs/" + json(as(UPLOADER, "POST", path + "/runs", null)).get("id").asString();
        var file = json(post(UPLOADER, run + "/files?name=" + encode("x/north ssh"), SSH_FILE.getBytes(StandardCharsets.UTF_8), XML)).get(0);
        assertThat(file.get("file").asString()).isEqualTo("x/north ssh");
        var without = Files.full("t", null, "TP", T0, CREATED, "1", "e");
        assertThat(json(post(UPLOADER, run + "/files?mas=" + encode(NORTH), without.getBytes(StandardCharsets.UTF_8), XML)).get(0).get("authority").asString()).isEqualTo(NORTH);
        assertProblem(post(UPLOADER, run + "/end?files=3", new byte[0], XML), 400, "invalid");
        var end = json(post(UPLOADER, run + "/end?files=2", new byte[0], XML));
        assertThat(end.get("run").get("sets").get("INCOMPLETE").asInt()).isEqualTo(1);
        token = UPLOADER;
        assertThat(send("GET", path + "/models/" + file.get("model").asLong() + "/file", null).headers().firstValue("Content-Disposition")).contains("attachment; filename=\"north ssh.xml\"");
        assertProblem(post(UPLOADER, run + "/files", all(), ZIP), 409, "exists");
    }

    // [utest->dsn~archive-upload~1]
    @Test
    void anIncorrectUploadMakesNoSets() throws Exception {
        var bytes = all();
        assertProblem(post(UPLOADER, path + "/runs", Arrays.copyOf(bytes, bytes.length - 30), ZIP), 400, "invalid");
        assertProblem(post(UPLOADER, path + "/runs", archive("a.txt", "x"), ZIP), 400, "invalid");
        assertProblem(post(UPLOADER, path + "/runs", archive("bomb.xml", " ".repeat(8 << 20)), ZIP), 413, "too_large");
        assertProblem(post(UPLOADER, path + "/runs", "x".getBytes(StandardCharsets.UTF_8), JSON), 400, "invalid");
        assertProblem(post(UPLOADER, path + "/runs?process=" + "x".repeat(301), all(), ZIP), 400, "invalid");
        var runs = get(UPLOADER, path + "/runs");
        assertThat(runs.valueStream().map(run -> run.get("status").asString())).hasSize(3).containsOnly("FAILED");
        assertThat(runs.get(2).get("error").asString()).contains("not a complete ZIP archive");
        // The files that are complete stay in the archive, but there is no set.
        assertThat(runs.get(2).get("files").get("NEW").asInt()).isEqualTo(3);
        assertThat(get(UPLOADER, path + "/sets" + PERIOD)).isEmpty();
        // A document type and a path of a different system have no effect.
        var entity = "<!DOCTYPE x [<!ENTITY a SYSTEM \"file:///etc/passwd\">]>" + EQ_FILE.substring(EQ_FILE.indexOf("<rdf:RDF")).replace("equipment", "&a;");
        var result = json(post(UPLOADER, path + "/runs", archive("../../etc/x.xml", entity, "inner.zip", "damaged"), ZIP));
        assertThat(result.get("files").valueStream().map(file -> file.get("result").asString())).containsExactly("UNREADABLE", "DAMAGED");
        var model = result.get("files").get(0).get("model").asLong();
        token = UPLOADER;
        var file = send("GET", path + "/models/" + model + "/file", null);
        assertThat(file.body()).isEqualTo(entity);
        assertThat(file.headers().firstValue("Content-Disposition")).contains("attachment; filename=\"x.xml\"");
    }

    // [utest->dsn~archive-permissions~1]
    @Test
    void anAnswerContainsOnlyPermittedData() throws Exception {
        var run = json(post(UPLOADER, path + "/runs", all(), ZIP));
        var ssh = run.get("files").get(1).get("model").asLong();
        var runs = get(READER, path + "/runs");
        assertThat(runs.get(0).get("files").toString()).isEqualTo("{\"NEW\":1}");
        assertThat(runs.get(0).get("bytes").asLong()).isEqualTo(EQ_FILE.length());
        assertThat(get(READER, path + "/runs/" + run.get("id").asString()).get("files")).singleElement().satisfies(file -> assertThat(file.get("file").asString()).isEqualTo("folder/eq.xml"));
        var set = get(READER, path + "/sets" + PERIOD).get(0);
        assertThat(set.get("isLimited").asBoolean()).isTrue();
        assertThat(set.get("models")).hasSize(1);
        assertThat(get(READER, path + "/overview" + PERIOD).get("authorities")).hasSize(1);
        assertProblem(as(READER, "GET", path + "/models/" + ssh + "/file", null), 404, "not_found");
        // This user has permissions only for a dataset.
        assertThat(get(ANNA, "/delivery-archives")).isEmpty();
        assertThat(get(UPLOADER, "/delivery-archives").findValuesAsString("name")).containsExactly(name);
        for (var address : List.of("/runs", "/runs/" + run.get("id").asString(), "/sets" + PERIOD, "/overview" + PERIOD, "/models/" + ssh + "/file")) {
            assertProblem(as(ANNA, "GET", path + address, null), 404, "not_found");
        }
        assertProblem(post(ANNA, path + "/runs", all(), ZIP), 404, "not_found");
        // The administrator can see that the archive exists, but not its data.
        assertThat(get(ADMIN, path + "/runs")).isEmpty();
        assertThat(get(ADMIN, path + "/sets" + PERIOD)).isEmpty();
        assertThat(get(ADMIN, path + "/overview" + PERIOD).get("authorities")).isEmpty();
        assertProblem(as(ADMIN, "GET", path + "/runs/" + run.get("id").asString(), null), 404, "not_found");
    }

    // [utest->dsn~archive-permissions~1]
    @Test
    void aSetWithoutAVisibleFileDoesNotTellItsImport() throws Exception {
        grant(entries(entry("user:rita", "archive:" + name, "SSH", "[\"READ\"]", false), entry("user:uploader", "archive:" + name, "*", "[\"CREATE\",\"READ\"]", false)));
        json(post(UPLOADER, path + "/runs", TP_FILE.getBytes(StandardCharsets.UTF_8), XML));
        assertThat(get(UPLOADER, path + "/sets" + PERIOD).get(0).get("imports")).hasSize(1);
        var set = get(READER, path + "/sets" + PERIOD).get(0);
        assertThat(set.get("isLimited").asBoolean()).isTrue();
        assertThat(set.get("models")).isEmpty();
        assertThat(set.get("imports")).isEmpty();
        assertThat(set.toString()).doesNotContain("uploader");
    }

    // [utest->dsn~archive-permissions~1]
    @Test
    void onlyTheAuthorChangesAnImport() throws Exception {
        grant(entries(entry("user:boss", "archive:" + name, "*", ALL, true), entry("user:uploader", "archive:" + name, "*", "[\"CREATE\",\"READ\"]", false),
                entry("user:max", "archive:" + name, "EQ", ALL, false), entry("user:anna", "archive:" + name, "EQ", "[\"READ\"]", false)));
        // This user has the right to edit, but no permission to create something in this archive.
        assertDenied(as(ANNA, "POST", path + "/runs", null));
        assertDenied(post(ANNA, path + "/runs", EQ_FILE.getBytes(StandardCharsets.UTF_8), XML));
        var hidden = path + "/runs/" + json(as(UPLOADER, "POST", path + "/runs", null)).get("id").asString();
        json(post(UPLOADER, hidden + "/files", SSH_FILE.getBytes(StandardCharsets.UTF_8), XML));
        assertProblem(as(MANAGER, "POST", hidden + "/end?files=99", null), 404, "not_found");
        assertProblem(post(MANAGER, hidden + "/files", EQ_FILE.getBytes(StandardCharsets.UTF_8), XML), 404, "not_found");
        json(post(UPLOADER, hidden + "/files", EQ_FILE.getBytes(StandardCharsets.UTF_8), XML));
        var denied = as(MANAGER, "POST", hidden + "/end?files=99", null);
        assertDenied(denied);
        assertThat(denied.body()).doesNotContain("2 files");
        assertDenied(as(ANNA, "POST", hidden + "/end", null));
        assertDenied(post(MANAGER, hidden + "/files", EQ_FILE.getBytes(StandardCharsets.UTF_8), XML));
        assertThat(get(UPLOADER, hidden).get("run").get("status").asString()).isEqualTo("OPEN");
        // This user can write all data.
        assertThat(json(as(BOSS, "POST", hidden + "/end?files=2", null)).get("run").get("status").asString()).isEqualTo("COMPLETE");
    }

    // [utest->dsn~archive-permissions~1]
    @Test
    void aFileWithSeveralProfilesNeedsAllPermissions() throws Exception {
        var profile = "<md:Model.profile>http://entsoe.eu/CIM/EquipmentCore/3/1</md:Model.profile>";
        var both = EQ_FILE.replace(profile, profile + profile.replace("EquipmentCore/3/1", "SteadyStateHypothesis/1/1")).getBytes(StandardCharsets.UTF_8);
        assertDenied(post(MANAGER, path + "/runs", both, XML));
        var run = json(post(UPLOADER, path + "/runs", both, XML));
        assertProblem(as(READER, "GET", path + "/models/" + run.get("files").get(0).get("model").asLong() + "/file", null), 404, "not_found");
        assertThat(get(READER, path + "/runs").toString()).doesNotContain(run.get("id").asString());
        assertThat(get(UPLOADER, path + "/runs/" + run.get("id").asString()).get("files").get(0).get("message").asString()).contains("structural and other profiles");
    }

    private boolean canDelete(String user, String run) {
        try {
            return get(user, run).get("canDelete").asBoolean();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private boolean canSend(String user) {
        try {
            return get(user, "/delivery-archives").valueStream().filter(archive -> archive.get("name").asString().equals(name)).findFirst().orElseThrow().get("canSend").asBoolean();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    // [utest->dsn~archive-permissions~1]
    // [utest->dsn~archive-deletion~1]
    @Test
    void aChangeNeedsAPermission() throws Exception {
        assertDenied(post(READER, path + "/runs", all(), ZIP));
        // This user can only change the equipment.
        assertDenied(post(MANAGER, path + "/runs", all(), ZIP));
        assertDenied(post(MANAGER, path + "/runs", "<x/>".getBytes(StandardCharsets.UTF_8), XML));
        var run = path + "/runs/" + json(post(UPLOADER, path + "/runs", all(), ZIP)).get("id").asString();
        // The page shows only the buttons that operate.
        assertThat(List.of(UPLOADER, MANAGER, READER, BOSS).stream().map(user -> canDelete(user, run))).containsExactly(false, false, false, true);
        assertThat(List.of(UPLOADER, MANAGER, READER, BOSS, ADMIN).stream().map(this::canSend)).containsExactly(true, true, false, true, false);
        assertDenied(as(UPLOADER, "DELETE", run, null));
        assertDenied(as(MANAGER, "DELETE", run, null));
        assertDenied(as(BOSS, "PUT", path, "{}", "Content-Type", JSON));
        assertDenied(as(BOSS, "DELETE", path, null));
        assertProblem(as(ADMIN, "DELETE", path, null), 409, "in_use");
        assertProblem(as(ADMIN, "PUT", path, "{\"profiles\":[\"EQ\"],\"longestSet\":\"hour\"}", "Content-Type", JSON), 400, "invalid");
        // The failed imports contain the equipment. No other import needs it after the deletion of all of them.
        var events = events(() -> assertThat(json(as(BOSS, "DELETE", run, null)).get("sets").asInt()).isEqualTo(1));
        assertThat(events).containsExactly("deletion success boss " + run + " 200");
        for (var other : get(BOSS, path + "/runs").valueStream().toList()) {
            json(as(BOSS, "DELETE", path + "/runs/" + other.get("id").asString(), null));
        }
        assertThat(events(() -> assertThat(as(ADMIN, "DELETE", path, null).statusCode()).isEqualTo(204))).containsExactly("deletion success admin " + path + " 204");
        assertProblem(as(ADMIN, "GET", path + "/runs", null), 404, "not_found");
    }

    // [utest->dsn~archive-interface~1]
    @Test
    void noDatasetCanHaveTheNameOfTheInterface() throws Exception {
        assertProblem(as(ADMIN, "PUT", "/datasets/Delivery-Archives?type=STUDY", null), 400, "invalid");
    }
}
