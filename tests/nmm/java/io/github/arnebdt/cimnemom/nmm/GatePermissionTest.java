package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Role;
import io.github.arnebdt.cimnemom.nmm.access.TestRights;
import java.net.CookieManager;
import java.net.http.HttpClient;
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

    // [utest->dsn~rules-right~2]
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
        try (var _ = TestRights.add(Role.MODEL_MANAGER, Right.CONFIGURE)) {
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
            // A study gets the rules without a change, and they need the right also there.
            var name = "s" + UUID.randomUUID();
            json(as(BOSS, "POST", path("/studies"), "{\"name\":\"" + name + "\",\"start\":\"" + T1 + "\",\"end\":\"" + T2 + "\"}", "Content-Type", JSON));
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

    // [utest->dsn~rules-right~2]
    @Test
    void anAdministratorHasTheRight() throws Exception {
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

    // [utest->dsn~rules-right~2]
    @Test
    void anAdministratorGivesTheRightToARole() throws Exception {
        loadSecret();
        putShapes(ADMIN);
        json(setRules(ADMIN, "main", "old"));
        assertThat(branch(BOSS, "work").statusCode()).isEqualTo(201);
        assertDenied(setRules(ANNA, "main", "early"));
        // The session of a browser starts before the change.
        var browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        LOGIN.user = "anna";
        LOGIN.roles = List.of("modeler");
        LOGIN.isClosed = false;
        login(browser);
        assertThat(get(browser, "/session").body()).contains("\"EDIT\"").doesNotContain("\"RULES\"");

        // Only the right GRANT permits this, also after the change.
        var given = withRulesRoles(GRANTS, "modeler");
        assertThat(events(() -> grant(given))).filteredOn(event -> event.startsWith("permission-change")).singleElement().asString().startsWith("permission-change success admin /permissions 200");
        for (var user : List.of(ANNA, BOSS, READER)) {
            assertDenied(as(user, "GET", "/permissions", null));
            assertDenied(as(user, "PUT", "/permissions", given, "Content-Type", JSON, "If-Match", "\"1\""));
        }

        // The old token has the new right, and no other one.
        assertThat(rights(ANNA)).isEqualTo("[\"READ\",\"EDIT\",\"RULES\"]");
        assertThat(rights(BOSS)).isEqualTo("[\"READ\",\"EDIT\",\"APPROVE\"]");
        assertThat(rights(READER)).isEqualTo("[\"READ\"]");
        json(setRules(ANNA, "main", "by anna"));
        assertThat(title("main")).isEqualTo("by anna");
        json(update(ANNA, "main", CHANGE.replace("INSERT DATA", "DELETE DATA").replace("changed", "by anna") + " ; " + CHANGE));
        assertThat(title("main")).isEqualTo("changed");
        assertThat(get(browser, "/session").body()).contains("\"RULES\"");
        assertDenied(setRules(BOSS, "main", "bad"));
        assertDenied(setRules(READER, "main", "bad"));

        // The branch main stays protected for all other data and for a merge.
        assertDenied(update(ANNA, "main", insert(OPEN, "7")));
        assertDenied(update(ANNA, "main", insert(OPEN, "7") + " ; " + CHANGE.replace("changed", "again")));
        assertThat(branch(ANNA, "next").statusCode()).isEqualTo(201);
        json(setRules(ANNA, "next", "merged"));
        assertDenied(merge(ANNA, "next", "main"));
        assertDenied(merge(BOSS, "next", "main"));
        assertDenied(as(ANNA, "POST", path("/version/branches"), "{\"name\":\"release\"}", "Content-Type", JSON));
        // A merge that the client calculated, and the revert of other data, also need the right APPROVE.
        assertDenied(as(ANNA, "POST", path("/version/commits?branch=main&merged=" + head("next")), "TX .\nA <urn:a> <urn:b> <urn:c> <" + RULES + "> .\nTC .\n", "Content-Type", PATCH, "If-Match", "\"" + head("main") + "\""));
        json(update(BOSS, "main", insert(OPEN, "7")));
        assertDenied(as(ANNA, "POST", path("/version/revert"), "{\"branch\":\"main\",\"commit\":\"" + head("main") + "\"}", "Content-Type", JSON));
        // Settings of a dataset need the right CONFIGURE.
        for (var graph : List.of("cgmes:shapes:names", "cgmes:schema:x", "cgmes:profile:x")) {
            assertDenied(as(ANNA, "PUT", path("/data?branch=work&graph=") + encode(graph), "<urn:a> <urn:b> 1 .", "Content-Type", TURTLE));
        }
        // The same decisions, and a different time zone
        var choices = path("/data?branch=work&graph=") + encode("cgmes:profile-choices");
        assertDenied(as(ANNA, "PUT", choices, as(BOSS, "GET", choices, null, "Accept", TURTLE).body() + "\n<cgmes:profile-choices> <https://arne-bdt.github.io/cimnemom/vocabulary#timeZone> \"Europe/Brussels\" .", "Content-Type", TURTLE));
        assertDenied(as(ANNA, "PUT", "/notice", "{\"text\":\"x\"}", "Content-Type", JSON));
        assertDenied(as(ANNA, "PUT", "/datasets/" + dataset + "/content", "\"OFFICIAL\"", "Content-Type", JSON));
        assertThat(as(ANNA, "GET", path("/data"), null).body()).contains(OPEN).doesNotContain(SECRET, "top secret");

        // A manager with the two rights can merge the rules.
        grant(withRulesRoles(GRANTS, "modeler", "model-manager"));
        json(merge(BOSS, "next", "main"));
        assertThat(title("main")).isEqualTo("merged");

        // Without the right, the next request fails. The administrator always keeps it.
        grant(withRulesRoles(GRANTS));
        assertDenied(setRules(ANNA, "main", "late"));
        assertDenied(update(ANNA, "main", CHANGE));
        assertThat(rights(ANNA)).doesNotContain("RULES");
        assertThat(get(browser, "/session").body()).doesNotContain("\"RULES\"");
        json(setRules(ADMIN, "main", "end"));
    }

    private String rights(String user) throws Exception {
        return json(as(user, "GET", "/session", null)).get("rights").toString();
    }

    // [utest->dsn~rules-right~2]
    @Test
    void theRolesWithTheRightHaveVersions() throws Exception {
        grant(withRulesRoles(GRANTS, "modeler", "model-administrator", "model-user", "modeler"));
        var version = json(as(ADMIN, "GET", "/permissions", null));
        // The administrator needs no entry, and nobody can take the right away.
        assertThat(version.get("grants").get("rulesRoles").toString()).isEqualTo("[\"model-user\",\"modeler\"]");
        assertThat(rights(READER)).isEqualTo("[\"READ\",\"RULES\"]");
        assertProblem(as(ADMIN, "PUT", "/permissions", withRulesRoles(GRANTS, "king"), "Content-Type", JSON, "If-Match", "\"" + version.get("number").asString() + "\""), 400, "invalid");
        for (var bad : List.of("[\"MODELER\"]", "[\"role:modeler\"]", "[\"\"]", "[null]", "{}")) {
            assertThat(as(ADMIN, "PUT", "/permissions", withRulesRoles(GRANTS).replace("\"rulesRoles\":[]", "\"rulesRoles\":" + bad), "Content-Type", JSON, "If-Match", "\"" + version.get("number").asString() + "\"").statusCode()).as(bad).isEqualTo(400);
        }
        assertThat(json(as(ADMIN, "GET", "/permissions", null))).isEqualTo(version);
        // A client that does not know the member takes the right away. The history shows this.
        grant(GRANTS);
        assertThat(rights(READER)).isEqualTo("[\"READ\"]");
        assertThat(rights(ADMIN)).contains("RULES");
        var history = json(as(ADMIN, "GET", "/permissions/history?limit=2", null));
        assertThat(history.get(0).get("grants").get("rulesRoles")).isEmpty();
        assertThat(history.get(1).get("grants").get("rulesRoles")).hasSize(2);
        assertThat(history.get(1).get("author").asString()).isEqualTo("admin");
        // The right makes no hidden dataset visible.
        grant(withRulesRoles(entries(entry("role:model-manager", "*", "*", ALL, true)), "model-user"));
        assertProblem(as(READER, "GET", path("/rule-sets"), null), 404, "not_found");
        assertProblem(setRules(READER, "main", "bad"), 404, "not_found");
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

    // [utest->dsn~quality-gates~3]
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

    // [utest->dsn~quality-gates~3]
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
