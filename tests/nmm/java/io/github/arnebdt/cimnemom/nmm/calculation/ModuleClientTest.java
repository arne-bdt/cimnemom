package io.github.arnebdt.cimnemom.nmm.calculation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import java.net.InetSocketAddress;
import java.net.URI;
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
            var settings = mock(NmmSettings.class);
            when(settings.modules()).thenReturn(Map.of("empty", URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "off", URI.create("http://127.0.0.1:1")));
            assertThat(new ModuleClient(settings, RestClient.builder()).all()).hasSize(2);
        } finally {
            server.stop(0);
        }
    }
}
