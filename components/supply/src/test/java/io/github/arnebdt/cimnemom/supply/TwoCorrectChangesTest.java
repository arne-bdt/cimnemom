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
        assertThat(ada.get(ofAda + "/preview").get("checks")).isEmpty();
        assertThat(ben.get(ofBen + "/preview").get("checks")).isEmpty();
        var start = Instant.now();
        assertThat(ada.save(ofAda, "Maintenance of line 1").status()).isEqualTo(200);

        // Ben did not see the new preview, so the save stops also without a required check.
        var refused = ben.save(ofBen, 1, "Maintenance of line 2");
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.json().get("values").get("reason").asString()).isEqualTo("new-preview");
        var preview = refused.json().get("preview");
        assertThat(preview.get("conflicts")).isEmpty();
        assertThat(preview.get("checks")).hasSize(1);
        var finding = preview.get("checks").get(0).get("findings").get(0);
        assertThat(finding.get("code").asString()).isEqualTo("lost-together");
        assertThat(finding.get("values").get("substations").asString()).isEqualTo("HAMMARVATTNET ST3");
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
        var finding = ada.get(draft + "/preview").get("checks").get(0).get("findings").get(0);
        assertThat(finding.get("code").asString()).isEqualTo("lost");
        assertThat(finding.get("values").propertyNames()).containsExactly("substations");
    }

    @Test
    void thePagesGetTheSentencesOfTheComponent() {
        var component = ada.get("/api/components").valueStream().filter(line -> line.get("name").asString().equals("supply")).findFirst().orElseThrow();
        for (var language : List.of("en", "de")) {
            assertThat(component.get("texts").get(language).propertyNames()).containsExactlyInAnyOrder("separated", "lost", "lost-together");
        }
        assertThat(component.get("pages").asBoolean()).isTrue();
    }

    /** The address for the drawing of the pages. */
    @Test
    void thePagesGetTheSubstationsWithoutAConnection() {
        var study = ada.importSmallGrid();
        var address = "/api/components/supply/state?at=" + Person.NOON + "&grid=";
        assertThat(ada.get(address + study).get("separated")).isEmpty();
        var draft = open(ada, study, LINE_1);
        ada.set(study, draft, LINE_2, "Switch.open", "true");
        var unsaved = draft.replace("/api/drafts/", "unsaved:");
        assertThat(ada.get(address + unsaved).get("separated").valueStream().map(JsonNode::asString)).containsExactly(ada.object(study, "HAMMARVATTNET ST3"));
        assertThat(ben.ask("GET", address + unsaved, null).status()).isEqualTo(404);
        assertThat(ada.ask("GET", address + study + "&color=red", null).json().get("code").asString()).isEqualTo("unknown-parameter");
        assertThat(ada.ask("GET", "/api/components/supply/state?grid=" + study + "&at=noon", null).json().get("values").get("field").asString()).isEqualTo("at");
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
        assertThat(ada.get(drafts.get(0) + "/preview").get("canSave").asBoolean()).isTrue();
        assertThat(ben.get(drafts.get(1) + "/preview").get("canSave").asBoolean()).isTrue();
        var barrier = new CyclicBarrier(2);
        var answers = threads.invokeAll(List.<Callable<Person.Answer>>of(() -> {
            barrier.await();
            return ada.save(drafts.get(0), 1, "Line 1");
        }, () -> {
            barrier.await();
            return ben.save(drafts.get(1), 1, "Line 2");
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
