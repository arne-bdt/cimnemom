package io.github.arnebdt.cimnemom.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

/** Scenario 3: two values for one generator. */
class TwoValuesTest {

    private static String value(JsonNode conflict, String side) {
        return conflict.get("properties").get(0).get(side).get(0).get("text").asString();
    }

    @Test
    void benSeesThreeValuesAndDecides(@TempDir Path folder) {
        try (var server = TestServer.start(folder, folder)) {
            var ada = server.person("Ada");
            var ben = server.person("Ben");
            var study = ada.importSmallGrid();
            var ofAda = ada.draft(study);
            var ofBen = ben.draft(study);
            ada.set(study, ofAda, "HAMMARVATTNET_G1", "RotatingMachine.p", "-2.5");
            ada.set(study, ofAda, "ST3_T1_LAST", "EnergyConsumer.p", "0.9");
            ben.set(study, ofBen, "HAMMARVATTNET_G1", "RotatingMachine.p", "-3.5");
            ben.set(study, ofBen, "ST3_T1_LAST", "EnergyConsumer.p", "0.90");
            assertThat(ada.save(ofAda, "Less water").status()).isEqualTo(200);

            var preview = ben.get(ofBen + "/preview");
            assertThat(preview.get("changes")).isEmpty();
            assertThat(preview.get("conflicts")).hasSize(1);
            var conflict = preview.get("conflicts").get(0);
            assertThat(conflict.get("object").get("name").asString()).isEqualTo("HAMMARVATTNET_G1");
            assertThat(conflict.get("savedBy").get("who").asString()).isEqualTo("Ada");
            assertThat(List.of(value(conflict, "before"), value(conflict, "saved"), value(conflict, "mine"))).containsExactly("-4.20678", "-2.5", "-3.5");
            assertThat(conflict.get("properties").get(0).get("property").get("unit").asString()).isEqualTo("MW");

            var refused = ben.save(ofBen, preview.get("number").asInt(), "More water");
            assertThat(refused.status()).isEqualTo(409);
            assertThat(refused.json().get("values").get("reason").asString()).isEqualTo("conflicts");
            ben.post(ofBen + "/decisions", Map.of("preview", preview.get("number").asInt(), "conflict", 0, "mine", true));
            assertThat(ben.ask("POST", ofBen + "/decisions", Map.of("preview", 7, "conflict", 0, "mine", true)).json().get("code").asString()).isEqualTo("outdated-preview");
            assertThat(ben.save(ofBen, "More water").status()).isEqualTo(200);

            assertThat(ada.values(study, "HAMMARVATTNET_G1", "RotatingMachine.p")).containsExactly("-3.5");
            assertThat(ada.values(study, "ST3_T1_LAST", "EnergyConsumer.p")).containsExactly("0.9");
        }
    }

    /** Ben changes the value after the save of Ada, but his page still shows the old one. */
    @Test
    void aLateEditIsTheSameConflict(@TempDir Path folder) {
        try (var server = TestServer.start(folder, folder)) {
            var ada = server.person("Ada");
            var ben = server.person("Ben");
            var study = ada.importSmallGrid();
            var ofAda = ada.draft(study);
            ada.replace(study, ofAda, "HAMMARVATTNET_G1", "RotatingMachine.p", "-4.20678", "-2.5");
            assertThat(ada.save(ofAda, "Less water").status()).isEqualTo(200);
            var ofBen = ben.draft(study);
            assertThat(ben.replace(study, ofBen, "HAMMARVATTNET_G1", "RotatingMachine.p", "-4.20678", "-3.5").status()).isEqualTo(200);
            var conflict = ben.get(ofBen + "/preview").get("conflicts").get(0);
            assertThat(List.of(value(conflict, "before"), value(conflict, "saved"), value(conflict, "mine"))).containsExactly("-4.20678", "-2.5", "-3.5");
            assertThat(ben.set(study, ofBen, "ST3_T1_LAST", "EnergyConsumer.p", "0.9").json().get("code").asString()).isEqualTo("decide-first");
        }
    }
}
