package io.github.arnebdt.cimnemom.nmm;

import java.io.ByteArrayInputStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** The update of the web interface that deletes an object at all times of a study. */
class StudyDeletionTest extends PermissionTestBase {

    @Override
    String type() {
        return "STUDY";
    }

    private static final String BREAKER = "urn:uuid:b1111111-1111-4111-8111-111111111111";
    private static final String OTHER = "urn:uuid:60000000-0000-4000-8000-000000000002";
    private static final Instant START = Instant.parse("2026-01-01T00:30:00Z");

    private static Instant time(int hour) {
        return START.plusSeconds(3600L * hour);
    }

    private static String graph(String profile, int hour) {
        return "cgmes:model:" + profile + ":example.org_north:" + time(hour).toString().replaceAll("[-:]", "");
    }

    /** A model with two objects. The second one must stay. */
    private static String two(String id, String profile, int hour, String name, String... needs) {
        return model(id, profile, NORTH, time(hour).toString(), 1, name, needs)
                .replace("</cim:Breaker>", "</cim:Breaker><cim:Breaker rdf:about=\"" + OTHER + "\"><cim:IdentifiedObject.name>other</cim:IdentifiedObject.name></cim:Breaker>");
    }

    /** A study with one EQ for all times, with one SSH for each hour, and with results for the second hour. */
    private void study(int hours) throws Exception {
        var models = new ArrayList<>(List.of(two(EQ, "CoreEquipment", 0, "eq")));
        for (int hour = 0; hour < hours; hour++) {
            var ssh = hour == 1 ? SSH2 : UUID.randomUUID().toString();
            models.add(two(ssh, "SteadyStateHypothesis", hour, "ssh " + hour, EQ));
        }
        if (hours > 1) {
            models.add(two(TP, "Topology", 1, "tp", SSH2));
            models.add(two(SV, "StateVariables", 1, "sv", TP, SSH2));
        }
        token = BOSS;
        load(models.toArray(String[]::new));
        json(as(ADMIN, "PATCH", "/" + dataset + "/profile-choices", "{\"profiles\":{\"EQ\":{\"appliesTo\":\"daily\"},\"SSH\":{\"appliesTo\":\"hourly\"},\"SV\":{\"appliesTo\":\"hourly\"},\"TP\":{\"appliesTo\":\"hourly\"}}}", "Content-Type", JSON));
        var name = "study-" + UUID.randomUUID();
        json(as(BOSS, "POST", "/" + dataset + "/studies", "{\"name\":\"" + name + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"" + time(hours) + "\"}", "Content-Type", JSON));
        dataset = name;
    }

    /** The first hour is the context of the user. The rule applies to all other hours. */
    private static String deletion(int hours) {
        var context = Stream.of("EQ", "SSH").map(profile -> "DELETE { GRAPH <" + graph(profile, 0) + "> { <" + BREAKER + "> ?p ?v } } WHERE { GRAPH <" + graph(profile, 0)
                + "> { <" + BREAKER + "> ?p ?v } }").collect(Collectors.joining(" ;\n"));
        return hours == 1 ? context : context + " ;\nDELETE { GRAPH ?graph { ?object ?property ?value } } WHERE {\n VALUES ?object { <" + BREAKER + "> }\n "
                + IntStream.range(1, hours).mapToObj(hour -> "{ GRAPH <" + graph("SSH", hour) + "> { ?object ?property ?value } BIND(<" + graph("SSH", hour) + "> AS ?graph) }")
                .collect(Collectors.joining(" UNION ")) + "\n}";
    }

    /** All statements of the models, without the information about them. */
    private List<String> statements(String user) throws Exception {
        var response = as(user, "GET", "/" + dataset + "/data", null, "Accept", "application/n-quads");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return Arrays.stream(response.body().split("\n")).filter(line -> line.contains("<cgmes:model:")).filter(line -> !line.contains("model-info")).sorted().toList();
    }

    private HttpResponse<String> delete(String user, int hours, String head) throws Exception {
        return as(user, "POST", "/" + dataset + "/update?branch=main", deletion(hours), "Content-Type", "application/sparql-update", "If-Match", "\"" + head + "\"");
    }

    private String head() throws Exception {
        return json(as(BOSS, "GET", "/" + dataset + "/version/branches/main", null)).get("commit").asString();
    }

    private JsonNode entry(String graph) throws Exception {
        for (var entry : json(as(BOSS, "GET", "/" + dataset + "/models", null))) {
            if (entry.get("data").get("data").asString().equals(graph)) {
                return entry;
            }
        }
        throw new AssertionError(graph);
    }

    private void grantAll(String profile, String operations) throws Exception {
        var entries = new ArrayList<>(Stream.of("EQ", "SSH", "TP", "SV").map(name -> entry("user:boss", "*", name, ALL, true)).toList());
        entries.add(entry("user:max", "*", "EQ", ALL, true));
        if (profile != null) {
            entries.add(entry("user:max", "*", profile, operations, true));
        }
        grant(entries(entries.toArray(String[]::new)));
    }

    // [utest->dsn~ui-study-deletion~2]
    @ParameterizedTest
    @ValueSource(ints = {1, 2, 168})
    void oneCommitDeletesTheObjectAtAllTimesAndAnUndoBringsItBack(int hours) throws Exception {
        grantAll(null, null);
        study(hours);
        var before = statements(BOSS);
        var result = Stream.of("TP", "SV").map(profile -> "<" + graph(profile, 1) + ">").toList();
        var gone = before.stream().filter(line -> line.startsWith("<" + BREAKER + ">") && result.stream().noneMatch(line::contains)).toList();
        // The object has its class and two values in each graph.
        assertThat(gone).hasSize(3 * (hours + 1));

        var start = head();
        var commit = json(delete(BOSS, hours, start));
        assertThat(commit.get("parents").get(0).asString()).isEqualTo(start);
        assertThat(StreamSupport.stream(commit.get("graphs").spliterator(), false).filter(graph -> graph.asString().startsWith("cgmes:model:")).count()).isEqualTo(hours + 1);
        assertThat(statements(BOSS)).isEqualTo(before.stream().filter(line -> !gone.contains(line)).toList());
        if (hours > 1) {
            // The results did not change. Thus the service still knows that they are out of date.
            assertThat(entry(graph("SV", 1)).get("result").asBoolean()).isTrue();
            assertThat(entry(graph("SV", 1)).get("data").get("outdated").asBoolean()).isTrue();
            assertThat(json(as(BOSS, "GET", "/" + dataset + "/context?scenarioTime=" + time(1), null)).get("models").toString()).doesNotContain(graph("SV", 1));
        }

        json(as(BOSS, "POST", "/" + dataset + "/version/revert", "{\"branch\":\"main\",\"commit\":\"" + commit.get("id").asString() + "\"}", "Content-Type", JSON));
        assertThat(statements(BOSS)).isEqualTo(before);
    }

    // [utest->dsn~ui-study-deletion~2]
    @Test
    void aMissingPermissionForOneGraphStopsTheCompleteDeletion() throws Exception {
        grantAll("SSH", "[\"READ\",\"UPDATE\",\"CREATE\"]");
        study(3);
        var before = statements(BOSS);
        var start = head();
        var response = delete(MANAGER, 3, start);
        assertDenied(response);
        assertThat(response.body()).contains("permission DELETE", "cgmes:model:SSH");
        assertThat(head()).isEqualTo(start);
        assertThat(statements(BOSS)).isEqualTo(before);
    }

    // [utest->dsn~ui-study-deletion~2]
    @Test
    void aUserLearnsNothingAboutHiddenData() throws Exception {
        grantAll(null, null);
        study(3);
        // The page of this user knows only the EQ, thus the update contains no other graph.
        assertThat(as(MANAGER, "GET", "/" + dataset + "/models", null).body()).contains(graph("EQ", 0)).doesNotContain("SSH");
        assertThat(statements(MANAGER)).isNotEmpty().allMatch(line -> line.contains("<" + graph("EQ", 0) + ">"));
        var update = deletion(1).split(" ;\n")[0];
        var response = as(MANAGER, "POST", "/" + dataset + "/update?branch=main", update, "Content-Type", "application/sparql-update");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        assertThat(response.body()).doesNotContain("SSH");
        assertThat(statements(BOSS).stream().filter(line -> line.startsWith("<" + BREAKER + ">")).toList()).isNotEmpty().allMatch(line -> !line.contains("<" + graph("EQ", 0) + ">"));
        // A request that names the hidden data gets the same answer as for data that does not exist.
        assertDenied(delete(MANAGER, 3, head()));
        assertDenied(as(MANAGER, "POST", "/" + dataset + "/update?branch=main", deletion(3).replace("SSH", "SSI"), "Content-Type", "application/sparql-update"));
    }

    // [utest->dsn~ui-study-deletion~2]
    @Test
    void aLaterCommitStopsTheDeletion() throws Exception {
        grantAll(null, null);
        study(2);
        var start = head();
        json(update(BOSS, "main", insert(graph("SSH", 1), UUID.randomUUID().toString())));
        assertProblem(delete(BOSS, 2, start), 412, "precondition_failed");
    }

    /** The working data without the results */
    private List<String> inputs() throws Exception {
        return statements(BOSS).stream().filter(line -> line.contains("<cgmes:model:EQ:") || line.contains("<cgmes:model:SSH:")).toList();
    }

    // [utest->dsn~ui-study-deletion~2]
    @ParameterizedTest
    @ValueSource(strings = {"", "?difference=true", "?difference=true&from=first"})
    void anExportAfterTheDeletionContainsNoRestOfTheObject(String form) throws Exception {
        grantAll(null, null);
        study(4);
        // The object does not exist at one of the times. The deletion also accepts this.
        json(update(BOSS, "main", "DELETE WHERE { GRAPH <" + graph("SSH", 2) + "> { <" + BREAKER + "> ?p ?v } }"));
        json(delete(BOSS, 4, head()));
        var expected = inputs();
        assertThat(expected).isNotEmpty().noneMatch(line -> line.contains(BREAKER));

        var archive = client.send(request("GET", "/" + dataset + "/study/cimxml" + form, new byte[0]), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(archive.statusCode()).isEqualTo(200);
        try (var zip = new ZipInputStream(new ByteArrayInputStream(archive.body()))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                assertThat(new String(zip.readAllBytes(), StandardCharsets.UTF_8)).as(entry.getName()).doesNotContain(BREAKER.substring("urn:uuid:".length()));
            }
        }
        dataset = "copy-" + UUID.randomUUID();
        assertThat(as(ADMIN, "PUT", "/datasets/" + dataset + "?type=STUDY", "").statusCode()).isEqualTo(201);
        token = BOSS;
        var loaded = load(archive.body(), "application/zip");
        assertThat(loaded.statusCode()).as(loaded.body()).isEqualTo(201);
        assertThat(inputs()).isEqualTo(expected);
    }

    /** A study has no protected branch. But each user who saves the deletion needs the permission for all of its data. */
    // [utest->dsn~ui-study-deletion~2]
    @Test
    void aMergeOfTheDeletionNeedsThePermissionForEachProfile() throws Exception {
        grantAll("SSH", "[\"READ\",\"UPDATE\",\"CREATE\"]");
        study(3);
        var before = statements(BOSS);
        assertThat(as(BOSS, "POST", "/" + dataset + "/version/branches", "{\"name\":\"close\",\"from\":\"main\"}", "Content-Type", JSON).statusCode()).isEqualTo(201);
        json(as(BOSS, "POST", "/" + dataset + "/update?branch=close", deletion(3), "Content-Type", "application/sparql-update"));
        assertDenied(merge(MANAGER, "close", "main"));
        assertThat(statements(BOSS)).isEqualTo(before);
        json(merge(BOSS, "close", "main"));
        assertThat(inputs()).isNotEmpty().noneMatch(line -> line.contains(BREAKER));
    }

    /** The web interface asks the user about both cases, because the result must not contain values without their object. */
    // [utest->dsn~ui-study-deletion~2]
    @Test
    void aMergeFindsAChangeAtADifferentTimeButNotANewObjectThere() throws Exception {
        grantAll(null, null);
        study(3);
        json(update(BOSS, "main", "DELETE WHERE { GRAPH <" + graph("SSH", 2) + "> { <" + BREAKER + "> ?p ?v } }"));
        assertThat(as(BOSS, "POST", "/" + dataset + "/version/branches", "{\"name\":\"close\",\"from\":\"main\"}", "Content-Type", JSON).statusCode()).isEqualTo(201);
        json(as(BOSS, "POST", "/" + dataset + "/update?branch=close", deletion(3), "Content-Type", "application/sparql-update"));
        json(update(BOSS, "main", "INSERT DATA { GRAPH <" + graph("SSH", 1) + "> { <" + BREAKER + "> <urn:p> 1 } }"));
        var response = merge(BOSS, "close", "main");
        assertProblem(response, 409, "merge_conflict");
        assertThat(conflicts(response)).allMatch(graph -> graph.equals(graph("SSH", 1)));

        json(update(BOSS, "main", "DELETE DATA { GRAPH <" + graph("SSH", 1) + "> { <" + BREAKER + "> <urn:p> 1 } }"));
        json(update(BOSS, "main", "INSERT DATA { GRAPH <" + graph("SSH", 2) + "> { <" + BREAKER + "> <urn:p> 1 } }"));
        json(merge(BOSS, "close", "main"));
        assertThat(inputs().stream().filter(line -> line.contains(BREAKER))).singleElement().asString().contains(graph("SSH", 2));
    }

    private JsonNode contextOf(int hour) throws Exception {
        return json(as(BOSS, "GET", "/" + dataset + "/context?scenarioTime=" + time(hour), null));
    }

    private List<String> results() throws Exception {
        return statements(BOSS).stream().filter(line -> line.contains("<cgmes:model:TP:") || line.contains("<cgmes:model:SV:")).toList();
    }

    /** The user looks at the hour with the results. They stay, and nobody sees them as current. */
    // [utest->dsn~ui-study-deletion~2]
    @Test
    void theResultsAtTheSelectedTimeAreOutOfDate() throws Exception {
        grantAll(null, null);
        study(3);
        var sv = graph("SV", 1);
        assertThat(contextOf(1).get("models").toString()).contains(sv, graph("TP", 1));
        var results = results();
        assertThat(results).anyMatch(line -> line.contains(BREAKER));
        var commit = json(delete(BOSS, 3, head()));
        assertThat(results()).isEqualTo(results);
        assertThat(contextOf(1).get("models").toString()).doesNotContain(sv, graph("TP", 1));
        assertThat(contextOf(1).get("leftOut").toString()).contains(sv, graph("TP", 1));
        assertThat(entry(sv).get("data").get("outdated").asBoolean()).isTrue();
        // The undo brings back the revisions of the inputs. The results were made for exactly this data.
        json(as(BOSS, "POST", "/" + dataset + "/version/revert", "{\"branch\":\"main\",\"commit\":\"" + commit.get("id").asString() + "\"}", "Content-Type", JSON));
        assertThat(results()).isEqualTo(results);
        assertThat(entry(sv).get("data").get("outdated").asBoolean()).isFalse();
        assertThat(contextOf(1).get("models").toString()).contains(sv, graph("TP", 1));

        // The button on the page with the changes sends the opposite statements. This makes new revisions of the inputs.
        var inputs = inputs();
        json(delete(BOSS, 3, head()));
        var opposite = inputs.stream().filter(line -> line.startsWith("<" + BREAKER + ">")).map(line -> line.replaceFirst(" <(cgmes:model:[^>]*)> \\.$", " | $1"))
                .map(line -> line.split(" \\| ")).map(parts -> "GRAPH <" + parts[1] + "> { " + parts[0] + " }").collect(Collectors.joining("\n", "INSERT DATA {\n", "\n}"));
        json(update(BOSS, "main", opposite));
        assertThat(inputs()).isEqualTo(inputs);
        assertThat(results()).isEqualTo(results);
        assertThat(entry(sv).get("data").get("outdated").asBoolean()).isTrue();
    }

    // [utest->dsn~ui-study-deletion~2]
    @Test
    void aNewResultInTheTargetBranchIsNoConflict() throws Exception {
        grantAll(null, null);
        study(3);
        assertThat(as(BOSS, "POST", "/" + dataset + "/version/branches", "{\"name\":\"close\",\"from\":\"main\"}", "Content-Type", JSON).statusCode()).isEqualTo(201);
        json(as(BOSS, "POST", "/" + dataset + "/update?branch=close", deletion(3), "Content-Type", "application/sparql-update"));
        token = BOSS;
        load(model(id('9'), "StateVariables", NORTH, time(1).toString(), 2, "sv new", TP, SSH2));
        assertThat(contextOf(1).get("models").toString()).contains(graph("SV", 1));
        json(merge(BOSS, "close", "main"));
        assertThat(results().toString()).contains("sv new");
        assertThat(entry(graph("SV", 1)).get("data").get("outdated").asBoolean()).isTrue();
        assertThat(contextOf(1).get("models").toString()).doesNotContain(graph("SV", 1));
    }

    /** The names of the graphs with a conflict */
    private static List<String> conflicts(HttpResponse<String> response) {
        var names = JsonMapper.shared().readTree(response.body()).get("conflicts").findValuesAsString("graph");
        assertThat(names).isNotEmpty();
        return names;
    }
}
