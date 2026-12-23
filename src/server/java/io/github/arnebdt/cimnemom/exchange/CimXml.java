package io.github.arnebdt.cimnemom.exchange;

import de.soptim.opencgmes.cimxml.CimHeaderVocabulary;
import de.soptim.opencgmes.cimxml.graph.CimModelHeader;
import de.soptim.opencgmes.cimxml.graph.CimProfile;
import de.soptim.opencgmes.cimxml.parser.CimXmlParser;
import de.soptim.opencgmes.cimxml.sparql.core.CimDatasetGraph;
import de.soptim.opencgmes.cimxml.sparql.core.LinkedCimDatasetGraph;
import de.soptim.opencgmes.cimxml.writer.CimXmlWriter;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.DatasetState;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.ModelHeaders;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RiotException;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.apache.jena.vocabulary.RDF;

/** Reads and writes CIMXML (IEC 61970-552): full models and difference models. */
public final class CimXml {

    private static final Map<String, String> PREFIXES = Map.of(
            "http://iec.ch/TC57/CIM100-European#", "eu",
            "http://iec.ch/TC57/CIM100-EuropeanExtensions/1/0#", "eu",
            "http://entsoe.eu/CIM/SchemaExtension/3/1#", "entsoe",
            CimHeaderVocabulary.NS_MD, "md",
            CimHeaderVocabulary.NS_DM, "dm",
            RDF.getURI(), "rdf");
    private static final Set<Node> DIFFERENCE_PARTS = Set.of(CimHeaderVocabulary.GRAPH_FORWARD_DIFFERENCES,
            CimHeaderVocabulary.GRAPH_REVERSE_DIFFERENCES, CimHeaderVocabulary.GRAPH_PRECONDITIONS);

    private final CimXmlParser parser = new CimXmlParser(ErrorHandlerFactory.errorHandlerStd);

    /**
     * Prepare the reader.
     *
     * @param profiles the RDFS files of the CIM profiles, or null. CIMXML contains no datatypes. The profiles
     *                 supply them. Without a profile, each value is a string.
     */
    // [impl->dsn~cimxml-reader~1]
    public CimXml(Path profiles) throws IOException {
        if (profiles != null) {
            try (Stream<Path> found = Files.walk(profiles)) {
                for (var file : found.filter(file -> file.toString().endsWith(".rdf")).sorted().toList()) {
                    parser.parseAndRegisterCimProfile(file);
                }
            }
        }
        registerHeaderProfiles();
    }

    /** OpenCGMES needs a profile for the header. Not all publications of the profiles contain it. */
    private void registerHeaderProfiles() throws IOException {
        String text;
        try (var in = CimXml.class.getResourceAsStream("/header-profile.ttl")) {
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        var registry = parser.getCimProfileRegistry();
        for (var namespace : List.of("http://iec.ch/TC57/2013/CIM-schema-cim16#", "http://iec.ch/TC57/CIM100#")) {
            if (!registry.containsHeaderProfile(namespace)) {
                var profile = GraphMemFactory.createDefaultGraph();
                RDFParser.fromString(text.replace("CIM_NAMESPACE", namespace), Lang.TURTLE).parse(profile);
                registry.register(CimProfile.wrap(profile));
            }
        }
    }

    /** The number of profiles without the header profiles. */
    public long profileCount() {
        return parser.getCimProfileRegistry().getRegisteredProfiles().stream().filter(p -> !p.isHeaderProfile()).count();
    }

    /** Read one CIMXML document. */
    public CimDatasetGraph read(InputStream in) {
        CimDatasetGraph model;
        try {
            model = parser.parseCimModel(in);
        } catch (RiotException | IllegalArgumentException | IllegalStateException e) {
            throw new VersionException(Code.INVALID, "This is not a CIMXML document: " + e.getMessage());
        }
        if (model == null || !model.isFullModel() && !model.isDifferenceModel()) {
            throw new VersionException(Code.INVALID,
                    "The document has no md:FullModel and no dm:DifferenceModel. cimnemom does not support other headers.");
        }
        return model;
    }

    /**
     * Make the changes that put a model into the dataset.
     *
     * @param part the name of the graph for a full model, or null to calculate it from the header
     */
    public Changes changes(DatasetState state, CimDatasetGraph model, Node part) {
        return model.isFullModel() ? importFull(state, model, part) : importDifference(state, model, part);
    }

    // [impl->dsn~full-model-import~1]
    private static Changes importFull(DatasetState state, CimDatasetGraph model, Node part) {
        var header = model.getModelHeader();
        var graph = part == null ? partName(header) : part;
        var content = GraphMemFactory.createDefaultGraphSameTerm();
        model.fullModelToSingleGraph().find().mapWith(CimXml::headerStatement).forEach(content::add);
        var changes = Changes.replace(state, graph, content);
        boolean sameModel = ModelHeaders.model(state.graph(graph)).filter(header.getModel()::equals).isPresent();
        if (sameModel && !changes.isEmpty()) {
            throw new VersionException(Code.MODEL_CONFLICT, "The model " + header.getModel()
                    + " exists with different content. A new version of a model must have a new IRI.");
        }
        return changes;
    }

    /**
     * Calculate the name of a model part. All versions of a part have the same authority and the same profiles.
     */
    // [impl->dsn~model-part-names~1]
    static Node partName(CimModelHeader header) {
        var authorities = values(header, ModelHeaders.AUTHORITY);
        if (authorities.isEmpty() || header.getProfiles().isEmpty()) {
            throw new VersionException(Code.INVALID,
                    "The model has no modeling authority set or no profile. Use the parameter graph to name the model part.");
        }
        var profiles = header.getProfiles().stream().map(CimXml::text).sorted();
        var key = Stream.concat(authorities.stream().sorted(), profiles).collect(Collectors.joining("\n"));
        return NodeFactory.createURI("urn:uuid:" + UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)));
    }

    private static List<String> values(Graph header, Node property) {
        return header.find(Node.ANY, property, Node.ANY).mapWith(t -> text(t.getObject())).toList();
    }

    private static String text(Node node) {
        return node.isLiteral() ? node.getLiteralLexicalForm() : node.toString();
    }

    // [impl->dsn~difference-model-import~1]
    private static Changes importDifference(DatasetState state, CimDatasetGraph model, Node part) {
        var header = model.getModelHeader();
        var graph = part == null ? findSuperseded(state, header) : part;
        var current = state.graph(graph);
        var base = ModelHeaders.model(current).filter(header.getSupersedes()::contains)
                .orElseThrow(() -> new VersionException(Code.MODEL_CONFLICT,
                        "The newest version of the model part " + graph + " is not a model that the difference model supersedes: "
                                + header.getSupersedes()));
        requireAll(current, model.getReverseDifferences(), "reverse differences");
        requireAll(current, model.getPreconditions(), "preconditions");
        var changes = new Changes();
        var change = changes.in(graph);
        stream(model.getReverseDifferences()).forEach(change::delete);
        stream(model.getForwardDifferences()).forEach(triple -> {
            if (current.contains(triple) && !change.deletions().contains(triple)) {
                throw new VersionException(Code.MODEL_CONFLICT, "The model part contains a statement of the forward differences: " + triple);
            }
            change.add(triple);
        });
        replaceHeader(current, base, header, change);
        return changes;
    }

    private static Node findSuperseded(DatasetState state, CimModelHeader header) {
        return state.graphNames().stream()
                .filter(name -> ModelHeaders.model(state.graph(name)).filter(header.getSupersedes()::contains).isPresent())
                .findFirst()
                .orElseThrow(() -> new VersionException(Code.MODEL_CONFLICT,
                        "No model part has a newest version that the difference model supersedes: " + header.getSupersedes()));
    }

    private static void requireAll(Graph current, Graph required, String kind) {
        stream(required).filter(triple -> !current.contains(triple)).findFirst().ifPresent(triple -> {
            throw new VersionException(Code.MODEL_CONFLICT,
                    "The model part does not contain a statement of the " + kind + ": " + triple);
        });
    }

    private static Stream<Triple> stream(Graph graph) {
        return graph == null ? Stream.empty() : graph.stream();
    }

    /** The new version has the IRI of the difference model. A property that the difference model does not have stays. */
    private static void replaceHeader(Graph current, Node base, CimModelHeader header, GraphChange change) {
        var model = header.getModel();
        current.find(base, Node.ANY, Node.ANY).forEach(change::delete);
        change.add(Triple.create(model, RDF.type.asNode(), CimHeaderVocabulary.TYPE_FULL_MODEL));
        header.find(model, Node.ANY, Node.ANY)
                .filterDrop(t -> t.getPredicate().equals(RDF.type.asNode()) || DIFFERENCE_PARTS.contains(t.getPredicate()))
                .mapWith(CimXml::headerStatement).forEach(change::add);
        for (var property : List.of(ModelHeaders.AUTHORITY, ModelHeaders.PROFILE, ModelHeaders.SCENARIO_TIME)) {
            if (!header.contains(model, property, Node.ANY)) {
                current.find(base, property, Node.ANY).forEach(t -> change.add(Triple.create(model, property, t.getObject())));
            }
        }
    }

    /** Write a model part as a full model. */
    // [impl->dsn~cimxml-writer~1]
    public void writeFull(Graph part, OutputStream out) {
        var model = requireModel(part);
        var header = GraphMemFactory.createDefaultGraphSameTerm();
        var body = GraphMemFactory.createDefaultGraphSameTerm();
        part.find().forEach(t -> (t.getSubject().equals(model) ? header : body).add(t));
        var document = new LinkedCimDatasetGraph(body);
        document.addGraph(CimHeaderVocabulary.TYPE_FULL_MODEL, header);
        write(document, List.of(header, body), out);
    }

    /** Write the difference between two versions of a model part as a difference model. */
    // [impl->dsn~difference-model-export~1]
    public void writeDifference(Graph from, Graph to, OutputStream out) {
        var oldModel = requireModel(from);
        var newModel = requireModel(to);
        if (oldModel.equals(newModel)) {
            throw new VersionException(Code.INVALID, "The two versions of the model part are equal.");
        }
        var forward = difference(to, newModel, from);
        var reverse = difference(from, oldModel, to);
        var header = GraphMemFactory.createDefaultGraphSameTerm();
        to.find(newModel, Node.ANY, Node.ANY)
                .filterDrop(t -> t.getPredicate().equals(RDF.type.asNode()) || t.getPredicate().equals(ModelHeaders.SUPERSEDES))
                .forEach(header::add);
        header.add(newModel, RDF.type.asNode(), CimHeaderVocabulary.TYPE_DIFFERENCE_MODEL);
        header.add(newModel, ModelHeaders.SUPERSEDES, oldModel);
        var document = new LinkedCimDatasetGraph(GraphMemFactory.createDefaultGraphSameTerm());
        document.addGraph(CimHeaderVocabulary.TYPE_DIFFERENCE_MODEL, header);
        document.addGraph(CimHeaderVocabulary.GRAPH_FORWARD_DIFFERENCES, forward);
        document.addGraph(CimHeaderVocabulary.GRAPH_REVERSE_DIFFERENCES, reverse);
        write(document, List.of(header, forward, reverse), out);
    }

    private static Graph difference(Graph graph, Node model, Graph other) {
        var difference = GraphMemFactory.createDefaultGraphSameTerm();
        graph.find().filterDrop(t -> t.getSubject().equals(model) || other.contains(t)).forEach(difference::add);
        return difference;
    }

    private static Node requireModel(Graph part) {
        return ModelHeaders.model(part).orElseThrow(() -> new VersionException(Code.INVALID,
                "The graph has no md:FullModel. Only a model part with a header can become CIMXML."));
    }

    private void write(LinkedCimDatasetGraph document, Collection<Graph> graphs, OutputStream out) {
        var prefixes = prefixes(graphs);
        prefixes.forEach(document.prefixes()::add);
        graphs.forEach(graph -> graph.getPrefixMapping().setNsPrefixes(prefixes));
        var output = new ModelReferences(out);
        if (profileCount() == 0) {
            new CimXmlWriter().writeCimModel(output, document, true);
        } else {
            // The profiles tell the writer when a subject needs rdf:ID and when it needs rdf:about.
            new CimXmlWriter().writeRdfIdAwareCimModel(output, document, true, parser.getCimProfileRegistry());
        }
        try {
            output.finish();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Correct the datatype of the profiles and of the authority. OpenCGMES reads these values as IRIs.
     * The official SHACL rules for the header need literals with the datatype xsd:anyURI.
     */
    private static Triple headerStatement(Triple triple) {
        var predicate = triple.getPredicate();
        boolean isText = predicate.equals(ModelHeaders.PROFILE) || predicate.equals(ModelHeaders.AUTHORITY);
        return isText && triple.getObject().isURI()
                ? Triple.create(triple.getSubject(), predicate,
                        NodeFactory.createLiteralDT(triple.getObject().getURI(), XSDDatatype.XSDanyURI))
                : triple;
    }

    /** XML needs a prefix for each namespace of a property and of a class. */
    private static Map<String, String> prefixes(Collection<Graph> graphs) {
        var namespaces = new TreeMap<String, String>();
        namespaces.put(RDF.getURI(), "rdf");
        namespaces.put(CimHeaderVocabulary.NS_MD, "md");
        for (var graph : graphs) {
            graph.find().forEach(triple -> {
                addNamespace(namespaces, triple.getPredicate());
                if (triple.getPredicate().equals(RDF.type.asNode())) {
                    addNamespace(namespaces, triple.getObject());
                }
            });
        }
        var prefixes = new TreeMap<String, String>();
        namespaces.forEach((namespace, prefix) -> {
            var name = prefix;
            for (int i = 2; prefixes.containsKey(name); i++) {
                name = prefix + i;
            }
            prefixes.put(name, namespace);
        });
        // The writer needs the prefix cim, also if a document contains no CIM class.
        prefixes.putIfAbsent("cim", "http://iec.ch/TC57/CIM100#");
        return prefixes;
    }

    private static void addNamespace(Map<String, String> namespaces, Node node) {
        if (node.isURI()) {
            var iri = node.getURI();
            var namespace = iri.substring(0, Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/')) + 1);
            boolean cim = namespace.matches("http://iec\\.ch/TC57/(CIM100#|\\d{4}/CIM-schema-cim\\d+#)|https://cim\\.ucaiug\\.io/ns#");
            namespaces.putIfAbsent(namespace, cim ? "cim" : PREFIXES.getOrDefault(namespace, "ns"));
        }
    }
}
