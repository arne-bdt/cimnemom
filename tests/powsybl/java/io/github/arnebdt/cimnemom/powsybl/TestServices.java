package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.commons.datasource.ReadOnlyDataSource;
import io.github.arnebdt.cimnemom.nmm.NmmApplication;
import io.github.arnebdt.cimnemom.store.StoreApplication;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

/** The store, the NMM service and the PowSyBl module in one process. */
final class TestServices implements AutoCloseable {

    /** Only the NMM service has a login. The other services have none of these libraries. */
    private static final String WITHOUT_LOGIN = "--spring.autoconfigure.exclude=" + Stream.of("SecurityAutoConfiguration", "UserDetailsServiceAutoConfiguration",
            "actuate.web.servlet.ManagementWebSecurityAutoConfiguration", "web.servlet.SecurityFilterAutoConfiguration",
            "web.servlet.ServletWebSecurityAutoConfiguration").map(name -> "org.springframework.boot.security.autoconfigure." + name).collect(Collectors.joining(","));

    private final HttpClient http = HttpClient.newHttpClient();
    private ConfigurableApplicationContext store;
    private ConfigurableApplicationContext nmm;
    private ConfigurableApplicationContext module;

    void start() throws IOException {
        // The serializer of PowSyBl closes a file two times. The other library on the class path does not permit it.
        System.setProperty("javax.xml.stream.XMLOutputFactory", "com.ctc.wstx.stax.WstxOutputFactory");
        int port;
        try (var free = new ServerSocket(0)) {
            port = free.getLocalPort();
        }
        store = StoreApplication.application().run("--server.port=0", "--store.database.url=memory:", WITHOUT_LOGIN);
        nmm = NmmApplication.application().run("--server.port=0", "--nmm.store-url=http://localhost:" + port(store), "--nmm.database.url=memory:",
                "--nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0", "--nmm.modules.powsybl=http://localhost:" + port);
        module = PowsyblApplication.application().run("--server.port=" + port, "--powsybl.nmm-url=" + address(), WITHOUT_LOGIN);
    }

    @Override
    public void close() {
        module.close();
        nmm.close();
        store.close();
    }

    private static int port(ConfigurableApplicationContext context) {
        return ((WebServerApplicationContext) context).getWebServer().getPort();
    }

    String address() {
        return "http://localhost:" + port(nmm);
    }

    HttpResponse<String> send(String method, String path, byte[] body, String type) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(address() + path)).header("Content-Type", type)
                .method(method, HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    String dataset() throws Exception {
        var dataset = "d" + UUID.randomUUID();
        assertThat(send("PUT", "/datasets/" + dataset, new byte[0], "text/plain").statusCode()).isEqualTo(201);
        return dataset;
    }

    String datasetWith(ReadOnlyDataSource files, String names) throws Exception {
        var dataset = dataset();
        var zip = new ByteArrayOutputStream();
        try (var out = new ZipOutputStream(zip)) {
            for (var name : files.listNames(names)) {
                out.putNextEntry(new ZipEntry(name));
                try (var in = files.newInputStream(name)) {
                    in.transferTo(out);
                }
            }
        }
        var response = send("POST", "/" + dataset + "/cimxml", zip.toByteArray(), "application/zip");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return dataset;
    }
}
