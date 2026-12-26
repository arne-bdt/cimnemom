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
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import io.github.arnebdt.cimnemom.nmm.NmmApplication;
import io.github.arnebdt.cimnemom.store.StoreApplication;
import java.io.ByteArrayInputStream;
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
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraphFactory;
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
        return datasetWith(files, ".*xml");
    }

    private static String datasetWith(ReadOnlyDataSource files, String names) throws Exception {
        var dataset = "d" + UUID.randomUUID();
        assertThat(send("PUT", "/datasets/" + dataset, new byte[0], "text/plain").statusCode()).isEqualTo(201);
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

    // [utest->dsn~powsybl-results~2]
    @Test
    void theResultOfAPowerFlowIsInTheContext() throws Exception {
        var dataset = datasetWith(Cgmes3Catalog.svedala().dataSource());
        var service = service(dataset);
        var loaded = service.load(ALL);
        assertThat(LoadFlow.run(loaded.network()).isFullyConverged()).isTrue();
        assertThat(states(service.results(loaded, null))).hasSizeGreaterThan(50).isEqualTo(states(service.results(loaded, null)));
        service.sendResults(loaded, null, "Power flow");
        var context = send("GET", "/" + dataset + "/context", new byte[0], "text/plain").body();
        assertThat(context).contains("\"graph\":\"cgmes:model:SV\"");
        var again = service.load(ALL).network();
        for (var bus : loaded.network().getBusView().getBuses()) {
            var other = again.getBusView().getBus(bus.getId());
            assertThat(other.getV()).as(bus.getId()).isCloseTo(bus.getV(), Offset.offset(1e-3));
        }
    }

    /** The identifiers of the state objects are the same in each result. */
    private static Set<String> states(byte[] result) {
        var data = DatasetGraphFactory.create();
        RDFParser.source(new ByteArrayInputStream(result)).lang(JellyLanguage.JELLY).parse(data);
        return data.stream().filter(quad -> quad.getObject().isURI() && quad.getObject().getURI().contains("#Sv")).map(quad -> quad.getSubject() + " " + quad.getObject())
                .collect(Collectors.toSet());
    }

    // [utest->dsn~powsybl-queries~1]
    @Test
    void anIncompleteGridIsAnError() throws Exception {
        var dataset = "d" + UUID.randomUUID();
        send("PUT", "/datasets/" + dataset, new byte[0], "text/plain");
        assertThatThrownBy(() -> service(dataset).load(ALL)).isInstanceOf(NmmException.class);
        assertThatThrownBy(() -> service("absent").load(ALL)).isInstanceOf(NmmException.class).hasMessageContaining("404");
    }

    /** Change the first model of a profile. The text SSH or EQ in a name of a graph becomes the complete name. */
    private static void change(String dataset, NmmNetworks.LoadedNetwork loaded, String profile, String update) throws Exception {
        var text = "PREFIX cim: <http://iec.ch/TC57/CIM100#> WITH <" + profile + "> " + update;
        for (var name : List.of("SSH", "EQ")) {
            var link = loaded.used().stream().filter(item -> item.startsWith("cgmes:model:" + name + ":")).sorted().findFirst().orElseThrow();
            text = text.replace("<" + name + ">", "<" + link.replaceFirst("#.*", "") + ">");
        }
        var response = send("POST", "/" + dataset + "/update", text.getBytes(StandardCharsets.UTF_8), "application/sparql-update");
        assertThat(response.statusCode()).as(text + response.body()).isEqualTo(201);
    }

    private static List<String> withoutNumbers(Network network) {
        return lines(network).stream().map(line -> line.replaceAll(" node[s12]?=\"[^\"]*\"", "")).toList();
    }

    /** PowSyBl gives numbers to its nodes in the sequence in which it makes switches. Thus the numbers of a new switch can be different. */
    private static void assertSameState(Network actual, Network expected) {
        var lines = withoutNumbers(actual);
        var others = withoutNumbers(expected);
        assertThat(lines).hasSameSizeAs(others);
        assertThat(without(lines, others)).as("only in the updated network").isEmpty();
        assertThat(without(others, lines)).as("only in the new network").isEmpty();
    }

    // [utest->dsn~powsybl-updates~2]
    @Test
    void newValuesChangeTheSameNetwork() throws Exception {
        for (var files : List.of(Cgmes3Catalog.svedala().dataSource(), Cgmes3Catalog.microGrid().dataSource())) {
            // The old results do not agree with new values. Thus a new network does not contain them.
            var dataset = datasetWith(files, ".*_(EQ|SSH|EQBD|EQ_BD|TPBD|TP_BD)(_.*)?\\.xml");
            var service = service(dataset);
            var loaded = service.load(ALL);
            for (var update : List.of(
                    "DELETE { ?s cim:EnergyConsumer.p ?p } INSERT { ?s cim:EnergyConsumer.p ?n } WHERE { ?s cim:EnergyConsumer.p ?p BIND(?p * 1.25 + 1 AS ?n) }",
                    "DELETE { ?s cim:RotatingMachine.p ?p } INSERT { ?s cim:RotatingMachine.p ?n } WHERE { ?s cim:RotatingMachine.p ?p BIND(?p * 0.5 AS ?n) }",
                    "DELETE { ?s cim:TapChanger.step ?p } INSERT { ?s cim:TapChanger.step ?n } WHERE { ?s cim:TapChanger.step ?p BIND(?p + 1 AS ?n) }",
                    // A disconnected terminal can need a new switch in PowSyBl.
                    "DELETE { ?s cim:ACDCTerminal.connected ?p } INSERT { ?s cim:ACDCTerminal.connected false } WHERE { { SELECT * { ?s cim:ACDCTerminal.connected ?p . ?load cim:EnergyConsumer.p ?any . GRAPH <EQ> { ?s cim:Terminal.ConductingEquipment ?load } FILTER(?p) } ORDER BY ?s LIMIT 1 } }")) {
                change(dataset, loaded, "SSH", update);
                var updated = service.update(loaded, ALL, ReportNode.NO_OP);
                assertThat(updated.network()).as(update).isSameAs(loaded.network());
                assertThat(updated.commit()).isNotEqualTo(loaded.commit());
                assertThat(updated.used()).isNotEqualTo(loaded.used());
                assertSameState(updated.network(), service.load(ALL).network());
                loaded = updated;
            }
        }
    }

    // [utest->dsn~powsybl-updates~2]
    @Test
    void aResultDoesNotChangeTheNetworkButNewEquipmentDoes() throws Exception {
        var dataset = datasetWith(Cgmes3Catalog.svedala().dataSource());
        var service = service(dataset);
        var loaded = service.load(ALL);
        assertThat(LoadFlow.run(loaded.network()).isFullyConverged()).isTrue();
        service.sendResults(loaded, null, "Power flow");
        var updated = service.update(loaded, ALL, ReportNode.NO_OP);
        assertThat(updated.network()).isSameAs(loaded.network());
        assertThat(updated.commit()).isNotEqualTo(loaded.commit());
        change(dataset, loaded, "EQ", "DELETE { ?s cim:ACLineSegment.r ?p } INSERT { ?s cim:ACLineSegment.r ?n } WHERE { ?s cim:ACLineSegment.r ?p BIND(?p * 2 AS ?n) }");
        assertThat(service.update(updated, ALL, ReportNode.NO_OP).network()).isNotSameAs(loaded.network());
    }
}
