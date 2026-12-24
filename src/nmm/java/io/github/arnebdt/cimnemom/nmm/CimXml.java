package io.github.arnebdt.cimnemom.nmm;

import de.soptim.opencgmes.cimxml.CimHeaderVocabulary;
import de.soptim.opencgmes.cimxml.graph.CimModelHeader;
import de.soptim.opencgmes.cimxml.graph.CimProfile;
import de.soptim.opencgmes.cimxml.parser.CimXmlParser;
import de.soptim.opencgmes.cimxml.sparql.core.CimDatasetGraph;
import de.soptim.opencgmes.cimxml.sparql.core.LinkedCimDatasetGraph;
import de.soptim.opencgmes.cimxml.writer.CimXmlWriter;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.GraphChange;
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
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/** Reads and writes CIMXML (IEC 61970-552): full models and difference models. */
final class CimXml {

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

    /** The vocabulary of each profile, with its short name. */
    private final Map<String, Graph> schemas = new TreeMap<>();

    /**
     * Prepare the reader.
     *
     * @param profiles the directory with the RDFS files of the CIM profiles, or null for the profiles of CGMES 3.0.
     *                 CIMXML contains no datatypes. The profiles supply them.
     */
    // [impl->dsn~cimxml-reader~3]
    CimXml(Path profiles) throws IOException {
        if (profiles != null) {
            try (Stream<Path> found = Files.walk(profiles)) {
                for (var file : found.filter(file -> file.toString().endsWith(".rdf")).sorted().toList()) {
                    try (var in = Files.newInputStream(file)) {
                        register(in, file.toUri().toString());
                    }
                }
            }
        } else {
            for (var file : new PathMatchingResourcePatternResolver().getResources("classpath:profiles/cgmes-3.0/*.rdf")) {
                try (var in = file.getInputStream()) {
                    register(in, "urn:cimnemom:" + file.getFilename());
                }
            }
        }
        registerHeaderProfiles();
    }

    private void register(InputStream in, String base) {
        var graph = GraphMemFactory.createDefaultGraph();
        RDFParser.source(in).lang(Lang.RDFXML).base(base).parse(graph);
        var profile = CimProfile.wrap(graph);
        parser.getCimProfileRegistry().register(profile);
        if (!profile.isHeaderProfile()) {
            profile.getOwlVersionIris().stream().findFirst().ifPresent(iri -> {
                var schema = schemas.computeIfAbsent(Part.shortName(List.of(text(iri))), name -> GraphMemFactory.createDefaultGraphSameTerm());
                graph.find().forEach(schema::add);
            });
        }
    }

    /** The vocabularies of the profiles in their graphs. */
    // [impl->dsn~schema-graphs~1]
    Changes schemas(State state) {
        var changes = new Changes();
        schemas.forEach((name, graph) -> changes.graphs().putAll(
                Changes.replace(state, NodeFactory.createURI(Part.SCHEMA + name), graph).graphs()));
        return changes;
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
    long profileCount() {
        return parser.getCimProfileRegistry().getRegisteredProfiles().stream().filter(p -> !p.isHeaderProfile()).count();
    }

    /** Read one CIMXML document. */
    CimDatasetGraph read(InputStream in) {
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
     * @param target the data about the model that the client gives
     */
    Changes changes(State state, CimDatasetGraph model, Part.Target target) {
        return model.isFullModel() ? importFull(state, model, target) : importDifference(state, model, target);
    }

    /** Find the part of a full model. All its versions have the same part. */
    static Part part(CimModelHeader header, Part.Target target) {
        return Part.of(header.getProfiles().stream().map(CimXml::text).toList(), target);
    }

    // [impl->dsn~full-model-import~2]
    private static Changes importFull(State state, CimDatasetGraph model, Part.Target target) {
        var part = part(model.getModelHeader(), target);
        var iri = model(model.getModelHeader());
        var header = GraphMemFactory.createDefaultGraphSameTerm();
        var content = GraphMemFactory.createDefaultGraphSameTerm();
        model.fullModelToSingleGraph().find().mapWith(CimXml::correctIris).mapWith(CimXml::headerStatement)
                .forEach(t -> (t.getSubject().equals(iri) ? header : content).add(t));
        var oldHeader = state.graph(part.header());
        requireSameAuthority(part, oldHeader, header);
        var changes = Changes.replace(state, part.model(), content);
        changes.graphs().putAll(Changes.replace(state, part.header(), header).graphs());
        boolean sameModel = ModelHeaders.model(oldHeader).filter(iri::equals).isPresent();
        if (sameModel && !changes.isEmpty()) {
            // Blank nodes are different after each import. This is not a difference of the content.
            if (changes.in(part.header()).isEmpty() && hasBlankNode(content) && content.isIsomorphicWith(state.graph(part.model()))) {
                return new Changes();
            }
            throw new VersionException(Code.MODEL_CONFLICT, "The model " + iri
                    + " exists with different content. A new version of a model must have a new IRI.");
        }
        return changes;
    }

    /** The names of the graphs do not contain the authority. Thus the model of a different grid could replace this one. */
    private static void requireSameAuthority(Part part, Graph oldHeader, Graph newHeader) {
        var before = values(oldHeader, ModelHeaders.AUTHORITY);
        var after = values(newHeader, ModelHeaders.AUTHORITY);
        if (!before.isEmpty() && !after.isEmpty() && !before.equals(after)) {
            throw new VersionException(Code.MODEL_CONFLICT, "The graph " + part.model() + " contains the model of " + before
                    + ", and the new model is from " + after + ". Use the parameter grid to give the new grid its own graphs.");
        }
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

    private static List<String> values(Graph header, Node property) {
        return header.find(Node.ANY, property, Node.ANY).mapWith(t -> text(t.getObject())).toList().stream().sorted().toList();
    }

    private static String text(Node node) {
        return node.isLiteral() ? node.getLiteralLexicalForm() : node.toString();
    }

    // [impl->dsn~difference-model-import~3]
    private static Changes importDifference(State state, CimDatasetGraph model, Part.Target target) {
        var header = model.getModelHeader();
        var part = findSuperseded(state, header, target);
        var current = state.graph(part.model());
        var oldHeader = state.graph(part.header());
        var base = ModelHeaders.model(oldHeader).orElseThrow();
        if (base.equals(model(header))) {
            throw new VersionException(Code.MODEL_CONFLICT, "The difference model has the same IRI as the model that it changes: " + base);
        }
        requireAll(current, model.getReverseDifferences(), "reverse differences");
        requireAll(current, model.getPreconditions(), "preconditions");
        var changes = new Changes();
        var change = changes.in(part.model());
        stream(model.getReverseDifferences()).forEach(change::delete);
        stream(model.getForwardDifferences()).forEach(triple -> {
            if (current.contains(triple) && !change.deletions().contains(triple)) {
                throw new VersionException(Code.MODEL_CONFLICT, "The model part contains a statement of the forward differences: " + triple);
            }
            change.add(triple);
        });
        replaceHeader(oldHeader, base, header, changes.in(part.header()));
        return changes;
    }

    private static Part findSuperseded(State state, CimModelHeader header, Part.Target target) {
        var supersedes = supersedes(header);
        return Part.all(state).stream()
                .filter(part -> target.grid() == null || part.key().endsWith(":" + target.grid()))
                .filter(part -> ModelHeaders.model(state.graph(part.header())).filter(supersedes::contains).isPresent())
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
        current.find().forEach(change::delete);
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
     * Make sure that CIMXML can contain each statement of a part. The writer ignores some statements without a message.
     */
    static void checkFull(Graph header, Graph content) {
        var model = requireModel(header);
        header.find().forEach(triple -> {
            checkStatement(triple);
            if (!triple.getSubject().equals(model) || triple.getObject().isBlank()) {
                throw notPossible(triple, "a header can describe only its model");
            }
        });
        content.find().forEach(triple -> {
            if (triple.getSubject().equals(model)) {
                throw notPossible(triple, "the header must be in the graph for headers");
            }
            if (triple.getSubject().isBlank()) {
                requireNested(content, triple);
            }
            checkStatement(triple);
            if (!content.contains(triple.getSubject(), RDF.type.asNode(), Node.ANY)) {
                throw notPossible(triple, "the object has no class");
            }
            if (triple.getObject().isBlank() && !content.contains(triple.getObject(), RDF.type.asNode(), Node.ANY)) {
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

    /** Write a part as a full model. */
    // [impl->dsn~cimxml-writer~3]
    void writeFull(Graph header, Graph content, OutputStream out) {
        checkFull(header, content);
        var document = new LinkedCimDatasetGraph(copy(content));
        document.addGraph(CimHeaderVocabulary.TYPE_FULL_MODEL, copy(header));
        write(document, List.of(header, content), out);
    }

    /** The writer changes the prefixes of a graph. The graphs of a state must not change. */
    private static Graph copy(Graph graph) {
        var copy = GraphMemFactory.createDefaultGraphSameTerm();
        graph.find().forEach(copy::add);
        return copy;
    }

    /** Write the difference between two versions of a part as a difference model. */
    // [impl->dsn~difference-model-export~1]
    void writeDifference(Graph oldHeader, Graph from, Graph newHeader, Graph to, OutputStream out) {
        var oldModel = requireModel(oldHeader);
        var newModel = requireModel(newHeader);
        if (oldModel.equals(newModel)) {
            throw new VersionException(Code.INVALID, "The two versions of the model part are equal.");
        }
        var forward = difference(to, from);
        var reverse = difference(from, to);
        var header = GraphMemFactory.createDefaultGraphSameTerm();
        newHeader.find(newModel, Node.ANY, Node.ANY)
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

    private static Graph difference(Graph graph, Graph other) {
        var difference = GraphMemFactory.createDefaultGraphSameTerm();
        graph.find().filterDrop(other::contains).forEach(t -> {
            if (t.getSubject().isBlank() || t.getObject().isBlank()) {
                throw notPossible(t, "a blank node has no identifier that a difference model can use");
            }
            checkStatement(t);
            difference.add(t);
        });
        return difference;
    }

    private static Node requireModel(Graph header) {
        return ModelHeaders.model(header).orElseThrow(() -> new VersionException(Code.INVALID,
                "The header has no md:FullModel. Only a model with a header can become CIMXML."));
    }

    private void write(LinkedCimDatasetGraph document, Collection<Graph> graphs, OutputStream out) {
        var prefixes = prefixes(graphs);
        prefixes.forEach(document.prefixes()::add);
        for (var name : List.of(CimHeaderVocabulary.TYPE_FULL_MODEL, CimHeaderVocabulary.TYPE_DIFFERENCE_MODEL, CimHeaderVocabulary.GRAPH_FORWARD_DIFFERENCES,
                CimHeaderVocabulary.GRAPH_REVERSE_DIFFERENCES)) {
            if (document.containsGraph(name)) {
                document.getGraph(name).getPrefixMapping().setNsPrefixes(prefixes);
            }
        }
        document.getDefaultGraph().getPrefixMapping().setNsPrefixes(prefixes);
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
