package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/** Studies from master data, from the branch of a project and from a future grid. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm", "nmm.objects-without-values=2",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudyFromMasterDataTest extends MasterDataTestBase {

    private static final String START = "2026-01-01T00:00:00Z";
    private static final String PERIOD = "\"start\":\"" + START + "\",\"end\":\"2026-01-02T00:00:00Z\"";
    private static final String LOAD = "<urn:uuid:aaaaaaaa-0000-4000-8000-00000000000%s>";
    private static final String SSH = "cgmes:model:SSH:example.org_north:20260101T003000Z";
    private static final ResultModule MODULE = new ResultModule();

    @DynamicPropertySource
    static void module(DynamicPropertyRegistry registry) {
        registry.add("nmm.modules.test", MODULE::address);
    }

    @BeforeEach
    void prepare() {
        MODULE.reset();
        MODULE.service = "http://localhost:" + port;
    }

    private HttpResponse<String> create(String name, String more, String parameters) throws Exception {
        return post("/studies" + parameters, "{\"name\":\"" + name + "\"," + PERIOD + more + "}");
    }

    /** Make a study of the present dataset. */
    private String study(String more, String parameters) throws Exception {
        var name = "study-" + UUID.randomUUID();
        var response = create(name, more, parameters);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return name;
    }

    private String project(String branch) throws Exception {
        return made("/projects", "{\"title\":\"" + branch + "\",\"branch\":\"" + branch + "\",\"target\":\"2031-01-01\"}").get("id").asString();
    }

    private void insert(String graph, String statements, String parameters) throws Exception {
        var response = send("POST", "/" + dataset + "/update" + parameters, "PREFIX cim: <http://iec.ch/TC57/CIM100#> INSERT DATA { GRAPH <" + graph + "> { " + statements + " } }",
                "Content-Type", "application/sparql-update");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    private static String ssh(char id, String needs) {
        return model(id(id), "SteadyStateHypothesis", NORTH, T1, 1, "ssh", needs);
    }

    /** The classes without values, for example "Breaker 1". */
    private static List<String> withoutValues(JsonNode report) {
        return report.get("withoutValues").valueStream().map(item -> item.get("type").asString().replaceFirst(".*#", "") + " " + item.get("count").asInt()).toList();
    }

    private List<String> graphs() throws Exception {
        return get("/models").valueStream().map(item -> item.get("data").get("data").asString()).sorted().toList();
    }

    private boolean isOutdated(String graph) throws Exception {
        return get("/models").valueStream().map(item -> item.get("data")).filter(item -> item.get("data").asString().equals(graph)).findFirst().orElseThrow().get("outdated").asBoolean();
    }

    private static String value(String file, String property) {
        var found = Pattern.compile("<md:Model\\." + property + "(?: rdf:resource=\"([^\"]*)\"/>|[^>]*>([^<]*)<)").matcher(file);
        return !found.find() ? null : found.group(1) != null ? found.group(1) : found.group(2);
    }

    /** The file with the equipment in the archive of the study. */
    private String equipment() throws Exception {
        var response = client.send(request("GET", "/" + dataset + "/study/cimxml", new byte[0]), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        var found = Pattern.compile("(?s)<\\?xml.*?</rdf:RDF>").matcher(textOf(response.body())).results().map(result -> result.group()).filter(text -> text.contains("CoreEquipment")).toList();
        return found.stream().filter(text -> value(text, "profile").contains("CoreEquipment")).findFirst().orElseThrow();
    }

    /** From a project until its power flow. */
    // [utest->dsn~study-copy~8]
    // [utest->dsn~study-known-versions~2]
    // [utest->dsn~missing-inputs~3]
    // [utest->dsn~study-export~5]
    @Test
    void aPlannerCalculatesAProject() throws Exception {
        load(eq('1', T1, 1, "one"));
        project("wind");
        insert(GRAPH, LOAD.formatted(1) + " a cim:EnergyConsumer ; cim:IdentifiedObject.name 'New load' . <urn:uuid:aaaaaaaa-0000-4000-8000-00000000000a> a cim:Substation", "?branch=wind");
        assertProblem(send("GET", "/" + dataset + "/study/missing", null), "invalid", "study");
        dataset = study("", "?branch=wind");
        assertThat(graphs()).containsExactly(GRAPH);

        // The study has no data with times.
        var missing = get("/study/missing");
        assertThat(missing.get("isComplete").asBoolean()).isFalse();
        assertThat(missing.get("scenarioTime").asString()).isEqualTo(START);
        assertThat(missing.get("profiles").toString()).isEqualTo("[{\"mas\":\"" + NORTH + "\",\"profile\":\"SSH\"}]");
        // The missing profile tells enough. The list does not repeat it for each object.
        assertThat(withoutValues(missing)).isEmpty();

        // The file names the equipment before the project.
        load(ssh('5', id('1')));
        missing = get("/study/missing");
        assertThat(missing.get("scenarioTime").asString()).isEqualTo(T1);
        assertThat(missing.get("profiles")).isEmpty();
        assertThat(missing.get("models")).isEmpty();
        assertThat(missing.get("outdated").toString()).isEqualTo("[{\"data\":\"" + SSH + "\",\"uses\":[\"" + GRAPH + "\"]}]");
        assertThat(missing.get("withoutValues").toString()).contains("aaaaaaaa-0000-4000-8000-000000000001", "\"profile\":\"SSH\"");
        assertThat(withoutValues(missing)).containsExactly("EnergyConsumer 1");
        for (var start : List.of("", "&start=SSH")) {
            var context = context("scenarioTime=" + T1 + start);
            assertThat(context.get("missing")).as(start).isEmpty();
            assertThat(context.get("models")).as(start).hasSize(2);
        }

        insert(SSH, LOAD.formatted(1) + " a cim:EnergyConsumer ; cim:EnergyConsumer.p 10 ; cim:EnergyConsumer.q 1", "");
        missing = get("/study/missing");
        assertThat(missing.get("isComplete").asBoolean()).isTrue();
        assertThat(missing.get("withoutValues")).isEmpty();

        var calculation = made("/calculations?scenarioTime=" + T1 + mas(NORTH), "{\"module\":\"test\",\"parameters\":{}}");
        var path = "/calculations/" + calculation.get("id").asString();
        for (int i = 0; get(path).get("status").asString().matches("WAITING|QUEUED|CALCULATING"); i++) {
            assertThat(i).isLessThan(200);
            Thread.sleep(50);
        }
        assertThat(get(path).get("status").asString()).isEqualTo("DONE");
        assertThat(get("/context?branch=" + calculation.get("branch").asString() + "&scenarioTime=" + T1).get("models").toString()).contains("cgmes:model:SV");

        // The equipment has no time of its own, and nobody exported this content before.
        var file = equipment();
        assertThat(Instant.parse(value(file, "scenarioTime"))).isEqualTo(Instant.parse(START));
        assertThat(Instant.parse(value(file, "created"))).isAfter(Instant.parse("2026-06-01T00:00:00Z"));
        assertThat(value(file, "Supersedes")).isEqualTo("urn:uuid:" + id('1'));
        assertThat(value(file, "version")).isEqualTo("2");
        assertThat(equipment()).isEqualTo(file);
    }

    // [utest->dsn~missing-inputs~3]
    @Test
    void theListOfTheObjectsHasALimit() throws Exception {
        load(eq('1', T1, 1, "one"));
        insert(GRAPH, LOAD.formatted(1) + " a cim:EnergyConsumer . " + LOAD.formatted(2) + " a cim:EnergyConsumer . " + LOAD.formatted(3) + " a cim:EnergyConsumer", "");
        load(model(EQ, "CoreEquipment", SOUTH, T1, 1, "south"));
        dataset = study("", "");
        load(ssh('5', id('1')));
        // The south has no SSH, thus only the objects of the north are in the list.
        var both = get("/study/missing");
        assertThat(both.get("profiles").toString()).isEqualTo("[{\"mas\":\"" + SOUTH + "\",\"profile\":\"SSH\"}]");
        assertThat(withoutValues(both)).containsExactly("EnergyConsumer 3");
        var loads = get("/study/missing?mas=" + encode(NORTH)).get("withoutValues").get(0);
        assertThat(loads.get("count").asInt()).isEqualTo(3);
        assertThat(loads.get("objects")).hasSize(2);
        assertProblem(send("GET", "/" + dataset + "/study/missing?start=SSH", null), "invalid", "mas and scenarioTime");
    }

    // [utest->dsn~study-whole-period~1]
    // [utest->dsn~study-known-versions~2]
    @Test
    void aFileForTheWholeStudyIsANewVersionOfTheCopy() throws Exception {
        load(eq('1', T1, 1, "one"));
        load(eq('2', T2, 2, "two"));
        dataset = study("", "");
        assertThat(value(equipment(), "scenarioTime")).isEqualTo(T2);

        // The register of the source knows this version, but the study does not contain it.
        assertThat(models(answer("", eq('1', T1, 1, "one")), "notNewest")).containsExactly("1");
        assertThat(names("")).isEqualTo("two");
        load(ssh('5', id('1')));
        assertThat(isOutdated(SSH)).isTrue();
        answer("newest=" + encode("urn:uuid:" + id('1')), eq('1', T1, 1, "one"));
        assertThat(names("")).isEqualTo("one");
        assertThat(isOutdated(SSH)).isFalse();

        load(eq('3', T3, 3, "three"), model(EQ, "CoreEquipment", SOUTH, T1, 1, "south"));
        assertThat(names("")).isEqualTo("three");
        // Also the grid of a new authority has no time.
        assertThat(graphs()).containsExactly(GRAPH, "cgmes:model:EQ:example.org_south", SSH);
        answer("", diff('6', '3', T3, 4, "three", "four"));
        assertThat(names("")).isEqualTo("four");
    }

    /** The correction applies to the complete study. At a second time, the grid before the correction must not come back. */
    // [utest->dsn~study-whole-period~1]
    @Test
    void aCorrectedGridAppliesToAllTimes() throws Exception {
        load(eq('1', T1, 1, "wrong"));
        dataset = study("", "");
        load(ssh('5', id('1')), model(id('6'), "SteadyStateHypothesis", NORTH, T2, 1, "ssh 2", id('1')));
        answer("", eq('2', T1, 2, "corrected"));
        for (var time : List.of(T1, T2)) {
            var models = context("scenarioTime=" + time).get("models");
            assertThat(models).as(time).hasSize(2);
            assertThat(names("&scenarioTime=" + time)).as(time).isEqualTo("corrected");
        }
        assertThat(graphs()).filteredOn(graph -> graph.contains(":EQ:")).containsExactly(GRAPH);
    }

    /** The master data contains typical values. A time without data of its own uses them, and everybody can see it. */
    // [utest->dsn~substitutes~1]
    @Test
    void typicalValuesReplaceMissingTimes() throws Exception {
        assertThat(decide("{\"SSH\":{\"inMasterData\":true,\"appliesTo\":\"hourly\"}}").statusCode()).isEqualTo(201);
        load(eq('1', T1, 1, "one"), model(id('7'), "SteadyStateHypothesis", NORTH, T1, 1, "typical", id('1')));
        insert(GRAPH, LOAD.formatted(1) + " a cim:EnergyConsumer", "");
        assertThat(context("").get("models").toString()).doesNotContain("substitute");
        var typical = "cgmes:model:SSH:example.org_north";
        dataset = study("", "");
        // There is no time yet. The user can select one of the period.
        assertThat(get("/study").get("times").asInt()).isZero();
        var missing = get("/study/missing");
        assertThat(missing.get("profiles")).isEmpty();
        assertThat(missing.get("substitutes").toString()).isEqualTo("[{\"data\":\"" + typical + "\",\"mas\":\"" + NORTH + "\",\"profile\":\"SSH\"}]");
        // The typical values do not contain the new load.
        assertThat(withoutValues(missing)).containsExactly("EnergyConsumer 1");

        // A topology names the typical values. Nevertheless the data of the time has priority.
        load(ssh('5', id('1')), model(TP, "Topology", NORTH, T1, 1, "tp", id('7')));
        assertThat(get("/study").get("times").asInt()).isEqualTo(1);
        assertThat(substitutes(T1)).isEmpty();
        assertThat(get("/study/missing").get("substitutes")).isEmpty();
        assertThat(context("scenarioTime=" + T1).get("models").valueStream().map(item -> item.get("data").asString())).contains(SSH).doesNotContain(typical);
        assertThat(substitutes(T2)).containsExactly(typical);
        assertThat(get("/study/missing?scenarioTime=" + T2).get("substitutes")).hasSize(1);
        assertThat(query("SELECT ?s { GRAPH <cgmes:context> { ?s <https://arne-bdt.github.io/cimnemom/vocabulary#substitute> true } }", "&scenarioTime=" + T2)).contains(typical);
        assertThat(get("/study/missing?scenarioTime=" + T1).get("scenarioTime").asString()).isEqualTo(T1);

        // The typical values are not the data of this time. Thus a copy of other data is possible.
        made("/context/copy?scenarioTime=" + T1, "{\"scenarioTime\":\"" + T2 + "\"}");
        assertThat(substitutes(T2)).isEmpty();
    }

    private List<String> substitutes(String time) throws Exception {
        return context("scenarioTime=" + time).get("models").valueStream().filter(item -> item.path("substitute").asBoolean()).map(item -> item.get("data").asString()).toList();
    }

    /** The choices of two studies can be different. */
    // [utest->dsn~study-timed-data~2]
    @Test
    void timesDoNotGoIntoAStudyThatNeedsNone() throws Exception {
        load(eq('1', T1, 1, "one"));
        var source = dataset;
        var hours = study("", "");
        dataset = hours;
        load(ssh('5', id('1')));
        dataset = source;
        assertThat(applyTo("", "SSH", "whole-study").statusCode()).isEqualTo(201);
        assertProblem(create("x", ",\"timedData\":{\"study\":\"" + hours + "\"}", ""), "invalid", "has times for the profile SSH", "whole study");
    }

    // [utest->dsn~profile-choices~1]
    @Test
    void anImportTellsTheProfilesWithoutADecision() throws Exception {
        load(eq('1', T1, 1, "one"));
        assertThat(sparql("DELETE WHERE { GRAPH <cgmes:profile-choices> { <cgmes:schema:SSH> ?p ?o } }").statusCode()).isEqualTo(201);
        dataset = study("", "");
        assertThat(answer("", ssh('5', id('1'))).get("undecided").toString()).isEqualTo("[\"SSH\"]");
        // The data applies exactly to its time, and it is no substitute.
        assertThat(context("scenarioTime=" + T1).get("models")).hasSize(2);
        assertThat(context("scenarioTime=" + T2).get("models")).hasSize(1);
    }

    /** The source contains a change after its last import. The same file must not delete this change in the study. */
    // [utest->dsn~study-known-versions~2]
    @Test
    void theSameFileDoesNotReplaceAChange() throws Exception {
        load(eq('1', T1, 1, "one"));
        rename("hand");
        dataset = study("", "");
        assertThat(models(answer("", eq('1', T1, 1, "one")), "notNewest")).containsExactly("1");
        assertThat(names("")).isEqualTo("hand");
        assertProblem(deliver("", eq('1', T1, 9, "one")), 409, "model_conflict");
        // Only the source has the content of the base.
        dataset = study("", "");
        assertThat(deliver("", diff('6', '1', T3, 4, "one", "four")).statusCode()).isBetween(400, 409);
    }

    // [utest->dsn~study-future-grid~1]
    // [utest->dsn~kept-commits~1]
    @Test
    void aStudyOfAFutureGrid() throws Exception {
        load(eq('1', T1, 1, "one"));
        var wind = project("wind");
        insert(GRAPH, LOAD.formatted(1) + " a cim:EnergyConsumer ; cim:IdentifiedObject.name 'Wind'", "?branch=wind");
        project("hidden");
        insert(GRAPH, LOAD.formatted(2) + " a cim:EnergyConsumer ; cim:IdentifiedObject.name 'Other'", "?branch=hidden");
        var source = dataset;
        var grid = ",\"grid\":{\"projects\":[\"" + wind + "\"]}";
        assertProblem(create("x", grid, "?branch=main"), "invalid", "grid");
        dataset = study(grid, "");
        assertThat(names("")).isEqualTo("Wind one");
        var study = get("/study");
        assertThat(study.get("projects").toString()).isEqualTo("[\"" + wind + "\"]");
        assertThat(study.has("timedData")).isFalse();
        assertThat(study.has("grid")).isFalse();
        // The origin stays after the temporary branch with the calculated grid.
        dataset = source;
        var branch = made("/projects/grid", grid.replaceFirst(",\"grid\":", "")).get("branch").asString();
        discardInStore(branch);
        assertThat(names("&commit=" + study.get("sourceCommit").asString())).isEqualTo("Wind one");

        // Two projects change the same value.
        for (var name : List.of("a", "b")) {
            project(name);
            var changed = send("POST", "/" + dataset + "/update?branch=" + name, "PREFIX cim: <http://iec.ch/TC57/CIM100#> DELETE { GRAPH ?g { ?s cim:IdentifiedObject.name 'one' } } INSERT { GRAPH ?g { ?s cim:IdentifiedObject.name '"
                    + name + "' } } WHERE { GRAPH ?g { ?s cim:IdentifiedObject.name 'one' } }", "Content-Type", "application/sparql-update");
            assertThat(changed.statusCode()).as(changed.body()).isEqualTo(201);
        }
        assertProblem(create("x", ",\"grid\":{\"date\":\"2031-06-01\",\"planned\":true}", ""), 409, "model_conflict");

        // The client leaves out the project with the conflict. The study tells its title, and the date of the grid.
        var projects = made("/projects/grid", "{\"date\":\"2031-06-01\",\"planned\":true}").get("projects");
        assertThat(projects).hasSize(3);
        dataset = study(",\"grid\":{\"date\":\"2031-06-01\",\"planned\":true,\"projects\":" + projects + "}", "");
        var selected = get("/study").get("grid");
        assertThat(selected.get("date").asString()).isEqualTo("2031-06-01");
        assertThat(selected.get("leftOut")).hasSize(1);
        assertThat(selected.get("leftOut").get(0).asString()).isIn("a", "b");
        // Before all projects, the grid of a date is the grid of today. The study keeps the date.
        dataset = source;
        dataset = study(",\"grid\":{\"date\":\"2030-01-01\",\"planned\":true,\"projects\":[]}", "");
        assertThat(get("/study").get("grid").toString()).isEqualTo("{\"date\":\"2030-01-01\"}");
    }

    // [utest->dsn~study-origin-grid~1]
    @Test
    void theOriginNamesTheSelectedGrid() throws Exception {
        load(eq('1', T1, 1, "one"));
        project("wind");
        made("/version/branches", "{\"name\":\"other\",\"from\":\"main\"}");
        made("/version/tags", "{\"name\":\"v1\"}");
        var source = dataset;
        for (var expected : List.of(List.of("", "null"), List.of("?branch=wind", "{\"branch\":\"wind\",\"project\":\"wind\"}"), List.of("?branch=other", "{\"branch\":\"other\"}"), List.of("?tag=v1", "{\"tag\":\"v1\"}"))) {
            dataset = source;
            dataset = study("", expected.getFirst());
            assertThat(String.valueOf(get("/study").get("grid"))).as(expected.getFirst()).isEqualTo(expected.getLast());
        }
    }

    // [utest->dsn~study-outside-files~2]
    @Test
    void anImportTellsTheFilesOutsideOfThePeriod() throws Exception {
        load(eq('1', T1, 1, "one"));
        dataset = study("", "");
        assertThat(get("/study").get("times").asInt()).isZero();
        assertThat(answer("", ssh('5', id('1'))).has("outside")).isFalse();
        // The end is not a part of the period. A file for the whole study is never outside of it.
        var later = model(id('6'), "SteadyStateHypothesis", NORTH, "2026-01-02T00:00:00Z", 1, "ssh", id('1'));
        var answer = answer("", later, eq('2', "2026-01-03T00:30:00Z", 2, "two"));
        assertThat(models(answer, "outside")).containsExactly("6");
        assertThat(answer.get("outside").get(0).get("scenarioTime").asString()).isEqualTo("2026-01-02T00:00:00Z");
        assertThat(get("/study").get("times").asInt()).isEqualTo(2);
    }

    // [utest->dsn~study-timed-data~2]
    @Test
    void dataWithTimesComesFromADifferentStudy() throws Exception {
        load(eq('1', T1, 1, "one"));
        rename("hand");
        var source = dataset;
        project("wind");
        insert(GRAPH, LOAD.formatted(1) + " a cim:EnergyConsumer ; cim:IdentifiedObject.name 'Wind'", "?branch=wind");
        var hours = study("", "");
        dataset = hours;
        // A program makes the data for exactly the equipment of this study. Nobody exchanged this equipment.
        load(ssh('5', "x").replace("urn:uuid:x\"", GRAPH + "#" + get("/version/branches/main").get("commit").asString() + "\""));
        load(model(SV, "StateVariables", NORTH, T1, 1, "sv", id('5')));
        assertThat(isOutdated(SSH)).isFalse();

        dataset = source;
        var timed = ",\"timedData\":{\"study\":\"" + hours + "\"}";
        var same = study(timed, "");
        var planned = study(timed, "?branch=wind");
        assertProblem(create("x", ",\"timedData\":{\"study\":\"" + source + "\"}", ""), "invalid", "different study");
        assertProblem(create("x", ",\"timedData\":{\"study\":\"none\"}", ""), "invalid", "none");
        assertProblem(create("x", timed.replace("}", ",\"branch\":\"main\",\"commit\":\"" + UUID.randomUUID() + "\"}"), ""), "invalid", "branch and commit");
        assertProblem(post("/studies", "{\"name\":\"x\",\"start\":\"2026-02-01T00:00:00Z\",\"end\":\"2026-02-02T00:00:00Z\"" + timed + "}"), 404, "not_found");

        dataset = same;
        assertThat(graphs()).containsExactly(GRAPH, SSH);
        assertThat(isOutdated(SSH)).isFalse();
        assertThat(get("/study/missing").get("isComplete").asBoolean()).isTrue();
        assertThat(get("/study").get("timedData").get("study").asString()).isEqualTo(hours);
        dataset = planned;
        assertThat(names("")).isEqualTo("Wind hand");
        assertThat(isOutdated(SSH)).isTrue();
        assertThat(get("/study/missing").get("models")).isEmpty();
        // The entry of the register came with the data.
        assertThat(deliver("", ssh('5', "x").replace("urn:uuid:x\"", GRAPH + "#" + get("/version/branches/main").get("commit").asString() + "\"")).statusCode()).isBetween(200, 409);
    }

    // [utest->dsn~rule-sets~4]
    @Test
    void aGateTellsTheTypeOfItsDatasets() throws Exception {
        load(eq('1', T1, 1, "one"));
        var gate = "{\"name\":\"%s\",\"title\":\"%s\",\"gate\":true,\"profiles\":true%s}";
        var rules = "{\"rules\":[" + gate.formatted("grid", "Grid", ",\"appliesTo\":\"MASTER_DATA\"") + "," + gate.formatted("flow", "Flow", ",\"appliesTo\":\"STUDY\",\"needs\":[\"SSH\"]")
                + "," + gate.formatted("all", "All", "") + "]}";
        assertThat(send("PUT", "/" + dataset + "/rule-sets", rules, "Content-Type", JSON).statusCode()).isEqualTo(201);
        assertThat(get("/gates").get("gates").findValuesAsString("name")).containsExactly("all", "grid");
        assertProblem(send("PUT", "/" + dataset + "/rule-sets", rules.replace("STUDY", "OTHER"), "Content-Type", JSON), 400, "invalid");
        dataset = study("", "");
        // The study contains all sets. Thus a user can see and change them.
        assertThat(get("/rule-sets").get("rules").valueStream().map(rule -> rule.get("name").asString() + " " + rule.get("appliesTo").asString("-")).toList()).containsExactly("all -", "flow STUDY", "grid MASTER_DATA");
        var gates = get("/gates").get("gates");
        assertThat(gates.valueStream().map(item -> item.get("name").asString()).toList()).containsExactly("all", "flow");
        assertThat(gates.toString()).contains("\"missing\":[\"SSH\"]");
    }

    /** Two datasets with master data can have different permissions. */
    // [utest->dsn~study-timed-data~2]
    @Test
    void dataWithTimesNeverComesFromOtherMasterData() throws Exception {
        load(eq('1', T1, 1, "one"));
        var hours = study("", "");
        dataset = hours;
        load(ssh('5', id('1')));
        make("MASTER_DATA");
        load(eq('1', T1, 1, "one"));
        assertProblem(create("x", ",\"timedData\":{\"study\":\"" + hours + "\"}", ""), "invalid", "different study of the same master data");
    }

    /** The receivers of the master data already have an export that is newer than the last import. */
    // [utest->dsn~study-known-versions~2]
    // [utest->dsn~study-export~5]
    @Test
    void theExportNamesTheLastExchangedModelOfTheSource() throws Exception {
        load(eq('1', T1, 1, "one"));
        rename("two");
        var second = send("GET", "/" + dataset + "/cimxml", null).body();
        assertThat(second).isNotEmpty();
        var exported = get("/models").valueStream().filter(item -> item.toString().contains(GRAPH)).findFirst().orElseThrow().get("exchanged").get(0);
        assertThat(exported.get("type").asString()).isEqualTo("EXPORT");
        // A version of a project is not the one that the receivers have.
        project("wind");
        insert(GRAPH, LOAD.formatted(1) + " a cim:EnergyConsumer", "?branch=wind");
        assertThat(send("GET", "/" + dataset + "/cimxml?branch=wind", null).statusCode()).isEqualTo(200);
        rename("three");
        dataset = study("", "");
        assertThat(value(equipment(), "Supersedes")).isEqualTo(exported.get("model").asString());
        rename("four");
        assertThat(value(equipment(), "version")).isEqualTo("5");
        // The next version of the supplier still replaces the copy.
        assertThat(answer("", eq('2', T1, 2, "delivery", supersedes('1'))).has("notNewest")).isFalse();
        assertThat(names("")).isEqualTo("delivery");
    }
}
