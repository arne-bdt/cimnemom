package io.github.arnebdt.cimnemom.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.http.HttpClient;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

/** The rules of the addresses that the scenarios do not use. */
class AddressesTest {

    private static final String BREAKER = "FS50-ST3_L1-S";
    private static TestServer server;
    private static Person ada;
    private static Person ben;
    private static String study;

    @BeforeAll
    static void start(@TempDir Path folder) {
        server = TestServer.start(folder, folder);
        ada = server.person("Ada");
        ben = server.person("Ben");
        study = ada.importSmallGrid();
    }

    @AfterAll
    static void stop() {
        server.close();
    }

    private static void assertError(Person.Answer answer, int status, String code, Map<String, String> values) {
        assertThat(answer.status()).as(String.valueOf(answer.json())).isEqualTo(status);
        assertThat(answer.json().propertyNames()).containsExactlyInAnyOrder("code", "values");
        assertThat(answer.json().get("code").asString()).isEqualTo(code);
        values.forEach((name, value) -> assertThat(answer.json().get("values").get(name).asString()).isEqualTo(value));
    }

    private static Person.Answer importAnswer(String title, boolean isSaved, String... files) {
        return importAnswer(title, isSaved, Stream.of(files).map(ada::upload).toList());
    }

    private static Person.Answer importAnswer(String title, boolean isSaved, List<String> ids) {
        var job = ada.finished(ada.post("/api/jobs", Map.of("kind", "import", "input", Map.of("study", Person.newStudy(title), "files", ids, "save", isSaved, "text", "x"))));
        return new Person.Answer(job.get("state").asString().equals("failed") ? 400 : 200, job.get("error").isNull() ? job.get("result") : job.get("error"));
    }

    @Test
    void onlyAPersonWithALoginSeesData() {
        for (var person : List.of(server.person(null), server.person("Eve"))) {
            assertThat(person.get("/api/me").get("name").isNull()).isTrue();
            for (var address : List.of("/api/grids", "/api/grids/" + study, "/api/drafts", "/api/events", "/api/components", "/api/admin/checks")) {
                assertError(person.ask("GET", address, null), 401, "not-logged-in", Map.of());
            }
            assertError(person.ask("POST", "/api/login", Map.of("name", "Eve")), 400, "unknown-person", Map.of());
        }
    }

    @Test
    void anUnknownParameterIsAnError() {
        var objects = "/api/grids/" + study + "/objects";
        assertError(ada.ask("GET", objects + "?at=" + Person.NOON + "&typ=Breaker", null), 400, "unknown-parameter", Map.of("name", "typ"));
        assertError(ada.ask("GET", objects, null), 400, "wrong-request", Map.of("field", "at"));
        assertError(ada.ask("GET", objects + "?at=noon", null), 400, "wrong-request", Map.of("field", "at"));
        assertError(ada.ask("POST", "/api/drafts", Map.of("grid", study, "color", "red")), 400, "wrong-request", Map.of("field", "color"));
        assertError(ada.ask("POST", "/api/drafts", "{"), 400, "wrong-request", Map.of());
        assertError(ada.ask("GET", "/api/grids/study:1", null), 404, "not-found", Map.of());
        assertError(ada.ask("GET", "/api/grids/study:" + UUID.randomUUID(), null), 404, "not-found", Map.of());
        assertError(ada.ask("GET", "/api/other", null), 404, "not-found", Map.of());
    }

    @Test
    void theSchemaChecksAnEdit() {
        var draft = ada.draft(study);
        assertError(ada.set(study, draft, BREAKER, "Switch.open", "maybe"), 400, "wrong-value", Map.of("property", "Switch.open", "value", "maybe"));
        assertError(ada.set(study, draft, "HAMMARVATTNET_G1", "RotatingMachine.p", "much"), 400, "wrong-value", Map.of());
        assertError(ada.set(study, draft, "HAMMARVATTNET_G1", "RotatingMachine.power", "1"), 400, "unknown-property", Map.of());
        assertThat(ada.get(draft + "/preview").get("changes")).isEmpty();
        assertThat(ada.get(draft + "/preview").get("canSave").asBoolean()).isFalse();
        assertThat(ada.save(draft, "Nothing").json().get("values").get("reason").asString()).isEqualTo("no-changes");
    }

    @Test
    void aValueThatIsBackIsNoChange() {
        var draft = ada.draft(study);
        ada.set(study, draft, BREAKER, "Switch.open", "true");
        ada.set(study, draft, BREAKER, "Switch.open", "false");
        assertThat(ada.get(draft + "/preview").get("changes")).isEmpty();
        assertThat(ada.save(draft, "Nothing").json().get("values").get("reason").asString()).isEqualTo("no-changes");
    }

    /** The drawing of the pages needs these two answers. */
    @Test
    void aGridGivesSingleValuesAndReferences() {
        var breaker = ada.object(study, BREAKER);
        var at = "?at=" + Person.NOON;
        var values = ada.get("/api/grids/" + study + "/values" + at + "&property=Switch.open&property=Equipment.EquipmentContainer&property=Other.property");
        assertThat(values.get("Switch.open").get(breaker).asString()).isEqualTo("false");
        assertThat(values.get("Other.property")).isEmpty();
        var level = values.get("Equipment.EquipmentContainer").get(breaker).asString();
        var users = ada.get("/api/grids/" + study + "/objects" + at + "&to=" + Person.encoded(level)).get("objects");
        assertThat(users.valueStream().map(object -> object.get("name").asString(""))).contains(BREAKER, "FS50-ST3_L2-S", "ST3_A50_HAMMARVA").doesNotContain("RT133_A50");
    }

    @Test
    void nobodySeesTheUnsavedChangeOfOthers() {
        var draft = ada.draft(study);
        ada.set(study, draft, BREAKER, "Switch.open", "true");
        var unsaved = draft.replace("/api/drafts/", "unsaved:");
        assertThat(ada.values(unsaved, BREAKER, "Switch.open")).containsExactly("true");
        assertThat(ben.values(study, BREAKER, "Switch.open")).containsExactly("false");
        assertError(ben.ask("GET", "/api/grids/" + unsaved, null), 404, "not-found", Map.of());
        assertError(ben.ask("GET", draft + "/preview", null), 404, "not-found", Map.of());
        assertThat(ben.get("/api/drafts")).isEmpty();
        ada.ask("DELETE", draft, null);
        assertError(ada.ask("GET", draft + "/preview", null), 404, "not-found", Map.of());
    }

    @Test
    void undoKeepsTheLaterChanges() {
        var grid = ada.importSmallGrid();
        var first = ada.draft(grid);
        ada.set(grid, first, BREAKER, "Switch.open", "true");
        var change = ada.save(first, "Open").json().get("change").get("id").asString();
        var second = ben.draft(grid);
        ben.set(grid, second, "HAMMARVATTNET_G1", "RotatingMachine.p", "-3");
        assertThat(ben.save(second, "Less power").status()).isEqualTo(200);
        var undo = ben.draft(grid);
        ben.post(undo + "/undo", Map.of("change", change));
        assertThat(ben.save(undo, "Undo").status()).isEqualTo(200);
        assertThat(ben.values(grid, BREAKER, "Switch.open")).containsExactly("false");
        assertThat(ben.values(grid, "HAMMARVATTNET_G1", "RotatingMachine.p")).containsExactly("-3");
        assertThat(ben.values("earlier:" + change, BREAKER, "Switch.open")).containsExactly("true");
        assertThat(ben.get("/api/grids/" + grid + "/history").valueStream().map(line -> line.get("text").asString())).containsExactly("Undo", "Less power", "Open", "The data of Svedala");
    }

    @Test
    void aNewStudyAlsoExistsWithoutFiles() {
        var draft = "/api/drafts/" + ada.post("/api/drafts", Map.of("study", Person.newStudy("Empty"))).get("id").asString();
        assertThat(titles()).doesNotContain("Empty");
        assertThat(ada.save(draft, "Start").status()).isEqualTo(200);
        assertThat(titles()).contains("Empty");
    }

    private static List<String> titles() {
        return ada.get("/api/grids").valueStream().map(line -> line.get("title").asString()).toList();
    }

    @Test
    void anImportTellsWhatIsWrong() {
        var model = "hammarvattnet/SSH.xml";
        assertError(importAnswer("Errors", true, model), 400, "no-schema", Map.of("file", model, "profile", "http://iec.ch/TC57/ns/CIM/SteadyStateHypothesis-EU/3.0"));
        assertError(importAnswer("Errors", true, "hammarvattnet/README.md"), 400, "not-xml", Map.of("file", "hammarvattnet/README.md"));
        for (var content : List.of("", "<x xmlns=\"urn:x\" xmlns:cim=\"" + Person.CIM + "\"/>")) {
            var other = ada.upload("other.xml", ("<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">" + content + "</rdf:RDF>").getBytes(StandardCharsets.UTF_8));
            assertError(importAnswer("Errors", true, List.of(other)), 400, "not-a-schema", Map.of("file", "other.xml"));
        }
        assertThat(titles()).doesNotContain("Errors");
    }

    @Test
    void thePersonSavesTheImportAfterThePreview() {
        var answer = importAnswer("With a preview", false, Person.FILES.toArray(String[]::new)).json();
        var draft = "/api/drafts/" + answer.get("draft").asString();
        var changes = ada.get(draft + "/preview").get("changes");
        assertThat(changes.valueStream().map(line -> line.get("kind").asString() + " " + line.get("part").get("profile").asString())).containsExactlyInAnyOrder("new EQ", "new SSH", "new EQ", "new SSH");
        assertThat(ada.save(draft, "Import").status()).isEqualTo(200);
    }

    /** An old file can contain more than one profile. */
    @Test
    void theImportDividesAFileBetweenItsProfiles() {
        var file = new String(TestServer.resource("hammarvattnet/EQ.xml"), StandardCharsets.UTF_8)
                .replaceFirst("<md:Model.profile>", "<md:Model.profile>http://iec.ch/TC57/ns/CIM/SteadyStateHypothesis-EU/3.0</md:Model.profile><md:Model.profile>")
                .replaceFirst("(?s)(" + BREAKER + "</cim:IdentifiedObject.name>)", "$1<cim:Switch.open>true</cim:Switch.open><cim:Switch.color>red</cim:Switch.color>");
        var ids = Stream.concat(Person.FILES.stream().limit(2).map(ada::upload), Stream.of(ada.upload("Both.xml", file.getBytes(StandardCharsets.UTF_8)))).toList();
        var result = importAnswer("Both", true, ids).json();
        assertThat(result.get("unknown").valueStream().map(JsonNode::asString)).containsExactly(Person.CIM + "Switch.color");
        var grid = result.get("saved").get("grid").asString();
        var breaker = ada.get("/api/grids/" + grid + "/object?at=" + Person.NOON + "&id=" + Person.encoded(ada.object(grid, BREAKER)));
        assertThat(breaker.get("parts").valueStream().map(part -> part.get("part").get("profile").asString() + " " + part.get("from").asString()))
                .containsExactly("EQ 2031-05-01T00:00:00Z", "SSH 2031-05-01T12:00:00Z");
        assertThat(ada.values(grid, BREAKER, "Switch.open")).containsExactly("true");
    }

    @Test
    void theSchemaDescribesEachProperty() {
        var address = "/api/grids/" + study;
        assertThat(ada.get(address + "/types?at=" + Person.NOON).valueStream().filter(line -> line.get("type").asString().equals("Breaker")).findFirst().orElseThrow().get("count").asInt()).isEqualTo(10);
        var generator = ada.get(address + "/object?at=" + Person.NOON + "&id=" + Person.encoded(ada.object(study, "HAMMARVATTNET_G1")));
        var properties = new ArrayList<JsonNode>();
        generator.get("parts").forEach(part -> part.get("properties").forEach(properties::add));
        var power = properties.stream().filter(line -> line.get("property").get("name").asString().equals("RotatingMachine.p")).findFirst().orElseThrow();
        assertThat(power.get("kind").asString()).isEqualTo("number");
        assertThat(power.get("property").get("unit").asString()).isEqualTo("MW");
        var mode = properties.stream().filter(line -> line.get("property").get("name").asString().equals("SynchronousMachine.operatingMode")).findFirst().orElseThrow();
        assertThat(mode.get("kind").asString()).isEqualTo("choice");
        assertThat(mode.get("choices").size()).isGreaterThan(2);
    }

    @Test
    void eventsTellEachSave() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            var answer = client.send(ben.request("/api/events").build(), BodyHandlers.ofInputStream());
            try (var lines = new BufferedReader(new InputStreamReader(answer.body(), StandardCharsets.UTF_8))) {
                assertThat(lines.readLine()).isEqualTo("event:ready");
                var draft = ada.draft(study);
                ada.set(study, draft, "ST3_T1_LAST", "EnergyConsumer.p", "0.8");
                ada.save(draft, "For the events");
                var line = lines.readLine();
                while (!line.contains("For the events")) {
                    line = lines.readLine();
                }
                assertThat(line).startsWith("data:").contains(study);
            }
            client.shutdownNow();
        }
    }
}
