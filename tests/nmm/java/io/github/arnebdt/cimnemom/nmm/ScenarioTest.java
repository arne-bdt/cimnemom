package io.github.arnebdt.cimnemom.nmm;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Data with different time resolutions, and scenarios with their own copy of it. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ScenarioTest extends GridTestBase {

    private static final String T3 = "2026-01-02T00:30:00Z";
    private static final String SSH3 = id('5');
    private static final String RESOLUTIONS = """
            {"profiles":{"EQ":"global","SSH":"hourly","SV":"hourly","TP":"hourly"}}""";

    private HttpResponse<String> setResolutions(String json) throws Exception {
        return send("PUT", "/" + dataset + "/time-resolutions", json, "Content-Type", "application/json");
    }

    private void loadHours() throws Exception {
        loadNorth();
        load(model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "ssh hour 2", EQ), model(SSH3, "SteadyStateHypothesis", NORTH, T3, 1, "ssh day 2", EQ));
    }

    private HttpResponse<String> create(String name, String members, String parameters) throws Exception {
        return send("POST", "/" + dataset + "/scenarios" + parameters, "{\"name\":\"" + name + "\"," + members + "}", "Content-Type", "application/json");
    }

    private static String period(String start, String end) {
        return "\"start\":\"" + start + "\",\"end\":\"" + end + "\"";
    }

    private static String name() {
        return "scenario-" + UUID.randomUUID();
    }

    // [utest->dsn~time-slots~4]
    // [utest->dsn~context-resolution~4]
    @Test
    void findsDataForItsTimeSlot() throws Exception {
        loadHours();
        assertProblem(select("SSH", mas(NORTH) + "&scenarioTime=2026-01-01T01:45:00Z"), 404, "not_found");
        assertThat(setResolutions(RESOLUTIONS).statusCode()).isEqualTo(201);
        assertThat(select("SSH", mas(NORTH) + "&scenarioTime=2026-01-01T01:45:00Z").body()).isEqualTo("n\r\nssh hour 2\r\n");
        assertThat(select("SV", mas(NORTH) + "&scenarioTime=2026-01-01T00:15:00Z").body()).isEqualTo("n\r\nsv\r\n");
        // No other data has a link to this EQ at this time.
        var later = context("scenarioTime=2027-01-01T00:00:00Z" + mas(NORTH));
        assertThat(versions(later.get("models"))).containsExactly("EQ 1", "EQ 1");
        assertThat(later.get("models").toString()).contains("with the resolution global");
        var before = send("GET", "/" + dataset + "/models", null).body();
        assertThat(before).contains("\"period\":true");
    }

    // [utest->dsn~time-resolution-interface~3]
    @Test
    void keepsTheResolutionsWithTheVersions() throws Exception {
        assertThat(send("GET", "/" + dataset + "/time-resolutions", null).body()).isEqualTo("{\"timeZone\":\"UTC\",\"profiles\":{}}");
        var first = setResolutions(RESOLUTIONS);
        assertThat(setResolutions(RESOLUTIONS).statusCode()).isEqualTo(204);
        assertThat(setResolutions("{\"profiles\":{\"EQ\":\"daily\"}}").statusCode()).isEqualTo(201);
        assertThat(send("GET", "/" + dataset + "/time-resolutions", null).body()).isEqualTo("{\"timeZone\":\"UTC\",\"profiles\":{\"EQ\":\"daily\"}}");
        assertThat(send("GET", "/" + dataset + "/time-resolutions?commit=" + id(first), null).body()).isEqualTo(RESOLUTIONS.replaceFirst("\\{", "{\"timeZone\":\"UTC\","));
        assertProblem(setResolutions("{\"profiles\":{\"EQ\":\"weekly\"}}"), 400, "invalid");
        assertProblem(setResolutions("{\"timeZone\":\"Mars\",\"profiles\":{}}"), 400, "invalid");
        assertThat(setResolutions("{\"timeZone\":\"Europe/Brussels\",\"profiles\":{\"EQ\":\"daily\"}}").statusCode()).isEqualTo(201);
        assertThat(send("GET", "/" + dataset + "/time-resolutions", null).body()).contains("Europe/Brussels");
        assertProblem(setResolutions("{\"profiles\":{\"NONE\":\"daily\"}}"), 409, "model_conflict");
        assertProblem(setResolutions("{}"), 400, "invalid");
    }

    // [utest->dsn~scenario-copy~4]
    @Test
    void copiesAModelThatHasOnlyAHeader() throws Exception {
        loadNorth();
        load(model(SSH2, "SteadyStateHypothesis", SOUTH, T1, 1, "x").replaceAll("(?s)<cim:Breaker.*</cim:Breaker>", ""));
        var name = name();
        assertThat(create(name, period("2026-01-01T00:00:00Z", "2026-01-02T00:00:00Z"), "").statusCode()).isEqualTo(201);
        assertThat(send("GET", "/" + name + "/models", null).body()).contains(SOUTH);
    }

    // [utest->dsn~scenario-copy~4]
    @Test
    void copiesTheDataOfThePeriod() throws Exception {
        loadHours();
        setResolutions(RESOLUTIONS);
        var shapes = "/data?graph=" + encode("cgmes:shapes:Names");
        send("PUT", "/" + dataset + shapes, "<urn:s> <urn:p> 1 .", "Content-Type", "text/turtle");
        var source = dataset;
        var name = name();
        var created = create(name, period("2026-01-01T00:00:00Z", "2026-01-01T02:00:00Z"), "");
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        assertThat(created.headers().firstValue("Location")).contains("/" + name + "/scenario");
        assertThat(send("GET", "/" + name + "/scenario", null).body()).isEqualTo(created.body());
        assertProblem(send("GET", "/" + source + "/scenario", null), 404, "not_found");

        assertThat(send("GET", "/" + name + shapes, null).body()).contains("urn:s");

        dataset = name;
        var models = JsonMapper.shared().readTree(send("GET", "/" + name + "/models", null).body());
        assertThat(models.size()).isEqualTo(6);
        assertThat(models.toString()).doesNotContain("20260102").doesNotContain("\"outdated\":true").doesNotContain("\"edited\":true");
        assertThat(select("SSH", "&scenarioTime=" + T2).body()).isEqualTo("n\r\nssh hour 2\r\n");
        assertThat(versions(context("start=SV&scenarioTime=" + T1).get("models"))).containsExactly("EQ 1", "EQ 1", "SSH 1", "SV 1", "TP 1");
        var export = send("GET", "/" + name + "/cimxml?graph=" + encode("cgmes:model:EQ") + mas(NORTH) + "&scenarioTime=" + T1, null);
        assertThat(export.statusCode()).as(export.body()).isEqualTo(200);

        // The two datasets are independent.
        var update = "DELETE { GRAPH <cgmes:model:EQ> { ?s ?p ?o } } INSERT { GRAPH <cgmes:model:EQ> { ?s ?p 'only here' } } "
                + "WHERE { GRAPH <cgmes:model:EQ> { ?s ?p ?o FILTER(?o = 'eq') } }";
        assertThat(send("POST", "/" + name + "/update?scenarioTime=" + T1 + mas(NORTH), update, "Content-Type", "application/sparql-update").statusCode()).isEqualTo(201);
        assertThat(select("EQ", mas(NORTH) + "&scenarioTime=" + T2).body()).contains("only here");
        dataset = source;
        assertThat(select("EQ", mas(NORTH) + "&scenarioTime=" + T2).body()).contains("eq").doesNotContain("only here");
    }

    // [utest->dsn~scenario-copy~4]
    @Test
    void copiesTheExternalNamesOfTheSelectedAuthorities() throws Exception {
        loadNorth();
        var list = "Identifier,External name\r\n" + UUID.randomUUID() + ",4711\r\n";
        for (var mas : List.of(NORTH, SOUTH)) {
            assertThat(send("PUT", "/" + dataset + "/names/GIS?mas=" + encode(mas), list, "Content-Type", "text/csv").statusCode()).isEqualTo(201);
        }
        var hour = period("2026-01-01T00:00:00Z", "2026-01-01T01:00:00Z");
        var all = name();
        assertThat(create(all, hour, "").statusCode()).isEqualTo(201);
        assertThat(send("GET", "/" + all + "/names/GIS?mas=" + encode(NORTH), null).body()).contains("4711");
        assertThat(send("GET", "/" + all + "/names/GIS?mas=" + encode(SOUTH), null).body()).contains("4711");
        var north = name();
        assertThat(create(north, hour + ",\"mas\":[\"" + NORTH + "\"]", "").statusCode()).isEqualTo(201);
        assertThat(send("GET", "/" + north + "/names/GIS?mas=" + encode(NORTH), null).body()).contains("4711");
        assertProblem(send("GET", "/" + north + "/names/GIS?mas=" + encode(SOUTH), null), 404, "not_found");
    }

    // [utest->dsn~scenario-copy~4]
    @Test
    void leavesOutProfilesAndOldResults() throws Exception {
        loadNorth();
        loadSecondSsh();
        var name = name();
        var created = create(name, period("2026-01-01T00:00:00Z", "2026-01-01T01:00:00Z") + ",\"mas\":[\"" + NORTH + "\"]", "");
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        assertThat(send("GET", "/" + name + "/models", null).body()).contains("cgmes:model:SSH").doesNotContain("cgmes:model:SV", "cgmes:model:TP");
        var second = name();
        assertThat(create(second, period("2026-01-01T00:00:00Z", "2026-01-01T01:00:00Z") + ",\"omit\":[\"EQ\"]", "").statusCode()).isEqualTo(201);
        dataset = second;
        assertThat(context("").get("missing").toString()).contains("cgmes:model:EQ");
    }

    // [utest->dsn~scenario-copy~4]
    @Test
    void usesAnEarlierVersion() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var first = load(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh 1", EQ));
        loadSecondSsh();
        var name = name();
        assertThat(create(name, period("2026-01-01T00:00:00Z", "2026-01-01T01:00:00Z"), "?commit=" + id(first)).statusCode()).isEqualTo(201);
        dataset = name;
        assertThat(select("SSH", "").body()).isEqualTo("n\r\nssh 1\r\n");
    }

    // [utest->dsn~scenario-copy~4]
    @Test
    void rejectsIncorrectScenarios() throws Exception {
        loadNorth();
        var day = period("2026-01-01T00:00:00Z", "2026-01-02T00:00:00Z");
        var name = name();
        assertProblem(create(name, period(T2, T1), ""), 400, "invalid");
        assertProblem(create(name, "\"start\":\"" + T1 + "\"", ""), 400, "invalid");
        assertProblem(create(name, period("2027-01-01T00:00:00Z", "2027-01-02T00:00:00Z"), ""), 404, "not_found");
        assertProblem(create(name, day + ",\"mas\":[\"" + SOUTH + "\"]", ""), 404, "not_found");
        assertProblem(create(name, day + ",\"omit\":[\"NONE\"]", ""), 409, "model_conflict");
        assertProblem(create(dataset, day, ""), 409, "exists");
        // No request before this one made a dataset.
        assertThat(create(name, day, "").statusCode()).isEqualTo(201);
    }

    // [utest->dsn~delete-models~1]
    // [utest->dsn~delete-data~2]
    // [utest->dsn~loaded-branches~2]
    @Test
    void deletesAScenarioAndABranchWithTheirData() throws Exception {
        loadNorth();
        var source = dataset;
        var name = name();
        var day = period("2026-01-01T00:00:00Z", "2026-01-02T00:00:00Z");
        assertThat(create(name, day, "").statusCode()).isEqualTo(201);

        // Only the user decides which data is in memory.
        dataset = name;
        assertThat(send("POST", "/datasets/" + name + "/unload?branch=main", "").statusCode()).isEqualTo(204);
        assertProblem(select("EQ", mas(NORTH)), 409, "not_loaded");
        assertThat(send("GET", "/" + name + "/version/refs", null).body()).contains("\"loaded\":false");
        assertThat(send("GET", "/" + name + "/version/history", null).statusCode()).isEqualTo(200);
        assertThat(send("POST", "/datasets/" + name + "/load", "").statusCode()).isEqualTo(204);
        assertThat(select("EQ", mas(NORTH)).body()).contains("eq");

        assertThat(send("DELETE", "/datasets/" + name, null).statusCode()).isEqualTo(204);
        assertProblem(send("DELETE", "/datasets/" + name, null), 404, "not_found");
        assertProblem(send("GET", "/" + name + "/models", null), 404, "not_found");
        dataset = source;
        assertThat(create(name, day, "").statusCode()).isEqualTo(201);

        // A model that was only on the deleted branch can come again.
        assertThat(send("POST", "/" + source + "/version/branches", "{\"name\":\"study\"}", "Content-Type", "application/json").statusCode()).isEqualTo(201);
        var ssh = model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "ssh hour 2", EQ);
        var first = send("POST", "/" + source + "/cimxml?branch=study", ssh, "Content-Type", "application/xml");
        assertThat(first.statusCode()).as(first.body()).isEqualTo(201);
        var deleted = send("DELETE", "/" + source + "/version/branches/study?data=true", null);
        assertThat(deleted.body()).isEqualTo("{\"commits\":[\"" + id(first) + "\"]}");
        assertProblem(send("GET", "/" + source + "/models?commit=" + id(first), null), 404, "not_found");
        load(ssh);
        assertThat(select("SSH", mas(NORTH) + "&scenarioTime=" + T2).body()).contains("ssh hour 2");
    }

    private String temporaryBranch() throws Exception {
        var answer = send("POST", "/" + dataset + "/version/branches", "{\"from\":\"main\",\"temporary\":true}", "Content-Type", "application/json");
        assertThat(answer.statusCode()).as(answer.body()).isEqualTo(201);
        return JsonMapper.shared().readTree(answer.body()).get("name").asString();
    }

    private HttpResponse<String> edit(String branch, String from, String to) throws Exception {
        var update = "DELETE { GRAPH <cgmes:model:EQ> { ?s ?p '" + from + "' } } INSERT { GRAPH <cgmes:model:EQ> { ?s ?p '" + to + "' } } "
                + "WHERE { GRAPH <cgmes:model:EQ> { ?s ?p '" + from + "' } }";
        return send("POST", "/" + dataset + "/update?branch=" + branch + "&scenarioTime=" + T1 + mas(NORTH), update, "Content-Type", "application/sparql-update");
    }

    private HttpResponse<String> save(String branch) throws Exception {
        return send("POST", "/" + dataset + "/version/merge", "{\"into\":\"main\",\"from\":\"" + branch + "\"}", "Content-Type", "application/json");
    }

    // [utest->dsn~edit-session~1]
    @Test
    void aUserEditsAndSaves() throws Exception {
        loadNorth();
        var branch = temporaryBranch();
        assertThat(edit(branch, "eq", "edit 1").statusCode()).isEqualTo(201);
        assertThat(edit(branch, "edit 1", "edit 2").statusCode()).isEqualTo(201);
        assertThat(select("EQ", "&branch=" + branch + "&scenarioTime=" + T1 + mas(NORTH)).body()).contains("edit 2");
        assertThat(select("EQ", "&scenarioTime=" + T1 + mas(NORTH)).body()).doesNotContain("edit");
        assertThat(send("GET", "/" + dataset + "/version/refs", null).body()).doesNotContain(branch);
        assertProblem(send("GET", "/" + dataset + "/cimxml?branch=" + branch + mas(NORTH), null), 400, "invalid");
        assertProblem(create(name(), period("2026-01-01T00:00:00Z", "2026-01-02T00:00:00Z"), "?branch=" + branch), 400, "invalid");
        var saved = save(branch);
        assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
        assertThat(saved.body()).contains("NEW_COMMIT");
        assertThat(select("EQ", "&scenarioTime=" + T1 + mas(NORTH)).body()).contains("edit 2");
        assertThat(context("scenarioTime=" + T1 + mas(NORTH)).get("missing").size()).isZero();

        // A different user changed the same value. Nothing changes until the first user solves the conflict.
        assertThat(edit(branch, "edit 2", "mine").statusCode()).isEqualTo(201);
        assertThat(edit("main", "edit 2", "theirs").statusCode()).isEqualTo(201);
        assertProblem(save(branch), 409, "merge_conflict");
        assertThat(select("EQ", "&scenarioTime=" + T1 + mas(NORTH)).body()).contains("theirs");
        assertThat(send("DELETE", "/" + dataset + "/version/branches/" + branch, null).body()).contains("commits");
        assertProblem(edit(branch, "mine", "x"), 404, "not_found");
    }

    // [utest->dsn~edit-session~1]
    @Test
    void aDiscardedImportCanComeAgain() throws Exception {
        loadNorth();
        var ssh = model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "ssh hour 2", EQ);
        var branch = temporaryBranch();
        assertThat(send("POST", "/" + dataset + "/cimxml?branch=" + branch, ssh, "Content-Type", "application/xml").statusCode()).isEqualTo(201);
        // This request goes to the store and not to the NMM service. The same occurs after a restart of the store.
        discardInStore(branch);
        load(ssh);
        assertThat(select("SSH", mas(NORTH) + "&scenarioTime=" + T2).body()).contains("ssh hour 2");
    }
}
