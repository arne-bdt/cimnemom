package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.validation.Validations;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** A dataset with shapes and rule sets, without a login. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm",
        "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class ValidationTestBase extends GridTestBase {

    static final String LOAD = "<cim:EnergyConsumer rdf:about=\"#_%s\"><cim:EnergyConsumer.p>%s</cim:EnergyConsumer.p><cim:EnergyConsumer.q>1</cim:EnergyConsumer.q></cim:EnergyConsumer></rdf:RDF>";
    /** The target is a class without own objects. Only the schema tells that a breaker is a switch. */
    static final String NAMES = """
            @prefix sh: <http://www.w3.org/ns/shacl#> . @prefix cim: <http://iec.ch/TC57/CIM100#> . @prefix : <http://example.org/> .
            :Switch a sh:NodeShape ; sh:targetClass cim:Switch ; sh:property :Name .
            :Name a sh:PropertyShape ; sh:path cim:IdentifiedObject.name ; sh:pattern "^good" ; sh:message "The name is bad." .
            """;

    static String ssh(String id, int version, String... values) {
        var document = model(id, "SteadyStateHypothesis", NORTH, T1, version, "ssh", EQ);
        for (int i = 0; i < values.length; i++) {
            document = document.replace("</rdf:RDF>", LOAD.formatted(id((char) ('a' + i)), values[i]));
        }
        return document;
    }

    static String eq(String name) {
        return model(EQ, "CoreEquipment", NORTH, T1, 1, name);
    }

    void putShapes(String name, String turtle) throws Exception {
        assertThat(send("PUT", "/" + dataset + "/data?graph=" + encode("cgmes:shapes:" + name), turtle, "Content-Type", TURTLE).statusCode()).isEqualTo(201);
    }

    void putSshShapes() throws Exception {
        putShapes("SSH456", Files.readString(Path.of("tests/nmm/resources/shapes/cgmes-3.0/61970-456_SteadyStateHypothesis-AP-Con-Complex-SHACL.ttl")));
    }

    HttpResponse<String> setRules(String rule) throws Exception {
        return send("PUT", "/" + dataset + "/rule-sets", "{\"rules\":[" + rule + "]}", "Content-Type", "application/json");
    }

    void requireRules(String rule) throws Exception {
        var response = setRules(rule);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isBetween(200, 299);
        return JsonMapper.shared().readTree(response.body());
    }

    /** Wait for the end of all validations of a commit. */
    JsonNode validations(String commit) throws Exception {
        for (int i = 0; ; i++) {
            var found = json(send("GET", "/" + dataset + "/validations?commit=" + commit, null));
            boolean isDone = !found.isEmpty();
            for (var item : found) {
                isDone &= !item.get("status").asString().matches("QUEUED|RUNNING");
            }
            if (isDone) {
                return found;
            }
            assertThat(i).as(found.toString()).isLessThan(200);
            Thread.sleep(50);
        }
    }

    String rename(String name) {
        return "PREFIX cim: <http://iec.ch/TC57/CIM100#> DELETE { GRAPH <cgmes:model:EQ> { ?s cim:IdentifiedObject.name ?n } } INSERT { GRAPH <cgmes:model:EQ> { ?s cim:IdentifiedObject.name \""
                + name + "\" } } WHERE { GRAPH <cgmes:model:EQ> { ?s cim:IdentifiedObject.name ?n } }";
    }

    HttpResponse<String> rename(String branch, String name) throws Exception {
        return send("POST", "/" + dataset + "/update?branch=" + encode(branch) + mas(NORTH), rename(name), "Content-Type", "application/sparql-update");
    }

    String head() throws Exception {
        return json(send("GET", "/" + dataset + "/version/branches/main", null)).get("commit").asString();
    }

    String edit() throws Exception {
        return json(send("POST", "/" + dataset + "/version/branches", "{\"temporary\":true}", "Content-Type", "application/json")).get("name").asString();
    }

    HttpResponse<String> save(String branch) throws Exception {
        return send("POST", "/" + dataset + "/version/merge", "{\"into\":\"main\",\"from\":\"" + branch + "\"}", "Content-Type", "application/json");
    }

    /** Let the validations wait until the test calls countDown. */
    static CountDownLatch stopWorkers(Validations validations) throws Exception {
        var workers = (ThreadPoolExecutor) ReflectionTestUtils.getField(validations, "workers");
        var stopped = new CountDownLatch(workers.getCorePoolSize());
        var next = new CountDownLatch(1);
        for (int i = 0; i < workers.getCorePoolSize(); i++) {
            workers.execute(() -> {
                stopped.countDown();
                try {
                    next.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        assertThat(stopped.await(30, TimeUnit.SECONDS)).isTrue();
        return next;
    }
}
