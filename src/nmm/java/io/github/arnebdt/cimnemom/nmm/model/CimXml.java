package io.github.arnebdt.cimnemom.nmm.model;

import de.soptim.opencgmes.cimxml.CimHeaderVocabulary;
import de.soptim.opencgmes.cimxml.CimXmlDocumentContext;
import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import de.soptim.opencgmes.cimxml.graph.CimModelHeader;
import de.soptim.opencgmes.cimxml.parser.CimXmlParser;
import de.soptim.opencgmes.cimxml.parser.system.StreamCimXmlToDatasetGraph;
import de.soptim.opencgmes.cimxml.sparql.core.CimDatasetGraph;
import de.soptim.opencgmes.cimxml.sparql.core.LinkedCimDatasetGraph;
import de.soptim.opencgmes.cimxml.writer.CimXmlWriter;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import io.github.arnebdt.cimnemom.version.ChangedGraph;
import io.github.arnebdt.cimnemom.text.RdfTexts;
import io.github.arnebdt.cimnemom.text.TextInput;
import io.github.arnebdt.cimnemom.text.RequestTexts;
import io.github.arnebdt.cimnemom.text.WorkTime;
import io.github.arnebdt.cimnemom.version.GraphChange;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.xml.stream.XMLStreamException;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.RiotException;
import org.apache.jena.riot.system.ErrorHandler;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.apache.jena.riot.system.StreamRDFBase;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.util.XML11Char;
import org.apache.jena.vocabulary.RDF;

/** Reads and writes CIMXML (IEC 61970-552): full models and difference models. */
public final class CimXml {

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
    private static final Pattern CIM = Pattern.compile("http://iec\\.ch/TC57/(CIM100#|\\d{4}/CIM-schema-cim\\d+#)|https://cim\\.ucaiug\\.io/ns#");
    /** The media type of a Jelly document. */
    public static final String JELLY = "application/x-jelly-rdf";
    private static final Set<CimXmlDocumentContext> CONTENT = EnumSet.of(CimXmlDocumentContext.body, CimXmlDocumentContext.forwardDifferences,
            CimXmlDocumentContext.reverseDifferences, CimXmlDocumentContext.preconditions);
    /** The name of a text without a name in the log. */
    public static final String MODEL = "A model";
    /** An error becomes an exception, and nobody sees a warning. */
    private static final ErrorHandler SILENT = ErrorHandlerFactory.errorHandlerIgnoreWarnings(ErrorHandlerFactory.noLogger);
    private final Schemas schemas;
    private static final Set<Node> PREVIOUS = Stream.of(CimHeaderForm.values()).map(CimHeaderForm::previous).collect(Collectors.toUnmodifiableSet());
    private final CimXmlParser parser;

    /** @param schemas the schemas of the dataset. CIMXML contains no datatypes. The schemas supply them. */
    // [impl->dsn~cimxml-reader~5]
    public CimXml(Schemas schemas) {
        this.schemas = schemas;
        this.parser = schemas.parser();
    }

    public Schemas schemas() {
        return schemas;
    }

    /**
     * What the header of a document tells about the links between models.
     *
     * @param supersedes the models that this model replaces
     */
    public record Header(String model, boolean isDifference, List<String> supersedes) {

        public static Header of(CimDatasetGraph document) {
            return of(document.getModelHeader());
        }

        private static Header of(CimModelHeader header) {
            return new Header(correctIri(header.getModel()).toString(), header.isDifferenceModel(), CimXml.supersedes(header));
        }
    }

    private static final class HeaderEnd extends RuntimeException {
        private HeaderEnd() {
            super(null, null, false, false);
        }
    }

    /**
     * Read only the start of a document, up to its content. The header of a difference model can continue after the differences. Thus the
     * complete document can tell more.
     *
     * @param request the limits for all files of the request
     * @return empty if the start is not correct. Then the reader of the complete document tells the problem.
     */
    // [impl->dsn~import-reading~2]
    public Optional<Header> header(InputStream in, RequestTexts request) {
        var text = new TextInput(in, request);
        var names = new RdfTexts.Names(text, true);
        var target = new StreamCimXmlToDatasetGraph() {
            @Override
            public void triple(Triple triple) {
                names.add(triple);
                super.triple(triple);
            }

            @Override
            public void setCurrentContext(CimXmlDocumentContext context) {
                if (CONTENT.contains(context)) {
                    throw new HeaderEnd();
                }
                super.setCurrentContext(context);
            }
        };
        try {
            LimitedXmlReader.read(text, names, parser.getCimProfileRegistry(), target, SILENT);
        } catch (HeaderEnd e) {
            // This is the usual end.
        } catch (Exception e) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(target.getModelHeader()).map(Header::of);
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    public CimDatasetGraph read(InputStream in) {
        try (var request = new RequestTexts(MODEL)) {
            return read(in, request, MODEL);
        }
    }

    /**
     * Read one CIMXML document. Many threads can do this at the same time.
     *
     * @param request the limits for all files of the request
     * @param file    the name for messages in the log
     */
    public CimDatasetGraph read(InputStream in, RequestTexts request, String file) {
        if (schemas.isEmpty()) {
            throw schemas.missing("this model");
        }
        CimDatasetGraph model;
        var text = new TextInput(in, request);
        var names = new RdfTexts.Names(text, true);
        try {
            var target = new StreamCimXmlToDatasetGraph() {
                @Override
                public void triple(Triple triple) {
                    names.add(triple);
                    super.triple(triple);
                }
            };
            LimitedXmlReader.read(text, names, parser.getCimProfileRegistry(), target, request.warnings(file));
            model = target.getCimDatasetGraph();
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
     * Read full models from Jelly. A document with triples is one model, and it contains the same statements as a CIMXML document. In a
     * document with quads, each graph is one model. A program can write it without XML, for example the result of a power flow.
     *
     * @param request the limits for all files of the request
     * @param isNew   an action for each model of the document. It can stop the reading.
     */
    // [impl->dsn~jelly-import~2]
    public List<CimDatasetGraph> readJelly(InputStream in, RequestTexts request, String file, Runnable isNew) {
        if (schemas.isEmpty()) {
            throw schemas.missing("this model");
        }
        var graphs = new LinkedHashMap<Node, Graph>();
        try {
            RdfTexts.read(in, request, file, new StreamRDFBase() {
                @Override
                public void triple(Triple triple) {
                    add(Quad.defaultGraphIRI, triple);
                }

                @Override
                public void quad(Quad quad) {
                    add(quad.isDefaultGraph() ? Quad.defaultGraphIRI : quad.getGraph(), quad.asTriple());
                }

                private void add(Node graph, Triple triple) {
                    graphs.computeIfAbsent(graph, name -> {
                        isNew.run();
                        return GraphMemFactory.createDefaultGraphSameTerm();
                    }).add(withDatatype(triple));
                }
            }, JellyLanguage.JELLY, null);
        } catch (VersionException e) {
            throw e;
        } catch (RuntimeException e) {
            // The reader has no common class for its errors.
            throw new VersionException(Code.INVALID, "This is not a correct Jelly document: " + e.getMessage());
        }
        if (graphs.isEmpty()) {
            throw new VersionException(Code.INVALID, "The Jelly document contains no statements.");
        }
        return graphs.values().stream().map(this::document).toList();
    }

    private CimDatasetGraph document(Graph content) {
        var models = Stream.of(CimHeaderVocabulary.TYPE_FULL_MODEL, CimHeaderVocabulary.TYPE_DATASET)
                .flatMap(type -> content.find(Node.ANY, RDF.type.asNode(), type).mapWith(Triple::getSubject).toList().stream()).distinct().toList();
        if (models.size() != 1) {
            throw new VersionException(Code.INVALID, "Each model must contain one header with the class md:FullModel or dcat:Dataset, and not " + models.size() + ".");
        }
        var header = WorkingData.describe(content, models.getFirst());
        header.find().toList().forEach(content::delete);
        // OpenCGMES finds the version of CIM in the prefixes, and Jelly documents do not always contain them.
        var used = schemas.list().stream().map(Schemas.Info::cim).filter(Objects::nonNull).distinct().toList();
        used.stream().filter(space -> content.stream().anyMatch(t -> t.getPredicate().getURI().startsWith(space))).findFirst().or(() -> used.stream().findFirst())
                .ifPresent(space -> List.of(content, header).forEach(graph -> graph.getPrefixMapping().setNsPrefix("cim", space)));
        var document = new LinkedCimDatasetGraph(content);
        document.addGraph(CimHeaderVocabulary.TYPE_FULL_MODEL, header);
        return document;
    }

    /** A program does not always know the schemas. Thus a text gets the datatype of its property, the same as in CIMXML. */
    private Triple withDatatype(Triple triple) {
        var value = triple.getObject();
        if (!value.isLiteral() || !XSDDatatype.XSDstring.equals(value.getLiteralDatatype())) {
            return triple;
        }
        var type = schemas.datatype(triple.getPredicate());
        return type == null || type.equals(XSDDatatype.XSDstring) ? triple
                : Triple.create(triple.getSubject(), triple.getPredicate(), NodeFactory.createLiteralDT(value.getLiteralLexicalForm(), type));
    }

    /**
     * A full model that a client sent, or the result of a difference model.
     *
     * @param model   the identifier
     * @param header  the header. Its subject is the identifier.
     * @param content the objects
     */
    public record Model(Part part, Node model, CimHeaderForm form, Graph header, Graph content) {

        public List<String> values(Node property) {
            return WorkingData.values(header, model, property);
        }

        public String version() {
            return WorkingData.value(header, model, form.version());
        }

        /** The scenario time or the start of the period, or null. */
        public Instant time() {
            return CimXml.time(header, model, form);
        }
    }

    /** The scenario time or the start of the period in a header, or null. */
    // [impl->dsn~master-data-sequence~2]
    public static Instant time(Graph header, Node model, CimHeaderForm form) {
        var time = WorkingData.value(header, model, form.start());
        return time == null ? null : Part.parseTime(time);
    }

    /** The scenario time in the header of a document. A difference model without a time has the time of the model that it changes. The result is then null. */
    // [impl->dsn~master-data-later-file~1]
    public static Optional<Instant> time(CimDatasetGraph document) {
        return Stream.of(CimHeaderForm.values()).map(form -> time(document.getModelHeader(), document.getModelHeader().getModel(), form)).filter(Objects::nonNull).findFirst();
    }

    /** The models that a full model or a difference model replaces. */
    public static List<String> supersedes(CimDatasetGraph document) {
        return supersedes(document.getModelHeader());
    }

    private static List<String> supersedes(CimModelHeader header) {
        return header.getSupersedes().stream().map(CimXml::correctIri).map(Node::toString).sorted().toList();
    }

    public static Node model(CimDatasetGraph document) {
        return correctIri(document.getModelHeader().getModel());
    }

    /** What the data of a document is for. */
    public record Purpose(String profile, Part.Kind kind) {
    }

    /**
     * The purpose of a document, as its header tells it. Without a schema, the profile is the text from the header.
     *
     * @param kind the kind of data that the client gives, or null
     * @return empty if the header contains no profile. This is possible for a difference model.
     */
    // [impl->dsn~master-data-wrong-files~2]
    public Optional<Purpose> purpose(CimDatasetGraph document, Part.Kind kind) {
        var header = document.getModelHeader();
        var profiles = WorkingData.values(header, header.getModel(), ModelHeaders.PROFILE);
        var conformsTo = WorkingData.values(header, header.getModel(), CimHeaderVocabulary.PREDICATE_CONFORMS_TO);
        var keywords = WorkingData.values(header, header.getModel(), CimHeaderForm.PREDICATE_KEYWORD);
        var all = Stream.of(profiles, conformsTo, keywords).flatMap(List::stream).toList();
        if (all.isEmpty()) {
            return Optional.empty();
        }
        try {
            var part = profiles.isEmpty() ? Part.ofDataset(schemas, conformsTo, keywords, "any", null, kind) : Part.of(schemas, profiles, "any", null, kind);
            return Optional.of(new Purpose(part.profile(), part.kind()));
        } catch (VersionException e) {
            return Optional.of(new Purpose(all.getFirst(), kind == null ? Part.Kind.GRID : kind));
        }
    }

    /**
     * Get the header and the objects of a full model.
     *
     * @param target the data about the model that the client gives
     * @param work   counts the time
     */
    // [impl->dsn~full-model-import~5]
    public Model full(CimDatasetGraph document, Part.Target target, WorkTime work) {
        var iri = model(document);
        var header = GraphMemFactory.createDefaultGraphSameTerm();
        var content = GraphMemFactory.createDefaultGraphSameTerm();
        document.getModelHeader().find().mapWith(CimXml::correctIris).mapWith(CimXml::headerStatement)
                .forEach(t -> (t.getSubject().equals(iri) || t.getSubject().isBlank() ? header : content).add(t));
        stream(document.getBody(), document, work).forEach(t -> (t.getSubject().equals(iri) ? header : content).add(t));
        return model(iri, header, content, target);
    }

    private Model model(Node iri, Graph header, Graph content, Part.Target target) {
        var form = CimHeaderForm.of(header, iri).orElseThrow();
        var authority = WorkingData.value(header, iri, form.identity());
        var time = WorkingData.value(header, iri, form.start());
        var start = time == null ? null : Part.parseTime(time);
        var end = form.end() == null ? null : WorkingData.value(header, iri, form.end());
        if (end != null) {
            // Nobody could read a dataset with an incorrect time.
            Part.parseTime(end);
        }
        authority = authority == null || authority.isEmpty() ? target.authority() : authority;
        var part = form == CimHeaderForm.DATASET
                ? Part.ofDataset(schemas, WorkingData.values(header, iri, CimHeaderVocabulary.PREDICATE_CONFORMS_TO), WorkingData.values(header, iri, CimHeaderForm.PREDICATE_KEYWORD),
                        authority, start, target.kind())
                : Part.of(schemas, WorkingData.values(header, iri, ModelHeaders.PROFILE), authority, start, target.kind());
        // The header keeps the time, and only the sequence of the versions uses it.
        // [impl->dsn~master-data-names~1]
        return new Model(target.hasNoTime(part) ? part.withoutTime() : part, iri, form, header, content);
    }

    /** Make sure that new schemas contain the profile of all working data that the old schemas contain. */
    // [impl->dsn~schema-versions~1]
    public static void requireProfiles(State state, Schemas before, Schemas after) {
        for (var part : ModelHeaders.parts(state)) {
            var info = state.graph(part.info());
            Stream.of(ModelHeaders.PROFILE, CimHeaderVocabulary.PREDICATE_CONFORMS_TO).flatMap(property -> WorkingData.values(info, part.model(), property).stream())
                    .filter(iri -> before.find(iri).isPresent() && after.find(iri).isEmpty()).findFirst().ifPresent(iri -> {
                        throw new VersionException(Code.MODEL_CONFLICT, "The working data " + part.model() + " uses the profile " + iri
                                + ", and the new schemas do not contain it. The data needs a migration first.");
                    });
        }
    }

    /** The same as {@link #isEqual(Graph, Graph, WorkTime)} for a request that reads no files. */
    public static boolean isEqual(Graph one, Graph other) {
        try (var request = new RequestTexts("A comparison")) {
            return isEqual(one, other, new WorkTime(request));
        }
    }

    /**
     * Test if two graphs are equal. Blank nodes are different after each import. This is not a difference of the content.
     *
     * @throws VersionException if the comparison needs too much time
     */
    public static boolean isEqual(Graph one, Graph other, WorkTime work) {
        return GraphComparison.isEqual(one, other, work);
    }

    /**
     * Test if two headers describe the same model. The schemas supply the datatypes. After a change of the schemas, a datatype can be different.
     * The previous version can also be different, because a difference model can start from any earlier version.
     */
    public static boolean isEqualHeader(Graph one, Graph other, WorkTime work) {
        return isEqual(withoutDatatypes(one), withoutDatatypes(other), work);
    }

    private static Graph withoutDatatypes(Graph graph) {
        var result = GraphMemFactory.createDefaultGraphSameTerm();
        graph.find().filterDrop(t -> PREVIOUS.contains(t.getPredicate())).mapWith(t -> !t.getObject().isLiteral() || !t.getObject().getLiteralLanguage().isEmpty() ? t
                : Triple.create(t.getSubject(), t.getPredicate(), NodeFactory.createLiteralString(t.getObject().getLiteralLexicalForm()))).forEach(result::add);
        return result;
    }

    /** Apply a difference model to the model that it supersedes. */
    // [impl->dsn~difference-model-import~10]
    public Model difference(CimDatasetGraph document, Model base, Part.Target target, WorkTime work) {
        var iri = model(document);
        if (base.model().equals(iri)) {
            throw new VersionException(Code.MODEL_CONFLICT, "The difference model has the same IRI as the model that it changes: " + iri);
        }
        // The base can be the last model of a long chain. A search in it needs no complete graph.
        var step = new GraphChange();
        stream(document.getReverseDifferences(), document, work).forEach(step.deletions()::add);
        requireAll(base.content(), step.deletions().stream(), "reverse differences");
        requireAll(base.content(), stream(document.getPreconditions(), document, work), "preconditions");
        stream(document.getForwardDifferences(), document, work).forEach(triple -> {
            boolean isDeleted = step.deletions().contains(triple);
            if (!isDeleted && base.content().contains(triple) || !step.additions().add(triple)) {
                throw new VersionException(Code.MODEL_CONFLICT, "The model contains a statement of the forward differences: " + triple);
            }
        });
        // A file can delete a statement and add it again. This is no change.
        var again = step.additions().stream().filter(step.deletions()::contains).toList();
        again.forEach(step.additions()::remove);
        again.forEach(step.deletions()::remove);
        var content = ChangedGraph.of(base.content(), step);
        var kind = target.kind() == null ? base.part().kind() : target.kind();
        return model(iri, header(base, document.getModelHeader()), content, target.with(kind));
    }

    private static void requireAll(Graph current, Stream<Triple> required, String kind) {
        required.filter(triple -> !current.contains(triple)).findFirst().ifPresent(triple -> {
            throw new VersionException(Code.MODEL_CONFLICT,
                    "The model does not contain a statement of the " + kind + ": " + triple);
        });
    }

    /**
     * The statements of a graph with correct IRIs and datatypes.
     *
     * <p>OpenCGMES finds the datatypes with the profile in the header. A dcat:Dataset can refer only to vocabularies, or
     * use a different IRI than the publication of the profile. A difference model can omit the profile. Then the property alone gives the datatype.
     */
    private Stream<Triple> stream(Graph graph, CimDatasetGraph model, WorkTime work) {
        if (graph == null) {
            return Stream.empty();
        }
        var triples = graph.stream().peek(t -> work.step()).map(CimXml::correctIris);
        return model.getModelHeader().isDcatHeader() || model.getModelHeader().getProfiles().isEmpty()
                ? triples.map(t -> CimHeaderForm.withDatatype(t, schemas.datatype(t.getPredicate()))) : triples;
    }

    /** The new version has the IRI of the difference model. A property that the difference model does not have stays. */
    private static Graph header(Model base, CimModelHeader header) {
        var next = GraphMemFactory.createDefaultGraphSameTerm();
        CimHeaderForm.toFullHeader(header, base.model(), base.header()).find().mapWith(CimXml::correctIris).mapWith(CimXml::headerStatement).forEach(next::add);
        return next;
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

    public static Node correctIri(Node node) {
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
    public static void checkFull(Graph header, Graph content) {
        var model = checkHeader(header);
        boolean isDataset = CimHeaderForm.of(header).orElseThrow() == CimHeaderForm.DATASET;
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
        boolean isDataset = CimHeaderForm.of(header).orElseThrow() == CimHeaderForm.DATASET;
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
        problemOf(triple, languages).ifPresent(reason -> {
            throw notPossible(triple, reason);
        });
    }

    /** The reason why CIMXML cannot contain a statement. */
    private static Optional<String> problemOf(Triple triple, boolean languages) {
        var object = triple.getObject();
        if (triple.getSubject().isTripleTerm() || object.isTripleTerm()) {
            return Optional.of("CIMXML has no statements about statements");
        }
        if (!languages && object.isLiteral() && !object.getLiteralLanguage().isEmpty()) {
            return Optional.of("only a document with a dcat:Dataset can have language tags");
        }
        if (object.isLiteral() && object.getLiteralLexicalForm().chars().anyMatch(CimXml::isNotXml)) {
            return Optional.of("XML cannot contain this character");
        }
        if (!isXmlName(triple.getPredicate()) || triple.getPredicate().equals(RDF.type.asNode()) && !isXmlName(object)) {
            return Optional.of("the name is not possible in XML");
        }
        return Optional.empty();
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
    // [impl->dsn~cimxml-writer~5]
    public void writeFull(Graph header, Graph content, OutputStream out) {
        checkFull(header, content);
        var document = new LinkedCimDatasetGraph(copy(content));
        document.addGraph(CimHeaderVocabulary.TYPE_FULL_MODEL, copy(header));
        write(document, CimHeaderForm.of(header).orElseThrow(), List.of(header, content), out);
    }

    /** The writer changes the prefixes of a graph. The graphs of a state must not change. */
    static Graph copy(Graph graph) {
        var copy = GraphMemFactory.createDefaultGraphSameTerm();
        graph.find().forEach(copy::add);
        return copy;
    }

    /** Write the difference between two versions of a part as a difference model. */
    // [impl->dsn~difference-model-export~7]
    public void writeDifference(Graph oldHeader, Graph from, Graph newHeader, Graph to, OutputStream out) {
        var oldModel = requireModel(oldHeader);
        var newModel = checkHeader(newHeader);
        var form = CimHeaderForm.of(newHeader).orElseThrow();
        if (oldModel.equals(newModel)) {
            throw new VersionException(Code.INVALID, "The two models are equal.");
        }
        var forward = difference(to, from, form);
        var reverse = difference(from, to, form);
        var header = form.toDifferenceHeader(newHeader, newModel, oldModel);
        var document = new LinkedCimDatasetGraph(GraphMemFactory.createDefaultGraphSameTerm());
        document.addGraph(CimHeaderVocabulary.TYPE_DIFFERENCE_MODEL, header);
        document.addGraph(CimHeaderVocabulary.GRAPH_FORWARD_DIFFERENCES, forward);
        document.addGraph(CimHeaderVocabulary.GRAPH_REVERSE_DIFFERENCES, reverse);
        write(document, form, List.of(header, forward, reverse), out);
    }

    /** Test if a difference model can contain all changes between two versions. Its form is the one of the new version. */
    // [impl->dsn~difference-model-export~7]
    public static boolean canWriteDifference(Graph from, Graph newHeader, Graph to) {
        boolean isDataset = CimHeaderForm.of(newHeader).orElseThrow() == CimHeaderForm.DATASET;
        return Stream.of(changed(to, from), changed(from, to)).flatMap(changes -> changes).allMatch(triple -> problemInDifference(triple, isDataset).isEmpty());
    }

    private static Stream<Triple> changed(Graph graph, Graph other) {
        return graph.stream().filter(triple -> !other.contains(triple));
    }

    private static Optional<String> problemInDifference(Triple triple, boolean languages) {
        return triple.getSubject().isBlank() || triple.getObject().isBlank() ? Optional.of("a blank node has no identifier that a difference model can use")
                : problemOf(triple, languages);
    }

    private static Graph difference(Graph graph, Graph other, CimHeaderForm form) {
        var difference = GraphMemFactory.createDefaultGraphSameTerm();
        graph.find().filterDrop(other::contains).forEach(t -> {
            problemInDifference(t, form == CimHeaderForm.DATASET).ifPresent(reason -> {
                throw notPossible(t, reason);
            });
            difference.add(t);
        });
        return difference;
    }

    private static Node requireModel(Graph header) {
        return ModelHeaders.model(header).orElseThrow(() -> new VersionException(Code.INVALID,
                "The header has no md:FullModel and no dcat:Dataset. Only a model with a header can become CIMXML."));
    }

    private void write(LinkedCimDatasetGraph document, CimHeaderForm form, Collection<Graph> graphs, OutputStream out) {
        var prefixes = prefixes(graphs, form == CimHeaderForm.DATASET);
        prefixes.forEach(document.prefixes()::add);
        for (var name : List.of(CimHeaderVocabulary.TYPE_FULL_MODEL, CimHeaderVocabulary.TYPE_DIFFERENCE_MODEL, CimHeaderVocabulary.GRAPH_FORWARD_DIFFERENCES,
                CimHeaderVocabulary.GRAPH_REVERSE_DIFFERENCES)) {
            if (document.containsGraph(name)) {
                document.getGraph(name).getPrefixMapping().setNsPrefixes(prefixes);
            }
        }
        document.getDefaultGraph().getPrefixMapping().setNsPrefixes(prefixes);
        if (schemas.isEmpty()) {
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
                : CimHeaderForm.withDatatype(triple);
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
            // Many statements have the same namespace. The test of its text is slow.
            namespaces.computeIfAbsent(namespace(node), namespace -> CIM.matcher(namespace).matches() ? "cim" : PREFIXES.getOrDefault(namespace, "ns"));
        }
    }
}
