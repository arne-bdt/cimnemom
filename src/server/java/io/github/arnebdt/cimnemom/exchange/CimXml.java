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
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import javax.xml.stream.XMLStreamException;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RiotException;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.apache.jena.util.XML11Char;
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
    // [impl->dsn~cimxml-reader~2]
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
        } catch (Exception e) {
            // The XML reader throws these exceptions for an incomplete document, but the parser does not declare them.
            if (e instanceof XMLStreamException || e.getCause() instanceof XMLStreamException) {
                throw new VersionException(Code.INVALID, "This is not correct XML: " + e.getMessage());
            }
            throw e;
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
        model.fullModelToSingleGraph().find().mapWith(CimXml::correctIris).mapWith(CimXml::headerStatement).forEach(content::add);
        var changes = Changes.replace(state, graph, content);
        boolean sameModel = ModelHeaders.model(state.graph(graph)).filter(model(header)::equals).isPresent();
        if (sameModel && !changes.isEmpty()) {
            // Blank nodes are different after each import. This is not a difference of the content.
            if (hasBlankNode(content) && content.isIsomorphicWith(state.graph(graph))) {
                return new Changes();
            }
            throw new VersionException(Code.MODEL_CONFLICT, "The model " + model(header)
                    + " exists with different content. A new version of a model must have a new IRI.");
        }
        return changes;
    }

    private static boolean hasBlankNode(Graph graph) {
        return graph.stream().anyMatch(t -> t.getSubject().isBlank());
    }

    private static Node model(CimModelHeader header) {
        return correctIri(header.getModel());
    }

    private static Set<Node> supersedes(CimModelHeader header) {
        return header.getSupersedes().stream().map(CimXml::correctIri).collect(Collectors.toSet());
    }

    /**
     * Calculate the name of a model part. All versions of a part have the same authority and the same profiles.
     */
    // [impl->dsn~model-part-names~1]
    public static Node partName(CimModelHeader header) {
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

    // [impl->dsn~difference-model-import~2]
    private static Changes importDifference(DatasetState state, CimDatasetGraph model, Node part) {
        var header = model.getModelHeader();
        var graph = part == null ? findSuperseded(state, header) : part;
        var current = state.graph(graph);
        var base = ModelHeaders.model(current).filter(supersedes(header)::contains)
                .orElseThrow(() -> new VersionException(Code.MODEL_CONFLICT,
                        "The newest version of the model part " + graph + " is not a model that the difference model supersedes: "
                                + supersedes(header)));
        if (base.equals(model(header))) {
            throw new VersionException(Code.MODEL_CONFLICT, "The difference model has the same IRI as the model that it changes: " + base);
        }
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
        var supersedes = supersedes(header);
        return state.graphNames().stream()
                .filter(name -> ModelHeaders.model(state.graph(name)).filter(supersedes::contains).isPresent())
                .findFirst()
                .orElseThrow(() -> new VersionException(Code.MODEL_CONFLICT,
                        "No model part has a newest version that the difference model supersedes: " + supersedes));
    }

    private static void requireAll(Graph current, Graph required, String kind) {
        stream(required).filter(triple -> !current.contains(triple)).findFirst().ifPresent(triple -> {
            throw new VersionException(Code.MODEL_CONFLICT,
                    "The model part does not contain a statement of the " + kind + ": " + triple);
        });
    }

    private static Stream<Triple> stream(Graph graph) {
        return graph == null ? Stream.empty() : graph.stream().map(CimXml::correctIris);
    }

    /** The new version has the IRI of the difference model. A property that the difference model does not have stays. */
    private static void replaceHeader(Graph current, Node base, CimModelHeader header, GraphChange change) {
        var model = model(header);
        current.find(base, Node.ANY, Node.ANY).forEach(change::delete);
        change.add(Triple.create(model, RDF.type.asNode(), CimHeaderVocabulary.TYPE_FULL_MODEL));
        header.find(header.getModel(), Node.ANY, Node.ANY)
                .filterDrop(t -> t.getPredicate().equals(RDF.type.asNode()) || DIFFERENCE_PARTS.contains(t.getPredicate()))
                .mapWith(CimXml::correctIris).mapWith(CimXml::headerStatement).forEach(change::add);
        for (var property : List.of(ModelHeaders.AUTHORITY, ModelHeaders.PROFILE, ModelHeaders.SCENARIO_TIME)) {
            if (!header.contains(header.getModel(), property, Node.ANY)) {
                current.find(base, property, Node.ANY).forEach(t -> change.add(Triple.create(model, property, t.getObject())));
            }
        }
    }

    /**
     * Correct the IRIs of objects whose identifier is not a UUID. OpenCGMES reads "_breaker1" as "urn:uuid:#_breaker1".
     * It writes "urn:uuid:breaker1" as "_breaker1". Thus the second form survives an export.
     */
    private static Triple correctIris(Triple triple) {
        var subject = correctIri(triple.getSubject());
        var object = correctIri(triple.getObject());
        return subject == triple.getSubject() && object == triple.getObject() ? triple
                : Triple.create(subject, triple.getPredicate(), object);
    }

    private static Node correctIri(Node node) {
        if (!node.isURI() || !node.getURI().startsWith("urn:uuid:#")) {
            return node;
        }
        var identifier = node.getURI().substring("urn:uuid:#".length());
        if (!identifier.startsWith("_")) {
            throw new VersionException(Code.INVALID, "An identifier in CIMXML must start with an underscore: " + identifier);
        }
        return NodeFactory.createURI("urn:uuid:" + identifier.substring(1));
    }

    /**
     * Make sure that CIMXML can contain each statement of a model part. The writer ignores some statements without a message.
     */
    public static void checkFull(Graph part) {
        requireModel(part);
        part.find().forEach(triple -> {
            if (triple.getSubject().isBlank()) {
                requireNested(part, triple);
            }
            checkStatement(triple);
            if (!part.contains(triple.getSubject(), RDF.type.asNode(), Node.ANY)) {
                throw notPossible(triple, "the object has no class");
            }
            if (triple.getObject().isBlank() && !part.contains(triple.getObject(), RDF.type.asNode(), Node.ANY)) {
                throw notPossible(triple, "the blank node has no class");
            }
        });
    }

    /** The writer puts a blank node into the object that refers to it. Thus exactly one object must do this. */
    private static void requireNested(Graph part, Triple triple) {
        var visited = new HashSet<Node>();
        for (var node = triple.getSubject(); node.isBlank();) {
            var references = part.find(Node.ANY, Node.ANY, node).toList();
            if (references.size() != 1 || !visited.add(node)) {
                throw notPossible(triple, "exactly one object must contain a blank node");
            }
            node = references.getFirst().getSubject();
        }
    }

    private static void checkStatement(Triple triple) {
        var object = triple.getObject();
        if (triple.getSubject().isTripleTerm() || object.isTripleTerm()) {
            throw notPossible(triple, "CIMXML has no statements about statements");
        }
        if (object.isLiteral() && !object.getLiteralLanguage().isEmpty()) {
            throw notPossible(triple, "CIMXML has no language tags");
        }
        if (object.isLiteral() && object.getLiteralLexicalForm().chars().anyMatch(CimXml::isNotXml)) {
            throw notPossible(triple, "XML cannot contain this character");
        }
        if (!isXmlName(triple.getPredicate()) || triple.getPredicate().equals(RDF.type.asNode()) && !isXmlName(object)) {
            throw notPossible(triple, "the name is not possible in XML");
        }
    }

    private static boolean isNotXml(int c) {
        return c < 0x20 && c != '\t' && c != '\n' && c != '\r' || c == 0xFFFE || c == 0xFFFF;
    }

    private static boolean isXmlName(Node node) {
        return node.isURI() && !namespace(node).isEmpty()
                && XML11Char.isXML11ValidNCName(node.getURI().substring(namespace(node).length()));
    }

    private static VersionException notPossible(Triple triple, String reason) {
        return new VersionException(Code.INVALID, "CIMXML cannot contain this statement, because " + reason + ": " + triple);
    }

    /** Write a model part as a full model. */
    // [impl->dsn~cimxml-writer~2]
    public void writeFull(Graph part, OutputStream out) {
        checkFull(part);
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
        graph.find().filterDrop(t -> t.getSubject().equals(model) || other.contains(t)).forEach(t -> {
            if (t.getSubject().isBlank() || t.getObject().isBlank()) {
                throw notPossible(t, "a blank node has no identifier that a difference model can use");
            }
            checkStatement(t);
            difference.add(t);
        });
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

    private static String namespace(Node node) {
        var iri = node.getURI();
        return iri.substring(0, Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/')) + 1);
    }

    private static void addNamespace(Map<String, String> namespaces, Node node) {
        if (node.isURI()) {
            var namespace = namespace(node);
            boolean cim = namespace.matches("http://iec\\.ch/TC57/(CIM100#|\\d{4}/CIM-schema-cim\\d+#)|https://cim\\.ucaiug\\.io/ns#");
            namespaces.putIfAbsent(namespace, cim ? "cim" : PREFIXES.getOrDefault(namespace, "ns"));
        }
    }
}
