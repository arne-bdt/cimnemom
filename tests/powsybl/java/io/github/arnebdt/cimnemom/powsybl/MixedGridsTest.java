package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.cgmes.conformity.Cgmes3Catalog;
import com.powsybl.cgmes.conformity.CgmesConformity3Catalog;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Network;
import com.powsybl.loadflow.LoadFlow;
import io.github.arnebdt.cimnemom.web.ServiceClient;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Grids in which only some terminals have a connectivity node. The tests remove the other links from grids of PowSyBl. */
// [utest->dsn~powsybl-mixed-grids~1]
class MixedGridsTest {

    private static final TestServices SERVICES = new TestServices();
    private static final NmmClient.Selection ALL = new NmmClient.Selection(null, List.of(), null, true);
    private static final String ELIA = "http://elia.be/CGMES";
    private static final String TENNET = "http://tennet.nl/CGMES";
    /** The voltage levels in the first half of the identifiers. */
    private static final String FIRST_HALF = " ?node cim:ConnectivityNode.ConnectivityNodeContainer ?level FILTER(STR(?level) < \"urn:uuid:8\") ";
    private static final String OPEN_BREAKERS = "DELETE { GRAPH <SSH> { ?s cim:Switch.open ?old } } INSERT { GRAPH <SSH> { ?s cim:Switch.open true } } WHERE { { SELECT DISTINCT ?s { GRAPH <EQ> { "
            + "?s a cim:Breaker . ?t cim:Terminal.ConductingEquipment ?s ; cim:Terminal.ConnectivityNode ?node . "
            + FIRST_HALF.replace("<", ">=") + " } } ORDER BY ?s LIMIT 8 } GRAPH <SSH> { ?s cim:Switch.open ?old } }";

    @BeforeAll
    static void start() throws Exception {
        SERVICES.start();
    }

    @AfterAll
    static void stop() {
        SERVICES.close();
    }

    private static NmmNetworks service(String dataset) {
        return new NmmNetworks(new NmmClient(new ServiceClient(), URI.create(SERVICES.address()), dataset, null, Duration.ofMinutes(1)));
    }

    private static JsonNode get(String path) throws Exception {
        var response = SERVICES.send("GET", path, new byte[0], "text/plain");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JsonMapper.shared().readTree(response.body());
    }

    private static List<String> models(String dataset, String text) throws Exception {
        return get("/" + dataset + "/context").get("models").valueStream().map(item -> item.get("data").asString()).filter(name -> name.contains(text)).toList();
    }

    /** The names <EQ>, <SSH> and so on become the names of the graphs of this authority. */
    private static void change(String dataset, String authority, String update) throws Exception {
        var text = "PREFIX cim: <http://iec.ch/TC57/CIM100#> " + update;
        for (var profile : List.of("EQ", "SSH", "TP")) {
            for (var name : models(dataset, ":" + profile + ":" + authority.replaceAll("https?://", "").replace('/', '_'))) {
                text = text.replace("<" + profile + ">", "<" + name + ">");
            }
        }
        var response = SERVICES.send("POST", "/" + dataset + "/update", text.getBytes(StandardCharsets.UTF_8), "application/sparql-update");
        assertThat(response.statusCode()).as(text + response.body()).isEqualTo(201);
    }

    private static int count(String dataset, String pattern) throws Exception {
        var query = "PREFIX cim: <http://iec.ch/TC57/CIM100#> SELECT (COUNT(*) AS ?n) { " + pattern + " }";
        return get("/" + dataset + "/sparql?view=files&query=" + URLEncoder.encode(query, StandardCharsets.UTF_8)).at("/results/bindings/0/n/value").asInt();
    }

    private static Map<String, Double> flows(Network network) {
        assertThat(LoadFlow.run(network).isFullyConverged()).isTrue();
        return network.getBranchStream().filter(branch -> !Double.isNaN(branch.getTerminal1().getP())).collect(Collectors.toMap(branch -> branch.getId(), branch -> branch.getTerminal1().getP()));
    }

    private static void assertSame(Map<String, Double> actual, Map<String, Double> expected) {
        assertThat(actual.keySet()).isEqualTo(expected.keySet());
        actual.forEach((line, power) -> assertThat(power).as(line).isCloseTo(expected.get(line), Offset.offset(0.01)));
    }

    private static String svedala() throws Exception {
        // The voltages of SV are not part of the comparison.
        return SERVICES.datasetWith(Cgmes3Catalog.svedala().dataSource(), ".*_(EQ|SSH|TP)(_.*)?\\.xml", TestServices::inService);
    }

    @Test
    void theSwitchesHaveAnEffectInAMixedGrid() throws Exception {
        var complete = svedala();
        var mixed = svedala();
        change(mixed, "", "WITH <EQ> DELETE { ?t cim:Terminal.ConnectivityNode ?node } WHERE { ?t cim:Terminal.ConnectivityNode ?node ." + FIRST_HALF + "}");
        var loaded = service(mixed).load(ALL);
        var before = flows(loaded.network());
        assertSame(before, flows(service(complete).load(ALL).network()));

        change(complete, "", OPEN_BREAKERS);
        change(mixed, "", OPEN_BREAKERS);
        var expected = flows(service(complete).load(ALL).network());
        assertThat(expected).isNotEqualTo(before);
        assertSame(flows(service(mixed).load(ALL).network()), expected);
        var updated = service(mixed).update(loaded, ALL, ReportNode.NO_OP);
        assertThat(updated.network()).isSameAs(loaded.network());
        assertSame(flows(updated.network()), expected);
    }

    @Test
    void aResultKeepsTheTopologyThatIsAnInput() throws Exception {
        var dataset = SERVICES.datasetWith(CgmesConformity3Catalog.microGridBaseCaseAssembled().dataSource(), ".*xml");
        change(dataset, ELIA, "WITH <EQ> DELETE { ?t cim:Terminal.ConnectivityNode ?node } WHERE { ?t cim:Terminal.ConnectivityNode ?node }");
        // The topology of the example contains the two grids. Only the part without connectivity nodes stays.
        change(dataset, ELIA, "WITH <TP> DELETE { ?t cim:Terminal.TopologicalNode ?node } WHERE { ?t cim:Terminal.TopologicalNode ?node FILTER NOT EXISTS { GRAPH <EQ> { ?t a cim:Terminal } } }");
        var topology = models(dataset, ":TP:");
        assertThat(topology).hasSize(1);
        int given = count(dataset, "?t cim:Terminal.TopologicalNode ?node");

        var loaded = service(dataset).load(ALL);
        flows(loaded.network());
        assertThatThrownBy(() -> service(dataset).sendResults(loaded, ELIA, "Power flow")).isInstanceOf(NmmException.class).hasMessageContaining("is an input");
        service(dataset).sendResults(loaded, TENNET, "Power flow");

        assertThat(models(dataset, ":TP:")).hasSize(2).containsAll(topology);
        assertThat(models(dataset, ":SV:")).hasSize(1);
        assertThat(count(dataset, "?t cim:Terminal.TopologicalNode ?node")).isGreaterThan(given);
        assertThat(count(dataset, "{ SELECT ?t { ?t cim:Terminal.TopologicalNode ?node } GROUP BY ?t HAVING (COUNT(*) > 1) }")).as("terminals with two nodes").isZero();
        assertThat(count(dataset, "?v cim:SvVoltage.TopologicalNode ?node FILTER NOT EXISTS { ?node a cim:TopologicalNode }")).as("voltages without a node").isZero();
        assertThat(count(dataset, "?t cim:Terminal.TopologicalNode ?node FILTER NOT EXISTS { ?v cim:SvVoltage.TopologicalNode ?node }")).as("terminals without a voltage").isZero();
        assertThat(service(dataset).update(loaded, ALL, ReportNode.NO_OP).network()).isSameAs(loaded.network());

        var again = service(dataset).load(ALL).network();
        assertThat(loaded.network().getGeneratorStream().toList()).isNotEmpty().allSatisfy(generator -> {
            Bus bus = again.getGenerator(generator.getId()).getTerminal().getBusView().getBus();
            assertThat(bus.getV()).isCloseTo(generator.getTerminal().getBusView().getBus().getV(), Offset.offset(1e-6));
        });
    }

    @Test
    void aTerminalWithoutANodeIsAnError() throws Exception {
        var dataset = svedala();
        var one = "WHERE { { SELECT ?t { GRAPH <EQ> { ?t cim:Terminal.ConductingEquipment ?load . ?load a cim:ConformLoad } } ORDER BY ?t LIMIT 1 } GRAPH <GRAPH> { ?t ?p ?node } }";
        var topology = models(dataset, ":TP:").getFirst();
        change(dataset, "", ("DELETE { GRAPH <GRAPH> { ?t ?p ?node } } " + one.replace("?p ?node }", "?p ?node FILTER(?p = cim:Terminal.ConnectivityNode) }")).replace("<GRAPH>", "<EQ>"));
        service(dataset).load(ALL);
        change(dataset, "", ("DELETE { GRAPH <GRAPH> { ?t ?p ?node } } " + one.replace("?p ?node }", "?p ?node FILTER(?p = cim:Terminal.TopologicalNode) }")).replace("<GRAPH>", "<" + topology + ">"));
        assertThatThrownBy(() -> service(dataset).load(ALL)).isInstanceOf(NmmException.class).hasMessageContaining("neither a connectivity node nor a topological node");
    }

    private static final String WITHOUT_NODES = "WITH <EQ> DELETE { ?t cim:Terminal.ConnectivityNode ?node } WHERE { ?t cim:Terminal.ConnectivityNode ?node }";

    /** The header of a CGMES 3.0 grid does not tell its type. */
    @Test
    void aGridWithoutAnyConnectivityNodeHasTheSameFlows() throws Exception {
        for (boolean hasObjects : List.of(true, false)) {
            var complete = svedala();
            var branches = svedala();
            change(branches, "", WITHOUT_NODES);
            if (!hasObjects) {
                change(branches, "", "WITH <EQ> DELETE { ?n ?p ?o } WHERE { ?n a cim:ConnectivityNode ; ?p ?o }");
            }
            var topology = get("/" + branches + "/context").get("models").valueStream().filter(item -> item.get("data").asString().contains(":TP:")).toList();
            var loaded = service(branches).load(ALL);
            assertSame(flows(loaded.network()), flows(service(complete).load(ALL).network()));
            service(branches).sendResults(loaded, null, "Power flow");

            assertThat(models(branches, ":SV:")).hasSize(1);
            assertThat(get("/" + branches + "/context").get("models").valueStream().filter(item -> item.get("data").asString().contains(":TP:"))
                    .map(item -> item.get("commit"))).isEqualTo(topology.stream().map(item -> item.get("commit")).toList());
            assertThat(count(branches, "?t cim:Terminal.TopologicalNode ?node FILTER NOT EXISTS { ?v cim:SvVoltage.TopologicalNode ?node }")).as("terminals without a voltage").isZero();
            assertThat(count(branches, "?v cim:SvVoltage.TopologicalNode ?node FILTER NOT EXISTS { ?node a cim:TopologicalNode }")).as("voltages without a node").isZero();
            var again = service(branches).load(ALL).network();
            assertThat(loaded.network().getGeneratorStream().filter(generator -> generator.getTerminal().isConnected()).toList()).isNotEmpty().allSatisfy(generator ->
                    assertThat(again.getGenerator(generator.getId()).getTerminal().getBusView().getBus().getV())
                            .isCloseTo(generator.getTerminal().getBusView().getBus().getV(), Offset.offset(1e-6)));
        }
    }

    /** Two grids that have only their boundary in common. A grid from CGMES 2.4.15 has this form. */
    @Test
    void theResultOfTwoGridsWithoutConnectivityNodesIsComplete() throws Exception {
        var files = CgmesConformity3Catalog.microGridBaseCaseAssembled().dataSource();
        var complete = SERVICES.datasetWith(files, ".*(EQ|SSH|TP).*xml");
        var branches = SERVICES.datasetWith(files, ".*(EQ|SSH|TP).*xml");
        change(branches, ELIA, WITHOUT_NODES);
        change(branches, TENNET, WITHOUT_NODES);
        var loaded = service(branches).load(ALL);
        assertThat(loaded.network().getTieLineCount()).isPositive();
        assertSame(flows(loaded.network()), flows(service(complete).load(ALL).network()));
        service(branches).sendResults(loaded, ELIA, "Power flow");

        assertThat(count(branches, "?flow a cim:SvPowerFlow")).isPositive();
        assertThat(count(branches, "?flow a cim:SvPowerFlow FILTER NOT EXISTS { ?flow cim:SvPowerFlow.Terminal ?t }")).as("flows without a terminal").isZero();
        assertThat(count(branches, "?t cim:Terminal.TopologicalNode ?node FILTER NOT EXISTS { ?v cim:SvVoltage.TopologicalNode ?node }")).as("terminals without a voltage").isZero();
    }

    /** One incorrect terminal in a grid with connectivity nodes has large effects. Thus the message must name it. */
    @Test
    void anErrorNamesTheTerminalWithoutAConnectivityNode() throws Exception {
        var load = "{ SELECT ?t ?load { ?t cim:Terminal.ConductingEquipment ?load . ?load a cim:ConformLoad } ORDER BY ?t LIMIT 1 } ?t cim:Terminal.ConnectivityNode ?node ";
        var opened = svedala();
        change(opened, "", "WITH <EQ> DELETE { ?t cim:Terminal.ConnectivityNode ?node } WHERE { " + load + "}");
        change(opened, "", OPEN_BREAKERS);
        assertNamed(opened);

        var extended = svedala();
        change(extended, "", "WITH <EQ> DELETE { ?t cim:Terminal.ConnectivityNode ?node } INSERT { <urn:uuid:00000000-0000-4000-8000-000000000001> a cim:Terminal ; "
                + "cim:ACDCTerminal.sequenceNumber 1 ; cim:IdentifiedObject.name 'new' ; cim:Terminal.phases cim:PhaseCode.ABC ; cim:Terminal.ConnectivityNode ?node ; cim:Terminal.ConductingEquipment <urn:uuid:00000000-0000-4000-8000-000000000002> . "
                + "<urn:uuid:00000000-0000-4000-8000-000000000002> a cim:ConformLoad ; cim:IdentifiedObject.name 'new' ; cim:Equipment.EquipmentContainer ?level } "
                + "WHERE { " + load + ". ?load cim:Equipment.EquipmentContainer ?level }");
        change(extended, "", "INSERT DATA { GRAPH <SSH> { <urn:uuid:00000000-0000-4000-8000-000000000001> a cim:Terminal ; cim:ACDCTerminal.connected true . "
                + "<urn:uuid:00000000-0000-4000-8000-000000000002> a cim:ConformLoad ; cim:EnergyConsumer.p 1 ; cim:EnergyConsumer.q 0 } }");
        assertNamed(extended);
    }

    private static void assertNamed(String dataset) throws Exception {
        var loaded = service(dataset).load(ALL);
        flows(loaded.network());
        assertThatThrownBy(() -> service(dataset).sendResults(loaded, null, "Power flow")).isInstanceOf(NmmException.class)
                .hasMessageContaining("is an input").hasMessageContaining("Terminals without a connectivity node: 1, for example").hasMessageContaining("equipment (EQ)");
        assertThat(models(dataset, ":SV:")).isEmpty();
    }
}
