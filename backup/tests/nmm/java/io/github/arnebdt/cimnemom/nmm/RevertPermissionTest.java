package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Tests who can cancel a commit, and what the answers tell. */
class RevertPermissionTest extends PermissionTestBase {

    private static final String SAM = LOGIN.token("sam", List.of("modeler"), "/south");
    private static final String SOUTH_EQ = OPEN.replace("north", "south");

    private HttpResponse<String> revert(String user, String branch, String commit, boolean isTrial, String... headers) throws Exception {
        var all = new java.util.ArrayList<>(List.of("Content-Type", JSON));
        all.addAll(List.of(headers));
        return as(user, "POST", "/" + dataset + "/version/revert" + (isTrial ? "?trial=true" : ""), "{\"branch\":\"" + branch + "\",\"commit\":\"" + commit + "\"}", all.toArray(String[]::new));
    }

    // [utest->dsn~managed-revert~1]
    @Test
    void aCommitWithHiddenDataHasNoRevert() throws Exception {
        loadSecret();
        assertThat(branch(BOSS, "work").statusCode()).isEqualTo(201);
        // One commit changes visible and hidden data.
        var both = json(update(BOSS, "work", insert(OPEN, "1") + " ; " + insert(SECRET, "2"))).get("id").asString();
        for (var trial : List.of(true, false)) {
            var denied = revert(ANNA, "work", both, trial);
            assertDenied(denied);
            assertThat(denied.body()).doesNotContain("SSH", "north");
        }
        // The rule is the same if a later commit cancelled the hidden part.
        json(update(BOSS, "work", insert(SECRET, "2").replace("INSERT", "DELETE")));
        assertDenied(revert(ANNA, "work", both, true));
        assertThat(revert(BOSS, "work", both, true).body()).contains("urn:uuid:1").doesNotContain("urn:uuid:2");
    }

    // [utest->dsn~managed-revert~1]
    @Test
    void aCommitWithDataThatTheUserOnlyReadsHasNoRevert() throws Exception {
        grant(GRANTS.replace("{\"grants\":[", "{\"grants\":[{\"subject\":\"user:anna\",\"mas\":\"*\",\"profile\":\"SSH\",\"operations\":[\"READ\"]},"));
        loadSecret();
        assertThat(branch(BOSS, "work").statusCode()).isEqualTo(201);
        var both = json(update(BOSS, "work", insert(OPEN, "1") + " ; " + insert(SECRET, "2"))).get("id").asString();
        var choice = "{\"branch\":\"work\",\"commit\":\"" + both + "\",\"choices\":[{\"graph\":\"" + SECRET + "\",\"keep\":\"NOW\"}]}";
        for (var trial : List.of("", "?trial=true")) {
            // A choice does not make a partial revert possible.
            assertDenied(as(ANNA, "POST", "/" + dataset + "/version/revert" + trial, choice, "Content-Type", JSON));
        }
        json(update(BOSS, "work", insert(SECRET, "2").replace("INSERT", "DELETE")));
        assertDenied(revert(ANNA, "work", both, true));
        assertDenied(revert(ANNA, "work", both, false));
        assertThat(revert(BOSS, "work", both, true).body()).contains("urn:uuid:1");
    }

    // [utest->dsn~commit-summary~1]
    @Test
    void aSummaryContainsOnlyVisibleData() throws Exception {
        loadSecret();
        assertThat(branch(BOSS, "work").statusCode()).isEqualTo(201);
        var both = json(update(BOSS, "work", insert(OPEN, "1") + " ; " + insert(SECRET, "2")));
        assertThat(both.get("objects").toString()).contains(OPEN, SECRET);
        var id = both.get("id").asString();
        json(revert(BOSS, "work", id, false));
        for (var path : List.of("history?branch=work", "commits/" + id, "commits?branch=work&since=main")) {
            assertThat(as(BOSS, "GET", "/" + dataset + "/version/" + path, null).body()).as(path).contains("\"objects\"", SECRET);
            assertThat(as(ANNA, "GET", "/" + dataset + "/version/" + path, null).body()).as(path).contains("\"objects\"", OPEN).doesNotContain("SSH:example");
        }
    }

    // [utest->dsn~managed-revert~1]
    @Test
    void aModelerSeesThePreviewForAProtectedBranch() throws Exception {
        loadSecret();
        var commit = json(update(MANAGER, "main", insert(OPEN, "1"))).get("id").asString();
        var preview = revert(ANNA, "main", commit, true);
        assertThat(preview.statusCode()).as(preview.body()).isEqualTo(200);
        assertThat(preview.body()).contains("D <urn:uuid:1>");
        assertDenied(revert(ANNA, "main", commit, false));
        assertDenied(revert(READER, "main", commit, true));
        // The user puts the revert into a branch for a review.
        assertThat(as(ANNA, "POST", "/" + dataset + "/version/branches", "{\"name\":\"undo\",\"from\":\"" + id(preview) + "\"}", "Content-Type", JSON).statusCode()).isEqualTo(201);
        assertThat(json(revert(ANNA, "undo", commit, false, "If-Match", "\"" + id(preview) + "\"")).get("author").asString()).isEqualTo("anna");
        json(merge(MANAGER, "undo", "main"));
        assertThat(as(ANNA, "GET", "/" + dataset + "/version/reverts?since=" + commit, null).body()).contains("\"commit\":\"" + commit + "\"");
        // This user can approve the own changes.
        json(revert(MANAGER, "main", json(as(ANNA, "GET", "/" + dataset + "/version/branches/undo", null)).get("commit").asString(), false));
    }

    // [utest->dsn~managed-revert~1]
    @Test
    void aRevertNeedsThePermissionForEachObject() throws Exception {
        grant(GRANTS.replace("role:modeler", "user:anna"));
        loadSecret();
        load(model(id('d'), "CoreEquipment", SOUTH, T1, 1, "south"));
        assertThat(branch(SAM, "sam").statusCode()).isEqualTo(201);
        // This user can make and change objects, but cannot delete them.
        var made = json(update(SAM, "sam", insert(SOUTH_EQ, "1"))).get("id").asString();
        var name = "PREFIX cim: <http://iec.ch/TC57/CIM100#> DELETE DATA { GRAPH <" + SOUTH_EQ + "> { <urn:uuid:1> cim:IdentifiedObject.name 'new' } } ; "
                + "INSERT DATA { GRAPH <" + SOUTH_EQ + "> { <urn:uuid:1> cim:IdentifiedObject.name 'other' } }";
        var changed = json(update(SAM, "sam", name)).get("id").asString();
        assertThat(revert(SAM, "sam", changed, true).body()).contains("\"other\"");
        json(revert(SAM, "sam", changed, false));
        for (var trial : List.of(true, false)) {
            assertDenied(revert(SAM, "sam", made, trial));
        }
        // The header of a model needs the permission for all operations.
        var information = SOUTH_EQ.replace("model:", "model-info:");
        var header = json(update(BOSS, "sam", "INSERT DATA { GRAPH <" + information + "> { <" + SOUTH_EQ
                + "> <http://iec.ch/TC57/61970-552/ModelDescription/1#Model.description> 'x' } }")).get("id").asString();
        for (var trial : List.of(true, false)) {
            assertDenied(revert(SAM, "sam", header, trial));
        }
        assertThat(revert(ANNA, "sam", header, true).body()).contains("Model.description");
        json(revert(ANNA, "sam", header, false));
    }

    // [utest->dsn~delete-steps~1]
    @Test
    void theDeletionOfAStepNeedsARightAndIsInTheLog() throws Exception {
        loadSecret();
        var name = json(as(ANNA, "POST", "/" + dataset + "/version/branches", "{\"temporary\":true}", "Content-Type", JSON)).get("name").asString();
        var step = json(update(ANNA, name, insert(OPEN, "1"))).get("id").asString();
        var path = "/" + dataset + "/version/branches/" + name + "/commits/" + step;
        assertDenied(as(READER, "DELETE", path, null, "If-Match", "\"" + step + "\""));
        assertThat(events(() -> json(as(ANNA, "DELETE", path, null, "If-Match", "\"" + step + "\"")))).containsExactly("deletion success anna " + path + " 200");
    }
}
