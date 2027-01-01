package io.github.arnebdt.cimnemom.powsybl;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.powsybl.cgmes.conformity.Cgmes3Catalog;
import com.powsybl.cgmes.conversion.Conversion;
import com.powsybl.cgmes.model.triplestore.CgmesModelTripleStore;
import com.powsybl.commons.datasource.ReadOnlyDataSource;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.BoundaryLine;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TieLine;
import com.powsybl.iidm.serde.ExportOptions;
import com.powsybl.iidm.serde.NetworkSerDe;
import com.powsybl.loadflow.LoadFlow;
import com.powsybl.triplestore.api.PropertyBags;
import com.powsybl.triplestore.impl.rdf4j.TripleStoreRDF4J;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import io.github.arnebdt.cimnemom.web.ServiceClient;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.ResultSetFormatter;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The network from the NMM service is the same as the network from the files. */
class NmmNetworksTest {

    private static final HttpClient HTTP = new ServiceClient();
    private static final TestServices SERVICES = new TestServices();
    private static String address;

    @BeforeAll
    static void start() throws Exception {
        SERVICES.start();
        address = SERVICES.address();
    }

    @AfterAll
    static void stop() {
        SERVICES.close();
    }

    private static HttpResponse<String> send(String method, String path, byte[] body, String type) throws Exception {
        return SERVICES.send(method, path, body, type);
    }

    /** Import the files of a test model. The library of PowSyBl contains them. */
    private static String datasetWith(ReadOnlyDataSource files) throws Exception {
        return datasetWith(files, ".*xml");
    }

    private static String datasetWith(ReadOnlyDataSource files, String names) throws Exception {
        return SERVICES.datasetWith(files, names, TestServices::inService);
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
        // PowSyBl ignores the service status in the files, and this module does not.
        var dataset = datasetWith(files);
        // Without the prefixes, the service rejects each query that the module sends before PowSyBl needs it.
        var messages = new ListAppender<ILoggingEvent>();
        messages.start();
        var logger = (Logger) LoggerFactory.getLogger(NmmClient.class);
        logger.addAppender(messages);
        List<String> actual;
        try {
            actual = lines(service(dataset).load(ALL).network());
        } finally {
            logger.detachAppender(messages);
        }
        assertThat(messages.list).extracting(ILoggingEvent::getFormattedMessage).noneMatch(message -> message.contains("rejected"));
        // A complete text of two networks does not help a person.
        assertThat(without(actual, expected)).as("only in the network of the service").isEmpty();
        assertThat(without(expected, actual)).as("only in the network of the files").isEmpty();
        assertThat(actual).hasSameSizeAs(expected);
    }

    // [utest->dsn~powsybl-queries~6]
    @Test
    void theNetworkOfOneGridIsTheSame() throws Exception {
        assertSame(Cgmes3Catalog.svedala().dataSource());
    }

    // [utest->dsn~powsybl-queries~6]
    @Test
    void theNetworkOfTwoGridsWithABoundaryIsTheSame() throws Exception {
        assertSame(Cgmes3Catalog.microGrid().dataSource());
    }

    // [utest->dsn~powsybl-results~4]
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

    // [utest->dsn~powsybl-queries~6]
    @Test
    void theBoundaryConnectsTheGridsAlsoWithADifferentHeader() throws Exception {
        // The boundaries of the demo have a header with DCAT, and it does not contain the profile.
        var dataset = demo();
        var service = service(dataset);
        var one = service.load(new NmmClient.Selection(null, List.of("http://svedala.sd/CGMES"), null, false)).network();
        assertThat(one.getBoundaryLineCount()).isPositive();
        var both = service.load(new NmmClient.Selection(null, List.of(), null, false)).network();
        assertThat(both.getTieLineCount()).isPositive();
        assertThat(both.getBusView().getBusStream().map(bus -> bus.getConnectedComponent().getNum()).filter(number -> number == 0).count())
                .isGreaterThan(one.getBusView().getBusStream().count());
    }

    private static String demo() throws Exception {
        var dataset = SERVICES.dataset();
        for (var name : List.of("cimxml?kind=common common", "cimxml grids")) {
            var parts = name.split(" ");
            var response = send("POST", "/" + dataset + "/" + parts[0], Files.readAllBytes(Path.of("src/demo", parts[1] + ".zip")), "application/zip");
            assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        }
        return dataset;
    }

    private static List<String[]> rows(byte[] result, String pattern) {
        var data = DatasetGraphFactory.create();
        RDFParser.source(new ByteArrayInputStream(result)).lang(JellyLanguage.JELLY).parse(data);
        var query = "PREFIX cim: <http://iec.ch/TC57/CIM100#> SELECT ?node ?value { " + pattern + " }";
        try (var execution = QueryExecution.dataset(DatasetFactory.wrap(data)).query(query).build()) {
            return ResultSetFormatter.toList(execution.execSelect()).stream()
                    .map(row -> new String[]{row.get("node").toString(), row.contains("value") ? row.getLiteral("value").getLexicalForm() : null}).toList();
        }
    }

    private static String anyAuthority(NmmNetworks.LoadedNetwork loaded) {
        return loaded.memory().report().models().stream().filter(NmmClient.Item::isGrid).map(NmmClient.Item::mas).sorted().findFirst().orElseThrow();
    }

    private static final String VOLTAGES = "GRAPH ?sv { ?v cim:SvVoltage.TopologicalNode ?node ; cim:SvVoltage.v ?value }";

    /** The nodes at the two halves of the line. A CGMES 3.0 boundary has no topological nodes, thus PowSyBl makes one node for the two halves. */
    private static Set<String> borderNodes(byte[] result, TieLine line) {
        return Stream.of(line.getBoundaryLine1(), line.getBoundaryLine2()).flatMap(half -> {
            var terminal = TripleWriter.identifier(half.getAliasFromType("CGMES.Terminal_Boundary").orElseThrow());
            return rows(result, "GRAPH ?tp { <" + terminal + "> cim:Terminal.TopologicalNode ?node }").stream();
        }).map(row -> row[0]).collect(Collectors.toSet());
    }

    private static List<Double> voltages(byte[] result, String node) {
        return rows(result, VOLTAGES).stream().filter(row -> row[0].equals(node)).map(row -> Double.valueOf(row[1])).toList();
    }

    // [utest->dsn~powsybl-results~4]
    @Test
    void eachNodeAtABorderHasTheCalculatedVoltage() throws Exception {
        // Without TP, the data contains no topological node for the border.
        var dataset = datasetWith(Cgmes3Catalog.microGrid().dataSource(), ".*(EQ|SSH).*xml");
        var service = service(dataset);
        var loaded = service.load(ALL);
        assertThat(LoadFlow.run(loaded.network()).isFullyConverged()).isTrue();
        var result = service.results(loaded, anyAuthority(loaded));
        assertThat(loaded.network().getTieLines()).isNotEmpty().allSatisfy(line -> {
            var nodes = borderNodes(result, line);
            assertThat(nodes).as(line.getId()).hasSize(1);
            assertThat(voltages(result, nodes.iterator().next())).as(line.getId()).singleElement().satisfies(voltage ->
                    assertThat(voltage).isCloseTo(line.getBoundaryLine1().getBoundary().getV(), Offset.offset(0.01)));
        });
        assertThat(rows(result, VOLTAGES + " FILTER NOT EXISTS { GRAPH ?tp { ?node a cim:TopologicalNode } }")).as("voltages of an unknown node").isEmpty();
        assertThat(rows(result, "GRAPH ?sv { ?island cim:TopologicalIsland.TopologicalNodes ?node } FILTER NOT EXISTS { GRAPH ?tp { ?node a cim:TopologicalNode } }"))
                .as("unknown nodes in an island").isEmpty();

        // The next calculation finds the node in the first result.
        service.sendResults(loaded, anyAuthority(loaded), "Power flow");
        var again = service.load(ALL);
        assertThat(LoadFlow.run(again.network()).isFullyConverged()).isTrue();
        var next = service.results(again, anyAuthority(again));
        assertThat(again.network().getTieLines()).isNotEmpty().allSatisfy(line ->
                assertThat(borderNodes(next, line)).as(line.getId()).singleElement().satisfies(node -> assertThat(voltages(next, node)).hasSize(1)));
    }

    /** The voltage of an earlier result in the data must not be the voltage of the new one. */
    // [utest->dsn~powsybl-results~4]
    @Test
    void aBorderGetsTheVoltageOfTheNewestCalculation() throws Exception {
        var dataset = datasetWith(Cgmes3Catalog.microGrid().dataSource(), ".*(EQ|SSH).*xml");
        var service = service(dataset);
        var first = service.load(ALL);
        assertThat(LoadFlow.run(first.network()).isFullyConverged()).isTrue();
        var old = service.results(first, anyAuthority(first));
        service.sendResults(first, anyAuthority(first), "Power flow");
        // The voltages of the first result are in the new network.
        var second = service.load(ALL);
        second.network().getLoads().forEach(load -> load.setQ0(load.getQ0() + 10));
        assertThat(LoadFlow.run(second.network()).isFullyConverged()).isTrue();
        var next = service.results(second, anyAuthority(second));
        assertThat(second.network().getTieLines()).isNotEmpty().allSatisfy(line -> {
            var voltage = voltages(next, borderNodes(next, line).iterator().next()).getFirst();
            assertThat(voltage).as(line.getId()).isCloseTo(line.getBoundaryLine1().getBoundary().getV(), Offset.offset(0.01));
            assertThat(voltage).as(line.getId()).isNotCloseTo(voltages(old, borderNodes(old, line).iterator().next()).getFirst(), Offset.offset(0.05));
        });
    }

    /** Without the other grid, each line ends at the border. */
    // [utest->dsn~powsybl-results~4]
    @Test
    void aBorderOfOneGridHasTheCalculatedVoltage() throws Exception {
        var dataset = datasetWith(Cgmes3Catalog.microGrid().dataSource(), ".*(BE_EQ|BE_SSH|EQ_?BD|COMMON|CommonData).*xml");
        var service = service(dataset);
        var loaded = service.load(ALL);
        assertThat(loaded.network().getTieLineCount()).isZero();
        assertThat(LoadFlow.run(loaded.network()).isFullyConverged()).isTrue();
        var result = service.results(loaded, anyAuthority(loaded));
        assertThat(loaded.network().getBoundaryLines()).isNotEmpty().allSatisfy(line -> {
            var terminal = TripleWriter.identifier(line.getAliasFromType("CGMES.Terminal_Boundary").orElseThrow());
            var node = rows(result, "GRAPH ?tp { <" + terminal + "> cim:Terminal.TopologicalNode ?node . ?node a cim:TopologicalNode }").getFirst()[0];
            assertThat(voltages(result, node)).as(line.getId()).singleElement().satisfies(voltage ->
                    assertThat(voltage).isCloseTo(line.getBoundary().getV(), Offset.offset(0.01)));
        });
    }

    /** Open the end of each line in its own grid. */
    private static void disconnect(String dataset, NmmNetworks.LoadedNetwork loaded, List<BoundaryLine> halves) throws Exception {
        var terminals = halves.stream().map(half -> TripleWriter.identifier(half.getAliasFromType("CGMES.Terminal1").orElseThrow())).map(node -> "<" + node + ">").collect(Collectors.joining(" "));
        var update = loaded.used().stream().filter(link -> link.startsWith("cgmes:model:SSH:")).map(link -> "WITH <" + link.replaceFirst("#.*", "") + "> DELETE { ?t cim:ACDCTerminal.connected ?old } "
                + "INSERT { ?t cim:ACDCTerminal.connected false } WHERE { VALUES ?t { " + terminals + " } ?t cim:ACDCTerminal.connected ?old }")
                .collect(Collectors.joining(" ; ", "PREFIX cim: <http://iec.ch/TC57/CIM100#> ", ""));
        var response = send("POST", "/" + dataset + "/update", update.getBytes(StandardCharsets.UTF_8), "application/sparql-update");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    // [utest->dsn~powsybl-results~4]
    @Test
    void aBorderGetsAVoltageOnlyFromACalculatedLine() throws Exception {
        var dataset = datasetWith(Cgmes3Catalog.microGrid().dataSource(), ".*(EQ|SSH).*xml");
        var service = service(dataset);
        var before = service.load(ALL);
        var lines = before.network().getTieLineStream().sorted(Comparator.comparing(TieLine::getId)).toList();
        assertThat(lines).hasSizeGreaterThan(1);
        disconnect(dataset, before, List.of(lines.getFirst().getBoundaryLine1(), lines.getLast().getBoundaryLine1(), lines.getLast().getBoundaryLine2()));
        var loaded = service.load(ALL);
        assertThat(LoadFlow.run(loaded.network()).isFullyConverged()).isTrue();
        var result = service.results(loaded, anyAuthority(loaded));
        // The connected half supplies the voltage.
        assertThat(voltages(result, borderNodes(result, lines.getFirst()).iterator().next())).singleElement().satisfies(voltage ->
                assertThat(voltage).isCloseTo(loaded.network().getTieLine(lines.getFirst().getId()).getBoundaryLine2().getBoundary().getV(), Offset.offset(0.01)));
        assertThat(voltages(result, borderNodes(result, lines.getLast()).iterator().next())).as("no calculated voltage").isEmpty();
    }

    // [utest->dsn~powsybl-queries~6]
    @Test
    void anIncompleteGridIsAnError() throws Exception {
        var dataset = "d" + UUID.randomUUID();
        send("PUT", "/datasets/" + dataset + "?type=STUDY", new byte[0], "text/plain");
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

    // [utest->dsn~powsybl-updates~5]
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

    // [utest->dsn~powsybl-updates~5]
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
