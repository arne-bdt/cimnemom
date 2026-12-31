package io.github.arnebdt.cimnemom.nmm;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;

/** If a limit rejects a request, the message tells the administrator which setting to change. */
// [utest->dsn~capability-limits~1]
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm", "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0",
        "nmm.comparisons.max-statements=3", "nmm.comparisons.cache-statements=1", "nmm.comparisons.kept=1", "nmm.events.max-clients=1", "nmm.events.heartbeat=100ms", "nmm.events.longest=1s",
        "nmm.projects.max-needs=1", "nmm.projects.check-threads=3", "nmm.projects.rule-threads=2", "nmm.projects.future-grids=1", "nmm.project-interval=100ms",
        "nmm.cache.commits=1", "nmm.cache.revisions=1", "nmm.cache.profiles=1", "nmm.cache.schemas=1", "nmm.cache.rule-sets=1", "nmm.cache.roles=1",
        "nmm.cache.missing-objects=1", "nmm.cache.query-texts=1B"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SmallLimitsTest extends GridTestBase {

    private static final String JSON = "application/json";

    private void add(String subject, int number) throws Exception {
        var text = new StringBuilder("PREFIX cim: <http://iec.ch/TC57/CIM100#> INSERT DATA { GRAPH <cgmes:model:EQ:example.org_north:20260101T003000Z> { ");
        for (int i = 0; i < number; i++) {
            text.append("<urn:uuid:").append(subject).append("> cim:IdentifiedObject.description \"").append(i).append("\" . ");
        }
        assertThat(send("POST", "/" + dataset + "/update", text.append("} }").toString(), "Content-Type", "application/sparql-update").statusCode()).isEqualTo(201);
    }

    private String commit() throws Exception {
        return id(send("GET", "/" + dataset + "/context?" + mas(NORTH), null));
    }

    @Test
    void aComparisonThatIsTooLargeNamesItsSetting() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var first = commit();
        add("a", 3);
        var path = "/" + dataset + "/context/differences?" + mas(NORTH) + "&with=" + encode("commit=" + first + mas(NORTH));
        // The cache keeps the newest result, also if it is larger than the cache.
        for (int i = 0; i < 2; i++) {
            assertThat(send("GET", path, null).statusCode()).isEqualTo(200);
        }
        add("b", 1);
        var rejected = send("GET", path, null);
        assertProblem(rejected, 413, "too_large");
        assertThat(rejected.body()).contains("more than 3 different statements", "nmm.comparisons.max-statements");
    }

    // [utest->dsn~name-growth~3]
    @Test
    void doesNotReadAFileWhoseNamesGrow() throws Exception {
        // The reader of XML has its own limit for one name. Thus the file needs many of them.
        var file = model(EQ, "CoreEquipment", NORTH, T1, 1, "eq").replace("<rdf:RDF ", "<rdf:RDF xmlns:a=\"urn:" + "x".repeat(900) + "\" ")
                .replace("</rdf:RDF>", "<cim:Breaker rdf:about=\"#_" + UUID.randomUUID() + "\">" + "<a:b>1</a:b>".repeat(60_000) + "</cim:Breaker></rdf:RDF>");
        var rejected = send("POST", "/" + dataset + "/cimxml", file, "Content-Type", "application/xml");
        assertProblem(rejected, 400, "invalid");
        assertThat(rejected.body()).contains("access.max-name-growth");
    }

    // [utest->dsn~log-warnings~2]
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void writesOnlyTheFirstWarningsAboutAFile(CapturedOutput output) throws Exception {
        var bad = IntStream.range(0, 3000).mapToObj(i -> "urn:x:%zz" + i).toList();
        send("POST", "/" + dataset + "/cimxml", model(EQ, "CoreEquipment", NORTH, T1, 1, "eq").replace("</rdf:RDF>",
                bad.stream().map(name -> "<cim:Breaker rdf:about=\"#_" + name.replace(":", "") + "\"/>").collect(Collectors.joining("", "", "</rdf:RDF>"))), "Content-Type", "application/xml");
        assertThat(output.getAll().lines().filter(line -> line.contains("%zz")).count()).isBetween(1L, 110L);
        send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:warnings"),
                bad.stream().map(name -> "<" + name + "> a <http://www.w3.org/ns/shacl#NodeShape> .").collect(Collectors.joining("\n")), "Content-Type", TURTLE);
        send("POST", "/" + dataset + "/sparql", bad.stream().collect(Collectors.joining("> <", "SELECT * { VALUES ?v { <", "> } }")), "Content-Type", "application/sparql-query");
        assertThat(output.getAll().lines().filter(line -> line.contains("%zz")).count()).isLessThan(500);
    }

    @Test
    void theClientsForMessagesHaveALimit() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var request = request("GET", "/" + dataset + "/context/events?" + mas(NORTH), new byte[0]);
        try (var events = new EventStream(client, request)) {
            assertThat(events.next()).contains("event:start");
            var rejected = send("GET", "/" + dataset + "/context/events?" + mas(NORTH), null);
            assertThat(rejected.statusCode()).isEqualTo(503);
            assertThat(rejected.body()).contains("nmm.events.max-clients");
            // The limit applies to all types of messages together.
            var runs = send("GET", "/runs/events", null);
            assertThat(runs.statusCode()).isEqualTo(503);
            assertThat(runs.body()).contains("nmm.events.max-clients");
        }
        // After its longest time, the service ends a connection. Then the next client gets its place.
        for (int i = 0; ; i++) {
            try (var events = new EventStream(client, request)) {
                if (events.next().contains("event:start")) {
                    return;
                }
            } catch (AssertionError | java.io.IOException e) {
                assertThat(i).as(e.toString()).isLessThan(50);
            }
            Thread.sleep(200);
        }
    }

    @Test
    void theProjectsHaveALimitForTheirNeeds() throws Exception {
        make("MASTER_DATA");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var ids = new java.util.ArrayList<String>();
        for (var name : List.of("a", "b", "c")) {
            var answer = send("POST", "/" + dataset + "/projects", "{\"title\":\"" + name + "\",\"branch\":\"" + name + "\",\"target\":\"2030-01-01\"}", "Content-Type", JSON);
            assertThat(answer.statusCode()).as(answer.body()).isEqualTo(201);
            ids.add(tools.jackson.databind.json.JsonMapper.shared().readTree(answer.body()).get("id").asString());
        }
        var rejected = send("POST", "/" + dataset + "/projects/" + ids.get(2), "{\"needs\":[\"" + ids.get(0) + "\",\"" + ids.get(1) + "\"]}", "Content-Type", JSON);
        assertProblem(rejected, 400, "invalid");
        assertThat(rejected.body()).contains("1 other projects at most", "nmm.projects.max-needs");
        // More than one thread compares the projects.
        for (var id : ids) {
            for (int i = 0; send("GET", "/" + dataset + "/projects/" + id, null).body().contains("\"isWaiting\":true"); i++) {
                assertThat(i).isLessThan(100);
                Thread.sleep(50);
            }
        }
    }
}
