package io.github.arnebdt.cimnemom.nmm.store;

import com.sun.net.httpserver.HttpServer;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RDFWriter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Incorrect and incomplete answers of the store. They must never look like data. */
class StoreClientTest {

    private static final UUID COMMIT = UUID.randomUUID();
    private static final String STATEMENTS = "<urn:a> <urn:p> <urn:b> .\n<urn:a> <urn:p> <urn:c> .\n";

    private HttpServer server;
    private StoreClient store;
    private int status;
    private byte[] body;
    /** The number of bytes that the server announces but does not send. */
    private int missing;
    private boolean isChunked;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            var bytes = body;
            exchange.getResponseHeaders().add("SPARQL-VC-Bases", COMMIT.toString());
            exchange.sendResponseHeaders(status, isChunked ? 0 : bytes.length + missing);
            exchange.getResponseBody().write(bytes);
            exchange.getResponseBody().flush();
            if (missing > 0) {
                // This closes the connection before the end of the answer, for example after a crash of the store.
                throw new IOException("end");
            }
            exchange.close();
        });
        server.start();
        var settings = new Binder(new MapConfigurationPropertySource(Map.of("nmm.store-url", "http://127.0.0.1:" + server.getAddress().getPort() + "/"))).bind("nmm", NmmSettings.class).get();
        store = new StoreClient(settings, RestClient.builder());
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void answer(int status, String body) {
        this.status = status;
        this.body = body.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void anAnswerThatEndsTooEarlyIsNotAGraph() {
        var graph = GraphMemFactory.createDefaultGraph();
        RDFParser.fromString(STATEMENTS, Lang.NTRIPLES).parse(graph);
        var jelly = new ByteArrayOutputStream();
        RDFWriter.source(graph).lang(JellyLanguage.JELLY).output(jelly);
        status = 200;
        body = jelly.toByteArray();
        assertThat(store.construct("d", COMMIT, "CONSTRUCT WHERE { ?s ?p ?o }").size()).isEqualTo(2);
        missing = 100;
        for (var chunked : new boolean[] {false, true}) {
            isChunked = chunked;
            assertThatThrownBy(() -> store.construct("d", COMMIT, "CONSTRUCT WHERE { ?s ?p ?o }")).as("chunked: " + chunked).isInstanceOf(RuntimeException.class);
            assertThatThrownBy(() -> store.fetch("d", COMMIT, NodeFactory.createURI("urn:g"))).as("chunked: " + chunked).isInstanceOf(RuntimeException.class);
        }
    }

    @Test
    void onlyTheStatus404MeansThatDataDoesNotExist() {
        var name = NodeFactory.createURI("urn:g");
        answer(404, "{\"detail\":\"There is no commit.\"}");
        assertThat(store.contains("d", COMMIT, COMMIT)).isFalse();
        assertThat(store.graphOrEmpty("d", COMMIT, name).isEmpty()).isTrue();
        assertThat(store.fetch("d", COMMIT, name).get().isEmpty()).isTrue();
        assertThatThrownBy(() -> store.graph("d", COMMIT, name)).isInstanceOf(StoreException.class);
        // A merge with an incorrect answer here would lose data.
        answer(500, "x");
        assertThatThrownBy(() -> store.contains("d", COMMIT, COMMIT)).isInstanceOfSatisfying(StoreException.class, e -> assertThat(e.status()).isEqualTo(500));
        assertThatThrownBy(() -> store.graphOrEmpty("d", COMMIT, name)).isInstanceOfSatisfying(StoreException.class, e -> assertThat(e.status()).isEqualTo(500));
        assertThatThrownBy(() -> store.fetch("d", COMMIT, name)).isInstanceOfSatisfying(StoreException.class, e -> assertThat(e.status()).isEqualTo(500));
    }

    @Test
    void anErrorHasADescriptionForAPerson() {
        answer(409, "{\"code\":\"not_loaded\",\"detail\":\"Load the branch.\"}");
        assertDetail("Load the branch.");
        // These answers come from a different server between the two services. A page in HTML helps nobody.
        for (var text : new String[] {"<h1>Bad Gateway</h1>", "", "{\"error\":\"x\"}", "[1]"}) {
            answer(502, text);
            assertDetail("The store returned the status 502.");
        }
    }

    private void assertDetail(String detail) {
        assertThatThrownBy(() -> store.head("d", "main")).isInstanceOfSatisfying(StoreException.class, e -> assertThat(e.detail()).isEqualTo(detail));
    }

    @Test
    void findsAVersionByEachOfItsNames() {
        answer(200, "[{\"type\":\"branch\",\"name\":\"main\",\"commit\":\"" + COMMIT + "\"}]");
        assertThat(store.find("d", "main")).isEqualTo(COMMIT);
        var other = UUID.randomUUID();
        assertThat(store.find("d", other.toString())).isEqualTo(other);
        assertThatThrownBy(() -> store.find("d", "nothing")).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(VersionException.Code.NOT_FOUND));
    }
}
