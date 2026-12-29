package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.cgmes.conformity.Cgmes3Catalog;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.BoundaryLine;
import com.powsybl.iidm.network.BoundaryLineFilter;
import com.powsybl.iidm.network.Connectable;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Switch;
import com.powsybl.loadflow.LoadFlow;
import com.powsybl.triplestore.api.PropertyBag;
import com.powsybl.triplestore.api.PropertyBags;
import io.github.arnebdt.cimnemom.web.ServiceClient;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** Equipment that is out of service has no effect, although PowSyBl ignores its status. */
// [utest->dsn~powsybl-switch-service~1]
class ServiceStatusTest {

    private static final String CIM = "http://iec.ch/TC57/CIM100#";
    private static final TestServices SERVICES = new TestServices();
    private static final String SVEDALA = "http://svedala.sd/CGMES";

    @BeforeAll
    static void start() throws Exception {
        SERVICES.start();
    }

    @AfterAll
    static void stop() {
        SERVICES.close();
    }

    private static Graph model(String text) {
        return RDFParser.fromString("PREFIX cim: <" + CIM + "> PREFIX : <urn:x:> " + text, Lang.TURTLE).toGraph();
    }

    @Test
    void onlyTheValueFalsePutsEquipmentOutOfService() {
        var terminals = new PropertyBags();
        for (var name : List.of("a1", "b1", "b2", "c1", "d1", "e1", "e2", "f1")) {
            var row = new PropertyBag(List.of("Terminal", "ConductingEquipment"), true, true);
            row.put("Terminal", "urn:x:" + name);
            row.put("ConductingEquipment", "urn:x:" + name.charAt(0));
            terminals.add(row);
        }
        var status = ServiceStatus.of(CIM, List.of(
                model(":a cim:Equipment.inService true . :b a cim:Equipment ; cim:Equipment.inService false . :c cim:EnergyConsumer.p 1 ."),
                // All objects of a model can be out of service. The position of a switch is sufficient, thus its terminals are not in the answer.
                model(":d cim:Equipment.inService '0'^^<http://www.w3.org/2001/XMLSchema#boolean> . :e cim:Switch.open false ; cim:Equipment.inService false ."),
                // This object has no terminal in the grid.
                model(":g cim:Equipment.inService false . :f cim:Switch.open true .")), ServiceStatus.terminals(terminals));
        assertThat(status.out()).isEqualTo(nodes("b", "d", "e", "g"));
        assertThat(status.terminals()).isEqualTo(nodes("b1", "b2", "d1"));
    }

    private static Set<Node> nodes(String... names) {
        return Stream.of(names).map(name -> NodeFactory.createURI("urn:x:" + name)).collect(Collectors.toSet());
    }

    private static NmmNetworks service(String dataset) {
        return new NmmNetworks(new NmmClient(new ServiceClient(), URI.create(SERVICES.address()), dataset, null, Duration.ofMinutes(1)));
    }

    private static String demo() throws Exception {
        var dataset = SERVICES.dataset();
        for (var name : List.of("cimxml?kind=common common", "cimxml grids")) {
            var parts = name.split(" ");
            var response = SERVICES.send("POST", "/" + dataset + "/" + parts[0], Files.readAllBytes(Path.of("src/demo", parts[1] + ".zip")), "application/zip");
            assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        }
        return dataset;
    }

    private static NmmClient.Selection selection(Instant time, String... authorities) {
        return new NmmClient.Selection(null, List.of(authorities), time, true);
    }

    private static final NmmClient.Selection ALL = selection(null);

    /** The switches of the data that have the given position and service status. */
    private static Set<String> switches(NmmNetworks.LoadedNetwork loaded, boolean isOpen, boolean isInService) {
        var result = new HashSet<String>();
        loaded.memory().hypothesis().values().forEach(graph -> graph.find(null, NodeFactory.createURI(CIM + "Equipment.inService"), null)
                .filterKeep(triple -> triple.getObject().getLiteralLexicalForm().equals(String.valueOf(isInService)))
                .filterKeep(triple -> graph.contains(triple.getSubject(), NodeFactory.createURI(CIM + "Switch.open"), null)
                        && graph.find(triple.getSubject(), NodeFactory.createURI(CIM + "Switch.open"), null).next().getObject().getLiteralLexicalForm().equals(String.valueOf(isOpen)))
                .forEachRemaining(triple -> result.add(triple.getSubject().getURI())));
        return result;
    }

    private static Map<String, Boolean> positions(Network network) {
        return network.getSwitchStream().filter(item -> !item.isFictitious()).collect(Collectors.toMap(item -> TripleWriter.identifier(item.getId()).getURI(), Switch::isOpen));
    }

    private static double loading(Network network, String line) {
        return Limits.of(network).violations().stream().filter(item -> item.name().equals(line)).mapToDouble(Limits.Violation::percent).findFirst().orElseThrow();
    }

    // [utest->dsn~powsybl-voltage-targets~1]
    @Test
    void aClosedSwitchOutOfServiceDoesNotConduct() throws Exception {
        var dataset = demo();
        var loaded = service(dataset).load(ALL);
        var out = switches(loaded, false, false);
        assertThat(out).hasSize(46);
        var positions = positions(loaded.network());
        assertThat(out).allSatisfy(item -> assertThat(positions.get(item)).as(item).isTrue());
        assertThat(switches(loaded, false, true)).allSatisfy(item -> assertThat(positions.get(item)).as(item).isFalse());

        // With the closed switches, the value was 109.7 %. The SV of the data gives 129.6 % for Svedala alone.
        assertThat(LoadFlow.run(loaded.network(), Parameters.of(Map.of())).isFullyConverged()).isTrue();
        assertThat(loading(loaded.network(), "CT31_T401")).isCloseTo(126.7, within(0.3));
        // OpenLoadFlow reports a success, but these generators stay at their lowest reactive power, and their voltage is too low.
        assertThat(VoltageTargets.missed(loaded.network())).isEqualTo(3);

        var alone = service(dataset).load(selection(null, SVEDALA));
        assertThat(LoadFlow.run(alone.network(), Parameters.of(Map.of())).isFullyConverged()).isTrue();
        assertThat(loading(alone.network(), "CT31_T401")).isCloseTo(126.2, within(0.3));
    }

    private static void change(String dataset, String model, String update) throws Exception {
        var text = "PREFIX cim: <" + CIM + "> WITH <" + model + "> " + update;
        var response = SERVICES.send("POST", "/" + dataset + "/update", text.getBytes(StandardCharsets.UTF_8), "application/sparql-update");
        assertThat(response.statusCode()).as(text + response.body()).isEqualTo(201);
    }

    private static String set(String property, String value, String condition) {
        return "DELETE { ?s cim:" + property + " ?old } INSERT { ?s cim:" + property + " " + value + " } WHERE { ?s cim:" + property + " ?old ; cim:Switch.open ?open " + condition + " }";
    }

    /** Update the network in memory. It must be the same as a new one. */
    private static NmmNetworks.LoadedNetwork update(String dataset, NmmNetworks.LoadedNetwork loaded, NmmClient.Selection selection) {
        var updated = service(dataset).updateIfPossible(loaded, selection, ReportNode.NO_OP).orElseThrow();
        var fresh = service(dataset).load(selection);
        assertThat(updated.network()).isSameAs(loaded.network());
        assertThat(positions(updated.network())).isEqualTo(positions(fresh.network()));
        assertThat(updated.memory().service()).isEqualTo(fresh.memory().service());
        return updated;
    }

    @Test
    void anUpdateUsesTheNewServiceStatus() throws Exception {
        var dataset = demo();
        var loaded = service(dataset).load(ALL);
        var first = positions(loaded.network());
        var model = loaded.memory().hypothesis().keySet().stream().filter(name -> name.contains("svedala")).findFirst().orElseThrow();
        var out = switches(loaded, false, false);
        var one = switches(loaded, false, true).stream().filter(name -> first.containsKey(name)).sorted().findFirst().orElseThrow();
        var other = out.stream().sorted().findFirst().orElseThrow();

        // Only the service status of two switches changes, and no position.
        change(dataset, model, set("Equipment.inService", "false", "FILTER(?s = <" + one + ">)"));
        change(dataset, model, set("Equipment.inService", "true", "FILTER(?s = <" + other + ">)"));
        loaded = update(dataset, loaded, ALL);
        assertThat(positions(loaded.network())).containsEntry(one, true).containsEntry(other, false);

        // The position changes, but the switch stays out of service. Then the switch comes back.
        change(dataset, model, set("Switch.open", "true", "FILTER(?s = <" + one + ">)"));
        loaded = update(dataset, loaded, ALL);
        change(dataset, model, set("Switch.open", "false", "FILTER(?s = <" + one + ">)"));
        loaded = update(dataset, loaded, ALL);
        assertThat(positions(loaded.network())).containsEntry(one, true);
        change(dataset, model, set("Equipment.inService", "true", "FILTER(?s = <" + one + ">)"));
        loaded = update(dataset, loaded, ALL);
        assertThat(positions(loaded.network())).containsEntry(one, false);

        // All switches can be out of service. The other authority keeps its values.
        change(dataset, model, set("Equipment.inService", "false", ""));
        loaded = update(dataset, loaded, ALL);
        var all = positions(loaded.network());
        var own = loaded.memory().hypothesis().get(model);
        assertThat(all).allSatisfy((name, isOpen) -> assertThat(isOpen || !own.contains(NodeFactory.createURI(name), null, null)).as(name).isTrue());
        assertThat(all).containsValue(false);

        // A missing value means that the switch is in service.
        change(dataset, model, "DELETE { ?s cim:Equipment.inService ?old } WHERE { ?s cim:Equipment.inService ?old ; cim:Switch.open ?open }");
        loaded = update(dataset, loaded, ALL);
        assertThat(loaded.memory().service().out()).isNotEmpty().noneMatch(node -> all.containsKey(node.getURI()));
        assertThat(positions(loaded.network())).containsEntry(other, false);
    }

    private static Connectable<?> equipment(NmmNetworks.LoadedNetwork loaded, String name) {
        return loaded.network().getIdentifiables().stream().filter(item -> item instanceof Connectable<?> && TripleWriter.identifier(item.getId()).getURI().equals(name)).map(item -> (Connectable<?>) item)
                .findFirst().orElseThrow();
    }

    /** PowSyBl uses only the connection of the terminals. Without this rule, a line out of service carries power. */
    @Test
    void equipmentOutOfServiceHasNoConnection() throws Exception {
        var dataset = demo();
        var loaded = service(dataset).load(ALL);
        var model = loaded.memory().hypothesis().keySet().stream().filter(name -> name.contains("svedala")).findFirst().orElseThrow();
        var network = loaded.network();
        var active = NodeFactory.createURI(CIM + "Equipment.inService");
        var values = loaded.memory().hypothesis().get(model);
        assertThat(LoadFlow.run(network, Parameters.of(Map.of())).isFullyConverged()).isTrue();
        for (var all : List.<Stream<? extends Connectable<?>>>of(network.getLineStream(), network.getTwoWindingsTransformerStream(), network.getLoadStream(), network.getGeneratorStream(), network.getShuntCompensatorStream())) {
            var one = all.filter(item -> values.contains(TripleWriter.identifier(item.getId()), active, NodeFactory.createLiteralByValue(true)))
                    .filter(item -> item.getTerminals().stream().allMatch(end -> end.isConnected() && end.getBusView().getBus() != null && Math.hypot(end.getP(), end.getQ()) > 1))
                    .sorted(Comparator.comparing(Connectable::getId)).findFirst().orElseThrow();
            var name = TripleWriter.identifier(one.getId()).getURI();
            for (var isInService : new boolean[] {false, true}) {
                change(dataset, model, "DELETE { <" + name + "> cim:Equipment.inService ?old } INSERT { <" + name + "> cim:Equipment.inService " + isInService + " } WHERE { <" + name + "> cim:Equipment.inService ?old }");
                loaded = update(dataset, loaded, ALL);
                for (var state : List.of(loaded, service(dataset).load(ALL))) {
                    assertThat(equipment(state, name).getTerminals()).as(name).allMatch(end -> end.isConnected() == isInService);
                }
                assertThat(LoadFlow.run(loaded.network(), Parameters.of(Map.of())).isFullyConverged()).as(name).isTrue();
                assertThat(equipment(loaded, name).getTerminals()).as(name).allMatch(end -> isInService == Math.hypot(end.getP(), end.getQ()) > 1);
            }
        }
        assertThat(loading(loaded.network(), "CT31_T401")).isCloseTo(126.7, within(0.3));
    }

    /** An exchange out of service at the boundary has no power, and the line there stays connected. */
    @Test
    void anExchangeOutOfServiceHasNoPower() throws Exception {
        var dataset = demo();
        var loaded = service(dataset).load(ALL);
        var line = loaded.network().getBoundaryLineStream(BoundaryLineFilter.UNPAIRED).filter(item -> Math.abs(item.getP0()) > 1).min(Comparator.comparing(BoundaryLine::getId)).orElseThrow();
        var id = line.getId();
        double p = line.getP0();
        var name = "urn:uuid:" + line.getProperty("CGMES.EquivalentInjection");
        var model = loaded.memory().hypothesis().entrySet().stream().filter(entry -> entry.getValue().contains(NodeFactory.createURI(name), null, null)).map(Map.Entry::getKey).findFirst().orElseThrow();
        for (var isInService : new boolean[] {false, true}) {
            change(dataset, model, "DELETE { <" + name + "> cim:Equipment.inService ?old } INSERT { <" + name + "> cim:Equipment.inService " + isInService + " } WHERE { <" + name + "> cim:Equipment.inService ?old }");
            loaded = update(dataset, loaded, ALL);
            for (var state : List.of(loaded, service(dataset).load(ALL))) {
                assertThat(state.network().getBoundaryLine(id).getP0()).isCloseTo(isInService ? p : 0, within(1e-9));
                assertThat(state.network().getBoundaryLine(id).getTerminal().isConnected()).isTrue();
            }
        }
    }

    /** The same grid at two times: a switch is in service, and then out of service. */
    @Test
    void theServiceStatusCanChangeBetweenTwoTimes() throws Exception {
        var source = Cgmes3Catalog.svedala().dataSource();
        var dataset = SERVICES.datasetWith(source, ".*EQ.*xml");
        String text;
        try (var in = source.newInputStream(source.listNames(".*SSH.*xml").iterator().next())) {
            text = TestServices.inService(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        var breaker = Pattern.compile("(?s)<cim:Breaker rdf:about=\"#_([^\"]*)\">(?:(?!</cim:Breaker>).)*?<cim:Switch.open>false<(?:(?!</cim:Breaker>).)*</cim:Breaker>").matcher(text);
        assertThat(breaker.find()).isTrue();
        var name = "urn:uuid:" + breaker.group(1);
        var changed = text.substring(0, breaker.start()) + breaker.group().replace("inService>true<", "inService>false<") + text.substring(breaker.end());
        var times = List.of("2030-01-01T00:30:00Z", "2030-01-01T01:30:00Z");
        var documents = List.of(text, changed);
        for (int i = 0; i < 2; i++) {
            var document = documents.get(i).replaceFirst("(FullModel rdf:about=\")[^\"]*", "$1urn:uuid:" + UUID.randomUUID()).replaceFirst("(Model\\.scenarioTime>)[^<]*", "$1" + times.get(i));
            assertThat(SERVICES.send("POST", "/" + dataset + "/cimxml", document.getBytes(StandardCharsets.UTF_8), "application/xml").statusCode()).isEqualTo(201);
        }
        var loaded = service(dataset).load(selection(Instant.parse(times.get(0))));
        for (int place : new int[] {1, 0, 1}) {
            loaded = update(dataset, loaded, selection(Instant.parse(times.get(place))));
            assertThat(positions(loaded.network())).containsEntry(name, place == 1);
        }
    }

    private static JsonNode calculate(String dataset, String request) throws Exception {
        var response = SERVICES.send("POST", "/" + dataset + "/calculations", ("{\"module\":\"powsybl\",\"incomplete\":true," + request + "}").getBytes(StandardCharsets.UTF_8), "application/json");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        var state = JsonMapper.shared().readTree(response.body());
        while (!List.of("DONE", "FAILED").contains(state.get("status").asString())) {
            state = JsonMapper.shared().readTree(SERVICES.send("GET", "/" + dataset + "/calculations/" + state.get("id").asString() + "?after=" + state.get("change").asInt(), new byte[0], "text/plain").body());
        }
        assertThat(state.get("status").asString()).as(state.toString()).isEqualTo("DONE");
        return state;
    }

    /** OpenLoadFlow reports a success for this grid. The second calculation finds no change, and uses the last result. */
    // [utest->dsn~powsybl-voltage-targets~1]
    @Test
    void theResultContainsTheGeneratorsWithoutTheirVoltage() throws Exception {
        var dataset = demo();
        for (int i = 0; i < 2; i++) {
            var state = calculate(dataset, "\"authority\":\"" + SVEDALA + "\",\"parameters\":{}");
            assertThat(state.get("runs").get(0).get("result").get("values").valueStream().filter(item -> item.get("name").asString().equals("Generators that do not reach their voltage"))
                    .map(item -> item.get("value").asString())).containsExactly("3");
        }
    }
}
