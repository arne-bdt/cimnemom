package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.nmm.exchange.FileReading;
import io.github.arnebdt.cimnemom.nmm.model.GraphComparisonTest;
import io.github.arnebdt.cimnemom.text.TextLimits;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.util.ReflectionTestUtils;

/** After a rejected import, nothing remains in the service or in the store. */
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm", "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0", "nmm.parallel-imports=2",
        "nmm.max-import-files=20", "nmm.min-import-speed=100KB", "nmm.import-speed-time=1s", "access.max-update-size=1MB", "access.max-body-size=100KB", "access.max-warnings=5", "access.max-xml-depth=20"},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ImportLimitsTest extends GridTestBase {

    @Autowired
    private FileReading reading;
    private String before;

    @BeforeEach
    void loadGrid() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        before = state();
    }

    private String state() throws Exception {
        return send("GET", "/" + dataset + "/version/branches", null).body() + send("GET", "/" + dataset + "/version/log?limit=5", null).body();
    }

    /** No import can change the state in these tests, except the ones that set {@link #before}. */
    @AfterEach
    void nothingRemains() throws Exception {
        assertThat(state()).isEqualTo(before);
        assertThat((Integer) ReflectionTestUtils.invokeMethod(reading, "freePlaces")).isEqualTo(2);
        assertThat((Long) ReflectionTestUtils.invokeMethod(reading, "usedMemory")).isZero();
        assertThat((Integer) ReflectionTestUtils.invokeMethod(reading, "users")).isZero();
    }

    private static byte[] archive(int files, String name, String content) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            for (int i = 0; i < files; i++) {
                zip.putNextEntry(new ZipEntry(i + name));
                zip.write(content.getBytes(StandardCharsets.UTF_8));
            }
        }
        return out.toByteArray();
    }

    private static void assertRejected(HttpResponse<String> response, int status, String code, String setting) {
        assertProblem(response, status, code);
        assertThat(response.body()).contains(setting);
    }

    // [utest->dsn~import-files~1]
    @Test
    void anArchiveHasALimitForItsFiles() throws Exception {
        assertRejected(load(archive(21, ".txt", "x"), "application/zip"), 413, "too_large", "nmm.max-import-files");
        for (var path : new String[] {"/schemas", "/profiles"}) {
            var response = client.send(request("POST", "/" + dataset + path, archive(21, "/", ""), "Content-Type", "application/zip"), HttpResponse.BodyHandlers.ofString());
            assertRejected(response, 413, "too_large", "nmm.max-import-files");
            // The service keeps these files in memory. The size counts also for a file that it does not use.
            response = client.send(request("POST", "/" + dataset + path, archive(1, ".txt", "x".repeat(1_100_000)), "Content-Type", "application/zip"), HttpResponse.BodyHandlers.ofString());
            assertRejected(response, 413, "too_large", "access.max-update-size");
        }
        assertRejected(load(archive(3, ".txt", "x".repeat(2_000_000)), "application/zip"), 413, "too_large", "nmm.max-import-size");
    }

    // [utest->dsn~file-limits~2]
    @Test
    void theContentOfAFileHasLimits() throws Exception {
        var deep = model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ).replace("</rdf:RDF>", "<cim:Breaker>".repeat(30));
        assertRejected(send("POST", "/" + dataset + "/cimxml", deep, "Content-Type", "application/xml"), 413, "too_large", "access.max-xml-depth");
        var inArchive = load(zip(model(TP, "Topology", NORTH, T1, 1, "tp", SSH1), deep), "application/zip");
        assertThat(inArchive.statusCode()).isBetween(400, 499);
        assertThat(inArchive.body()).contains("access.max-xml-depth", "folder/1.xml");
    }

    // [utest->dsn~request-limits~4]
    @Test
    void onlyALargeGraphCanPassAsAStream() throws Exception {
        var large = ":a :p \"" + "x".repeat(500_000) + "\", \"" + "y".repeat(500_000) + "\", \"" + "z".repeat(500_000) + "\"";
        assertThat(put(large).statusCode()).isEqualTo(201);
        before = state();
        assertThat(query("SELECT (COUNT(*) AS ?n) { GRAPH :g { ?s ?p ?o } }", "")).isEqualTo("n\n3\n");
        assertRejected(update("INSERT DATA { " + large + " }"), 413, "too_large", "access.max-update-size");
        assertRejected(send("PUT", "/" + dataset + "/names/other?" + mas(NORTH).substring(1), "mrid,name\n" + "x".repeat(1_100_000), "Content-Type", "text/csv"), 413, "too_large", "access.max-update-size");
        assertRejected(put("# " + "x".repeat(5_000_000)), 413, "too_large", "nmm.max-import-size");
    }

    /** One large import can use the complete memory until its commit. */
    // [utest->dsn~request-limits~4]
    @Test
    @Timeout(60)
    void aGraphDoesNotWaitForTheMemoryOfTheImports() throws Exception {
        var memory = ReflectionTestUtils.getField(reading, "memory");
        long free = (Long) ReflectionTestUtils.getField(memory, "limit") - (Long) ReflectionTestUtils.invokeMethod(reading, "usedMemory");
        assertThat((Boolean) ReflectionTestUtils.invokeMethod(memory, "addIfFree", free)).isTrue();
        try {
            assertThat(put(":a :p \"" + "x".repeat(500_000) + "\"").statusCode()).isEqualTo(201);
            before = state();
            assertThat(query("SELECT (STRLEN(?o) AS ?n) { GRAPH :g { ?s ?p ?o } }", "")).isEqualTo("n\n500000\n");
        } finally {
            ReflectionTestUtils.invokeMethod(memory, "release", free);
        }
    }

    /** Blank nodes in a ring, with a second link from each one. All of them have the same position. */
    private static String ring(String id, int size, int step, int first) {
        return model(id, "CoreEquipment", NORTH, T1, 2, "ring").replace("</rdf:RDF>", IntStream.range(0, size).mapToObj(i -> "<cim:Bay rdf:nodeID=\"b" + (first + i)
                + "\"><cim:Bay.a rdf:nodeID=\"b" + (first + (i + 1) % size) + "\"/><cim:Bay.a rdf:nodeID=\"b" + (first + (i + step) % size) + "\"/></cim:Bay>")
                .collect(Collectors.joining()) + "</rdf:RDF>");
    }

    // [utest->dsn~file-limits~2]
    @Test
    @Timeout(60)
    void theComparisonOfTwoModelsHasAnEnd() throws Exception {
        var sent = ring(SSH1, 60, 7, 0);
        assertProblem(load(zip(sent, ring(SSH1, 60, 8, 0)), "application/zip"), 409, "model_conflict");
        load(sent);
        before = state();
        // The names of blank nodes are no difference.
        assertThat(load(zip(ring(SSH1, 60, 7, 100)), "application/zip").statusCode()).isEqualTo(204);
        assertProblem(load(zip(ring(SSH1, 60, 11, 0)), "application/zip"), 409, "model_conflict");
        var limits = TextLimits.current();
        TextLimits.configure(GraphComparisonTest.withTime(limits, Duration.ofSeconds(1)));
        try {
            assertRejected(load(zip(ring(SSH2, 4000, 7, 0), ring(SSH2, 4000, 8, 0)), "application/zip"), 413, "too_large", "access.max-read-time");
        } finally {
            TextLimits.configure(limits);
        }
    }

    // [utest->dsn~import-places~1]
    @Test
    void aSlowClientLosesItsPlace() throws Exception {
        var slow = new FilterInputStream(new ByteArrayInputStream(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ).getBytes(StandardCharsets.UTF_8))) {
            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
                return super.read(buffer, offset, Math.min(length, 20));
            }
        };
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/" + dataset + "/cimxml")).header("Content-Type", "application/xml")
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> slow)).build();
        assertRejected(client.send(request, HttpResponse.BodyHandlers.ofString()), 503, "busy", "nmm.min-import-speed");
    }

    // [utest->dsn~log-warnings~2]
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void anArchiveHasOneLimitForItsWarnings(CapturedOutput output) throws Exception {
        var files = IntStream.range(0, 10).mapToObj(i -> model(id((char) ('0' + i)), "CoreEquipment", NORTH, T1, 1, "eq").replace("</rdf:RDF>",
                IntStream.range(0, 10).mapToObj(j -> "<cim:Breaker rdf:about=\"#_%zz" + i + j + "\"/>").collect(Collectors.joining()) + "<cim:a>")).toArray(String[]::new);
        assertThat(load(zip(files), "application/zip").statusCode()).isEqualTo(400);
        assertThat(output.getAll().lines().filter(line -> line.contains("WARN") && line.contains("folder/"))).hasSize(5);
        assertThat(output.getAll().lines().filter(line -> line.contains("access.max-warnings"))).singleElement().asString().contains("The import into " + dataset);
    }
}
