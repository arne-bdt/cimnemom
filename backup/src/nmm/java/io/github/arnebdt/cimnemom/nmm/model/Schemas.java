package io.github.arnebdt.cimnemom.nmm.model;

import de.soptim.opencgmes.cimvocabcheck.core.SparqlValidationApi;
import de.soptim.opencgmes.cimvocabcheck.core.schema.RdfsSchemaIndex;
import de.soptim.opencgmes.cimxml.graph.CimGraph;
import de.soptim.opencgmes.cimxml.graph.CimProfile;
import de.soptim.opencgmes.cimxml.parser.CimXmlParser;
import de.soptim.opencgmes.cimxml.rdfs.CimProfileRegistry;
import io.github.arnebdt.cimnemom.text.RdfTexts;
import io.github.arnebdt.cimnemom.text.RequestTexts;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.datatypes.RDFDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RiotException;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.apache.jena.riot.system.StreamRDFLib;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;

/**
 * The schemas of one version of a dataset. Each schema is the RDFS file of one CIM profile.
 *
 * <p>The program contains no schema. The operator or a client supplies them, and the dataset keeps them in the graphs
 * "cgmes:schema:NAME". Thus each version of the dataset contains the schemas that describe its models.
 */
// [impl->dsn~schemas~2]
public final class Schemas {

    public static final String START = "cgmes:schema:";

    /** A profile for the header of a file has no keyword in the older versions of CIM. */
    private static final String HEADER = "FH";
    /** A namespace that each supplied profile can use, for example to read its name and its title. */
    public static final String USUAL_NAMESPACE = "http://iec.ch/TC57/CIM100#";
    private static final List<String> DOCUMENT_NAMESPACES =
            List.of("http://iec.ch/TC57/2013/CIM-schema-cim16#", USUAL_NAMESPACE, "https://cim.ucaiug.io/ns#");
    private static final Node INDEPENDENT = WorkingData.property("isIndependent");
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]+");

    /** This needs the constants above. */
    public static final Schemas EMPTY = new Schemas(new TreeMap<>());

    /**
     * One schema.
     *
     * @param name       the short name of the profile, for example "EQ"
     * @param graph      the name of the graph that contains the schema
     * @param versions   the IRIs that identify this version of the schema
     * @param release    the number of the publication, or null
     * @param title      the title of the publication, or null
     * @param cim        the namespace of CIM
     * @param isIndependent if true, data of this profile has no scenario time, no period and no link to other data
     * @param isResult   if true, the profile contains the result of a power flow. The operator configures this.
     */
    public record Info(String name, String graph, List<String> versions, String release, String title, String cim, boolean isIndependent, boolean isResult) {

        /** A profile for the header of a file has no data. */
        public boolean isHeader() {
            return name.equals(HEADER);
        }
    }

    private final SortedMap<String, CimProfile> profiles;
    private final CimXmlParser parser = new CimXmlParser(ErrorHandlerFactory.errorHandlerStd);
    private final CimProfileRegistry registry = parser.getCimProfileRegistry();
    /** The datatypes of the properties in all schemas. */
    private final Map<Node, RDFDatatype> datatypes = new HashMap<>();
    private SparqlValidationApi vocabulary;

    private Schemas(SortedMap<String, CimProfile> profiles) {
        this.profiles = profiles;
        try {
            for (var profile : profiles.values()) {
                registry.register(profile);
                if (!profile.isHeaderProfile()) {
                    registry.getPropertiesAndDatatypes(profile.getOwlVersionIris()).forEach((property, info) -> {
                        if (info.primitiveType() != null) {
                            datatypes.putIfAbsent(property, info.primitiveType());
                        }
                    });
                }
            }
        } catch (IllegalArgumentException e) {
            throw new VersionException(Code.INVALID, "These schemas do not operate together: " + e.getMessage());
        }
        registerHeaderProfiles();
    }

    /** OpenCGMES needs a profile for the header. Not all publications of the profiles contain it. */
    private void registerHeaderProfiles() {
        String text;
        try (var in = Schemas.class.getResourceAsStream("/header-profile.ttl")) {
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        // A file can use a different version of the namespace than the schema, for example with the network codes.
        Stream.concat(DOCUMENT_NAMESPACES.stream(), profiles.values().stream().map(CimProfile::getCimNamespace)).distinct()
                .filter(namespace -> !registry.containsHeaderProfile(namespace)).forEach(namespace -> {
                    var profile = GraphMemFactory.createDefaultGraph();
                    RDFParser.fromString(text.replace("CIM_NAMESPACE", namespace), Lang.TURTLE).parse(profile);
                    registry.register(CimProfile.wrap(profile));
                });
    }

    // Read

    /**
     * Read one file.
     *
     * @return the schema, or empty if the RDF file is not a schema. The publications contain such files also.
     */
    public static Optional<CimProfile> read(InputStream in, String name) {
        try (var request = new RequestTexts(name)) {
            return read(in, name, request);
        }
    }

    /** @param request the limits for all files of the request */
    public static Optional<CimProfile> read(InputStream in, String name, RequestTexts request) {
        var graph = GraphMemFactory.createDefaultGraph();
        try {
            RdfTexts.read(in, request, name, StreamRDFLib.graph(graph), Lang.RDFXML, "urn:cimnemom:schema");
        } catch (RiotException e) {
            throw new VersionException(Code.INVALID, "This is not correct RDF/XML: " + name + ": " + e.getMessage());
        }
        if (!graph.contains(Node.ANY, RDF.type.asNode(), RDFS.Class.asNode())) {
            return Optional.empty();
        }
        return Optional.of(profile(graph, name));
    }

    private static CimProfile profile(Graph graph, String name) {
        try {
            if (graph.getPrefixMapping().getNsPrefixURI("cim") == null) {
                // The store does not keep the prefixes.
                var namespace = CimGraph.findCimNs(graph);
                if (namespace == null) {
                    throw new IllegalArgumentException("It does not use a namespace of CIM.");
                }
                graph.getPrefixMapping().setNsPrefix("cim", namespace);
            }
            var profile = CimProfile.wrap(graph);
            if (!profile.isHeaderProfile() && (profile.getOwlVersionIris() == null || profile.getOwlVersionIris().isEmpty())) {
                throw new IllegalArgumentException("It has no owl:versionIRI.");
            }
            return profile;
        } catch (IllegalArgumentException e) {
            throw new VersionException(Code.INVALID, "This is not the schema of a CIM profile: " + name + ": " + e.getMessage());
        }
    }

    /** Read all files with the ending ".rdf" of a directory. */
    public static Schemas read(Path directory) throws IOException {
        var found = new ArrayList<CimProfile>();
        try (Stream<Path> files = Files.walk(directory)) {
            for (var file : files.filter(file -> file.toString().endsWith(".rdf")).sorted().toList()) {
                try (var in = Files.newInputStream(file)) {
                    read(in, file.toString()).ifPresent(found::add);
                }
            }
        }
        return EMPTY.with(found);
    }

    /** The schemas in the graphs of a state. */
    public static Schemas of(State state) {
        var profiles = new TreeMap<String, CimProfile>();
        for (var name : graphs(state)) {
            var graph = GraphMemFactory.createDefaultGraph();
            state.graph(name).find().forEach(graph::add);
            profiles.put(name.getURI().substring(START.length()), profile(graph, name.getURI()));
        }
        return profiles.isEmpty() ? EMPTY : new Schemas(profiles);
    }

    /** The names of the graphs with schemas. */
    public static List<Node> graphs(State state) {
        return state.graphNames().stream().filter(name -> name.isURI() && name.getURI().startsWith(START))
                .sorted(Comparator.comparing(Node::getURI)).toList();
    }

    /** These schemas together with others. A new schema replaces the schema with the same short name. */
    public Schemas with(Collection<CimProfile> others) {
        var added = new TreeMap<String, CimProfile>();
        for (var profile : others) {
            if (added.putIfAbsent(shortName(profile), profile) != null) {
                throw new VersionException(Code.INVALID, "Two of the files contain a schema with the short name " + shortName(profile)
                        + ". A dataset can contain only one version of each schema.");
            }
        }
        var all = new TreeMap<>(profiles);
        all.putAll(added);
        return new Schemas(all);
    }

    public Collection<CimProfile> profiles() {
        return profiles.values();
    }

    /** The RDFS graph of a profile, or null. */
    public CimProfile profile(String name) {
        return profiles.get(name);
    }

    private static String shortName(CimProfile profile) {
        var name = profile.isHeaderProfile() ? HEADER : profile.getDcatKeyword().strip();
        if (!NAME.matcher(name).matches()) {
            throw new VersionException(Code.INVALID, "The keyword of a schema can contain only letters, digits, '.', '_' and '-': " + name);
        }
        return name;
    }

    // Use

    public boolean isEmpty() {
        return profiles.isEmpty();
    }

    /** The parser for models. It knows these schemas. */
    CimXmlParser parser() {
        return parser;
    }

    SortedMap<String, CimProfile> profilesByName() {
        return new TreeMap<>(profiles);
    }

    /** The rules for the vocabulary of queries. Only few requests need them, and the preparation needs some time. */
    public synchronized SparqlValidationApi vocabulary() {
        if (vocabulary == null) {
            vocabulary = new SparqlValidationApi(RdfsSchemaIndex.fromCimRegistry(registry), Map.of());
        }
        return vocabulary;
    }

    /** The datatype of a property, or null. */
    public RDFDatatype datatype(Node property) {
        return datatypes.get(property);
    }

    public List<Info> list() {
        return list(null);
    }

    /** @param solution the short name of the profile with the results, or null */
    public List<Info> list(String solution) {
        return profiles.entrySet().stream().map(entry -> {
            var profile = entry.getValue();
            var versions = profile.getOwlVersionIris();
            return new Info(entry.getKey(), START + entry.getKey(),
                    versions == null ? List.of() : versions.stream().map(Schemas::text).sorted().toList(),
                    profile.getOwlVersionInfo(), profile.getLabel(), profile.getCimNamespace(), isIndependent(entry.getKey()), entry.getKey().equals(solution));
        }).toList();
    }

    /** Test if data of a profile applies to all times and stays correct for each version of the other data. The schema tells this. */
    // [impl->dsn~independent-profiles~1]
    public boolean isIndependent(String name) {
        var profile = profiles.get(name);
        return profile != null && profile.stream(Node.ANY, INDEPENDENT, Node.ANY).anyMatch(t -> text(t.getObject()).equals("true"));
    }

    /** The changes that put these schemas into a state. */
    // [impl->dsn~schema-graphs~2]
    public Changes changes(State state) {
        var changes = new Changes();
        profiles.forEach((name, graph) -> changes.graphs().putAll(
                Changes.replace(state, NodeFactory.createURI(START + name), graph).graphs()));
        return changes;
    }

    /**
     * Find the short name of a model with one or more profiles. If the model has more than one, the first name in the
     * alphabet applies. For CGMES, this is EQ for a file with EQ, OP and SC.
     *
     * @param all if true, each profile must have a schema. Otherwise one is sufficient.
     */
    public String find(Collection<String> models, boolean all) {
        var names = new TreeSet<String>();
        var unknown = new ArrayList<String>();
        for (var iri : models) {
            find(iri).ifPresentOrElse(names::add, () -> unknown.add(iri));
        }
        if (names.isEmpty() || all && !unknown.isEmpty()) {
            throw missing(unknown.toString());
        }
        return names.getFirst();
    }

    /** The IRI of a profile and the IRI of its schema can be different. An equal IRI is better. */
    public Optional<String> find(String iri) {
        return list().stream().filter(info -> info.versions().contains(iri)).map(Info::name).findFirst()
                .or(() -> profiles.entrySet().stream().filter(entry -> entry.getValue().isMeantBy(iri)).map(Map.Entry::getKey).findFirst());
    }

    public boolean contains(String name) {
        return profiles.containsKey(name);
    }

    public VersionException missing(String what) {
        return new VersionException(Code.MODEL_CONFLICT, "The dataset has no schema for " + what + ". It has these schemas: "
                + list().stream().flatMap(info -> info.versions().stream()).collect(Collectors.joining(", ", "[", "]"))
                + ". Send the RDFS file of the profile to the path schemas first.");
    }

    private static String text(Node node) {
        return node.isLiteral() ? node.getLiteralLexicalForm() : node.toString();
    }
}
