package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Role;
import io.github.arnebdt.cimnemom.nmm.access.TestRights;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/** The right for the rule sets, and the quality gates of users who cannot read all data. */
class GatePermissionTest extends PermissionTestBase {

    private static final String PATCH = "text/rdf-patch";
    private static final String RULES = "cgmes:rule-sets";
    private static final String GATE = "{\"rules\":[{\"name\":\"g\",\"title\":\"%s\",\"gate\":true,\"shapes\":[\"names\"]}]}";
    private static final String CHANGE = "INSERT DATA { GRAPH <" + RULES + "> { <cgmes:rule-set:g> <https://arne-bdt.github.io/cimnemom/vocabulary#title> \"changed\" } }";

    private String path(String rest) {
        return "/" + dataset + rest;
    }

    private void putShapes(String user) throws Exception {
        assertThat(as(user, "PUT", path("/data?graph=") + encode("cgmes:shapes:names"), """
                @prefix sh: <http://www.w3.org/ns/shacl#> . @prefix cim: <http://iec.ch/TC57/CIM100#> .
                <urn:shape> a sh:NodeShape ; sh:targetSubjectsOf cim:IdentifiedObject.name ; sh:property <urn:name> .
                <urn:name> sh:path cim:IdentifiedObject.name ; sh:pattern "eq|south" ; sh:message "bad" ; sh:group "%s" .
                """.formatted(user.hashCode()), "Content-Type", TURTLE).statusCode()).isEqualTo(201);
    }

    private HttpResponse<String> setRules(String user, String branch, String title) throws Exception {
        return as(user, "PUT", path("/rule-sets?branch=" + branch), GATE.formatted(title), "Content-Type", JSON);
    }

    private String title(String branch) throws Exception {
        return json(as(ADMIN, "GET", path("/rule-sets?branch=" + branch), null)).get("rules").get(0).get("title").asString();
    }

    private String head(String branch) throws Exception {
        return json(as(BOSS, "GET", path("/version/branches/" + branch), null)).get("commit").asString();
    }

    // [utest->dsn~rules-right~1]
    // [utest->dsn~roles~2]
    @Test
    void configureIsNotSufficientForTheRules() throws Exception {
        loadSecret();
        grant(entries(entry("role:model-manager", "*", "*", ALL, true), entry("role:modeler", "*", "*", ALL, false)));
        putShapes(ADMIN);
        json(setRules(ADMIN, "main", "old"));
        var old = head("main");
        assertThat(branch(BOSS, "old").statusCode()).isEqualTo(201);
        assertThat(branch(BOSS, "plan").statusCode()).isEqualTo(201);
        json(setRules(ADMIN, "main", "new"));
        var changed = head("main");
        for (var name : List.of("work", "target", "rules", "parent")) {
            assertThat(branch(BOSS, name).statusCode()).isEqualTo(201);
        }
        json(setRules(ADMIN, "rules", "proposal"));
        json(update(BOSS, "target", insert(OPEN, "7")));

        // BOSS has all rights without RULES and GRANT.
        try (var ignored = TestRights.add(Role.MODEL_MANAGER, Right.CONFIGURE)) {
            assertThat(json(as(BOSS, "GET", "/session", null)).get("rights").toString()).contains("CONFIGURE", "APPROVE", "EDIT").doesNotContain("RULES");
            putShapes(BOSS);
            for (var branch : List.of("main", "work")) {
                assertDenied(setRules(BOSS, branch, "bad"));
                assertDenied(update(BOSS, branch, CHANGE));
                assertDenied(update(BOSS, branch, "DROP GRAPH <" + RULES + ">"));
                assertDenied(update(BOSS, branch, insert(OPEN, "8") + " ; " + CHANGE));
                var graph = path("/data?branch=" + branch + "&graph=" + encode(RULES));
                assertDenied(as(BOSS, "PUT", graph, "<urn:a> <urn:b> 1 .", "Content-Type", TURTLE));
                assertDenied(as(BOSS, "POST", graph, "<urn:a> <urn:b> 1 .", "Content-Type", TURTLE));
                assertDenied(as(BOSS, "DELETE", graph, null));
                assertDenied(as(BOSS, "POST", path("/version/commits?branch=" + branch), "TX .\nA <urn:a> <urn:b> <urn:c> <" + RULES + "> .\nTC .\n", "Content-Type", PATCH));
                assertDenied(as(BOSS, "POST", path("/version/revert"), "{\"branch\":\"" + branch + "\",\"commit\":\"" + changed + "\"}", "Content-Type", JSON));
            }
            // A merge that only moves the branch, and a merge with a new commit.
            assertDenied(merge(BOSS, "rules", "work"));
            assertDenied(merge(BOSS, "rules", "target"));
            assertDenied(merge(BOSS, "rules", "main"));
            // The approval of a change set.
            var set = json(as(BOSS, "POST", path("/change-sets"), "{\"branch\":\"rules\",\"title\":\"x\",\"status\":\"IN_REVIEW\"}", "Content-Type", JSON)).get("id").asString();
            assertDenied(as(BOSS, "POST", path("/change-sets/" + set), "{\"status\":\"APPROVED\",\"commit\":\"" + head("rules") + "\"}", "Content-Type", JSON));
            // An old commit as the start of a protected branch.
            for (var from : List.of(old, "old", "rules")) {
                assertDenied(as(BOSS, "POST", path("/version/branches"), "{\"name\":\"release\",\"from\":\"" + from + "\"}", "Content-Type", JSON));
            }
            assertThat(title("main")).isEqualTo("new");
            assertThat(title("work")).isEqualTo("new");
            assertThat(title("target")).isEqualTo("new");

            // A branch from an old commit is permitted. A merge does not bring its old rules back.
            assertThat(as(BOSS, "POST", path("/version/branches"), "{\"name\":\"study\",\"from\":\"" + old + "\"}", "Content-Type", JSON).statusCode()).isEqualTo(201);
            json(update(BOSS, "study", insert(OPEN, "9")));
            json(merge(BOSS, "study", "main"));
            assertThat(title("main")).isEqualTo("new");
            // Approved rules go into each other branch. A project gets them with an update.
            var plan = json(as(BOSS, "POST", path("/projects"), "{\"branch\":\"plan\",\"title\":\"x\",\"target\":\"2030-01-01\"}", "Content-Type", JSON)).get("id").asString();
            assertThat(as(BOSS, "POST", path("/projects/" + plan + "/update"), "{}", "Content-Type", JSON).statusCode()).isEqualTo(200);
            assertThat(title("plan")).isEqualTo("new");
            json(merge(BOSS, "main", "old"));
            assertThat(title("old")).isEqualTo("new");
            assertThat(as(BOSS, "POST", path("/version/branches"), "{\"name\":\"release\"}", "Content-Type", JSON).statusCode()).isEqualTo(201);
            // A scenario gets the rules without a change, and they need the right also there.
            var name = "s" + UUID.randomUUID();
            json(as(BOSS, "POST", path("/scenarios"), "{\"name\":\"" + name + "\",\"start\":\"" + T1 + "\",\"end\":\"" + T2 + "\"}", "Content-Type", JSON));
            var source = dataset;
            dataset = name;
            assertThat(title("main")).isEqualTo("new");
            assertDenied(setRules(BOSS, "main", "bad"));
            assertDenied(update(BOSS, "main", CHANGE));
            dataset = source;
        }
        for (var user : List.of(BOSS, ANNA, READER)) {
            assertDenied(setRules(user, "main", "bad"));
        }
        // The administrator needs no other role.
        json(update(ADMIN, "work", CHANGE.replace("INSERT DATA", "DELETE DATA").replace("changed", "new") + " ; " + CHANGE));
        assertThat(title("work")).isEqualTo("changed");
    }

    // [utest->dsn~rules-right~1]
    @Test
    void anAdministratorHasTheRightAfterTheUpdate() throws Exception {
        // The stored permissions of an old version contain no rights.
        assertThat(json(as(ADMIN, "GET", "/session", null)).get("rights").toString()).isEqualTo("[\"READ\",\"CONFIGURE\",\"RULES\",\"GRANT\"]");
        for (var user : List.of(BOSS, ANNA, READER)) {
            assertThat(json(as(user, "GET", "/session", null)).get("rights").toString()).doesNotContain("RULES");
        }
        putShapes(ADMIN);
        assertThat(events(() -> json(setRules(ADMIN, "main", "x")))).singleElement().asString().startsWith("configuration-change success admin " + path("/rule-sets"));
        assertThat(events(() -> assertDenied(setRules(BOSS, "main", "y")))).singleElement().asString().startsWith("access-denied failure boss");
        json(as(ADMIN, "PUT", path("/rule-sets"), "{\"rules\":[{\"name\":\"g\",\"severities\":[{\"shape\":\"urn:name\",\"severity\":\"INFO\",\"reason\":\"why\",\"author\":\"eve\"}]}]}", "Content-Type", JSON));
        assertThat(as(READER, "GET", path("/rule-sets"), null).body()).contains("\"author\":\"admin\"", "\"reason\":\"why\"");
    }

    private JsonNode validate(String mas) throws Exception {
        var id = json(as(BOSS, "POST", path("/validations?rules=g&mas=") + encode(mas), "")).get("id").asString();
        for (int i = 0; ; i++) {
            var report = json(as(BOSS, "GET", path("/validations/" + id), null));
            if (!report.get("status").asString().matches("QUEUED|RUNNING")) {
                return report;
            }
            assertThat(i).isLessThan(200);
            Thread.sleep(50);
        }
    }

    private JsonNode gate(String user, String parameters) throws Exception {
        return json(as(user, "GET", path("/gates?" + parameters), null)).get("gates").get(0);
    }

    // [utest->dsn~quality-gates~1]
    @Test
    void aGateDoesNotTellAboutHiddenData() throws Exception {
        var south = LOGIN.token("sam", List.of("modeler"), "/south");
        grant(GRANTS.replace("role:modeler", "user:anna"));
        loadSecret();
        load(model(id('d'), "CoreEquipment", SOUTH, T1, 1, "south"));
        putShapes(ADMIN);
        json(setRules(ADMIN, "main", "x"));
        var before = new String[] {gate(ANNA, "").toString(), gate(ANNA, "times=all").toString(), gate(ANNA, "mas=" + encode(NORTH)).toString()};
        // The name in SSH is bad.
        var report = validate(NORTH);
        assertThat(report.get("status").asString()).isEqualTo("VIOLATIONS");
        assertThat(validate(SOUTH).get("status").asString()).isEqualTo("CONFORMS");
        assertThat(gate(BOSS, "").toString()).contains("\"NOT_PASSED\"", "\"PASSED\"", report.get("id").asString());
        // The status is the same before and after the validation.
        assertThat(gate(ANNA, "mas=" + encode(NORTH)).toString()).isEqualTo(before[2]);
        for (var parameters : List.of("", "times=all")) {
            var gate = gate(ANNA, parameters);
            assertThat(gate.toString()).doesNotContain(report.get("id").asString(), "SSH", "NOT_PASSED");
            assertThat(gate.get("scopes").get(0)).isEqualTo(tools.jackson.databind.json.JsonMapper.shared().readTree(before[parameters.isEmpty() ? 0 : 1]).get("scopes").get(0));
            assertThat(gate.get("scopes").get(0).get("status").asString()).isEqualTo("LIMITED");
            assertThat(gate.get("scopes").get(0).get("violations").isNull()).isTrue();
            assertThat(gate.get("scopes").get(1).get("status").asString()).isEqualTo("PASSED");
            assertThat(gate.get("status").asString()).isEqualTo("LIMITED");
        }
        // The user sees only one authority, and the answer tells that there is more.
        var own = json(as(south, "GET", path("/gates"), null));
        assertThat(own.get("isLimited").asBoolean()).isTrue();
        assertThat(own.toString()).doesNotContain("north");
        assertThat(own.get("gates").get(0).get("scopes").get(0).get("status").asString()).isEqualTo("PASSED");
        assertThat(own.get("gates").get(0).get("status").asString()).isEqualTo("LIMITED");
        // This one context is complete.
        assertThat(gate(south, "mas=" + encode(SOUTH)).get("status").asString()).isEqualTo("PASSED");
        assertProblem(as(south, "GET", path("/gates?mas=" + encode(NORTH)), null), 404, "not_found");
        // A user without any data gets no status.
        grant(entries(entry("role:model-manager", "*", "*", ALL, true), entry("role:model-user", "*", "TP", "[\"READ\"]", false)));
        assertThat(gate(READER, "").get("status").asString()).isEqualTo("LIMITED");
        assertThat(gate(READER, "").get("scopes")).isEmpty();
    }

    // [utest->dsn~quality-gates~1]
    @Test
    void anOldReportWithHiddenDataIsNotVisible() throws Exception {
        loadSecret();
        putShapes(ADMIN);
        json(setRules(ADMIN, "main", "x"));
        validate(NORTH);
        json(update(BOSS, "main", "DROP GRAPH <" + SECRET + "> ; DROP GRAPH <" + SECRET.replace("model:", "model-info:") + ">"));
        assertThat(gate(BOSS, "").get("status").asString()).isEqualTo("OUT_OF_DATE");
        assertThat(gate(ANNA, "").get("status").asString()).isEqualTo("NOT_EXAMINED");
        assertThat(gate(ANNA, "").get("scopes").get(0).get("report").isNull()).isTrue();
        validate(NORTH);
        assertThat(gate(ANNA, "").get("status").asString()).isEqualTo("PASSED");
    }
}
