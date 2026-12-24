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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.datatypes.RDFDatatype;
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

    private static final Map<String, String> PREFIXES = Map.ofEntries(
            Map.entry("http://iec.ch/TC57/CIM100-European#", "eu"),
            Map.entry("http://iec.ch/TC57/CIM100-EuropeanExtensions/1/0#", "eu"),
            Map.entry("http://entsoe.eu/CIM/SchemaExtension/3/1#", "entsoe"),
            Map.entry("https://cim4.eu/ns/nc#", "nc"),
            Map.entry("https://cim4.eu/ns/Metadata-European#", "eumd"),
            Map.entry("http://www.w3.org/ns/prov#", "prov"),
            Map.entry("http://www.w3.org/ns/adms#", "adms"),
            Map.entry(CimHeaderVocabulary.NS_DCAT, "dcat"),
            Map.entry(CimHeaderVocabulary.NS_DCATCIM, "dcatcim"),
            Map.entry(CimHeaderVocabulary.NS_DCTERMS, "dcterms"),
            Map.entry(CimHeaderVocabulary.NS_MD, "md"),
            Map.entry(CimHeaderVocabulary.NS_DM, "dm"),
            Map.entry(RDF.getURI(), "rdf"));
    private static final Set<Node> DIFFERENCE_PARTS = Set.of(CimHeaderVocabulary.GRAPH_FORWARD_DIFFERENCES,
            CimHeaderVocabulary.GRAPH_REVERSE_DIFFERENCES, CimHeaderVocabulary.GRAPH_PRECONDITIONS);

    private final CimXmlParser parser = new CimXmlParser(ErrorHandlerFactory.errorHandlerStd);

    /** The vocabulary of each profile, with its short name. */
    private final Map<String, Graph> schemas = new TreeMap<>();

    /** The datatypes of the properties in all profiles. */
    private final Map<Node, RDFDatatype> datatypes = new HashMap<>();

    /**
     * Prepare the reader.
     *
     * @param profiles the directory with the RDFS files of the CIM profiles, or null for the profiles of CGMES 3.0.
     *                 CIMXML contains no datatypes. The profiles supply them.
     */
    // [impl->dsn~cimxml-reader~4]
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
            parser.getCimProfileRegistry().getPropertiesAndDatatypes(profile.getOwlVersionIris()).forEach((property, info) -> {
                if (info.primitiveType() != null) {
                    datatypes.putIfAbsent(property, info.primitiveType());
                }
            });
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
                    "The document needs a header and the namespace of CIM. The first element must be an md:FullModel, a dm:DifferenceModel, a dcat:Dataset or a dcatcim:DifferenceSet.");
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
        var profiles = header.getProfiles().stream().map(CimXml::text).toList();
        return header.isDcatHeader() ? Part.ofDataset(profiles, values(header, HeaderForm.KEYWORD), target) : Part.of(profiles, target);
    }

    // [impl->dsn~full-model-import~3]
    private Changes importFull(State state, CimDatasetGraph model, Part.Target target) {
        var part = part(model.getModelHeader(), target);
        var iri = model(model.getModelHeader());
        var header = GraphMemFactory.createDefaultGraphSameTerm();
        var content = GraphMemFactory.createDefaultGraphSameTerm();
        model.getModelHeader().find().mapWith(CimXml::correctIris).mapWith(CimXml::headerStatement)
                .forEach(t -> (t.getSubject().equals(iri) || t.getSubject().isBlank() ? header : content).add(t));
        stream(model.getBody(), model).forEach(t -> (t.getSubject().equals(iri) ? header : content).add(t));
        var oldHeader = state.graph(part.header());
        requireSameAuthority(part, oldHeader, header);
        var changes = Changes.replace(state, part.model(), content);
        changes.graphs().putAll(Changes.replace(state, part.header(), header).graphs());
        boolean sameModel = ModelHeaders.model(oldHeader).filter(iri::equals).isPresent();
        if (sameModel && !changes.isEmpty()) {
            // Blank nodes are different after each import. This is not a difference of the content.
            if ((hasBlankNode(header) || hasBlankNode(content)) && header.isIsomorphicWith(oldHeader)
                    && content.isIsomorphicWith(state.graph(part.model()))) {
                return new Changes();
            }
            throw new VersionException(Code.MODEL_CONFLICT, "The model " + iri
                    + " exists with different content. A new version of a model must have a new IRI.");
        }
        return changes;
    }

    /** The names of the graphs do not contain the authority. Thus the model of a different grid could replace this one. */
    private static void requireSameAuthority(Part part, Graph oldHeader, Graph newHeader) {
        var form = HeaderForm.of(newHeader).orElseThrow();
        var before = values(oldHeader, form.identity);
        var after = values(newHeader, form.identity);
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

    // [impl->dsn~difference-model-import~4]
    private Changes importDifference(State state, CimDatasetGraph model, Part.Target target) {
        var header = model.getModelHeader();
        var part = findSuperseded(state, header, target);
        var current = state.graph(part.model());
        var oldHeader = state.graph(part.header());
        var base = ModelHeaders.model(oldHeader).orElseThrow();
        if (base.equals(model(header))) {
            throw new VersionException(Code.MODEL_CONFLICT, "The difference model has the same IRI as the model that it changes: " + base);
        }
        requireAll(current, stream(model.getReverseDifferences(), model), "reverse differences");
        requireAll(current, stream(model.getPreconditions(), model), "preconditions");
        var changes = new Changes();
        var change = changes.in(part.model());
        stream(model.getReverseDifferences(), model).forEach(change::delete);
        stream(model.getForwardDifferences(), model).forEach(triple -> {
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

    private static void requireAll(Graph current, Stream<Triple> required, String kind) {
        required.filter(triple -> !current.contains(triple)).findFirst().ifPresent(triple -> {
            throw new VersionException(Code.MODEL_CONFLICT,
                    "The model part does not contain a statement of the " + kind + ": " + triple);
        });
    }

    /**
     * The statements of a graph with correct IRIs and datatypes.
     *
     * <p>OpenCGMES finds the datatypes with the profile in the header. A dcat:Dataset can refer only to vocabularies, or
     * use a different IRI than the publication of the profile. Then the property alone gives the datatype.
     */
    private Stream<Triple> stream(Graph graph, CimDatasetGraph model) {
        if (graph == null) {
            return Stream.empty();
        }
        var triples = graph.stream().map(CimXml::correctIris);
        return model.getModelHeader().isDcatHeader()
                ? triples.map(t -> HeaderForm.withDatatype(t, datatypes.get(t.getPredicate()))) : triples;
    }

    /** The new version has the IRI of the difference model. A property that the difference model does not have stays. */
    private static void replaceHeader(Graph current, Node base, CimModelHeader header, GraphChange change) {
        var model = model(header);
        current.find().forEach(change::delete);
        var form = header.isDcatHeader() ? HeaderForm.DATASET : HeaderForm.FULL_MODEL;
        change.add(Triple.create(model, RDF.type.asNode(), form.type));
        header.find().filterKeep(t -> t.getSubject().equals(header.getModel()) || t.getSubject().isBlank())
                .filterDrop(t -> t.matches(header.getModel(), RDF.type.asNode(), Node.ANY) || DIFFERENCE_PARTS.contains(t.getPredicate()))
                .mapWith(CimXml::correctIris).mapWith(CimXml::headerStatement).forEach(change::add);
        for (var property : form.inherited) {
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
        var model = checkHeader(header);
        boolean isDataset = HeaderForm.of(header).orElseThrow() == HeaderForm.DATASET;
        content.find().forEach(triple -> {
            if (triple.getSubject().equals(model)) {
                throw notPossible(triple, "the header must be in the graph for headers");
            }
            if (triple.getSubject().isBlank()) {
                requireNested(content, triple);
            }
            checkStatement(triple, isDataset);
            if (!content.contains(triple.getSubject(), RDF.type.asNode(), Node.ANY)) {
                throw notPossible(triple, "the object has no class");
            }
            if (triple.getObject().isBlank() && !content.contains(triple.getObject(), RDF.type.asNode(), Node.ANY)) {
                throw notPossible(triple, "the blank node has no class");
            }
        });
    }

    private static Node checkHeader(Graph header) {
        var model = requireModel(header);
        boolean isDataset = HeaderForm.of(header).orElseThrow() == HeaderForm.DATASET;
        header.find().forEach(triple -> {
            checkStatement(triple, isDataset);
            if (triple.getSubject().isBlank()) {
                requireNested(header, triple);
            } else if (!triple.getSubject().equals(model)) {
                throw notPossible(triple, "a header can describe only its model");
            }
            if (triple.getObject().isBlank() && !header.contains(triple.getObject(), RDF.type.asNode(), Node.ANY)) {
                throw notPossible(triple, "the blank node has no class");
            }
        });
        return model;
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

    private static void checkStatement(Triple triple, boolean languages) {
        var object = triple.getObject();
        if (triple.getSubject().isTripleTerm() || object.isTripleTerm()) {
            throw notPossible(triple, "CIMXML has no statements about statements");
        }
        if (!languages && object.isLiteral() && !object.getLiteralLanguage().isEmpty()) {
            throw notPossible(triple, "only a document with a dcat:Dataset can have language tags");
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
    // [impl->dsn~cimxml-writer~4]
    void writeFull(Graph header, Graph content, OutputStream out) {
        checkFull(header, content);
        var document = new LinkedCimDatasetGraph(copy(content));
        document.addGraph(CimHeaderVocabulary.TYPE_FULL_MODEL, copy(header));
        write(document, HeaderForm.of(header).orElseThrow(), List.of(header, content), out);
    }

    /** The writer changes the prefixes of a graph. The graphs of a state must not change. */
    private static Graph copy(Graph graph) {
        var copy = GraphMemFactory.createDefaultGraphSameTerm();
        graph.find().forEach(copy::add);
        return copy;
    }

    /** Write the difference between two versions of a part as a difference model. */
    // [impl->dsn~difference-model-export~2]
    void writeDifference(Graph oldHeader, Graph from, Graph newHeader, Graph to, OutputStream out) {
        var oldModel = requireModel(oldHeader);
        var newModel = checkHeader(newHeader);
        var form = HeaderForm.of(newHeader).orElseThrow();
        if (oldModel.equals(newModel)) {
            throw new VersionException(Code.INVALID, "The two versions of the model part are equal.");
        }
        var forward = difference(to, from, form);
        var reverse = difference(from, to, form);
        var header = GraphMemFactory.createDefaultGraphSameTerm();
        newHeader.find()
                .filterDrop(t -> t.matches(newModel, RDF.type.asNode(), Node.ANY) || t.getPredicate().equals(form.previous))
                .forEach(header::add);
        header.add(newModel, RDF.type.asNode(), form.differenceType);
        header.add(newModel, form.previous, oldModel);
        var document = new LinkedCimDatasetGraph(GraphMemFactory.createDefaultGraphSameTerm());
        document.addGraph(CimHeaderVocabulary.TYPE_DIFFERENCE_MODEL, header);
        document.addGraph(CimHeaderVocabulary.GRAPH_FORWARD_DIFFERENCES, forward);
        document.addGraph(CimHeaderVocabulary.GRAPH_REVERSE_DIFFERENCES, reverse);
        write(document, form, List.of(header, forward, reverse), out);
    }

    private static Graph difference(Graph graph, Graph other, HeaderForm form) {
        var difference = GraphMemFactory.createDefaultGraphSameTerm();
        graph.find().filterDrop(other::contains).forEach(t -> {
            if (t.getSubject().isBlank() || t.getObject().isBlank()) {
                throw notPossible(t, "a blank node has no identifier that a difference model can use");
            }
            checkStatement(t, form == HeaderForm.DATASET);
            difference.add(t);
        });
        return difference;
    }

    private static Node requireModel(Graph header) {
        return ModelHeaders.model(header).orElseThrow(() -> new VersionException(Code.INVALID,
                "The header has no md:FullModel and no dcat:Dataset. Only a model with a header can become CIMXML."));
    }

    private void write(LinkedCimDatasetGraph document, HeaderForm form, Collection<Graph> graphs, OutputStream out) {
        var prefixes = prefixes(graphs, form == HeaderForm.DATASET);
        prefixes.forEach(document.prefixes()::add);
        for (var name : List.of(CimHeaderVocabulary.TYPE_FULL_MODEL, CimHeaderVocabulary.TYPE_DIFFERENCE_MODEL, CimHeaderVocabulary.GRAPH_FORWARD_DIFFERENCES,
                CimHeaderVocabulary.GRAPH_REVERSE_DIFFERENCES)) {
            if (document.containsGraph(name)) {
                document.getGraph(name).getPrefixMapping().setNsPrefixes(prefixes);
            }
        }
        document.getDefaultGraph().getPrefixMapping().setNsPrefixes(prefixes);
        if (profileCount() == 0) {
            new CimXmlWriter().writeCimModel(out, document, true);
        } else {
            // The profiles tell the writer when a subject needs rdf:ID and when it needs rdf:about.
            new CimXmlWriter().writeRdfIdAwareCimModel(out, document, true, parser.getCimProfileRegistry());
        }
        try {
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Correct the datatypes of a header. OpenCGMES reads the profiles and the authority of an md:FullModel as IRIs, but
     * the official SHACL rules need literals with the datatype xsd:anyURI. A dcat:Dataset has no datatypes.
     */
    private static Triple headerStatement(Triple triple) {
        var predicate = triple.getPredicate();
        boolean isText = predicate.equals(ModelHeaders.PROFILE) || predicate.equals(ModelHeaders.AUTHORITY);
        return isText && triple.getObject().isURI()
                ? Triple.create(triple.getSubject(), predicate,
                        NodeFactory.createLiteralDT(triple.getObject().getURI(), XSDDatatype.XSDanyURI))
                : HeaderForm.withDatatype(triple);
    }

    /** XML needs a prefix for each namespace of a property and of a class. */
    private static Map<String, String> prefixes(Collection<Graph> graphs, boolean isDataset) {
        var namespaces = new TreeMap<String, String>();
        namespaces.put(RDF.getURI(), "rdf");
        if (!isDataset) {
            // The writer needs this prefix, also if no property uses it.
            namespaces.put(CimHeaderVocabulary.NS_MD, "md");
        }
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
