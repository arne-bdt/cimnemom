package io.github.arnebdt.cimnemom.powsybl;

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
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkFactory;
import com.powsybl.triplestore.api.QueryCatalog;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.xml.stream.XMLStreamWriter;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.system.StreamRDF;
import org.apache.jena.riot.system.StreamRDFWrapper;
import org.apache.jena.riot.system.StreamRDFWriter;
import org.apache.jena.sparql.core.Quad;

/** Reads the grid of a scenario time from the NMM service into PowSyBl, and sends the results of a calculation back. */
public final class NmmNetworks {

    private static final int THREADS = 8;
    private static final String FULL_MODEL = "http://iec.ch/TC57/61970-552/ModelDescription/1#FullModel";

    /**
     * A network and the exact data that it contains.
     *
     * @param used the links to the working data. The results contain them.
     */
    public record LoadedNetwork(Network network, NmmClient.Selection selection, String commit, String authority, List<String> used, boolean hasTopology) {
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
    // [impl->dsn~powsybl-queries~1]
    public LoadedNetwork load(NmmClient.Selection selection, Conversion.Config config, List<CgmesImportPreProcessor> before, List<CgmesImportPostProcessor> after,
                              NetworkFactory factory, ReportNode messages) {
        var report = client.context(selection);
        requireComplete(report, selection.isIncomplete());
        var store = new NmmTripleStore(client, selection, report, THREADS);
        var cim = namespace(report, selection);
        var model = new CgmesModelTripleStore(cim, store, "");
        try (store) {
            // The queries with a parameter need the result of a different query.
            var catalog = new QueryCatalog("CIM" + CgmesNamespace.CIM_LIST.stream().filter(item -> item.getNamespace().equals(cim)).findFirst().orElseThrow().getVersion() + ".sparql");
            store.answerWithGraphs(catalog.get("graph"));
            store.prepare(catalog.values().stream().filter(query -> !query.isBlank() && !query.contains("{0}")).toList());
            var network = new Conversion(model, config, before, after, factory).convert(messages);
            var grids = report.models().stream().filter(NmmClient.Item::isGrid).toList();
            return new LoadedNetwork(network, selection, report.commit(), authority(grids),
                    grids.stream().filter(item -> List.of("EQ", "SSH", "TP").contains(item.profile())).map(NmmClient.Item::link).toList(),
                    grids.stream().anyMatch(item -> item.profile().equals("TP")));
        }
    }

    /** A network without some of its data can give a result that looks correct. */
    private static void requireComplete(NmmClient.Report report, boolean isIncomplete) {
        if (!isIncomplete && !report.missing().isEmpty()) {
            throw new NmmException(0, "The model " + report.missing().getFirst().model() + " is missing. " + report.missing().getFirst().neededBy() + " needs it.");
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
        var headers = client.query(report, selection, "SELECT ?g { GRAPH ?g { ?m a <" + FULL_MODEL + "> } }", rows -> {
            var found = new HashSet<String>();
            rows.forEachRemaining(row -> found.add(row.get("g").getURI()));
            return found;
        });
        var without = report.models().stream().map(NmmClient.Item::file).filter(file -> !headers.contains(file)).collect(Collectors.joining(", "));
        if (!without.isEmpty()) {
            throw new NmmException(0, "PowSyBl can read only models with the header md:FullModel. These models have a different header: " + without);
        }
        if (spaces.size() != 1) {
            throw new NmmException(0, "The selected data must contain substations of one version of CIM, and not of " + spaces);
        }
        return spaces.getFirst();
    }

    /** Send the state of the network after a power flow. If a different user changed the inputs, the service keeps the result, but its contexts do not contain it. */
    // [impl->dsn~powsybl-results~1]
    public void sendResults(LoadedNetwork loaded, String authority, String message) {
        client.send(loaded.selection(), results(loaded, authority), message);
    }

    byte[] results(LoadedNetwork loaded, String authority) {
        var context = new CgmesExportContext(loaded.network());
        // PowSyBl cannot read these injections again if the grid has switches between connectivity nodes.
        context.setExportSvInjectionsForSlacks(false);
        var owner = authority != null ? authority : loaded.authority();
        if (owner == null) {
            throw new NmmException(0, "The network contains more than one authority. Give the authority of the result.");
        }
        var out = new ByteArrayOutputStream();
        var quads = StreamRDFWriter.getWriterStream(out, JellyLanguage.JELLY);
        quads.start();
        var used = loaded.used();
        if (context.getTopologyKind() == CgmesTopologyKind.NODE_BREAKER || !loaded.hasTopology()) {
            // PowSyBl calculated the topological nodes. The voltages refer to them.
            var topology = UUID.randomUUID();
            write(quads, topology, CgmesSubset.TOPOLOGY, owner, used.stream().filter(link -> !link.startsWith("cgmes:model:TP:")).toList(), context,
                    (writer, model) -> TopologyExport.write(loaded.network(), writer, context, model));
            used = Stream.concat(used.stream().filter(link -> !link.startsWith("cgmes:model:TP:")), Stream.of("urn:uuid:" + topology)).toList();
        }
        write(quads, UUID.randomUUID(), CgmesSubset.STATE_VARIABLES, owner, used, context,
                (writer, model) -> StateVariablesExport.write(loaded.network(), writer, context, model));
        quads.finish();
        return out.toByteArray();
    }

    private static void write(StreamRDF quads, UUID id, CgmesSubset subset, String authority, List<String> used, CgmesExportContext context,
                              BiConsumer<XMLStreamWriter, CgmesMetadataModel> export) {
        var model = new CgmesMetadataModelImpl(subset, authority);
        model.setId("urn:uuid:" + id).setVersion(1).setProfile(context.getCim().getProfileUri(subset.getIdentifier())).addDependentOn(used);
        Node graph = NodeFactory.createURI("urn:uuid:" + id);
        export.accept(TripleWriter.of(new StreamRDFWrapper(quads) {
            @Override
            public void triple(Triple triple) {
                quads.quad(Quad.create(graph, triple));
            }
        }), model);
    }
}
