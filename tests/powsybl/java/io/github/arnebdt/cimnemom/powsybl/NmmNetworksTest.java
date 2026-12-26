package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.cgmes.conformity.Cgmes3Catalog;
import com.powsybl.cgmes.conversion.Conversion;
import com.powsybl.cgmes.model.triplestore.CgmesModelTripleStore;
import com.powsybl.commons.datasource.ReadOnlyDataSource;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.serde.ExportOptions;
import com.powsybl.iidm.serde.NetworkSerDe;
import com.powsybl.loadflow.LoadFlow;
import com.powsybl.triplestore.api.PropertyBags;
import com.powsybl.triplestore.impl.rdf4j.TripleStoreRDF4J;
import io.github.arnebdt.cimnemom.nmm.NmmApplication;
import io.github.arnebdt.cimnemom.store.StoreApplication;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The network from the NMM service is the same as the network from the files. */
class NmmNetworksTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static ConfigurableApplicationContext store;
    private static ConfigurableApplicationContext nmm;
    private static String address;

    @BeforeAll
    static void start() {
        // The serializer of PowSyBl closes a file two times. The other library on the class path does not permit it.
        System.setProperty("javax.xml.stream.XMLOutputFactory", "com.ctc.wstx.stax.WstxOutputFactory");
        store = StoreApplication.application().run("--server.port=0", "--store.database.url=memory:",
                "--spring.autoconfigure.exclude=" + Stream.of("SecurityAutoConfiguration", "UserDetailsServiceAutoConfiguration",
                        "actuate.web.servlet.ManagementWebSecurityAutoConfiguration", "web.servlet.SecurityFilterAutoConfiguration",
                        "web.servlet.ServletWebSecurityAutoConfiguration").map(name -> "org.springframework.boot.security.autoconfigure." + name).collect(Collectors.joining(",")));
        nmm = NmmApplication.application().run("--server.port=0", "--nmm.store-url=http://localhost:" + port(store), "--nmm.database.url=memory:",
                "--nmm.schemas-directory=tests/nmm/resources/schemas/cgmes-3.0");
        address = "http://localhost:" + port(nmm);
    }

    @AfterAll
    static void stop() {
        nmm.close();
        store.close();
    }

    private static int port(ConfigurableApplicationContext context) {
        return ((WebServerApplicationContext) context).getWebServer().getPort();
    }

    private static HttpResponse<String> send(String method, String path, byte[] body, String type) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(address + path)).header("Content-Type", type)
                .method(method, HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Import the files of a test model. The library of PowSyBl contains them. */
    static String datasetWith(ReadOnlyDataSource files) throws Exception {
        var dataset = "d" + UUID.randomUUID();
        assertThat(send("PUT", "/datasets/" + dataset, new byte[0], "text/plain").statusCode()).isEqualTo(201);
        var zip = new ByteArrayOutputStream();
        try (var out = new ZipOutputStream(zip)) {
            for (var name : files.listNames(".*xml")) {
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

    private static NmmNetworks service(String dataset) {
        return new NmmNetworks(new NmmClient(HTTP, URI.create(address), dataset, null, Duration.ofMinutes(1)));
    }

    private static Network fromFiles(ReadOnlyDataSource files) {
        var store = new TripleStoreRDF4J() {
            @Override
            public PropertyBags query(String query) {
                return query.contains("ORDER BY") ? super.query(query) : NmmTripleStore.sort(super.query(query));
            }
        };
        var model = new CgmesModelTripleStore("http://iec.ch/TC57/CIM100#", store, "");
        model.read(files, null, ReportNode.NO_OP);
        return new Conversion(model, NmmNetworks.defaults()).convert();
    }

    private static List<String> lines(Network network) {
        var out = new ByteArrayOutputStream();
        NetworkSerDe.write(network, new ExportOptions().setSorted(true), out);
        return out.toString(StandardCharsets.UTF_8).lines().map(String::strip).sorted().toList();
    }

    private static List<String> without(List<String> lines, List<String> others) {
        var known = new HashSet<>(others);
        return lines.stream().filter(line -> !known.contains(line)).toList();
    }

    private static final NmmClient.Selection ALL = new NmmClient.Selection(null, List.of(), null, true);

    private static void assertSame(ReadOnlyDataSource files) throws Exception {
        var expected = lines(fromFiles(files));
        assertThat(expected).hasSizeGreaterThan(50);
        var actual = lines(service(datasetWith(files)).load(ALL).network());
        // A complete text of two networks does not help a person.
        assertThat(without(actual, expected)).as("only in the network of the service").isEmpty();
        assertThat(without(expected, actual)).as("only in the network of the files").isEmpty();
        assertThat(actual).hasSameSizeAs(expected);
    }

    // [utest->dsn~powsybl-queries~1]
    @Test
    void theNetworkOfOneGridIsTheSame() throws Exception {
        assertSame(Cgmes3Catalog.svedala().dataSource());
    }

    // [utest->dsn~powsybl-queries~1]
    @Test
    void theNetworkOfTwoGridsWithABoundaryIsTheSame() throws Exception {
        assertSame(Cgmes3Catalog.microGrid().dataSource());
    }

    // [utest->dsn~powsybl-results~1]
    @Test
    void theResultOfAPowerFlowIsInTheContext() throws Exception {
        var dataset = datasetWith(Cgmes3Catalog.svedala().dataSource());
        var service = service(dataset);
        var loaded = service.load(ALL);
        assertThat(LoadFlow.run(loaded.network()).isFullyConverged()).isTrue();
        service.sendResults(loaded, null, "Power flow");
        var context = send("GET", "/" + dataset + "/context", new byte[0], "text/plain").body();
        assertThat(context).contains("\"graph\":\"cgmes:model:SV\"");
        var again = service.load(ALL).network();
        for (var bus : loaded.network().getBusView().getBuses()) {
            var other = again.getBusView().getBus(bus.getId());
            assertThat(other.getV()).as(bus.getId()).isCloseTo(bus.getV(), Offset.offset(1e-3));
        }
    }

    // [utest->dsn~powsybl-queries~1]
    @Test
    void anIncompleteGridIsAnError() throws Exception {
        var dataset = "d" + UUID.randomUUID();
        send("PUT", "/datasets/" + dataset, new byte[0], "text/plain");
        assertThatThrownBy(() -> service(dataset).load(ALL)).isInstanceOf(NmmException.class);
        assertThatThrownBy(() -> service("absent").load(ALL)).isInstanceOf(NmmException.class).hasMessageContaining("404");
    }
}
