package io.github.arnebdt.cimnemom.powsybl;

import com.sun.net.httpserver.HttpServer;
import io.github.arnebdt.cimnemom.web.ServiceClient;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Errors and incomplete answers of the NMM service. The user reads the messages. */
// [utest->dsn~powsybl-queries~5]
class NmmClientTest {

    private static final NmmClient.Selection ALL = new NmmClient.Selection(null, List.of(), null, true);
    private static final String OLD = UUID.randomUUID().toString();

    private HttpServer server;
    private NmmClient client;
    private int status = 200;
    private String body = "";
    private int missing;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            var bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("SPARQL-VC-Bases", OLD);
            exchange.sendResponseHeaders(status, bytes.length + missing);
            exchange.getResponseBody().write(bytes);
            exchange.getResponseBody().flush();
            if (missing > 0) {
                throw new IOException("end");
            }
            exchange.close();
        });
        server.start();
        client = new NmmClient(new ServiceClient(), URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "d", null, Duration.ofSeconds(20));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void theMessageContainsTheReasonOfTheService() {
        status = 409;
        body = "{\"code\":\"not_loaded\",\"detail\":\"Load the branch.\"}";
        assertMessage(() -> client.context(ALL), "The NMM service returned the status 409: Load the branch.");
        assertMessage(() -> client.differences(OLD, OLD, "g"), "The NMM service returned the status 409: Load the branch.");
        assertMessage(() -> client.send(ALL, List.of(new byte[1]), "x"), "The NMM service returned the status 409: Load the branch.");
        var report = new NmmClient.Report(OLD, List.of(), List.of(), List.of(), List.of());
        assertMessage(() -> client.query(report, ALL, "SELECT * {}", rows -> rows), "The NMM service returned the status 409: Load the branch.");
        // These answers come from a different server between the two services.
        for (var text : List.of("<h1>Bad Gateway</h1>", "", "{\"error\":\"x\"}")) {
            body = text;
            assertMessage(() -> client.context(ALL), "The NMM service returned the status 409.");
        }
    }

    @Test
    void anObjectThatTheBoundaryDoesNotContainIsAnError() {
        var part = "{\"commit\":\"" + OLD + "\",\"models\":[],\"leftOut\":[],\"missing\":[]";
        body = part + ",\"missingObjects\":[{\"object\":\"urn:uuid:1\",\"neededBy\":\"cgmes:model:EQ:north\"}]}";
        assertThatThrownBy(() -> new NmmNetworks(client).load(new NmmClient.Selection(null, List.of(), null, false)))
                .hasMessage("The boundary that is valid at the scenario time does not contain the object urn:uuid:1. cgmes:model:EQ:north uses it.");
        // The user can permit it. An older service does not send the list.
        assertThatThrownBy(() -> new NmmNetworks(client).load(ALL)).hasMessage("The selected data contains no EQ model.");
        body = part + "}";
        assertThatThrownBy(() -> new NmmNetworks(client).load(new NmmClient.Selection(null, List.of(), null, false))).hasMessage("The selected data contains no EQ model.");
    }

    private static void assertMessage(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, String message) {
        assertThatThrownBy(action).isInstanceOfSatisfying(NmmException.class, e -> assertThat(e.status()).isEqualTo(409)).hasMessage(message);
    }

    @Test
    void anAnswerThatEndsTooEarlyGivesNoValues() {
        body = "TX .\nA <urn:s> <urn:p> \"1\" <urn:g> .\n";
        missing = 100;
        assertThatThrownBy(() -> client.differences(OLD, OLD, "urn:g")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> client.context(ALL)).isInstanceOf(NmmException.class).hasMessageStartingWith("The NMM service does not answer");
        server.stop(0);
        assertThatThrownBy(() -> client.context(ALL)).isInstanceOf(NmmException.class).hasMessageStartingWith("The NMM service does not answer");
    }

    /** Without the older commit in the history, the differences do not apply to the network in memory. */
    // [utest->dsn~powsybl-updates~5]
    @Test
    void differencesApplyOnlyToTheOlderCommit() {
        body = "TX .\nA <urn:s> <urn:p> \"1\" <urn:g> .\nD <urn:s> <urn:p> \"2\" <urn:g> .\nTC .\n";
        var found = client.differences(OLD, "x", "urn:g").orElseThrow();
        assertThat(found.additions()).singleElement().satisfies(triple -> assertThat(triple.getObject().getLiteralLexicalForm()).isEqualTo("1"));
        assertThat(found.deletions()).singleElement().satisfies(triple -> assertThat(triple.getObject().getLiteralLexicalForm()).isEqualTo("2"));
        assertThat(client.differences(UUID.randomUUID().toString(), "x", "urn:g")).isEmpty();
    }
}
