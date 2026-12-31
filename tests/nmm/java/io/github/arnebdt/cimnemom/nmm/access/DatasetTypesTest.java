package io.github.arnebdt.cimnemom.nmm.access;

import com.sun.net.httpserver.HttpServer;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The type of a dataset, also if the store cannot tell it. */
class DatasetTypesTest {

    private static final String HEAD = "{\"type\":\"branch\",\"name\":\"main\",\"commit\":\"cccccccc-cccc-4ccc-8ccc-cccccccccccc\"}";

    private final DatasetSources sources = new DatasetSources.Memory();
    private HttpServer server;
    private DatasetTypes types;
    /** The answer to a request for the branch. */
    private volatile int status = 200;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        // The store has the branch main, but no graph with the origin of a study.
        server.createContext("/", exchange -> {
            boolean isBranch = exchange.getRequestURI().getPath().contains("/version/branches/");
            var body = isBranch && status == 200 ? HEAD.getBytes(StandardCharsets.UTF_8) : new byte[0];
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(isBranch ? status : 404, body.length == 0 ? -1 : body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        var settings = new Binder(new MapConfigurationPropertySource(Map.of("nmm.store-url", "http://localhost:" + server.getAddress().getPort()))).bind("nmm", NmmSettings.class).get();
        types = new DatasetTypes(sources, new StoreClient(settings, RestClient.builder()));
        sources.add("Grid", "grid");
        sources.add("week", "grid");
        sources.put("Typed", new DatasetSources.Entry("typed", DatasetType.MASTER_DATA, null));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void assertRecordedTypes() {
        assertThat(types.of("GRID")).isEqualTo(DatasetType.MASTER_DATA);
        assertThat(types.of("Week")).isEqualTo(DatasetType.STUDY);
        assertThat(types.isKnownStudy("grid")).isFalse();
        assertThat(types.isKnownStudy("week")).isTrue();
        assertThat(types.selected("TYPED")).contains(DatasetType.MASTER_DATA);
        assertThat(types.selected("week")).contains(DatasetType.STUDY);
    }

    // [utest->dsn~dataset-types~3]
    @Test
    void theRecordIsSufficient() {
        assertRecordedTypes();
        assertThat(types.of("old")).isEqualTo(DatasetType.MASTER_DATA);
        for (int problem : new int[] {409, 500}) {
            status = problem;
            assertRecordedTypes();
        }
        server.stop(0);
        assertRecordedTypes();
        assertThatThrownBy(() -> types.of("old")).isInstanceOf(ResourceAccessException.class);
    }

    // [utest->dsn~dataset-types~3]
    @Test
    void aUserSelectsTheType() {
        assertThat(types.selected("grid")).isEmpty();
        assertThat(types.of("grid")).isEqualTo(DatasetType.MASTER_DATA);
        types.select("Grid", DatasetType.STUDY);
        assertThat(types.of("grid")).isEqualTo(DatasetType.STUDY);
        // This dataset has no entry before.
        types.select("old", DatasetType.MASTER_DATA);
        assertThat(types.selected("old")).contains(DatasetType.MASTER_DATA);
        assertThat(sources.get("old")).contains("old");
        status = 409;
        assertThatThrownBy(() -> types.select("older", DatasetType.STUDY)).isInstanceOf(VersionException.class).hasMessageContaining("Load its branch main first");
    }

    // [utest->dsn~dataset-types~3]
    @Test
    void anUnknownTypeIsAnError() {
        for (int problem : new int[] {404, 409}) {
            status = problem;
            assertThatThrownBy(() -> types.of("old")).isInstanceOfSatisfying(StoreException.class, e -> assertThat(e.status()).isEqualTo(problem));
            assertThat(types.isKnownStudy("old")).isFalse();
        }
        status = 500;
        assertThatThrownBy(() -> types.isKnownStudy("old")).isInstanceOf(StoreException.class);
        // The table can contain a dataset that somebody deleted directly in the store.
        status = 404;
        assertThatThrownBy(() -> types.of("grid")).isInstanceOf(StoreException.class);
    }
}
