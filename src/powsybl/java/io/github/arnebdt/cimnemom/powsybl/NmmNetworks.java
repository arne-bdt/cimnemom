package io.github.arnebdt.cimnemom.powsybl;

import java.util.Comparator;
import java.time.ZoneOffset;
import com.powsybl.cgmes.conversion.CgmesImport.FictitiousSwitchesCreationMode;
import com.powsybl.cgmes.conversion.CgmesImportPostProcessor;
import com.powsybl.cgmes.conversion.CgmesImportPreProcessor;
import com.powsybl.cgmes.conversion.Conversion;
import com.powsybl.cgmes.conversion.export.CgmesExportContext;
import com.powsybl.cgmes.conversion.export.StateVariablesExport;
import com.powsybl.cgmes.conversion.export.TopologyExport;
import com.powsybl.cgmes.extensions.CgmesTopologyKind;
import com.powsybl.cgmes.model.CgmesMetadataModel;
import com.powsybl.cgmes.model.CgmesMetadataModelImpl;
import com.powsybl.cgmes.model.CgmesNamespace;
import com.powsybl.cgmes.model.CgmesSubset;
import com.powsybl.cgmes.model.triplestore.CgmesModelTripleStore;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkFactory;
import com.powsybl.iidm.network.extensions.ReferencePriorities;
import com.powsybl.triplestore.api.QueryCatalog;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.xml.stream.XMLStreamWriter;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.compose.MultiUnion;
import org.apache.jena.riot.system.StreamRDFBase;
import org.apache.jena.riot.system.StreamRDFWriter;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.vocabulary.RDF;

/** Reads the grid of a scenario time from the NMM service into PowSyBl, and sends the results of a calculation back. */
public final class NmmNetworks {

    private static final String FULL_MODEL = "http://iec.ch/TC57/61970-552/ModelDescription/1#FullModel";

    /**
     * A network and the exact data that it contains.
     *
     * @param used the links to the working data. The results contain them.
     */
    public record LoadedNetwork(Network network, NmmClient.Selection selection, String commit, String authority, List<String> used, Memory memory) {

        /** Test if the network still has the values of an earlier update. Each update with new values has its own rows. */
        boolean hasSameValues(LoadedNetwork earlier) {
            return network == earlier.network && memory.store() == earlier.memory.store();
        }
    }

    /**
     * The answers of the service, for the next update of the network.
     *
     * @param terminals the terminals of each object. They are the same as long as the network is the same.
     * @param service   the equipment that is out of service
     * @param given     the topology that is an input, or null if all authorities have the same type of grid
     */
    record Memory(Conversion.Config config, String cim, NmmClient.Report report, NmmTripleStore store, Map<String, Graph> hypothesis, Map<Node, List<Node>> terminals, ServiceStatus service,
                  GivenTopology given, BiFunction<NmmNetworks, NmmClient.Selection, LoadedNetwork> reload) {
    }

    private final NmmClient client;

    public NmmNetworks(NmmClient client) {
        this.client = client;
    }

    public LoadedNetwork load(NmmClient.Selection selection) {
        return load(selection, defaults(), List.of(), List.of(), NetworkFactory.findDefault(), ReportNode.NO_OP);
    }

    /** The default settings of the PowSyBl import for files. One of them is different in the class of the conversion. */
    public static Conversion.Config defaults() {
        return new Conversion.Config().setCreateActivePowerControlExtension(true);
    }

    /** Read the network. The other parameters are the same as for the import of files in PowSyBl. */
    // [impl->dsn~powsybl-queries~5]
    public LoadedNetwork load(NmmClient.Selection selection, Conversion.Config config, List<CgmesImportPreProcessor> before, List<CgmesImportPostProcessor> after,
                              NetworkFactory factory, ReportNode messages) {
        var report = client.context(selection);
        requireComplete(report, selection.isIncomplete());
        var cim = namespace(report, selection);
        var store = new NmmTripleStore(client, selection, report);
        try (store) {
            var hypothesis = store.start(() -> hypothesis(report, selection));
            // This defines the prefixes of the queries. Without them, the service rejects the queries below, and PowSyBl sends them again one after the other.
            var prepared = new CgmesModelTripleStore(cim, store, "");
            // The queries with a parameter need the result of a different query.
            var name = "CIM" + CgmesNamespace.CIM_LIST.stream().filter(item -> item.getNamespace().equals(cim)).findFirst().orElseThrow().getVersion();
            var catalog = new QueryCatalog(name + ".sparql");
            store.answerWithGraphs(catalog.get("graph"));
            store.prepare(catalog.values().stream().filter(query -> !query.isBlank() && !query.contains("{0}")).toList());
            var given = givenTopology(report, selection, prepared);
            var terminals = ServiceStatus.terminals(store.rows(catalog.get("terminals")));
            var service = ServiceStatus.of(cim, hypothesis.join().values(), terminals);
            store.setService(service);
            var network = new Conversion(model(cim, store, given), config, before, after, factory).convert(messages);
            store.keep(new QueryCatalog(name + "-update.sparql").values().stream().filter(query -> !query.isBlank()).toList());
            return loaded(network, selection, new Memory(config, cim, report, store, hypothesis.join(), terminals, service, given,
                    (networks, next) -> networks.load(next, config, before, after, factory, messages)));
        } catch (CompletionException e) {
            throw e.getCause() instanceof NmmException cause ? cause : e;
        }
    }

    private static LoadedNetwork loaded(Network network, NmmClient.Selection selection, Memory memory) {
        // PowSyBl writes this time into the results. After an update, the network still has the time of its first data.
        memory.report().models().stream().filter(item -> isHypothesis(item) && item.scenarioTime() != null).map(NmmClient.Item::scenarioTime).max(Comparator.naturalOrder())
                .ifPresent(time -> network.setCaseDate(time.atZone(ZoneOffset.UTC)));
        var grids = memory.report().models().stream().filter(NmmClient.Item::isGrid).toList();
        return new LoadedNetwork(network, selection, memory.report().commit(), authority(grids),
                grids.stream().filter(item -> List.of("EQ", "SSH", "TP").contains(item.profile())).map(NmmClient.Item::link).toList(), memory);
    }

    /** All statements of the SSH models, with the name of the model as the key. */
    private Map<String, Graph> hypothesis(NmmClient.Report report, NmmClient.Selection selection) {
        var result = new HashMap<String, Graph>();
        report.models().stream().filter(NmmNetworks::isHypothesis).forEach(item -> result.put(item.data(), statements(report, selection, item)));
        return result;
    }

    private Graph statements(NmmClient.Report report, NmmClient.Selection selection, NmmClient.Item item) {
        return client.query(report, selection, "SELECT ?s ?p ?o { GRAPH <" + item.file() + "> { ?s ?p ?o } }", rows -> {
            var graph = GraphMemFactory.createDefaultGraphSameTerm();
            rows.forEachRemaining(row -> graph.add(Triple.create(row.get("s"), row.get("p"), row.get("o"))));
            // The header is different in each version, and the graph of the working data does not contain it.
            graph.find(Node.ANY, RDF.type.asNode(), NodeFactory.createURI(FULL_MODEL)).mapWith(Triple::getSubject).toList()
                    .forEach(header -> graph.remove(header, Node.ANY, Node.ANY));
            return graph;
        });
    }

    /** Change the statements in memory to those of the new report. If possible, the service sends only the differences. */
    private ChangedRows change(Map<String, Graph> hypothesis, NmmClient.Report old, NmmClient.Report report, NmmClient.Selection selection) {
        var additions = new ArrayList<Triple>();
        var deletions = new ArrayList<Triple>();
        var all = new ArrayList<Graph>();
        var next = new HashMap<String, Graph>();
        for (var item : report.models().stream().filter(NmmNetworks::isHypothesis).toList()) {
            var before = old.models().stream().filter(other -> isHypothesis(other) && other.mas().equals(item.mas())).findFirst().orElseThrow();
            var graph = hypothesis.get(before.data());
            if (!before.link().equals(item.link())) {
                var differences = before.data().equals(item.data()) ? client.differences(old.commit(), report.commit(), item.data()) : Optional.<NmmClient.Differences>empty();
                if (differences.isPresent()) {
                    differences.get().deletions().forEach(graph::delete);
                    differences.get().additions().forEach(graph::add);
                    additions.addAll(differences.get().additions());
                    deletions.addAll(differences.get().deletions());
                } else {
                    var complete = statements(report, selection, item);
                    graph.find().filterDrop(complete::contains).forEachRemaining(deletions::add);
                    complete.find().filterDrop(graph::contains).forEachRemaining(additions::add);
                    graph = complete;
                }
            }
            next.put(item.data(), graph);
            all.add(graph);
        }
        hypothesis.clear();
        hypothesis.putAll(next);
        return ChangedRows.of(deletions, additions, all.size() == 1 ? all.getFirst() : new MultiUnion(all.iterator()));
    }

    private static boolean isHypothesis(NmmClient.Item item) {
        return item.isGrid() && item.profile().equals("SSH");
    }

    /**
     * Read the newest data, or the data of a different time. If only SSH data changed, the result contains the same network with new values.
     * In all other cases, the result contains a new network. This also applies if a value other than the service status disappeared.
     *
     * <p>PowSyBl can write the voltages and flows of the SV model into the network. They are not a result of a calculation. A new SV model alone does not change the network.
     * After an error, the network can contain old and new values. Then load it again.
     */
    // [impl->dsn~powsybl-updates~5]
    public LoadedNetwork update(LoadedNetwork loaded, NmmClient.Selection selection, ReportNode messages) {
        return updateIfPossible(loaded, selection, messages).orElseGet(() -> loaded.memory().reload().apply(this, selection));
    }

    /** @return nothing if the data needs a new network */
    Optional<LoadedNetwork> updateIfPossible(LoadedNetwork loaded, NmmClient.Selection selection, ReportNode messages) {
        var old = loaded.memory();
        var report = client.context(selection);
        requireComplete(report, selection.isIncomplete());
        if (!fixed(old.report()).equals(fixed(report)) || !authorities(old.report()).equals(authorities(report))) {
            return Optional.empty();
        }
        if (hypotheses(old.report()).equals(hypotheses(report))) {
            return Optional.of(loaded(loaded.network(), selection, new Memory(old.config(), old.cim(), report, old.store(), old.hypothesis(), old.terminals(), old.service(), old.given(), old.reload())));
        }
        var hypothesis = new HashMap<>(old.hypothesis());
        var changes = change(hypothesis, old.report(), report, selection);
        if (changes.loseValuesExcept(old.cim() + "Equipment.inService")) {
            return Optional.empty();
        }
        var service = ServiceStatus.of(old.cim(), hypothesis.values(), old.terminals());
        var store = new NmmTripleStore(client, selection, report);
        store.setService(service);
        try (store) {
            var model = model(old.cim(), store, old.given());
            model.setQueryCatalog("-update");
            store.reuse(old.store(), changes);
            var config = old.config();
            var mode = config.getCreateFictitiousSwitchesForDisconnectedTerminalsMode();
            if (!changes.contain(old.cim() + "ACDCTerminal.connected") && service.terminals().equals(old.service().terminals())) {
                // PowSyBl made these switches before. Its search for them needs more time than all other steps.
                config.createFictitiousSwitchesForDisconnectedTerminalsMode(FictitiousSwitchesCreationMode.NEVER);
            }
            // PowSyBl keeps the priority of a terminal that was out of service. Each update sets the priorities of all generators again.
            @SuppressWarnings("unchecked") // A class object has no type parameter.
            var priorities = (Class<ReferencePriorities<Generator>>) (Class<?>) ReferencePriorities.class;
            loaded.network().getGenerators().forEach(generator -> generator.removeExtension(priorities));
            try {
                new Conversion(model, config).update(loaded.network(), messages);
            } finally {
                config.createFictitiousSwitchesForDisconnectedTerminalsMode(mode);
            }
        }
        return Optional.of(loaded(loaded.network(), selection, new Memory(old.config(), old.cim(), report, store, hypothesis, old.terminals(), service, old.given(), old.reload())));
    }

    /** The exact versions of all models that need a new network if they change. */
    private static Set<String> fixed(NmmClient.Report report) {
        return report.models().stream().filter(item -> !isHypothesis(item) && !item.result())
                .map(NmmClient.Item::link).collect(Collectors.toSet());
    }

    private static Set<String> hypotheses(NmmClient.Report report) {
        return report.models().stream().filter(NmmNetworks::isHypothesis).map(NmmClient.Item::link).collect(Collectors.toSet());
    }

    private static Set<String> authorities(NmmClient.Report report) {
        return report.models().stream().filter(NmmNetworks::isHypothesis).map(NmmClient.Item::mas).collect(Collectors.toSet());
    }

    private static CgmesModelTripleStore model(String cim, NmmTripleStore store, GivenTopology given) {
        return given == null ? new CgmesModelTripleStore(cim, store, "") : new MixedModel(cim, store);
    }

    /** @return null if PowSyBl alone finds the correct type of the grid */
    // [impl->dsn~powsybl-mixed-grids~1]
    private GivenTopology givenTopology(NmmClient.Report report, NmmClient.Selection selection, CgmesModelTripleStore model) {
        // A boundary can contain equipment without a connection, for example a junction. PowSyBl does not use it.
        var terminals = model.terminals().stream().filter(row -> !row.get("graph").contains("_BD_")).toList();
        var lost = terminals.stream().filter(row -> MixedModel.isOpen(row) && !MixedModel.hasTopologicalNode(row)).map(row -> row.getId("Terminal")).toList();
        if (!lost.isEmpty()) {
            throw new NmmException(0, lost.size() + " terminals have neither a connectivity node nor a topological node, for example " + lost.getFirst()
                    + ". In a grid without connectivity nodes, the topology (TP) must be in the context and must contain all terminals.");
        }
        var open = terminals.stream().filter(MixedModel::isOpen).map(row -> row.getId("Terminal")).toList();
        // PowSyBl reads the type from the headers. In CGMES 3.0, the header of a grid without connectivity nodes can also contain the
        // profile for operation. And one header without this profile hides the connectivity nodes of all others.
        if (model.isNodeBreaker() ? open.isEmpty() : open.size() == terminals.size()) {
            return null;
        }
        var nodes = new HashMap<Node, Node>();
        report.models().stream().filter(NmmNetworks::isGivenTopology).forEach(item -> client.query(report, selection,
                "SELECT ?s ?node { GRAPH <" + item.file() + "> { ?s ?p ?node FILTER(STRENDS(STR(?p), \".TopologicalNode\") || STRENDS(STR(?p), \".DCTopologicalNode\")) } }", rows -> {
                    rows.forEachRemaining(row -> nodes.put(row.get("s"), row.get("node")));
                    return nodes;
                }));
        return new GivenTopology(nodes, open, terminals.stream().allMatch(row -> nodes.containsKey(TripleWriter.identifier(row.getId("Terminal")))));
    }

    private static boolean isGivenTopology(NmmClient.Item item) {
        return item.isGrid() && item.profile().equals("TP") && !item.result();
    }

    /** A network without some of its data can give a result that looks correct. */
    private static void requireComplete(NmmClient.Report report, boolean isIncomplete) {
        if (!isIncomplete && !report.missing().isEmpty()) {
            throw new NmmException(0, "The model " + report.missing().getFirst().model() + " is missing. " + report.missing().getFirst().neededBy() + " needs it.");
        }
        // An older NMM service does not send this list.
        if (!isIncomplete && report.missingObjects() != null && !report.missingObjects().isEmpty()) {
            var first = report.missingObjects().getFirst();
            throw new NmmException(0, "The boundary that is valid at the scenario time does not contain the object " + first.object() + ". " + first.neededBy() + " uses it.");
        }
        for (var profile : List.of("EQ", "SSH")) {
            if (report.models().stream().noneMatch(item -> item.isGrid() && item.profile().equals(profile))) {
                throw new NmmException(0, "The selected data contains no " + profile + " model.");
            }
        }
    }

    private static String authority(List<NmmClient.Item> grids) {
        var all = grids.stream().map(NmmClient.Item::mas).distinct().toList();
        return all.size() == 1 ? all.getFirst() : null;
    }

    private String namespace(NmmClient.Report report, NmmClient.Selection selection) {
        var spaces = client.query(report, selection, "SELECT DISTINCT ?t { ?s a ?t FILTER(STRENDS(STR(?t), \"#Substation\")) }", rows -> {
            var found = new ArrayList<String>();
            rows.forEachRemaining(row -> found.add(row.get("t").getURI().replaceFirst("Substation$", "")));
            return found;
        });
        // The class NmmTripleStore finds the boundaries without their headers.
        var headers = client.query(report, selection, "SELECT ?g { GRAPH ?g { ?m a <" + FULL_MODEL + "> } }", rows -> {
            var found = new HashSet<String>();
            rows.forEachRemaining(row -> found.add(row.get("g").getURI()));
            return found;
        });
        var without = report.models().stream().filter(NmmClient.Item::isGrid).map(NmmClient.Item::file).filter(file -> !headers.contains(file)).collect(Collectors.joining(", "));
        if (!without.isEmpty()) {
            throw new NmmException(0, "PowSyBl can read only grids with the header md:FullModel. These models have a different header: " + without);
        }
        if (spaces.size() != 1) {
            throw new NmmException(0, "The selected data must contain substations of one version of CIM, and not of " + spaces);
        }
        return spaces.getFirst();
    }

    /** Send the state of the network after a power flow. If a different user changed the inputs, the service keeps the result, but its contexts do not contain it. */
    // [impl->dsn~powsybl-results~4]
    public void sendResults(LoadedNetwork loaded, String authority, String message) {
        client.send(loaded.selection(), List.of(results(loaded, authority)), message);
    }

    /** The authority of the result. It must be one of the authorities of the grid. */
    static String owner(LoadedNetwork loaded, String authority) {
        if (authority == null && loaded.authority() == null) {
            throw new NmmException(0, "The network contains more than one authority. Give the authority of the result.");
        }
        if (authority != null && loaded.memory().report().models().stream().noneMatch(item -> item.isGrid() && item.mas().equals(authority))) {
            throw new NmmException(0, "The grid contains no model of " + authority + ". Give a different authority for the result.");
        }
        var owner = authority == null ? loaded.authority() : authority;
        var given = loaded.memory().given();
        if (given != null && !given.isComplete() && loaded.memory().report().models().stream().anyMatch(item -> isGivenTopology(item) && item.mas().equals(owner))) {
            throw new NmmException(0, "The topology (TP) of " + owner + " is an input, and a result must not replace it. But other parts of the grid need a calculated topology. "
                    + given.openTerminals() + " Correct the equipment (EQ) if this is an error in it. Otherwise, select an authority with connectivity nodes for the result.");
        }
        return owner;
    }

    byte[] results(LoadedNetwork loaded, String authority) {
        var context = new CgmesExportContext(loaded.network());
        // PowSyBl cannot read these injections again if the grid has switches between connectivity nodes.
        context.setExportSvInjectionsForSlacks(false);
        var owner = owner(loaded, authority);
        var given = loaded.memory().given();
        // A result never replaces a topology that is an input.
        var inputs = loaded.memory().report().models().stream().filter(item -> loaded.used().contains(item.link()) && !item.result()).map(NmmClient.Item::link).toList();
        var topology = "urn:uuid:" + UUID.randomUUID();
        var used = inputs;
        var nodes = List.<Triple>of();
        if (context.getTopologyKind() == CgmesTopologyKind.NODE_BREAKER) {
            // PowSyBl calculated the topological nodes. The voltages refer to them.
            nodes = statements(topology, CgmesSubset.TOPOLOGY, owner, inputs.stream().filter(link -> !link.startsWith("cgmes:model:TP:")).toList(), context,
                    (writer, model) -> TopologyExport.write(loaded.network(), writer, context, model));
        }
        var states = "urn:uuid:" + UUID.randomUUID();
        if (given == null ? !nodes.isEmpty() : !given.isComplete()) {
            used = Stream.concat(inputs.stream(), Stream.of(topology)).toList();
        }
        var values = statements(states, CgmesSubset.STATE_VARIABLES, owner, used, context, (writer, model) -> StateVariablesExport.write(loaded.network(), writer, context, model));
        values = BorderVoltages.correct(values, nodes, loaded.network(), context);
        if (given != null) {
            var translation = given.translate(nodes, loaded.memory().hypothesis().values(), loaded.memory().service().terminals());
            nodes = given.isComplete() ? List.of() : translation.topology(nodes);
            values = translation.states(values);
        }
        var out = new ByteArrayOutputStream();
        var quads = StreamRDFWriter.getWriterStream(out, JellyLanguage.JELLY);
        quads.start();
        nodes.forEach(triple -> quads.quad(Quad.create(NodeFactory.createURI(topology), triple)));
        values.forEach(triple -> quads.quad(Quad.create(NodeFactory.createURI(states), triple)));
        quads.finish();
        return out.toByteArray();
    }

    private static List<Triple> statements(String id, CgmesSubset subset, String authority, List<String> used, CgmesExportContext context,
                                           BiConsumer<XMLStreamWriter, CgmesMetadataModel> export) {
        var model = new CgmesMetadataModelImpl(subset, authority);
        model.setId(id).setVersion(1).setProfile(context.getCim().getProfileUri(subset.getIdentifier())).addDependentOn(used);
        var statements = new ArrayList<Triple>();
        export.accept(TripleWriter.of(new StreamRDFBase() {
            @Override
            public void triple(Triple triple) {
                statements.add(triple);
            }
        }), model);
        return statements;
    }
}
