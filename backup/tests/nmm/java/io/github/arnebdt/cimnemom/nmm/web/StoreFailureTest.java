package io.github.arnebdt.cimnemom.nmm.web;

import com.sun.net.httpserver.HttpServer;
import io.github.arnebdt.cimnemom.nmm.access.AutomaticMerges;
import io.github.arnebdt.cimnemom.nmm.access.DatasetSources;
import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.GrantLog;
import io.github.arnebdt.cimnemom.nmm.access.LoginSettings;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** The answers to a client while the store has a problem. */
class StoreFailureTest {

    private static MockHttpServletResponse study(int port) throws Exception {
        var settings = new Binder(new MapConfigurationPropertySource(Map.of("nmm.store-url", "http://localhost:" + port))).bind("nmm", NmmSettings.class).get();
        var store = new StoreClient(settings, RestClient.builder());
        var users = new Users(new LoginSettings("", "", "cimnemom", "", List.of("main")), new GrantLog.Memory(), store, new DatasetTypes(new DatasetSources.Memory(), store), new AutomaticMerges.Memory(), null);
        return MockMvcBuilders.standaloneSetup(new Studies(store, null, null, null, null, null, null, null)).setControllerAdvice(new NmmErrors(users)).build()
                .perform(get("/grid/study")).andReturn().getResponse();
    }

    // [utest->dsn~error-responses~1]
    @Test
    void theClientLearnsThatTheStoreDoesNotAnswer() throws Exception {
        int port;
        try (var closed = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = closed.getLocalPort();
        }
        var response = study(port);
        assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(502);
        assertThat(response.getContentType()).isEqualTo("application/problem+json");
        assertThat(response.getContentAsString()).contains("\"code\":\"store\"", "The store does not answer").doesNotContain(String.valueOf(port), "Exception");
    }

    // [utest->dsn~error-responses~1]
    @Test
    void anAnswerWithoutJsonStaysReadable() throws Exception {
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            var body = "A proxy refused the request.".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/plain");
            exchange.sendResponseHeaders(403, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            var response = study(server.getAddress().getPort());
            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(response.getContentType()).startsWith("text/plain");
            assertThat(response.getContentAsString()).isEqualTo("A proxy refused the request.");
        } finally {
            server.stop(0);
        }
    }
}
