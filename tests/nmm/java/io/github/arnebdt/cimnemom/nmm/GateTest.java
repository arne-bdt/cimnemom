package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Report;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Status;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog;
import io.github.arnebdt.cimnemom.nmm.validation.Validations;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/** Quality gates and the own severities of rules. */
class GateTest extends ValidationTestBase {

    private static final String EX = "http://example.org/";
    /** One rule with each published severity. The rule with the severity Info has no IRI. */
    private static final String MIXED = """
            @prefix sh: <http://www.w3.org/ns/shacl#> . @prefix cim: <http://iec.ch/TC57/CIM100#> . @prefix : <http://example.org/> .
            :Switch a sh:NodeShape ; sh:targetClass cim:Switch ; sh:property :Name , :Short ,
                [ sh:path cim:IdentifiedObject.name ; sh:pattern "^never" ; sh:severity sh:Info ; sh:message "This rule has no IRI." ] .
            :Name a sh:PropertyShape ; sh:path cim:IdentifiedObject.name ; sh:pattern "^good" ; sh:message "The name is bad." .
            :Short a sh:PropertyShape ; sh:path cim:IdentifiedObject.name ; sh:maxLength 2 ; sh:severity sh:Warning ; sh:message "The name is long." .
            """;
    /** A property shape without a path */
    private static final String WRONG = "@prefix sh: <http://www.w3.org/ns/shacl#> . @prefix cim: <http://iec.ch/TC57/CIM100#> . <urn:s> a sh:NodeShape ; sh:targetClass cim:Breaker ; sh:property [ sh:minCount 1 ; sh:name \"x\" ] .";
    private static final String NS = "https://arne-bdt.github.io/cimnemom/vocabulary#";
    /** An own severity without its shape and its value */
    private static final String INCOMPLETE = "<urn:e> <" + NS + "ruleSet> <cgmes:rule-set:g> .";
    private static final String BACKGROUND_OFF = "{\"name\":\"none\"}";

    @Autowired
    private ValidationLog log;
    @Autowired
    private Validations validations;

    private static String own(String shape, String severity) {
        return "{\"shape\":\"" + EX + shape + "\",\"severity\":\"" + severity + "\",\"reason\":\"for a test\"}";
    }

    /** A gate for the set of shapes with the name "mixed". */
    private static String gate(String more, String... severities) {
        return "{\"name\":\"g\",\"title\":\"Gate\",\"gate\":true,\"shapes\":[\"mixed\"]," + more + "\"severities\":[" + String.join(",", severities) + "]}";
    }

    private JsonNode get(String path) throws Exception {
        return json(send("GET", "/" + dataset + path, null));
    }

    private JsonNode gates(String parameters) throws Exception {
        return get("/gates?" + parameters);
    }

    private JsonNode gate() throws Exception {
        return gates("").get("gates").get(0);
    }

    /** The status and the cause of the only scope. */
    private String status() throws Exception {
        var gate = gate();
        assertThat(gate.get("scopes")).hasSize(1);
        var scope = gate.get("scopes").get(0);
        assertThat(gate.get("status")).isEqualTo(scope.get("status"));
        return scope.get("status").asString() + (scope.get("cause").isNull() ? "" : " " + scope.get("cause").asString());
    }

    private JsonNode validate(String rules, String parameters) throws Exception {
        var id = json(send("POST", "/" + dataset + "/validations?rules=" + rules + mas(NORTH) + parameters, "")).get("id").asString();
        for (int i = 0; ; i++) {
            var report = get("/validations/" + id);
            if (!report.get("status").asString().matches("QUEUED|RUNNING")) {
                return report;
            }
            assertThat(i).isLessThan(200);
            Thread.sleep(50);
        }
    }

    private HttpResponse<String> setRulesAs(String author, String rule) throws Exception {
        return send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[" + rule + "]}", "Content-Type", "application/json", "SPARQL-VC-Author", author);
    }

    private JsonNode entry(int index) throws Exception {
        return get("/rule-sets").get("rules").get(0).get("severities").get(index);
    }

    // [utest->dsn~own-severities~1]
    // [utest->dsn~quality-gates~3]
    // [utest->dsn~gate-interface~2]
    // [utest->dsn~validation-interface~2]
    // [utest->dsn~validation-reports~3]
    @Test
    void aGateFollowsTheOwnSeverities() throws Exception {
        putShapes("mixed", MIXED);
        requireRules(gate(""));
        load(eq("bad1"));
        assertThat(status()).isEqualTo("NOT_EXAMINED");
        var report = validate("g", "");
        assertThat(report.get("rules")).hasSize(3);
        assertThat(report.get("scenarioTime").asString()).isEqualTo(T1);
        assertThat(report.get("rulesCommit").asString()).isEqualTo(head());
        assertThat(status()).isEqualTo("NOT_PASSED RESULTS");
        var scope = gate().get("scopes").get(0);
        assertThat(scope.get("report")).isEqualTo(report.get("id"));
        assertThat(List.of(scope.get("violations").asInt(), scope.get("warnings").asInt(), scope.get("infos").asInt(), scope.get("changed").asInt())).containsExactly(1, 1, 1, 0);
        assertThat(scope.get("off").asInt()).isZero();
        assertThat(List.of(scope.get("sets").asInt(), scope.get("skipped").asInt())).containsExactly(1, 0);

        // A lower severity passes the gate immediately, without a new validation.
        requireRules(gate("", own("Name", "WARNING")));
        assertThat(status()).isEqualTo("PASSED");
        scope = gate().get("scopes").get(0);
        assertThat(scope.get("report")).isEqualTo(report.get("id"));
        assertThat(List.of(scope.get("violations").asInt(), scope.get("warnings").asInt(), scope.get("infos").asInt(), scope.get("changed").asInt())).containsExactly(0, 2, 1, 1);
        // A higher severity stops it.
        requireRules(gate("", own("Name", "INFO"), own("Short", "VIOLATION")));
        assertThat(status()).isEqualTo("NOT_PASSED RESULTS");
        // The severity of a node shape has no effect on its property shapes.
        requireRules(gate("", own("Switch", "INFO")));
        assertThat(status()).isEqualTo("NOT_PASSED RESULTS");
        // Nobody can change the severity of the rule without an IRI.
        requireRules(gate("\"severity\":\"INFO\",", own("Name", "OFF"), own("Short", "OFF")));
        assertThat(status()).isEqualTo("OUT_OF_DATE");
        assertThat(validate("g", "").get("rules").toString())
                .isEqualTo("[{\"shapes\":\"mixed\",\"shape\":null,\"published\":\"INFO\",\"severity\":\"INFO\",\"results\":1}]");
        assertThat(status()).isEqualTo("NOT_PASSED RESULTS");
        // Only the commit before contains the old rules.
        assertThat(gates("commit=" + report.get("rulesCommit").asString()).get("gates")).hasSize(1);
    }

    // [utest->dsn~own-severities~1]
    // [utest->dsn~quality-gates~3]
    @Test
    void aRuleWithOffNeedsANewValidation() throws Exception {
        putShapes("mixed", MIXED);
        requireRules(gate(""));
        load(eq("bad1"));
        var first = validate("g", "").get("id").asString();
        requireRules(gate("", own("Name", "OFF")));
        var scope = gate().get("scopes").get(0);
        assertThat(scope.get("status").asString()).isEqualTo("OUT_OF_DATE");
        assertThat(scope.get("report").asString()).isEqualTo(first);
        var judged = get("/validations/" + first + "?rules=g");
        assertThat(judged.get("needsValidation").asBoolean()).isTrue();
        assertThat(judged.get("status").asString()).isEqualTo("CONFORMS");
        assertThat(get("/validations/" + first).has("needsValidation")).isFalse();
        var second = validate("g", "");
        assertThat(status()).isEqualTo("PASSED");
        assertThat(send("GET", "/" + dataset + "/validations/" + second.get("id").asString() + "/report", null).body()).doesNotContain("The name is bad.").contains("The name is long.");
        // A stopped node shape also stops its property shapes, also the one without an IRI.
        requireRules(gate("", own("Switch", "OFF")));
        assertThat(validate("g", "").get("rules")).isEmpty();
    }

    // [utest->dsn~validation-interface~2]
    // [utest->dsn~validation-reports~3]
    @Test
    void aReportShowsThePublishedAndTheOwnSeverity() throws Exception {
        putShapes("mixed", MIXED);
        requireRules(gate("", own("Name", "WARNING")));
        var before = head();
        load(eq("bad1"));
        var report = validate("g", "");
        assertThat(report.get("rules").toString()).contains("{\"shapes\":\"mixed\",\"shape\":\"" + EX + "Name\",\"published\":\"VIOLATION\",\"severity\":\"WARNING\",\"results\":1}");
        assertThat(report.get("status").asString()).isEqualTo("CONFORMS");
        assertThat(report.get("changed").asInt()).isEqualTo(1);
        var path = "/" + dataset + "/validations/" + report.get("id").asString();
        var own = "<" + EX + "Name> <https://arne-bdt.github.io/cimnemom/vocabulary#ownSeverity> <http://www.w3.org/ns/shacl#Warning> .";
        assertThat(send("GET", path + "/report", null).body()).contains("shacl#Violation", own).doesNotContain(EX + "Short> <https");
        // The same results with a different version of the rule set.
        requireRules(gate("", own("Name", "INFO")));
        assertThat(get("/validations/" + report.get("id").asString() + "?rules=g").get("infos").asInt()).isEqualTo(2);
        assertThat(get("/validations/" + report.get("id").asString() + "?rules=g&commit=" + before).get("infos").asInt()).isEqualTo(1);
        assertThat(get("/validations/" + report.get("id").asString() + "?rules=g").get("needsValidation").asBoolean()).isFalse();
        assertThat(send("GET", path + "/report?rules=g", null).body()).contains(own.replace("Warning", "Info"));
        requireRules(gate("", own("Name", "OFF")));
        assertThat(send("GET", path + "/report?rules=g", null).body()).contains(own.replace("http://www.w3.org/ns/shacl#Warning", "https://arne-bdt.github.io/cimnemom/vocabulary#Off"));
        assertThat(get("/validations/" + report.get("id").asString())).isEqualTo(report);
        assertProblem(send("GET", path + "?rules=none", null), 404, "not_found");
        assertThat(get("/validations").get(0).has("rules")).isFalse();
        assertThat(get("/validations").get(0).get("warnings").asInt()).isEqualTo(2);
    }

    // [utest->dsn~validation-reports~3]
    @Test
    void readsAReportFromAnOlderVersion() throws Exception {
        putShapes("mixed", MIXED);
        requireRules(gate(""));
        load(eq("bad1"));
        var id = UUID.fromString(validate("g", "").get("id").asString());
        var old = log.get(dataset, id).orElseThrow();
        log.put(dataset, new Report(id, old.commit(), old.branch(), old.ruleSet(), old.trigger(), old.status(), old.mas(), old.scenarioTime(), old.author(), old.created(), old.finished(),
                old.violations(), old.warnings(), old.infos(), old.message(), old.data(), old.steps(), null, null, null, null, null), null, log.results(dataset, id).orElseThrow());
        var report = get("/validations/" + id);
        assertThat(report.get("rules")).hasSize(3);
        assertThat(report.get("changed").asInt()).isZero();
        var judged = get("/validations/" + id + "?rules=g");
        assertThat(judged.get("violations").asInt()).isEqualTo(1);
        // The service does not know which rules applied.
        assertThat(judged.get("needsValidation").asBoolean()).isTrue();
        assertThat(send("GET", "/" + dataset + "/validations/" + id + "/report", null).body()).contains("The name is bad.");
        assertThat(status()).isEqualTo("OUT_OF_DATE");
    }

    // [utest->dsn~quality-gates~3]
    @Test
    void onlyAChangeOfTheInputMakesAGateOutOfDate() throws Exception {
        putShapes("mixed", MIXED);
        requireRules(gate(""));
        load(eq("good"));
        var id = validate("g", "").get("id").asString();
        assertThat(status()).isEqualTo("PASSED");
        // Data without an effect, and a branch at a different commit.
        assertThat(put(":a :b 1 .").statusCode()).isEqualTo(201);
        assertThat(status()).isEqualTo("PASSED");
        var edit = edit();
        assertThat(gates("branch=" + edit).get("gates").get(0).get("status").asString()).isEqualTo("PASSED");
        assertThat(rename(edit, "bad").statusCode()).isEqualTo(201);
        assertThat(gates("branch=" + edit).get("gates").get(0).get("status").asString()).isEqualTo("NOT_EXAMINED");
        var last = head();
        assertThat(rename("main", "good2").statusCode()).isEqualTo(201);
        assertThat(gate().get("scopes").get(0).get("report").asString()).isEqualTo(id);
        assertThat(status()).isEqualTo("OUT_OF_DATE");
        // The old commit still has its report, and it has no newer version.
        assertThat(gates("commit=" + last).get("gates").get(0).get("status").asString()).isEqualTo("PASSED");
        assertThat(gates("commit=" + head()).get("gates").get(0).get("status").asString()).isEqualTo("NOT_EXAMINED");
        validate("g", "");
        assertThat(status()).isEqualTo("PASSED");
        // New shapes can give different results.
        putShapes("mixed", MIXED + " :Other a sh:NodeShape .");
        assertThat(status()).isEqualTo("OUT_OF_DATE");
    }

    // [utest->dsn~quality-gates~3]
    @Test
    void showsAValidationThatDidNotEnd() throws Exception {
        putShapes("mixed", MIXED);
        requireRules(gate(""));
        load(eq("good"));
        validate("g", "");
        var next = stopWorkers(validations);
        try {
            var started = send("POST", "/" + dataset + "/validations?rules=g" + mas(NORTH), "");
            assertThat(started.statusCode()).as(started.body()).isEqualTo(202);
            var waiting = log.list(dataset, UUID.fromString(head()), 1).getFirst();
            assertThat(waiting.status()).isEqualTo(Status.QUEUED);
            var id = waiting.id().toString();
            assertThat(status()).isEqualTo("RUNNING");
            assertThat(gate().get("scopes").get(0).get("report").asString()).isEqualTo(id);
            // It does not use the rules of the new version.
            requireRules(gate("", own("Name", "OFF")));
            assertThat(status()).isEqualTo("OUT_OF_DATE");
            log.put(dataset, waiting.with(Status.REPLACED, null, Instant.now()), null, null);
            assertThat(gate().get("scopes").get(0).get("report").asString()).isNotEqualTo(id);
        } finally {
            next.countDown();
        }
    }

    // [utest->dsn~quality-gates~3]
    @Test
    void aSetWithAnErrorDoesNotPass() throws Exception {
        putShapes("mixed", MIXED);
        putShapes("wrong", WRONG);
        requireRules("{\"name\":\"g\",\"gate\":true,\"shapes\":[\"mixed\",\"wrong\"]}");
        load(eq("good"));
        var report = validate("g", "");
        assertThat(report.get("status").asString()).as(report.toString()).isEqualTo("INCOMPLETE");
        assertThat(status()).isEqualTo("NOT_PASSED ERROR");
        assertThat(gate().get("scopes").get(0).get("message").asString()).isEqualTo("The set of shapes wrong gave no report: " + report.get("steps").valueStream().filter(step -> step.get("isError").asBoolean()).findFirst().orElseThrow().get("message").asString());
        assertThat(gate().get("scopes").get(0).get("sets").asInt()).isEqualTo(1);
        // The error is more important than the results.
        assertThat(rename("main", "bad").statusCode()).isEqualTo(201);
        assertThat(validate("g", "").get("status").asString()).isEqualTo("VIOLATIONS");
        assertThat(status()).isEqualTo("NOT_PASSED ERROR");
    }

    // [utest->dsn~quality-gates~3]
    @Test
    void aGateNeedsItsDataAndItsShapes() throws Exception {
        putSshShapes();
        requireRules("{\"name\":\"g\",\"gate\":true,\"shapes\":[\"SSH456\"]}");
        load(eq("good"));
        var report = validate("g", "");
        assertThat(report.get("steps").get(0).get("reason").asString()).isEqualTo("NO_DATA");
        assertThat(status()).isEqualTo("NOT_EXAMINED NO_SHAPES");
        requireRules("{\"name\":\"g\",\"gate\":true,\"shapes\":[\"SSH456\"],\"needs\":[\"SSH\",\"EQ\",\"SV\"]}");
        assertThat(status()).isEqualTo("NOT_PASSED NO_DATA");
        assertThat(gate().get("scopes").get(0).get("missing").toString()).isEqualTo("[\"SSH\",\"SV\"]");
        requireRules("{\"name\":\"g\",\"gate\":true,\"shapes\":[\"SSH456\"],\"needs\":[\"SSH\"]}");
        load(ssh(SSH1, 1, "5"));
        validate("g", "");
        assertThat(status()).isEqualTo("PASSED");
        assertProblem(setRules("{\"name\":\"g\",\"needs\":[\"a b\"]}"), 400, "invalid");
    }

    // [utest->dsn~validation-gate~3]
    // [utest->dsn~quality-gates~3]
    @Test
    void anActionUsesTheOwnSeverities() throws Exception {
        putShapes("mixed", MIXED);
        putSshShapes();
        load(eq("bad1"));
        requireRules(gate("\"commit\":\"REQUIRED\","));
        // The action accepts the old result, but the gate does not.
        load(ssh(SSH1, 1, "5"));
        assertThat(validations(head()).get(0).get("status").asString()).isEqualTo("VIOLATIONS");
        assertThat(status()).isEqualTo("NOT_PASSED RESULTS");
        assertProblem(rename("main", "bad2"), 422, "rules");
        requireRules(gate("\"commit\":\"REQUIRED\",", own("Name", "WARNING")));
        assertThat(rename("main", "bad2").statusCode()).isEqualTo(201);
        assertThat(status()).isEqualTo("PASSED");
        // The warning of the shapes now stops the action.
        requireRules(gate("\"commit\":\"REQUIRED\",\"onlyNew\":false,", own("Name", "OFF"), own("Short", "VIOLATION")));
        var rejected = rename("main", "bad3");
        assertProblem(rejected, 422, "rules");
        assertThat(rename("main", "x").statusCode()).isEqualTo(201);
        assertThat(status()).isEqualTo("PASSED");
    }

    // [utest->dsn~own-severities~1]
    @Test
    void anEntryForAMissingRuleIsNoError() throws Exception {
        putShapes("mixed", MIXED);
        requireRules(gate("", own("Gone", "OFF"), own("Lost", "VIOLATION")));
        load(eq("good"));
        assertThat(validate("g", "").get("status").asString()).isEqualTo("CONFORMS");
        assertThat(status()).isEqualTo("PASSED");
        assertThat(get("/rule-sets").toString()).contains(EX + "Gone", EX + "Lost");
    }

    // [utest->dsn~own-severities~1]
    // [utest->dsn~rule-sets~3]
    @Test
    void readsTheDisabledShapesOfAnOlderVersion() throws Exception {
        putShapes("mixed", MIXED);
        var ns = "https://arne-bdt.github.io/cimnemom/vocabulary#";
        assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:rule-sets"), "@prefix c: <" + ns + "> . <cgmes:rule-set:g> a c:RuleSet ; c:usesProfileDescriptions false ; c:shapes <cgmes:shapes:mixed> ; "
                + "c:disabledShape <" + EX + "Name> ; c:severity \"violation\" ; c:onCommit \"required\" .", "Content-Type", TURTLE).statusCode()).isEqualTo(201);
        var rules = send("GET", "/" + dataset + "/rule-sets", null).body();
        assertThat(rules).contains("{\"shape\":\"" + EX + "Name\",\"severity\":\"OFF\",\"reason\":null,\"author\":null,\"time\":null}", "\"gate\":false").doesNotContain("disabled");
        assertThat(load(zip(eq("bad1")), "application/zip").statusCode()).isEqualTo(201);
        // The client can send the same entry without a reason.
        assertThat(send("PUT", "/" + dataset + "/rule-sets", rules, "Content-Type", "application/json").statusCode()).isEqualTo(201);
        var graph = send("GET", "/" + dataset + "/data?graph=" + encode("cgmes:rule-sets"), null, "Accept", TURTLE).body();
        assertThat(graph).contains("OwnSeverity").doesNotContain("disabledShape");
        assertThat(entry(0).get("author").isNull()).isTrue();
        assertThat(validate("g", "").get("status").asString()).isEqualTo("CONFORMS");
        // An old client sends only the list, and the entry keeps its reason.
        assertThat(setRulesAs("ada", gate("", own("Name", "OFF"))).statusCode()).isEqualTo(201);
        assertThat(setRulesAs("bob", "{\"name\":\"g\",\"disabled\":[\"" + EX + "Name\",\"" + EX + "Short\"]}").statusCode()).isEqualTo(201);
        assertThat(entry(0).toString()).contains("for a test", "ada");
        assertThat(entry(1).toString()).contains("Short", "\"reason\":null", "bob");
        assertProblem(setRules("{\"name\":\"g\",\"disabled\":[\"" + EX + "Name\"],\"severities\":[" + own("Name", "INFO") + "]}"), 400, "invalid");
    }

    // [utest->dsn~own-severities~1]
    @Test
    void eachEntryHasAReasonAnAuthorAndATime() throws Exception {
        putShapes("mixed", MIXED);
        assertThat(setRulesAs("ada", gate("", own("Name", "INFO").replace("}", ",\"author\":\"eve\",\"time\":\"2001-01-01T00:00:00Z\"}"))).statusCode()).isEqualTo(201);
        var first = entry(0);
        assertThat(first.get("author").asString()).isEqualTo("ada");
        assertThat(Instant.parse(first.get("time").asString())).isAfter(Instant.now().minusSeconds(60));
        // An equal entry is not new. Without a change, there is no commit.
        assertThat(setRulesAs("bob", gate("", own("Name", "INFO"))).statusCode()).isEqualTo(204);
        assertThat(setRulesAs("bob", gate("", own("Name", "INFO"), own("Short", "OFF"))).statusCode()).isEqualTo(201);
        assertThat(entry(0)).isEqualTo(first);
        assertThat(entry(1).get("author").asString()).isEqualTo("bob");
        assertThat(setRulesAs("bob", gate("", own("Name", "OFF"))).statusCode()).isEqualTo(201);
        assertThat(entry(0).get("author").asString()).isEqualTo("bob");
        for (var wrong : List.of("{\"shape\":\"urn:x\",\"severity\":\"OFF\"}", "{\"shape\":\"urn:x\",\"severity\":\"OFF\",\"reason\":\" \"}", "{\"shape\":\"urn:x\",\"reason\":\"a\"}",
                "{\"severity\":\"OFF\",\"reason\":\"a\"}", "null", "{\"shape\":\"no iri\",\"severity\":\"OFF\",\"reason\":\"a\"}", own("a", "SOFT"), own("a", "OFF") + "," + own("a", "INFO"),
                own("a", "OFF").replace("for a test", "x".repeat(201)))) {
            assertProblem(setRules(gate("", wrong)), 400, "invalid");
        }
        var many = IntStream.range(0, 2001).mapToObj(i -> own("s" + i, "OFF")).toList();
        assertProblem(setRules(gate("", many.toArray(String[]::new))), 400, "invalid");
        // The maximum applies to all rule sets together.
        var two = Stream.of(many.subList(0, 1000), many.subList(1000, 2000)).map(part -> "{\"name\":\"r" + part.size() + part.getFirst().hashCode() + "\",\"severities\":[" + String.join(",", part) + "]}")
                .collect(Collectors.joining(","));
        assertThat(setRules(two).statusCode()).isEqualTo(201);
        assertThat(get("/rule-sets").get("rules").get(1).get("severities")).hasSize(1000);
    }

    // [utest->dsn~own-severities~1]
    @Test
    void aMergeComparesTheEntries() throws Exception {
        putShapes("mixed", MIXED);
        requireRules(gate(""));
        for (var branch : List.of("one", "two")) {
            assertThat(send("POST", "/" + dataset + "/version/branches", "{\"name\":\"" + branch + "\"}", "Content-Type", "application/json").statusCode()).isEqualTo(201);
        }
        var path = "/" + dataset + "/rule-sets?branch=";
        json(send("PUT", path + "one", "{\"rules\":[" + gate("", own("Name", "INFO")) + "]}", "Content-Type", "application/json"));
        json(send("PUT", path + "two", "{\"rules\":[" + gate("", own("Short", "INFO")) + "]}", "Content-Type", "application/json"));
        json(save("one"));
        json(save("two"));
        assertThat(get("/rule-sets").get("rules").get(0).get("severities")).hasSize(2);
        json(send("PUT", path + "one", "{\"rules\":[" + gate("", own("Short", "VIOLATION")) + "]}", "Content-Type", "application/json"));
        assertProblem(save("one"), 409, "merge_conflict");
    }

    // [utest->dsn~gate-interface~2]
    @Test
    void showsEachTime() throws Exception {
        putSshShapes();
        requireRules("{\"name\":\"g\",\"gate\":true,\"shapes\":[\"SSH456\"]}," + BACKGROUND_OFF);
        load(eq("good"), ssh(SSH1, 1, "5"), model(SSH2, "SteadyStateHypothesis", NORTH, T2, 2, "ssh 2", EQ), model(id('d'), "CoreEquipment", SOUTH, T1, 1, "south"));
        validate("g", "&scenarioTime=" + T1);
        var newest = gates("");
        // Only a quality gate is in the answer.
        assertThat(newest.get("gates")).hasSize(1);
        assertThat(newest.get("isLimited").asBoolean()).isFalse();
        assertThat(times(newest)).containsExactly(NORTH + " " + T2 + " NOT_EXAMINED", SOUTH + " " + T1 + " NOT_EXAMINED");
        var all = gates("times=all");
        assertThat(times(all)).containsExactly(NORTH + " " + T1 + " PASSED", SOUTH + " " + T1 + " NOT_EXAMINED", NORTH + " " + T2 + " NOT_EXAMINED");
        assertThat(all.get("next").isNull()).isTrue();
        assertThat(times(gates("times=all&from=" + T2))).containsExactly(NORTH + " " + T2 + " NOT_EXAMINED");
        assertThat(times(gates("scenarioTime=" + T1 + mas(NORTH)))).containsExactly(NORTH + " " + T1 + " PASSED");
        for (var wrong : List.of("times=some", "from=" + T1, "times=all" + mas(NORTH), "start=SV", mas(NORTH).substring(1))) {
            assertProblem(send("GET", "/" + dataset + "/gates?" + wrong, null), 400, "invalid");
        }
        assertProblem(send("GET", "/" + dataset + "/gates?mas=urn:none", null), 404, "not_found");
    }

    private static List<String> times(JsonNode overview) {
        return overview.get("gates").get(0).get("scopes").valueStream().map(item -> item.get("mas").get(0).asString() + " " + item.get("scenarioTime").asString() + " " + item.get("status").asString()).toList();
    }

    // [utest->dsn~gate-interface~2]
    @Test
    void anAnswerHasALimit() throws Exception {
        putSshShapes();
        requireRules("{\"name\":\"g\",\"gate\":true,\"shapes\":[\"SSH456\"]}");
        var start = Instant.parse(T1);
        var documents = Stream.concat(Stream.of(eq("good")), IntStream.range(0, 230).mapToObj(i ->
                model("cccccccc-cccc-4ccc-8ccc-%012d".formatted(i), "SteadyStateHypothesis", NORTH, start.plusSeconds(3600L * i).toString(), 1, "ssh", EQ))).toArray(String[]::new);
        load(documents);
        var first = gates("times=all");
        assertThat(first.get("gates").get(0).get("scopes")).hasSize(200);
        assertThat(first.get("next").asString()).isEqualTo(start.plusSeconds(3600L * 200).toString());
        var second = gates("times=all&from=" + first.get("next").asString());
        assertThat(second.get("gates").get(0).get("scopes")).hasSize(30);
        assertThat(second.get("next").isNull()).isTrue();
    }

    // [utest->dsn~quality-gates~3]
    // [utest->dsn~study-copy~5]
    @Test
    void aStudyHasItsOwnGates() throws Exception {
        putShapes("mixed", MIXED);
        requireRules(gate("\"needs\":[\"SSH\"],", own("Name", "WARNING")));
        load(eq("bad1"), ssh(SSH1, 1, "5"), model(SSH2, "SteadyStateHypothesis", NORTH, T2, 2, "ssh 2", EQ));
        var source = entry(0);
        var name = "s" + UUID.randomUUID();
        json(send("POST", "/" + dataset + "/studies", "{\"name\":\"" + name + "\",\"start\":\"" + T1 + "\",\"end\":\"2026-01-01T02:00:00Z\"}", "Content-Type", "application/json"));
        validate("g", "&scenarioTime=" + T2);
        dataset = name;
        assertThat(entry(0)).isEqualTo(source);
        assertThat(times(gates("times=all"))).containsExactly(NORTH + " " + T1 + " NOT_EXAMINED", NORTH + " " + T2 + " NOT_EXAMINED");
        validate("g", "&scenarioTime=" + T1);
        assertThat(times(gates("times=all"))).containsExactly(NORTH + " " + T1 + " PASSED", NORTH + " " + T2 + " NOT_EXAMINED");
        validate("g", "&scenarioTime=" + T2);
        assertThat(gates("times=all").get("gates").get(0).get("status").asString()).isEqualTo("PASSED");
        requireRules(gate("\"needs\":[\"SSH\"],"));
        assertThat(gate().get("status").asString()).isEqualTo("NOT_PASSED");
    }

    // [utest->dsn~quality-gates~3]
    @Test
    void aDatasetWithoutGatesOrData() throws Exception {
        assertThat(gates("").get("gates")).isEmpty();
        requireRules("{\"name\":\"g\",\"gate\":true}");
        assertThat(gate().get("status").asString()).isEqualTo("NOT_EXAMINED");
        assertThat(gate().get("scopes")).isEmpty();
    }

    // [utest->dsn~rule-sets~3]
    @Test
    void noChangeCanBreakTheRuleSets() throws Exception {
        load(eq("good"));
        requireRules("{\"name\":\"g\",\"gate\":true}");
        var before = head();
        assertProblem(updateRules("INSERT DATA"), 400, "invalid");
        assertThat(head()).isEqualTo(before);
        // A different program wrote such a graph. The service does not know the rules, thus it accepts only a repair.
        storeRuleSets("<cgmes:rule-set:g> a <" + NS + "RuleSet> . " + INCOMPLETE);
        assertProblem(send("GET", "/" + dataset + "/rule-sets", null), 400, "invalid");
        assertProblem(rename("main", "good2"), 400, "invalid");
        assertThat(updateRules("DELETE DATA").statusCode()).isEqualTo(201);
        assertThat(rename("main", "good3").statusCode()).isEqualTo(201);
        storeRuleSets("<cgmes:rule-set:g> a <" + NS + "RuleSet> . " + INCOMPLETE);
        assertThat(setRules("{\"name\":\"g\",\"gate\":true}").statusCode()).isEqualTo(201);
        assertThat(status()).isEqualTo("NOT_EXAMINED");
        assertThat(rename("main", "good4").statusCode()).isEqualTo(201);
    }

    private HttpResponse<String> updateRules(String form) throws Exception {
        return send("POST", "/" + dataset + "/update", form + " { GRAPH <cgmes:rule-sets> { " + INCOMPLETE + " } }", "Content-Type", "application/sparql-update");
    }

    // [utest->dsn~rule-sets~3]
    // [utest->dsn~rules-right~2]
    @Test
    void aDeletedSetOfShapesStopsNoOtherRuleSet() throws Exception {
        putShapes("mixed", MIXED);
        putShapes("other", MIXED);
        var other = "{\"name\":\"other\",\"shapes\":[\"mixed\"]}";
        requireRules(gate("") + "," + other);
        assertThat(send("DELETE", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:mixed"), null).statusCode()).isEqualTo(201);
        assertThat(setRules(gate("").replace("mixed", "other") + "," + other).statusCode()).isEqualTo(201);
        // The short name of a rule set can also change.
        assertThat(setRules(gate("").replace("mixed", "other") + "," + other.replace("\"other\"", "\"new\"")).statusCode()).isEqualTo(201);
        var wrong = setRules(gate("").replace("mixed", "none") + "," + other);
        assertProblem(wrong, 400, "invalid");
        assertThat(wrong.body()).contains("The rule set g names the set of shapes none");
        assertThat(setRules(gate("").replace("mixed", "other")).statusCode()).isEqualTo(201);
        // No rule set names it now, thus it is a new name.
        assertProblem(setRules(gate("")), 400, "invalid");
    }

    // [utest->dsn~own-severities~1]
    // [utest->dsn~disabled-shapes~2]
    // [utest->dsn~gate-interface~2]
    @Test
    void aGateCanStopManyRules() throws Exception {
        var iris = IntStream.range(0, 2000).mapToObj(i -> "http://example.org/" + "x".repeat(126) + "%05d".formatted(i)).toList();
        assertThat(iris.getFirst()).hasSize(150);
        putShapes("many", MIXED + iris.stream().map(iri -> "<" + iri + "> a sh:NodeShape ; sh:targetClass cim:Switch ; sh:property [ sh:path cim:IdentifiedObject.name ; sh:pattern \"^good\" ] .")
                .collect(Collectors.joining("\n")));
        // The reasons have more bytes than characters.
        requireRules("{\"name\":\"g\",\"gate\":true,\"severity\":\"WARNING\",\"shapes\":[\"many\"],\"severities\":["
                + iris.stream().map(iri -> "{\"shape\":\"" + iri + "\",\"severity\":\"OFF\",\"reason\":\"" + "\u00fc".repeat(200) + "\"}").collect(Collectors.joining(",")) + "]}");
        load(eq("ok"));
        var report = validate("g", "");
        assertThat(report.get("message").isNull()).as(report.get("message").toString()).isTrue();
        assertThat(report.get("off").asInt()).isEqualTo(2000);
        assertThat(report.get("violations").asInt()).isEqualTo(1);
        assertThat(gate().get("severity").asString()).isEqualTo("WARNING");
        assertThat(gate().get("scopes").get(0).get("off").asInt()).isEqualTo(2000);
    }

    // [utest->dsn~quality-gates~3]
    @Test
    void theNecessaryDataMustBeComplete() throws Exception {
        putShapes("names", NAMES);
        var unknown = id('b');
        requireRules("{\"name\":\"g\",\"gate\":true,\"shapes\":[\"names\"],\"needs\":[\"SSH\"]}");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "good", unknown), ssh(SSH1, 1));
        validate("g", "");
        // The gate does not need the EQ.
        assertThat(status()).isEqualTo("PASSED");
        requireRules("{\"name\":\"g\",\"gate\":true,\"shapes\":[\"names\"],\"needs\":[\"EQ\",\"SSH\"]}");
        assertThat(status()).isEqualTo("NOT_PASSED NO_DATA");
        var scope = gate().get("scopes").get(0);
        assertThat(scope.get("missing")).isEmpty();
        assertThat(scope.get("models")).hasSize(1);
        assertThat(scope.get("models").get(0).asString()).contains(unknown);
    }

    // [utest->dsn~quality-gates~3]
    @Test
    void aSetOfShapesMustExamineTheNecessaryData() throws Exception {
        putShapes("names", NAMES);
        putSshShapes();
        requireRules("{\"name\":\"g\",\"gate\":true,\"profiles\":true,\"needs\":[\"SSH\"]}");
        load(eq("good"), ssh(SSH1, 1, "5"));
        validate("g", "");
        assertThat(status()).isEqualTo("PASSED");
        // A user without the right "Rules" can delete the shapes.
        assertThat(send("DELETE", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:SSH456"), null).statusCode()).isEqualTo(201);
        validate("g", "");
        assertThat(status()).isEqualTo("NOT_EXAMINED NO_SHAPES");
        assertThat(gate().get("scopes").get(0).get("missing").toString()).isEqualTo("[\"SSH\"]");
    }

    // [utest->dsn~validation-gate~3]
    @Test
    void anOldResultDoesNotHideAnError() throws Exception {
        putShapes("mixed", MIXED);
        putShapes("wrong", WRONG);
        load(eq("bad1"));
        requireRules("{\"name\":\"g\",\"commit\":\"REQUIRED\",\"shapes\":[\"mixed\",\"wrong\"]}");
        var answer = load(zip(ssh(SSH1, 1, "5")), "application/zip");
        assertProblem(answer, 422, "rules");
        assertThat(answer.body()).contains("The set of shapes wrong gave no report");
    }

    // [utest->dsn~gate-interface~2]
    @Test
    void theAnswerCanContainAllRuleSets() throws Exception {
        putShapes("mixed", MIXED);
        requireRules(gate("") + ",{\"name\":\"usual\",\"shapes\":[\"mixed\"],\"needs\":[\"SV\"]}");
        load(eq("bad1"));
        var id = validate("usual", "").get("id").asString();
        requireRules(gate("") + ",{\"name\":\"usual\",\"shapes\":[\"mixed\"],\"severities\":[" + own("Name", "INFO") + "]}");
        assertThat(gates("").get("gates")).hasSize(1);
        var all = gates("ruleSets=all").get("gates");
        assertThat(all).hasSize(2);
        assertThat(all.valueStream().map(item -> item.get("name").asString() + " " + item.get("isGate").asBoolean() + " " + item.get("status").asString()).toList())
                .containsExactly("g true NOT_PASSED", "usual false PASSED");
        // The new commit has no report of its own, but its data is the same.
        assertThat(get("/validations?commit=" + head())).isEmpty();
        assertThat(all.get(1).get("scopes").get(0).get("report").asString()).isEqualTo(id);
        assertThat(all.get(1).get("scopes").get(0).get("infos").asInt()).isEqualTo(2);
        assertProblem(send("GET", "/" + dataset + "/gates?ruleSets=some", null), 400, "invalid");
    }
}
