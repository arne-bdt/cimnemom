package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.cgmes.conformity.Cgmes3Catalog;
import com.powsybl.iidm.network.BoundaryLineFilter;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.SwitchKind;
import com.powsybl.iidm.network.extensions.ReferencePriority;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.loadflow.LoadFlowResult;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import io.github.arnebdt.cimnemom.web.ServiceClient;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.core.Quad;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** After each change, a network from the memory must give the same result as a new one: the values, the limits and the exported statements. */
// [utest->dsn~powsybl-networks~3]
@Execution(ExecutionMode.CONCURRENT)
class WarmNetworksTest {

    private static final String SVEDALA = "http://svedala.sd/CGMES";
    private static final TestServices SERVICES = new TestServices();

    @BeforeAll
    static void start() throws Exception {
        SERVICES.start();
    }

    @AfterAll
    static void stop() {
        SERVICES.close();
    }

    /**
     * @param slack    the voltage levels with a slack node
     * @param boundary the voltages at the boundary
     * @param export   the statements of the stored result
     */
    private record Answer(Network network, LoadFlowResult result, List<Limits.Violation> violations, Double highest, long missed, boolean isWithoutVoltages, List<String> slack, Map<String, Double> boundary,
                          Map<String, Node> export) {
    }

    private static NmmNetworks service(String dataset) {
        return new NmmNetworks(new NmmClient(new ServiceClient(), URI.create(SERVICES.address()), dataset, null, Duration.ofMinutes(1)));
    }

    private static Answer calculate(WarmNetworks networks, String dataset, NmmClient.Selection selection, String authority, LoadFlowParameters parameters) {
        var entry = networks.take(service(dataset), dataset, selection, Calculations.needsVoltages(parameters));
        var solution = Calculations.calculate(entry, parameters, true);
        var result = solution.result();
        var network = entry.loaded().network();
        var limits = Limits.of(network);
        var slack = result.getComponentResults().stream().flatMap(part -> part.getSlackBusResults().stream()).map(item -> network.getBusView().getBus(item.getId()).getVoltageLevel().getId()).toList();
        var boundary = new HashMap<String, Double>();
        network.getBoundaryLines().forEach(line -> boundary.put(line.getId(), line.getBoundary().getV()));
        var export = result.isFullyConverged() ? export(service(dataset).results(entry.loaded(), authority), network) : Map.<String, Node>of();
        var answer = new Answer(network, result, limits.violations(), limits.highest(), VoltageTargets.missed(network), solution.isWithoutVoltages(), slack, boundary, export);
        networks.giveBack(entry);
        return answer;
    }

    /**
     * PowSyBl gives other numbers to its topological nodes in a new network. Thus the first terminal of a node is its name here. The nodes at the boundary are not in the answer.
     * PowSyBl reads their names from the topology, which is not in the context after a change of the values. Only a network from the memory still has the names.
     */
    private static Map<String, Node> export(byte[] document, Network network) {
        var data = DatasetGraphFactory.create();
        RDFParser.source(new ByteArrayInputStream(document)).lang(JellyLanguage.JELLY).parse(data);
        var nodes = new HashMap<Node, Node>();
        data.stream().filter(quad -> quad.getPredicate().getURI().endsWith("Terminal.TopologicalNode"))
                .forEach(quad -> nodes.merge(quad.getObject(), quad.getSubject(), (a, b) -> a.toString().compareTo(b.toString()) < 0 ? a : b));
        var ends = network.getBoundaryLineStream(BoundaryLineFilter.ALL).map(line -> NodeFactory.createURI("urn:uuid:" + line.getProperty("CGMES.Terminal_Boundary"))).collect(Collectors.toSet());
        var boundary = data.stream().filter(quad -> ends.contains(quad.getSubject()) && quad.getPredicate().getURI().endsWith("Terminal.TopologicalNode")).map(Quad::getObject).collect(Collectors.toSet());
        data.stream().map(Quad::getObject).filter(node -> node.isURI() && node.getURI().endsWith("_ACLS_TN")).forEach(boundary::add);
        data.stream().filter(quad -> boundary.contains(quad.getObject())).toList()
                .forEach(quad -> data.deleteAny(quad.getGraph(), quad.getSubject(), quad.getPredicate().getURI().contains("#Sv") ? Node.ANY : quad.getPredicate(), Node.ANY));
        var result = new TreeMap<String, Node>();
        data.stream().map(Quad::asTriple).filter(triple -> triple.getPredicate().getURI().matches(".*#(Sv|Terminal|TopologicalIsland.AngleRef).*")).forEach(triple -> {
            // A state has no name of its own. It belongs to the object that it refers to.
            var subject = data.stream(Node.ANY, triple.getSubject(), Node.ANY, Node.ANY).filter(quad -> quad.getObject().isURI() && quad.getPredicate().getURI().contains("#Sv"))
                    .map(Quad::getObject).findFirst().orElse(triple.getSubject());
            result.put(nodes.getOrDefault(subject, subject) + " " + triple.getPredicate().getLocalName(), nodes.getOrDefault(triple.getObject(), triple.getObject()));
        });
        assertThat(result).hasSizeGreaterThan(100);
        return result;
    }

    private static void assertSame(String change, Answer warm, Answer fresh) {
        assertThat(fresh.result().isFullyConverged()).as("solution after: " + change).isTrue();
        assertThat(warm.result().isFullyConverged()).as("solution in memory after: " + change).isTrue();
        assertThat(warm.highest()).as("highest loading after: " + change).isEqualTo(fresh.highest());
        assertThat(warm.violations()).as("violated limits after: " + change).isEqualTo(fresh.violations());
        assertThat(warm.missed()).as("generators without their voltage after: " + change).isEqualTo(fresh.missed());
        assertThat(warm.boundary().keySet()).isEqualTo(fresh.boundary().keySet());
        fresh.boundary().forEach((line, value) -> assertThat(warm.boundary().get(line)).as(line + " after: " + change).isCloseTo(value, within(1e-3)));
        assertThat(warm.slack()).as("slack nodes after: " + change).isEqualTo(fresh.slack());
        assertThat(warm.isWithoutVoltages()).as("start without voltages after: " + change).isEqualTo(fresh.isWithoutVoltages());
        assertThat(warm.result().getComponentResults()).hasSameSizeAs(fresh.result().getComponentResults());
        for (int i = 0; i < warm.result().getComponentResults().size(); i++) {
            assertThat(warm.result().getComponentResults().get(i).getDistributedActivePower()).as("balance after: " + change)
                    .isCloseTo(fresh.result().getComponentResults().get(i).getDistributedActivePower(), within(1e-3));
        }
        assertThat(without(warm.export(), fresh.export())).as("only in the export from the memory after: " + change).isEmpty();
        assertThat(without(fresh.export(), warm.export())).as("only in the export of the new network after: " + change).isEmpty();
        fresh.export().forEach((key, value) -> {
            var actual = warm.export().get(key).toString();
            try {
                assertThat(number(warm.export().get(key))).as(key + " after: " + change).isCloseTo(number(value), within(1e-3));
            } catch (NumberFormatException e) {
                assertThat(actual).as(key + " after: " + change).isEqualTo(value.toString());
            }
        });
    }

    private static List<String> without(Map<String, Node> all, Map<String, Node> others) {
        return all.keySet().stream().filter(key -> !others.containsKey(key)).toList();
    }

    private static double number(Node node) {
        return Double.parseDouble(node.isLiteral() ? node.getLiteralLexicalForm() : "");
    }

    private static final String CLOSED = "?s cim:Switch.open false ; cim:Equipment.inService true FILTER(STRSTARTS(STR(?s), \"urn:uuid:02\"))";

    /** Each change has an effect on a different part of the network. The value ?n is the new value. */
    private static Map<String, String> changes() {
        var all = new LinkedHashMap<String, String>();
        all.put("open switches without service", set("Equipment.inService", "true", "?s cim:Switch.open true"));
        all.put("loads", set("EnergyConsumer.p", "?old * 0.99", ""));
        all.put("reactive power of loads", set("EnergyConsumer.q", "?old * 1.02", ""));
        all.put("service of switches", set("Equipment.inService", "false", CLOSED));
        all.put("service of switches back", set("Equipment.inService", "true", "?s cim:Switch.open false FILTER(STRSTARTS(STR(?s), \"urn:uuid:02\"))"));
        all.put("positions of switches", set("Switch.open", "true", CLOSED));
        all.put("switches and loads", set("Switch.open", "false", "FILTER(STRSTARTS(STR(?s), \"urn:uuid:02\"))") + " ; " + set("EnergyConsumer.p", "?old * 1.01", ""));
        all.put("generators", set("RotatingMachine.p", "?old * 0.97", ""));
        all.put("generators without power", set("RotatingMachine.p", "0", "{ SELECT ?s { ?s cim:RotatingMachine.p ?p FILTER(?p < -10) } ORDER BY ?s LIMIT 2 }"));
        all.put("generators with power again", set("RotatingMachine.p", "-20", "FILTER(?old = 0)"));
        all.put("tap positions", set("TapChanger.step", "?old + 1", ""));
        all.put("target voltages", set("RegulatingControl.targetValue", "?old * 1.002", ""));
        all.put("control of machines", set("RegulatingCondEq.controlEnabled", "false", "{ SELECT ?s { ?s cim:RegulatingCondEq.controlEnabled true ; cim:RotatingMachine.p ?p } ORDER BY ?s LIMIT 2 }"));
        all.put("regulating controls", set("RegulatingControl.enabled", "false", "{ SELECT ?s { ?s cim:RegulatingControl.enabled true } ORDER BY ?s LIMIT 3 }"));
        all.put("shunt sections", set("ShuntCompensator.sections", "IF(?old = 0, 1, 0)", "{ SELECT ?s { ?s cim:ShuntCompensator.sections ?p } ORDER BY ?s LIMIT 8 }"));
        all.put("limits", set("CurrentLimit.value", "?old * 0.9", ""));
        all.put("connection of a load", set("ACDCTerminal.connected", "false", ofFirst("EnergyConsumer.p")));
        all.put("service of a load", set("Equipment.inService", "false", "{ SELECT ?s { ?s cim:EnergyConsumer.p ?p } ORDER BY DESC(?s) LIMIT 1 }"));
        all.put("service of a generator", set("Equipment.inService", "false", "{ SELECT ?s { ?s cim:RotatingMachine.p ?p } ORDER BY DESC(?s) LIMIT 1 }"));
        all.put("some loads without service", set("Equipment.inService", "false", "{ SELECT ?s { ?s cim:EnergyConsumer.p ?p } ORDER BY ?s LIMIT 10 }"));
        all.put("loads with service again", set("Equipment.inService", "true", "?s cim:EnergyConsumer.p ?p"));
        all.put("interchange", set("ControlArea.netInterchange", "?old + 10", ""));
        all.put("participation of generators", set("GeneratingUnit.normalPF", "?old + 1", "FILTER(STRSTARTS(STR(?s), \"urn:uuid:a\"))"));
        all.put("exchange at the boundary", set("EquivalentInjection.p", "?old + 5", ""));
        all.put("a value that disappears", "DELETE { ?s cim:ACDCTerminal.connected ?old } WHERE { ?s cim:ACDCTerminal.connected ?old FILTER(!?old) }");
        return all;
    }

    private static String ofFirst(String property) {
        return "{ SELECT ?s { ?equipment cim:" + property + " ?p . GRAPH ?eq { ?s cim:Terminal.ConductingEquipment ?equipment } } ORDER BY ?s LIMIT 1 }";
    }

    private static String set(String property, String value, String condition) {
        return "DELETE { ?s cim:" + property + " ?old } INSERT { ?s cim:" + property + " ?n } WHERE { ?s cim:" + property + " ?old . " + condition + " BIND(" + value + " AS ?n) }";
    }

    /** @return false if no model has values to change */
    private static boolean change(String dataset, List<String> models, String update) throws Exception {
        boolean isChanged = false;
        for (var model : models) {
            var text = "PREFIX cim: <http://iec.ch/TC57/CIM100#> " + update.replace("DELETE {", "WITH <" + model + "> DELETE {");
            var response = SERVICES.send("POST", "/" + dataset + "/update", text.getBytes(StandardCharsets.UTF_8), "application/sparql-update");
            assertThat(response.statusCode()).as(text + response.body()).isIn(201, 204);
            isChanged |= response.statusCode() == 201;
        }
        return isChanged;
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

    private static List<String> models(String dataset, NmmClient.Selection selection) {
        return List.copyOf(service(dataset).load(selection).memory().hypothesis().keySet());
    }

    private static void examineAllChanges(String dataset, NmmClient.Selection selection, String authority, Map<String, String> settings, Set<String> names) throws Exception {
        var parameters = Parameters.of(settings);
        var networks = new WarmNetworks(1);
        var models = models(dataset, selection);
        var network = calculate(networks, dataset, selection, authority, parameters).network();
        for (var change : changes().entrySet()) {
            if (!names.contains(change.getKey())) {
                continue;
            }
            assertThat(change(dataset, models, change.getValue())).as("new values after: " + change.getKey()).isTrue();
            var warm = calculate(networks, dataset, selection, authority, parameters);
            // PowSyBl keeps the last value if a value disappears. Thus only this change needs a new network.
            assertThat(warm.network() == network).as("the network is from the memory after: " + change.getKey()).isEqualTo(!change.getKey().equals("a value that disappears"));
            assertSame(change.getKey(), warm, calculate(new WarmNetworks(1), dataset, selection, authority, parameters));
        }
    }

    @Test
    void eachChangeHasTheSameEffectAsInANewNetwork() throws Exception {
        examineAllChanges(demo(), new NmmClient.Selection(null, List.of(SVEDALA), null, true), SVEDALA, Map.of(), changes().keySet());
    }

    @Test
    void eachChangeHasTheSameEffectInTwoGrids() throws Exception {
        examineAllChanges(demo(), new NmmClient.Selection(null, List.of(), null, true), SVEDALA, Map.of(), changes().keySet());
    }

    @Test
    void eachChangeHasTheSameEffectWithTheControlOfTapChangers() throws Exception {
        var dataset = SERVICES.datasetWith(Cgmes3Catalog.microGrid().dataSource(), ".*xml");
        var selection = new NmmClient.Selection(null, List.of(), null, true);
        var authority = service(dataset).load(selection).memory().report().models().stream().filter(item -> item.profile().equals("SSH")).map(NmmClient.Item::mas).sorted().findFirst().orElseThrow();
        examineAllChanges(dataset, selection, authority, Map.of("transformerVoltageControlOn", "true", "shuntCompensatorVoltageControlOn", "true", "phaseShifterRegulationOn", "true"),
                // This small grid has no useful switches, and it has no solution without its generators and loads.
                Set.of("loads", "reactive power of loads", "generators", "tap positions", "target voltages", "shunt sections", "limits", "connection of a load", "interchange",
                        "exchange at the boundary"));
    }

    /** The parameters of the earlier calculations, outages and the capacity must have no effect. */
    @Test
    void anEarlierCalculationHasNoEffect() throws Exception {
        var dataset = demo();
        var selection = new NmmClient.Selection(null, List.of(SVEDALA), null, true);
        var networks = new WarmNetworks(1);
        var usual = Map.<String, String>of();
        for (var settings : List.of(usual, Map.of("transformerVoltageControlOn", "true", "shuntCompensatorVoltageControlOn", "true"), usual, Map.of("componentMode", "ALL_CONNECTED"), usual,
                Map.of("balanceType", "PROPORTIONAL_TO_CONFORM_LOAD"), usual, Map.of("useReactiveLimits", "false"), usual,
                // Only one generator compensates the imbalance. Then the selection of the slack node has a large effect.
                Map.of("distributedSlack", "false"), Map.of("distributedSlack", "false", "slackBusSelectionMode", "LARGEST_GENERATOR"), Map.of("distributedSlack", "false"),
                Map.of("slackBusSelectionMode", "LARGEST_GENERATOR"), usual, Map.of("writeReferenceTerminals", "false"), usual)) {
            var parameters = Parameters.of(settings);
            var warm = calculate(networks, dataset, selection, SVEDALA, parameters);
            assertSame("parameters " + settings, warm, calculate(new WarmNetworks(1), dataset, selection, SVEDALA, parameters));
            // Nothing changed. Thus this is the same result, and not only an equal one.
            assertThat(calculate(networks, dataset, selection, SVEDALA, Parameters.of(settings)).result()).isSameAs(warm.result());
        }
        var parameters = Parameters.of(usual);
        var fresh = calculate(new WarmNetworks(1), dataset, selection, SVEDALA, parameters);
        try (var threads = new SharedThreads(2, 50)) {
            for (boolean isOutage : new boolean[] {true, false}) {
                var entry = networks.take(service(dataset), dataset, selection, false);
                Calculations.calculate(entry, parameters, true);
                if (isOutage) {
                    Outages.examine(entry.loaded().network(), parameters, Parameters.outages(Map.of("outageMinNominalVoltage", "380")), new Outages.Size(100, 10), threads, (done, all) -> { });
                } else {
                    Capacities.examine(entry.loaded().network(), parameters, Parameters.capacities(Map.of("capacityMinNominalVoltage", "380")), 20_000, threads, (done, all) -> { });
                }
                entry.setResult(null, null);
                networks.giveBack(entry);
                assertSame(isOutage ? "outages" : "capacity", calculate(networks, dataset, selection, SVEDALA, parameters), fresh);
            }
        }
        // The two reports did not make a new network.
        change(dataset, models(dataset, selection), changes().get("positions of switches"));
        assertSame("positions of switches", calculate(networks, dataset, selection, SVEDALA, parameters), calculate(new WarmNetworks(1), dataset, selection, SVEDALA, parameters));
    }

    /** The slack node of an earlier version of the data is not in operation. The next version must not keep the slack node that replaced it. */
    @Test
    void anEarlierSlackNodeHasNoEffect() throws Exception {
        var dataset = demo();
        var selection = new NmmClient.Selection(null, List.of(SVEDALA), null, true);
        var networks = new WarmNetworks(1);
        var parameters = Parameters.of(Map.of("distributedSlack", "false"));
        var first = calculate(networks, dataset, selection, SVEDALA, parameters);
        var breakers = first.network().getVoltageLevel(first.slack().getFirst()).getNodeBreakerView().getSwitchStream()
                .filter(item -> !item.isFictitious() && !item.isOpen() && item.getKind() == SwitchKind.BREAKER).map(item -> "<" + TripleWriter.identifier(item.getId()).getURI() + ">").sorted().toList();
        // Every second one is sufficient to move the slack node. Without all of them, the grid has no solution.
        var condition = "FILTER(?s IN (" + IntStream.range(0, breakers.size()).filter(i -> i % 2 == 1).mapToObj(breakers::get).collect(Collectors.joining(", ")) + "))";
        var models = models(dataset, selection);
        for (var isOpen : List.of("true", "false")) {
            change(dataset, models, set("Switch.open", isOpen, condition));
            var warm = calculate(networks, dataset, selection, SVEDALA, parameters);
            assertSame("open: " + isOpen, warm, calculate(new WarmNetworks(1), dataset, selection, SVEDALA, parameters));
            assertThat(warm.network()).isSameAs(first.network());
            assertThat(warm.slack().equals(first.slack())).isEqualTo(isOpen.equals("false"));
        }
    }

    /** The start values can come only from the SV of the data, and not from an earlier calculation. */
    @Test
    void previousVoltagesComeFromTheData() throws Exception {
        var dataset = demo();
        var selection = new NmmClient.Selection(null, List.of(SVEDALA), null, true);
        var networks = new WarmNetworks(1);
        var previous = Parameters.of(Map.of("voltageInitMode", "PREVIOUS_VALUES"));
        var usual = Parameters.of(Map.of());
        // The network in memory contains a different result than the SV of the data.
        calculate(networks, dataset, selection, SVEDALA, Parameters.of(Map.of("useReactiveLimits", "false")));
        var warm = calculate(networks, dataset, selection, SVEDALA, previous);
        assertThat(warm.isWithoutVoltages()).isFalse();
        assertSame("voltages of the data", warm, calculate(new WarmNetworks(1), dataset, selection, SVEDALA, previous));

        // The SV does not agree with the new loads. Thus it is not in the context.
        change(dataset, models(dataset, selection), changes().get("loads"));
        calculate(networks, dataset, selection, SVEDALA, usual);
        warm = calculate(networks, dataset, selection, SVEDALA, previous);
        assertThat(warm.isWithoutVoltages()).isTrue();
        assertSame("no voltages in the data", warm, calculate(new WarmNetworks(1), dataset, selection, SVEDALA, previous));
        var automatic = calculate(new WarmNetworks(1), dataset, selection, SVEDALA, usual);
        assertThat(warm.highest()).isEqualTo(automatic.highest());
        assertThat(warm.result().getComponentResults().getFirst().getIterationCount()).isEqualTo(automatic.result().getComponentResults().getFirst().getIterationCount());
    }

    /** The priority has an effect on the reference of all angles. */
    @Test
    void aPriorityDoesNotStayAfterEquipmentWasOutOfService() throws Exception {
        var dataset = demo();
        var selection = new NmmClient.Selection(null, List.of(SVEDALA), null, true);
        var networks = new WarmNetworks(1);
        var parameters = Parameters.of(Map.of("referenceBusSelectionMode", "GENERATOR_REFERENCE_PRIORITY"));
        var network = calculate(networks, dataset, selection, SVEDALA, parameters).network();
        var models = models(dataset, selection);
        var generator = network.getGeneratorStream().filter(item -> item.getNameOrId().equals("ERIKSHAMN_G1")).map(Generator::getId).findFirst().orElseThrow();
        assertThat(ReferencePriority.get(network.getGenerator(generator))).isZero();
        var condition = "FILTER(?s = <" + TripleWriter.identifier(generator).getURI() + ">)";
        for (var value : List.of("SynchronousMachine.referencePriority 1", "Equipment.inService false", "Equipment.inService true", "SynchronousMachine.referencePriority 0")) {
            assertThat(change(dataset, models, set(value.split(" ")[0], value.split(" ")[1], condition))).as(value).isTrue();
            var warm = calculate(networks, dataset, selection, SVEDALA, parameters);
            var fresh = calculate(new WarmNetworks(1), dataset, selection, SVEDALA, parameters);
            assertThat(warm.network()).isSameAs(network);
            assertThat(ReferencePriority.get(network.getGenerator(generator))).as(value).isEqualTo(ReferencePriority.get(fresh.network().getGenerator(generator)));
            assertSame(value, warm, fresh);
        }
    }

    /** Two threads calculate the same times again and again, and share the networks. */
    @Test
    void timesInParallelHaveTheirOwnResults() throws Exception {
        var source = Cgmes3Catalog.svedala().dataSource();
        var dataset = SERVICES.datasetWith(source, ".*EQ.*xml");
        String text;
        try (var in = source.newInputStream(source.listNames(".*SSH.*xml").iterator().next())) {
            text = TestServices.inService(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
        var changes = List.<String[]>of(new String[] {"", ""}, new String[] {"(<cim:Breaker rdf:about=\"#_02(?:(?!</cim:Breaker>)[\\s\\S])*?Switch\\.open>)false", "$1true"},
                new String[] {"(<cim:TapChanger\\.step>)(-?)\\d+", "$1$22"}, new String[] {"(<cim:Breaker rdf:about=\"#_02(?:(?!</cim:Breaker>)[\\s\\S])*?inService>)true", "$1false"});
        var selections = new ArrayList<NmmClient.Selection>();
        var expected = new ArrayList<Answer>();
        var parameters = Parameters.of(Map.of());
        for (int i = 0; i < changes.size(); i++) {
            var time = "2030-01-01T0" + i + ":30:00Z";
            var document = (i == 0 ? text : text.replaceAll(changes.get(i)[0], changes.get(i)[1])).replaceFirst("(FullModel rdf:about=\")[^\"]*", "$1urn:uuid:" + UUID.randomUUID())
                    .replaceFirst("(Model\\.scenarioTime>)[^<]*", "$1" + time);
            assertThat(SERVICES.send("POST", "/" + dataset + "/cimxml", document.getBytes(StandardCharsets.UTF_8), "application/xml").statusCode()).isEqualTo(201);
            selections.add(new NmmClient.Selection(null, List.of(), Instant.parse(time), true));
        }
        for (var selection : selections) {
            expected.add(calculate(new WarmNetworks(1), dataset, selection, null, parameters));
        }
        assertThat(expected.stream().map(Answer::export).distinct()).hasSizeGreaterThan(2);
        var networks = new WarmNetworks(2);
        try (var threads = Executors.newFixedThreadPool(2)) {
            var tasks = new ArrayList<Callable<Void>>();
            for (int i = 0; i < 16; i++) {
                int place = i * 3 % 4;
                tasks.add(() -> {
                    assertSame("time " + place, calculate(networks, dataset, selections.get(place), null, parameters), expected.get(place));
                    return null;
                });
            }
            for (var task : threads.invokeAll(tasks)) {
                task.get();
            }
        }
    }
}
