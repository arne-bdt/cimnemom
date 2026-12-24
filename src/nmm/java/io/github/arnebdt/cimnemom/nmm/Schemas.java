package io.github.arnebdt.cimnemom.nmm;

import de.soptim.opencgmes.cimxml.graph.CimProfile;
import de.soptim.opencgmes.cimxml.parser.CimXmlParser;
import de.soptim.opencgmes.cimxml.rdfs.CimProfileRegistry;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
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
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;

/**
 * The schemas of one version of a dataset. Each schema is the RDFS file of one CIM profile.
 *
 * <p>The program contains no schema. The operator or a client supplies them, and the dataset keeps them in the graphs
 * "cgmes:schema:NAME". Thus each version of the dataset contains the schemas that describe its models.
 */
// [impl->dsn~schemas~1]
final class Schemas {

    static final String START = "cgmes:schema:";

    /** A profile for the header of a file has no keyword in the older versions of CIM. */
    private static final String HEADER = "FH";
    private static final Pattern CIM_NAMESPACE =
            Pattern.compile("(http://iec\\.ch/TC57/(?:CIM\\d+#|\\d{4}/CIM-schema-cim\\d+#)|https://cim\\.ucaiug\\.io/ns#).*");
    private static final List<String> DOCUMENT_NAMESPACES =
            List.of("http://iec.ch/TC57/2013/CIM-schema-cim16#", "http://iec.ch/TC57/CIM100#", "https://cim.ucaiug.io/ns#");
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]+");

    /** This needs the constants above. */
    static final Schemas EMPTY = new Schemas(new TreeMap<>());

    /**
     * One schema.
     *
     * @param name       the short name of the profile, for example "EQ"
     * @param graph      the name of the graph that contains the schema
     * @param versions   the IRIs that identify this version of the schema
     * @param release    the number of the publication, or null
     * @param title      the title of the publication, or null
     * @param cim        the namespace of CIM
     */
    record Info(String name, String graph, List<String> versions, String release, String title, String cim) {
    }

    private final SortedMap<String, CimProfile> profiles;
    private final CimXmlParser parser = new CimXmlParser(ErrorHandlerFactory.errorHandlerStd);
    private final CimProfileRegistry registry = parser.getCimProfileRegistry();
    /** The datatypes of the properties in all schemas. */
    private final Map<Node, RDFDatatype> datatypes = new HashMap<>();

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
    static Optional<CimProfile> read(InputStream in, String name) {
        var graph = GraphMemFactory.createDefaultGraph();
        try {
            RDFParser.source(in).lang(Lang.RDFXML).base("urn:cimnemom:schema").errorHandler(ErrorHandlerFactory.errorHandlerStd).parse(graph);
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
                graph.getPrefixMapping().setNsPrefix("cim", cimNamespace(graph));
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

    private static String cimNamespace(Graph graph) {
        return graph.stream().flatMap(t -> Stream.of(t.getSubject(), t.getPredicate(), t.getObject())).filter(Node::isURI)
                .map(node -> CIM_NAMESPACE.matcher(node.getURI())).filter(java.util.regex.Matcher::matches)
                .collect(Collectors.groupingBy(matcher -> matcher.group(1), Collectors.counting()))
                .entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey)
                .orElseThrow(() -> new IllegalArgumentException("It does not use a namespace of CIM."));
    }

    /** Read all files with the ending ".rdf" of a directory. */
    static Schemas read(Path directory) throws IOException {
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
    static Schemas of(State state) {
        var profiles = new TreeMap<String, CimProfile>();
        for (var name : graphs(state)) {
            var graph = GraphMemFactory.createDefaultGraph();
            state.graph(name).find().forEach(graph::add);
            profiles.put(name.getURI().substring(START.length()), profile(graph, name.getURI()));
        }
        return profiles.isEmpty() ? EMPTY : new Schemas(profiles);
    }

    /** The names of the graphs with schemas. */
    static List<Node> graphs(State state) {
        return state.graphNames().stream().filter(name -> name.isURI() && name.getURI().startsWith(START))
                .sorted(Comparator.comparing(Node::getURI)).toList();
    }

    /** These schemas together with others. A new schema replaces the schema with the same short name. */
    Schemas with(Collection<CimProfile> others) {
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

    Collection<CimProfile> profiles() {
        return profiles.values();
    }

    private static String shortName(CimProfile profile) {
        var keyword = profile.isHeaderProfile() ? HEADER : profile.getDcatKeyword();
        var name = keyword != null ? keyword.strip() : words(text(profile.getOwlVersionIris().iterator().next())).getFirst();
        if (!NAME.matcher(name).matches()) {
            throw new VersionException(Code.INVALID, "The keyword of a schema can contain only letters, digits, '.', '_' and '-': " + name);
        }
        return name;
    }

    // Use

    boolean isEmpty() {
        return profiles.isEmpty();
    }

    /** The parser for models. It knows these schemas. */
    CimXmlParser parser() {
        return parser;
    }

    /** The datatype of a property, or null. */
    RDFDatatype datatype(Node property) {
        return datatypes.get(property);
    }

    List<Info> list() {
        return profiles.entrySet().stream().map(entry -> {
            var profile = entry.getValue();
            var versions = profile.getOwlVersionIris();
            return new Info(entry.getKey(), START + entry.getKey(),
                    versions == null ? List.of() : versions.stream().map(Schemas::text).sorted().toList(),
                    profile.getOwlVersionInfo(), profile.getLabel(), profile.getCimNamespace());
        }).toList();
    }

    /** The changes that put these schemas into a state. */
    // [impl->dsn~schema-graphs~2]
    Changes changes(State state) {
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
    String find(Collection<String> models, boolean all) {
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

    Optional<String> find(String iri) {
        var exact = names(iri::equals);
        // A profile and its schema can have different addresses, for example ap.cim4.eu/Contingency/2.3 and ap-voc.cim4.eu/Contingency/2.3.
        return exact.isPresent() ? exact : words(iri).size() < 2 ? Optional.empty() : names(other -> words(other).equals(words(iri)));
    }

    private Optional<String> names(java.util.function.Predicate<String> test) {
        return list().stream().filter(info -> info.versions().stream().anyMatch(test)).map(Info::name).findFirst();
    }

    boolean contains(String name) {
        return profiles.containsKey(name);
    }

    VersionException missing(String what) {
        return new VersionException(Code.MODEL_CONFLICT, "The dataset has no schema for " + what + ". It has these schemas: "
                + list().stream().flatMap(info -> info.versions().stream()).collect(Collectors.joining(", ", "[", "]"))
                + ". Send the RDFS file of the profile to the path schemas first.");
    }

    /** The name and the version at the end of an IRI, for example Contingency and 2.3. */
    private static List<String> words(String iri) {
        var words = Stream.of(iri.split("[/#]")).filter(word -> !word.isEmpty()).map(word -> word.replaceFirst("-EU$", "")).toList();
        return words.subList(Math.max(0, words.size() - 2), words.size());
    }

    private static String text(Node node) {
        return node.isLiteral() ? node.getLiteralLexicalForm() : node.toString();
    }
}
