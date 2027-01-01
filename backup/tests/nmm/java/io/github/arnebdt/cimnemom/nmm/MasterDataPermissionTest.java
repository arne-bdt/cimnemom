package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The errors for master data name no data that the user cannot read. */
class MasterDataPermissionTest extends PermissionTestBase {

    // [utest->dsn~master-data-rule~3]
    @Test
    void anErrorNamesNoUnreadableData() throws Exception {
        token = BOSS;
        load(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh"));
        var graph = "/" + dataset + "/data?graph=" + encode("cgmes:profile-choices");
        var choices = as(ADMIN, "GET", graph, null, "Accept", TURTLE).body();
        var wrongChoices = choices.replaceAll("(inMasterData>\\s+\"?)true", "$1false");
        assertThat(wrongChoices).isNotEqualTo(choices);
        for (var text : new String[] {wrongChoices, null}) {
            var wrong = text == null ? as(ADMIN, "DELETE", graph, null) : as(ADMIN, "PUT", graph, text, "Content-Type", TURTLE);
            assertProblem(wrong, 400, "wrong_profile");
            assertThat(wrong.body()).doesNotContain("SSH", "north");
        }
        // Another user with a permission for the data gets the name.
        grant(GRANTS.replace("{\"grants\":[", "{\"grants\":[{\"subject\":\"user:admin\",\"mas\":\"*\",\"profile\":\"SSH\",\"operations\":[\"READ\"]},"));
        var visible = as(ADMIN, "PUT", graph, wrongChoices, "Content-Type", TURTLE);
        assertProblem(visible, 400, "wrong_profile");
        assertThat(visible.body()).contains("cgmes:model:SSH:example.org_north");
    }

    // [utest->dsn~master-data-wrong-files~6]
    // [utest->dsn~exchange-log~5]
    @Test
    void theLogNamesOmittedFilesOnlyForTheirAuthor() throws Exception {
        var choices = as(ADMIN, "PATCH", "/" + dataset + "/profile-choices", "{\"profiles\":{\"SSH\":{\"inMasterData\":false}}}", "Content-Type", JSON);
        assertThat(choices.statusCode()).as(choices.body()).isEqualTo(201);
        var files = zip(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"), model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "top secret", EQ));
        // A user who cannot read this profile in the dataset still gets the names from the own files.
        token = ANNA;
        assertThat(branch(ANNA, "work").statusCode()).isEqualTo(201);
        var refused = load(files, "application/zip", "branch=work");
        assertProblem(refused, 400, "wrong_profile");
        assertThat(refused.body()).contains("folder/1.xml", "SSH");
        token = BOSS;
        var loaded = load(files, "application/zip", "omit=only-in-studies");
        assertThat(loaded.statusCode()).as(loaded.body()).isEqualTo(201);
        var log = "/" + dataset + "/cimxml/log";
        assertThat(json(as(BOSS, "GET", log, null)).get(0).get("detail").asString()).contains("folder/1.xml (SSH)");
        var visible = json(as(READER, "GET", log, null));
        assertThat(visible).hasSize(1);
        assertThat(visible.get(0).get("models").toString()).contains(EQ);
        assertThat(visible.toString()).doesNotContain("SSH", "folder");
    }

    /** A review merges a commit, and not a branch. Also then, the changes of the two sides come together. */
    // [utest->dsn~master-data-projects~3]
    @Test
    void theApprovalOfAProjectKeepsTheNewDataOfTheParent() throws Exception {
        token = BOSS;
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        json(as(ANNA, "POST", "/" + dataset + "/projects", "{\"title\":\"wind\",\"branch\":\"wind\",\"target\":\"2031-01-01\"}", "Content-Type", JSON));
        json(update(ANNA, "wind", insert(OPEN, id('8'))));
        var set = json(as(ANNA, "POST", "/" + dataset + "/change-sets", "{\"branch\":\"wind\",\"title\":\"Wind\",\"status\":\"IN_REVIEW\"}", "Content-Type", JSON));
        json(update(BOSS, "main", insert(OPEN, id('9'))));
        assertDenied(merge(ANNA, "wind", "main"));
        var commit = json(as(ANNA, "GET", "/" + dataset + "/version/branches/wind", null)).get("commit").asString();
        json(as(MANAGER, "POST", "/" + dataset + "/change-sets/" + set.get("id").asString(), "{\"status\":\"APPROVED\",\"commit\":\"" + commit + "\"}", "Content-Type", JSON));
        var data = as(READER, "GET", "/" + dataset + "/data?graph=" + encode(OPEN), null).body();
        assertThat(data).contains(id('8'), id('9'));
        assertThat(as(READER, "GET", "/" + dataset + "/projects", null).body()).contains("IN_OPERATION");
    }

    /** An export needs only the right to read, thus it must not decide about the data of the branch. */
    // [utest->dsn~master-data-sequence~3]
    @Test
    void anExportOfAReaderStopsNoDelivery() throws Exception {
        token = BOSS;
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        json(update(BOSS, "main", insert(OPEN, id('9')).replace("> <http", "> a <http://iec.ch/TC57/CIM100#Substation> ; <http")));
        for (var time : new String[] {"?scenarioTime=2099-01-01T00:00:00Z", ""}) {
            assertThat(as(READER, "GET", "/" + dataset + "/cimxml" + time, null).statusCode()).isEqualTo(200);
        }
        token = BOSS;
        var answer = load(zip(model(id('2'), "CoreEquipment", NORTH, T2, 2, "delivery")), "application/zip");
        assertThat(answer.statusCode()).as(answer.body()).isEqualTo(201);
        assertThat(answer.body()).doesNotContain("notNewest");
        assertThat(as(READER, "GET", "/" + dataset + "/data?graph=" + encode(OPEN), null).body()).contains("delivery");
    }
}
