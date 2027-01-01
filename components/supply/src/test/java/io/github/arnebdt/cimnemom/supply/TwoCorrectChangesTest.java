package io.github.arnebdt.cimnemom.supply;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.core.server.Person;
import io.github.arnebdt.cimnemom.core.server.TestServer;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

/** The scenarios 1 and 2, through HTTP. */
class TwoCorrectChangesTest {

    private static final String LINE_1 = "FS50-ST3_L1-S";
    private static final String LINE_2 = "FS50-ST3_L2-S";
    private static TestServer server;
    private static Person ada;
    private static Person ben;
    private static Person ines;

    @BeforeAll
    static void start(@TempDir Path folder) {
        server = TestServer.start(folder, Path.of(".."));
        ada = server.person("Ada");
        ben = server.person("Ben");
        ines = server.person("Ines");
    }

    @AfterAll
    static void stop() {
        server.close();
    }

    private static String open(Person person, String study, String breaker) {
        var draft = person.draft(study);
        assertThat(person.set(study, draft, breaker, "Switch.open", "true").status()).isEqualTo(200);
        return draft;
    }

    private static void require(String... checks) {
        ines.put("/api/admin/checks", List.of(checks));
    }

    /** Scenario 1: two correct changes disconnect a substation. */
    @Test
    void benSeesWhatBothChangesDoTogether() {
        require();
        var study = ada.importSmallGrid();
        var ofAda = open(ada, study, LINE_1);
        var ofBen = open(ben, study, LINE_2);
        assertThat(findings(ada, ofAda)).isEmpty();
        int seen = ben.get(ofBen + "/preview").get("number").asInt();
        assertThat(findings(ben, ofBen)).isEmpty();
        var start = Instant.now();
        assertThat(ada.save(ofAda, "Maintenance of line 1").status()).isEqualTo(200);

        // Ben did not see the new preview, so the save stops also without a required check.
        var refused = ben.save(ofBen, seen, "Maintenance of line 2");
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.json().get("values").get("reason").asString()).isEqualTo("new-preview");
        var preview = refused.json().get("preview");
        assertThat(preview.get("conflicts")).isEmpty();
        assertThat(preview.get("checks")).hasSize(1);
        var finding = preview.get("checks").get(0).get("findings").get(0);
        assertThat(finding.get("code").asString()).isEqualTo("lost-together");
        assertThat(finding.get("values").get("substations").asString()).isEqualTo("HAMMARVATTNET ST3");
        assertThat(finding.get("values").get("rest").asString()).isEqualTo("MELLBRO ST6, NYSTAD RT133");
        assertThat(finding.get("from").asString()).isEqualTo(Person.NOON);
        assertThat(finding.get("until").asString()).isEqualTo("2031-05-01T13:00:00Z");
        assertThat(finding.get("values").get("who").asString()).isEqualTo("Ada");
        assertThat(finding.get("values").get("equipment").asString()).isEqualTo(LINE_1);
        assertThat(Instant.parse(finding.get("values").get("at").asString())).isBetween(start.minusSeconds(5), Instant.now().plusSeconds(5));
        assertThat(finding.get("objects").valueStream().map(object -> object.get("type").asString())).containsExactly("Substation", "Breaker");

        require("supply/connection");
        assertThat(ben.save(ofBen, "Maintenance of line 2").json().get("values").get("reason").asString()).isEqualTo("required-check");
        require();
        assertThat(ben.save(ofBen, "I know what I do").status()).isEqualTo(200);
    }

    @Test
    void oneChangeCanAlsoBeTheOnlyCause() {
        var study = ada.importSmallGrid();
        var draft = open(ada, study, LINE_1);
        assertThat(ada.set(study, draft, "L2_ST3-ST6", "Equipment.inService", "false").status()).isEqualTo(200);
        var finding = findings(ada, draft).getFirst();
        assertThat(finding.get("code").asString()).isEqualTo("lost");
        assertThat(finding.get("values").propertyNames()).containsExactlyInAnyOrder("substations", "rest");

        // The problem does not disappear if Ada switches more off.
        for (var equipment : List.of("HAMMARVATTNET_G1", "ST3_T1_LAST", "ST3_A50_HAMMARVA", "FS10-ST3_G1-S")) {
            var property = equipment.startsWith("FS") ? "Switch.open" : "Equipment.inService";
            assertThat(ada.set(study, draft, equipment, property, equipment.startsWith("FS") ? "true" : "false").status()).isEqualTo(200);
        }
        assertThat(findings(ada, draft)).hasSize(1);
    }

    /** Ada opened the line at its two ends, and later Ines opened the breaker of the generator. Only the line is a way to the grid. */
    @Test
    void theFindingNamesTheEquipmentOnTheWayToTheGrid() {
        var study = ada.importSmallGrid();
        var ofAda = open(ada, study, LINE_1);
        assertThat(ada.set(study, ofAda, "L1_ST2-ST3", "Equipment.inService", "false").status()).isEqualTo(200);
        assertThat(ada.save(ofAda, "Line 1").status()).isEqualTo(200);
        assertThat(ines.save(open(ines, study, "FS10-ST3_G1-S"), "Generator").status()).isEqualTo(200);
        var finding = findings(ben, open(ben, study, LINE_2)).getFirst();
        assertThat(finding.get("code").asString()).isEqualTo("lost-together");
        assertThat(finding.get("values").get("who").asString()).isEqualTo("Ada");
        assertThat(finding.get("values").get("equipment").asString()).isIn(LINE_1, "L1_ST2-ST3");
    }

    private static List<JsonNode> findings(Person person, String draft) {
        return person.get(draft + "/preview").get("checks").valueStream().flatMap(check -> check.get("findings").valueStream()).toList();
    }

    @Test
    void thePagesGetTheSentencesOfTheComponent() {
        var component = ada.get("/api/components").valueStream().filter(line -> line.get("name").asString().equals("supply")).findFirst().orElseThrow();
        for (var language : List.of("en", "de")) {
            assertThat(component.get("texts").get(language).propertyNames()).contains("lost", "lost-together", "connection");
        }
        assertThat(component.get("pages").asBoolean()).isTrue();
    }

    /** The address for the drawing of the pages. */
    @Test
    void thePagesGetTheContentOfTheDrawing() {
        var study = ada.importSmallGrid();
        var address = "/api/components/supply/picture?at=" + Person.NOON + "&grid=";
        var picture = ada.get(address + study);
        assertThat(picture.get("places").valueStream().map(place -> place.get("name").asString(""))).contains("HAMMARVATTNET ST3");
        assertThat(line(picture).get("ends").valueStream().map(end -> end.get("name").asString() + " " + end.get("isOpen").asBoolean())).contains(LINE_1 + " false");
        var draft = open(ada, study, LINE_1);
        var unsaved = draft.replace("/api/drafts/", "unsaved:");
        assertThat(line(ada.get(address + unsaved)).get("ends").valueStream().map(end -> end.get("name").asString() + " " + end.get("isOpen").asBoolean())).contains(LINE_1 + " true");
        assertThat(ben.ask("GET", address + unsaved, null).status()).isEqualTo(404);
        assertThat(ada.ask("GET", address + study + "&color=red", null).json().get("code").asString()).isEqualTo("unknown-parameter");
        assertThat(ada.ask("GET", "/api/components/supply/picture?grid=" + study + "&at=noon", null).json().get("values").get("field").asString()).isEqualTo("at");
    }

    private static JsonNode line(JsonNode picture) {
        return picture.get("lines").valueStream().filter(line -> line.get("name").asString().equals("L1_ST2-ST3")).findFirst().orElseThrow();
    }

    /** Scenario 2: two people save at the same moment. Each study has its own pair of people. */
    @Test
    void exactlyOneSaveSucceeds() {
        require("supply/connection");
        IntStream.range(0, 4).parallel().forEach(number -> {
            var study = ada.importSmallGrid();
            try (var threads = Executors.newFixedThreadPool(2)) {
                for (int i = 0; i < 250; i++) {
                    saveAtTheSameMoment(study, threads);
                }
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static void saveAtTheSameMoment(String study, ExecutorService threads) throws Exception {
        var drafts = List.of(open(ada, study, LINE_1), open(ben, study, LINE_2));
        int seenByAda = ada.get(drafts.get(0) + "/preview").get("number").asInt();
        int seenByBen = ben.get(drafts.get(1) + "/preview").get("number").asInt();
        var barrier = new CyclicBarrier(2);
        var answers = threads.invokeAll(List.<Callable<Person.Answer>>of(() -> {
            barrier.await();
            return ada.save(drafts.get(0), seenByAda, "Line 1");
        }, () -> {
            barrier.await();
            return ben.save(drafts.get(1), seenByBen, "Line 2");
        }));
        var ofAda = answers.get(0).get();
        var ofBen = answers.get(1).get();
        assertThat(List.of(ofAda.status(), ofBen.status())).containsExactlyInAnyOrder(200, 409);
        boolean isAda = ofAda.status() == 200;
        assertRefused(isAda ? ofBen.json() : ofAda.json(), isAda ? "Ada" : "Ben");
        // The unsaved change stays until its owner ends it.
        assertThat((isAda ? ben : ada).ask("DELETE", drafts.get(isAda ? 1 : 0), null).status()).isEqualTo(200);
        var undo = ada.draft(study);
        ada.post(undo + "/undo", Map.of("change", (isAda ? ofAda : ofBen).json().get("change").get("id").asString()));
        assertThat(ada.save(undo, "Undo").status()).isEqualTo(200);
    }

    private static void assertRefused(JsonNode answer, String winner) {
        assertThat(answer.get("values").get("reason").asString()).isEqualTo("required-check");
        var finding = answer.get("preview").get("checks").get(0).get("findings").get(0);
        assertThat(finding.get("code").asString()).isEqualTo("lost-together");
        assertThat(finding.get("values").get("who").asString()).isEqualTo(winner);
    }
}
