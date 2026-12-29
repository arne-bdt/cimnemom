package io.github.arnebdt.cimnemom.nmm.calculation;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.arnebdt.cimnemom.nmm.config.TestSettings;
import java.net.InetSocketAddress;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class ModuleClientTest {

    @Test
    void aModuleWithoutADescriptionDoesNotStopTheList() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            var settings = TestSettings.with(Map.of("nmm.modules.empty", "http://127.0.0.1:" + server.getAddress().getPort(), "nmm.modules.off", "http://127.0.0.1:1"));
            assertThat(new ModuleClient(settings, RestClient.builder()).all()).hasSize(2);
        } finally {
            server.stop(0);
        }
    }
}
