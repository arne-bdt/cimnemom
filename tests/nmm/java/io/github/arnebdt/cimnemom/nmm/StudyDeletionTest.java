package io.github.arnebdt.cimnemom.nmm;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/** The update of the web interface that deletes an object at all times of a study. */
class StudyDeletionTest extends PermissionTestBase {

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
        json(as(ADMIN, "PUT", "/" + dataset + "/time-resolutions", "{\"profiles\":{\"EQ\":\"global\",\"SSH\":\"hourly\",\"SV\":\"hourly\",\"TP\":\"hourly\"}}", "Content-Type", JSON));
        var name = "study-" + UUID.randomUUID();
        json(as(BOSS, "POST", "/" + dataset + "/scenarios", "{\"name\":\"" + name + "\",\"start\":\"2026-01-01T00:00:00Z\",\"end\":\"" + time(hours) + "\"}", "Content-Type", JSON));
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

    // [utest->dsn~ui-study-deletion~1]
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

    // [utest->dsn~ui-study-deletion~1]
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

    // [utest->dsn~ui-study-deletion~1]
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

    // [utest->dsn~ui-study-deletion~1]
    @Test
    void aLaterCommitStopsTheDeletion() throws Exception {
        grantAll(null, null);
        study(2);
        var start = head();
        json(update(BOSS, "main", insert(graph("SSH", 1), UUID.randomUUID().toString())));
        assertProblem(delete(BOSS, 2, start), 412, "precondition_failed");
    }
}
