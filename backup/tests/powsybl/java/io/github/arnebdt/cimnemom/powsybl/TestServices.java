package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.commons.datasource.ReadOnlyDataSource;
import io.github.arnebdt.cimnemom.nmm.NmmApplication;
import io.github.arnebdt.cimnemom.store.StoreApplication;
import io.github.arnebdt.cimnemom.web.ServiceClient;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.UnaryOperator;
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

    /** The services of all test classes use the same log. Two starts at the same time damage its configuration. */
    static final Object LOG = new Object();

    private final HttpClient http = new ServiceClient();
    private ConfigurableApplicationContext store;
    private ConfigurableApplicationContext nmm;
    private ConfigurableApplicationContext module;

    void start() {
        // The serializer of PowSyBl closes a file two times. The other library on the class path does not permit it.
        System.setProperty("javax.xml.stream.XMLOutputFactory", "com.ctc.wstx.stax.WstxOutputFactory");
        int port = freePort();
        synchronized (LOG) {
            store = StoreApplication.application().run("--server.port=0", "--store.database.url=memory:", WITHOUT_LOGIN);
            // All profiles can be in the master data, because a test also calculates there.
            var choices = Map.of("EQ", "whole-study", "EQBD", "exact", "OP", "whole-study", "SC", "whole-study", "SSH", "exact", "TP", "exact", "SV", "exact").entrySet().stream()
                    .map(choice -> "--nmm.profile-choices." + choice.getKey() + "=in-master-data," + choice.getValue());
            nmm = NmmApplication.application().run(Stream.concat(choices, Stream.of("--server.port=0", "--nmm.store-url=http://localhost:" + port(store), "--nmm.database.url=memory:",
                    "--nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0", "--nmm.modules.powsybl=http://localhost:" + port)).toArray(String[]::new));
            module = PowsyblApplication.application().run("--server.port=" + port, "--powsybl.nmm-url=" + address(), WITHOUT_LOGIN);
        }
    }

    /** A port that the operating system does not give to other programs. Otherwise a test in a different process can get it before the module uses it. */
    private static int freePort() {
        while (true) {
            int port = ThreadLocalRandom.current().nextInt(10_000, 32_768);
            try (var socket = new ServerSocket(port)) {
                return socket.getLocalPort();
            } catch (IOException e) {
                // A different program uses it.
            }
        }
    }

    @Override
    public void close() {
        synchronized (LOG) {
            module.close();
            nmm.close();
            store.close();
        }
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
        assertThat(send("PUT", "/datasets/" + dataset + "?type=STUDY", new byte[0], "text/plain").statusCode()).isEqualTo(201);
        return dataset;
    }

    String datasetWith(ReadOnlyDataSource files, String names) throws Exception {
        return datasetWith(files, names, text -> text);
    }

    /** The Svedala model of the library is an old version: the service status is false for all switches, lines, loads and so on, although the grid operates. This is the correct status. */
    static String inService(String text) {
        return text.replace("inService>false<", "inService>true<");
    }

    /** @param change changes the text of each file before the import */
    String datasetWith(ReadOnlyDataSource files, String names, UnaryOperator<String> change) throws Exception {
        var dataset = dataset();
        var zip = new ByteArrayOutputStream();
        try (var out = new ZipOutputStream(zip)) {
            for (var name : files.listNames(names)) {
                out.putNextEntry(new ZipEntry(name));
                try (var in = files.newInputStream(name)) {
                    out.write(change.apply(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8));
                }
            }
        }
        var response = send("POST", "/" + dataset + "/cimxml", zip.toByteArray(), "application/zip");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return dataset;
    }
}
