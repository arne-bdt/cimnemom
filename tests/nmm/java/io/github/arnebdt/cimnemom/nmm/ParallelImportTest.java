package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import java.net.Socket;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ContextConfiguration;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Several imports at the same time. The service has only two places and almost no memory for them, thus an incorrect sequence would stop it. */
// [utest->dsn~import-sequence~1]
@Timeout(120)
@SpringBootTest(classes = NmmApplication.class, properties = {"spring.config.name=nmm", "nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0",
        "nmm.parallel-imports=2", "nmm.page-imports=1", "nmm.max-imports=1", "nmm.import-memory=3KB", "nmm.import-largest-file=2KB", "nmm.import-sequence-wait=5s"}, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ContextConfiguration(initializers = HeldStore.class)
class ParallelImportTest extends GridTestBase {

    private final ExecutorService clients = Executors.newVirtualThreadPerTaskExecutor();

    @AfterEach
    void end() {
        HeldStore.open(dataset);
        clients.shutdownNow();
    }

    private HttpResponse<String> send(UUID request, UUID after, String more, String... documents) throws Exception {
        return load(zip(documents), "application/zip", "request=" + request + (after == null ? "" : "&after=" + after) + more);
    }

    private static String number(int number) {
        return new UUID(0x4000, 0x8000000000000000L | number).toString();
    }

    /** A model of the hour, whose only change against the model of the hour before is the name. */
    private static String difference(int hour) {
        return CimXmlTest.difference(number(hour), number(hour - 1), "v" + (hour - 1), "v" + hour).replaceAll("(?s)<cim:Breaker .*?</cim:Breaker>", "")
                .replace("http://example.org/TestEquipment/1.0", "http://iec.ch/TC57/ns/CIM/SteadyStateHypothesis-EU/3.0")
                .replace("<md:Model.Supersedes", "<md:Model.version>1</md:Model.version><md:Model.scenarioTime>" + time(hour) + "</md:Model.scenarioTime><md:Model.Supersedes");
    }

    private static String time(int hour) {
        return "2026-01-01T%02d:00:00Z".formatted(hour);
    }

    /** Two hours for each file. The base of the first difference is in the file before, and the second one changes a model that an earlier file contains. */
    private static List<String[]> deliveries() {
        var files = new ArrayList<String[]>();
        files.add(new String[] {model(EQ, "CoreEquipment", NORTH, time(0), 1, "eq"), model(number(0), "SteadyStateHypothesis", NORTH, time(0), 1, "v0", EQ)});
        for (int hour = 1; hour < 20; hour += 2) {
            files.add(new String[] {difference(hour + 1), difference(hour)});
        }
        files.add(new String[] {model(number(100), "CoreEquipment", NORTH, time(0), 2, "eq 2")});
        files.add(new String[] {model(number(101), "SteadyStateHypothesis", NORTH, time(3), 2, "new", number(100))});
        // Nothing new.
        files.add(new String[] {model(number(100), "CoreEquipment", NORTH, time(0), 2, "eq 2")});
        return files;
    }

    /** All models with their headers, and the messages of the commits. A model with a newer base gets a new identifier and a new time in each export. */
    private String content() throws Exception {
        var archive = client.send(request("GET", "/" + dataset + "/cimxml?scenarioTime=" + time(0) + "&until=" + time(23), new byte[0]), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(archive.statusCode()).isEqualTo(200);
        var history = JsonMapper.shared().readTree(send("GET", "/" + dataset + "/version/history", null).body());
        return textOf(archive.body()).replaceAll("urn:uuid:\\p{XDigit}{8}-\\p{XDigit}{4}-7\\p{XDigit}{3}-", "new:").replaceAll("new:[^\"]*", "new")
                .replaceAll("<md:Model.created>[^<]*", "") + history.findValuesAsString("message");
    }

    @Test
    void theResultIsTheSameAsForOneAfterTheOther() throws Exception {
        var files = deliveries();
        for (var documents : files) {
            assertThat(load(zip(documents), "application/zip").statusCode()).isIn(201, 204);
        }
        var expected = content();
        assertThat(expected).contains(">v20<", ">new<", ">eq 2<");
        for (int seed = 0; seed < 4; seed++) {
            createDataset();
            // Also without the background.
            var more = seed % 2 == 0 ? "&save=background" : "";
            var ids = files.stream().map(file -> UUID.randomUUID()).toList();
            var positions = new ArrayList<Integer>();
            for (int i = 0; i < files.size(); i++) {
                positions.add(i);
            }
            Collections.shuffle(positions, new Random(seed));
            var answers = new ArrayList<Future<HttpResponse<String>>>();
            for (int i : positions) {
                answers.add(clients.submit(() -> send(ids.get(i), i == 0 ? null : ids.get(i - 1), more, files.get(i))));
            }
            for (var answer : answers) {
                assertThat(answer.get().statusCode()).as(answer.get().body()).isIn(201, 202, 204);
            }
            assertThat(content()).isEqualTo(expected);
        }
    }

    @Test
    void aFailedImportGivesAnAnswerToAllAfterIt() throws Exception {
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        var ids = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var answers = new ArrayList<Future<HttpResponse<String>>>();
        for (int i = 3; i > 0; i--) {
            int position = i;
            answers.add(clients.submit(() -> send(ids.get(position), ids.get(position - 1), "", difference(position))));
        }
        assertProblem(send(ids.getFirst(), null, "", "no file"), 400, "invalid");
        for (var answer : answers) {
            assertProblem(answer.get(), 409, "import_before");
        }
        assertThat(JsonMapper.shared().readTree(send("GET", "/" + dataset + "/version/history", null).body()).findValuesAsString("message").toString()).doesNotContain("3 models");
        // The places are free again.
        load(model(SSH1, "SteadyStateHypothesis", NORTH, T1, 1, "ssh", EQ));
        load(model(SSH2, "SteadyStateHypothesis", NORTH, T2, 1, "ssh", EQ));
    }

    /** The missing model is in no import. Then the usual error applies, after the end of the import before. */
    @Test
    void aMissingModelStaysAnError() throws Exception {
        var ids = List.of(UUID.randomUUID(), UUID.randomUUID());
        var second = clients.submit(() -> send(ids.get(1), ids.get(0), "", difference(5)));
        assertThat(send(ids.get(0), null, "", model(EQ, "CoreEquipment", NORTH, T1, 1, "eq")).statusCode()).isEqualTo(201);
        assertProblem(second.get(), 409, "model_conflict");
        assertThat(second.get().body()).contains(number(4));
    }

    /** The first import is readable, but the store cannot save it. The next import could need its data. */
    @Test
    void anImportAfterALostOneFails() throws Exception {
        HeldStore.hold(dataset);
        var ids = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var first = send(ids.get(0), null, "&save=background", model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
        assertThat(first.statusCode()).isEqualTo(202);
        assertThat(send(ids.get(1), ids.get(0), "&save=background", model(id('5'), "CoreEquipment", SOUTH, T1, 1, "south")).statusCode()).isEqualTo(202);
        HeldStore.fail(dataset);
        var state = send("GET", "/" + dataset + "/version/commits/" + id(first) + "/saving?wait=20", null);
        assertThat(state.body()).contains("FAILED");
        HeldStore.open(dataset);
        // This model needs nothing, but without the test the result would be different from one import after the other.
        var third = send(ids.get(2), ids.get(1), "", model(id('6'), "CoreEquipment", "http://example.org/west", T1, 1, "west"));
        assertProblem(third, 409, "import_before");
        assertThat(third.body()).contains("could not save");
        assertThat(select("EQ", "").body()).doesNotContain("west", "south");
    }

    /**
     * The save can take a long time. An import without a change waits for it, but the imports of other users must continue. Without a login, all clients are
     * the same user, thus the limit for each user has no effect.
     */
    // [utest->dsn~import-places~1]
    @Test
    void anImportWithoutAChangeDoesNotStopOthers() throws Exception {
        HeldStore.hold(dataset);
        var eq = model(EQ, "CoreEquipment", NORTH, T1, 1, "eq");
        assertThat(load(zip(eq), "application/zip", "save=background").statusCode()).isEqualTo(202);
        var again = clients.submit(() -> load(zip(eq), "application/zip", "save=background"));
        assertThatThrownBy(() -> again.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
        var other = clients.submit(() -> load(zip(model(id('5'), "CoreEquipment", SOUTH, T1, 1, "south")), "application/zip", "save=background"));
        assertThat(other.get(20, TimeUnit.SECONDS).statusCode()).isEqualTo(202);
        assertThat(again.isDone()).isFalse();
        HeldStore.open(dataset);
        assertThat(again.get().statusCode()).isEqualTo(204);
    }

    /** The user closes the window while the server reads the file. */
    @Test
    void aStoppedRequestGivesAnAnswerToTheNextOne() throws Exception {
        var first = UUID.randomUUID();
        var address = request("GET", "/", new byte[0]).uri();
        Future<HttpResponse<String>> second;
        try (var socket = new Socket(address.getHost(), address.getPort())) {
            socket.getOutputStream().write(("POST /" + dataset + "/cimxml?request=" + first + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/zip\r\nContent-Length: 100000\r\n\r\nPK")
                    .getBytes(StandardCharsets.US_ASCII));
            second = clients.submit(() -> send(UUID.randomUUID(), first, "", model(EQ, "CoreEquipment", NORTH, T1, 1, "eq")));
            assertThatThrownBy(() -> second.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
        }
        assertProblem(second.get(), 409, "import_before");
        load(model(EQ, "CoreEquipment", NORTH, T1, 1, "eq"));
    }

    @Test
    void incorrectParametersAreAnError() throws Exception {
        var eq = model(EQ, "CoreEquipment", NORTH, T1, 1, "eq");
        assertProblem(load(zip(eq), "application/zip", "request=1"), 400, "invalid");
        assertProblem(load(zip(eq), "application/zip", "after=1"), 400, "invalid");
        var head = send("GET", "/" + dataset + "/version/branches/main", null).headers().firstValue("ETag").orElse("\"" + UUID.randomUUID() + "\"");
        var expected = client.send(request("POST", "/" + dataset + "/cimxml?after=" + UUID.randomUUID(), zip(eq), "Content-Type", "application/zip", "If-Match", head),
                HttpResponse.BodyHandlers.ofString());
        assertProblem(expected, 400, "invalid");
    }

    /** The calculation of an import is long. Without the queue, all others would do it again after each commit. */
    @Test
    void onlyOneImportOfABranchCalculates() throws Exception {
        var active = new AtomicInteger();
        var most = new AtomicInteger();
        var results = new ArrayList<Future<Integer>>();
        for (int i = 0; i < 20; i++) {
            results.add(clients.submit(() -> ModelChanges.oneAtATime("D", "main", false, () -> {
                most.accumulateAndGet(active.incrementAndGet(), Math::max);
                java.util.concurrent.locks.LockSupport.parkNanos(1_000_000);
                return active.decrementAndGet();
            })));
        }
        for (var result : results) {
            result.get();
        }
        assertThat(most).hasValue(1);
        // A different branch does not wait, for example the temporary branch of a calculation.
        assertThat(ModelChanges.<Integer>oneAtATime("D", "main", false, () -> {
            try {
                return clients.submit(() -> ModelChanges.oneAtATime("D", "work", false, () -> 1)).get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        })).isEqualTo(1);
    }

    @Test
    void theSessionTellsHowManyFilesAPageSends() throws Exception {
        assertThat(JsonMapper.shared().readTree(send("GET", "/session", null).body()).get("parallelImports").asInt()).isEqualTo(1);
    }
}
