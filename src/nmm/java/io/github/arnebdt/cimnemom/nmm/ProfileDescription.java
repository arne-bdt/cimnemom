package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.RDFFormat;
import org.apache.jena.riot.RDFWriter;
import org.apache.jena.vocabulary.OWL2;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;

/**
 * The description of one profile in the Profiles Vocabulary of W3C (DX-PROF): its schema, its shapes, and the profiles that it needs.
 *
 * <p>ENTSO-E writes prof:isProfileOf if a profile needs a different profile. This class uses the same meaning.
 *
 * @param name      the short name, for example "SSH"
 * @param iri       the identifier without a version
 * @param version   the identifier of the version, the same as in the schema, or null
 * @param needs     the identifiers of the profiles that this profile needs
 * @param resources the schema and the sets of shapes
 * @param graph     all statements
 */
// [impl->dsn~profile-descriptions~1]
record ProfileDescription(String name, String iri, String version, List<String> needs, List<Resource> resources, Graph graph) {

    static final String START = "cgmes:profile:";
    static final String PROF = "http://www.w3.org/ns/dx/prof/";
    static final String DCTERMS = "http://purl.org/dc/terms/";
    private static final String ROLE = PROF + "role/";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]+");
    private static final Node PROFILE = node(PROF + "Profile");
    private static final Node DESCRIPTOR = node(PROF + "ResourceDescriptor");
    private static final Node NEEDS = node(PROF + "isProfileOf");
    private static final Node RESOURCE = node(PROF + "hasResource");
    private static final Node HAS_ROLE = node(PROF + "hasRole");
    private static final Node ARTIFACT = node(PROF + "hasArtifact");
    private static final Node TOKEN = node(PROF + "hasToken");
    private static final Node KEYWORD = node("http://www.w3.org/ns/dcat#keyword");

    /** The purpose of a file. Shapes with the role "constraints" need only the data of their own profile. */
    enum Role {
        VOCABULARY, CONSTRAINTS, VALIDATION, OTHER;

        static Role of(String iri) {
            var name = iri == null ? "" : iri.replaceFirst(".*[/#]", "");
            for (var role : values()) {
                if (role.name().equalsIgnoreCase(name)) {
                    return role;
                }
            }
            return OTHER;
        }

        String iri() {
            return ROLE + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /**
     * One file of the profile.
     *
     * @param iri  the same identifier as owl:versionIRI in the file
     * @param file the name of the file, or null
     */
    record Resource(String iri, Role role, String file) {
    }

    private static Node node(String iri) {
        return NodeFactory.createURI(iri);
    }

    /** Find all profiles in a file. The result is empty if the file describes none. */
    static List<ProfileDescription> read(Graph graph) {
        var result = new ArrayList<ProfileDescription>();
        for (var subject : graph.find(Node.ANY, RDF.type.asNode(), PROFILE).mapWith(t -> t.getSubject()).toList().stream()
                .sorted((a, b) -> a.toString().compareTo(b.toString())).toList()) {
            var token = WorkingData.value(graph, subject, TOKEN);
            var name = token != null ? token : WorkingData.value(graph, subject, KEYWORD);
            if (name == null || !NAME.matcher(name).matches()) {
                throw new VersionException(Code.INVALID, "The description of the profile " + subject + " has no correct prof:hasToken.");
            }
            var own = WorkingData.describe(graph, subject);
            var resources = new ArrayList<Resource>();
            for (var iri : graph.find(subject, RESOURCE, Node.ANY).mapWith(t -> t.getObject()).toList()) {
                WorkingData.describe(graph, iri).find().forEach(own::add);
                var file = WorkingData.value(graph, iri, ARTIFACT);
                // ENTSO-E writes a relative name, and the file gives it a base in the namespace of W3C. Only the name of the file is useful.
                resources.add(new Resource(iri.toString(), Role.of(WorkingData.value(graph, iri, HAS_ROLE)), file == null ? null : file.replaceFirst(".*[/#]", "")));
            }
            resources.sort((a, b) -> a.iri().compareTo(b.iri()));
            result.add(new ProfileDescription(name, subject.toString(), WorkingData.value(graph, subject, OWL2.versionIRI.asNode()),
                    WorkingData.values(graph, subject, NEEDS), List.copyOf(resources), own));
        }
        return result;
    }

    /**
     * Make a new description.
     *
     * @param schema the schema, whose header supplies the title and the other information
     */
    static ProfileDescription create(String name, Graph schema, String version, List<String> needs, List<Resource> resources) {
        var graph = GraphMemFactory.createDefaultGraph();
        var ontology = schema.find(Node.ANY, RDF.type.asNode(), OWL2.Ontology.asNode()).mapWith(t -> t.getSubject()).nextOptional();
        var subject = ontology.filter(Node::isURI).orElseGet(() -> node(version != null ? version + "#Ontology" : START + name));
        ontology.ifPresent(header -> schema.find(header, Node.ANY, Node.ANY).filterKeep(t -> t.getPredicate().getURI().startsWith(DCTERMS)
                || t.getPredicate().equals(KEYWORD) || t.getPredicate().equals(OWL2.versionIRI.asNode()) || t.getPredicate().equals(OWL2.versionInfo.asNode()))
                .filterDrop(t -> t.getObject().isBlank()).forEach(t -> graph.add(subject, t.getPredicate(), t.getObject())));
        graph.add(subject, RDF.type.asNode(), PROFILE);
        graph.add(subject, TOKEN, NodeFactory.createLiteralString(name));
        graph.add(subject, node(DCTERMS + "provenance"), NodeFactory.createLiteralString("cimnemom made this description from the schemas and the shapes."));
        needs.forEach(iri -> graph.add(subject, NEEDS, node(iri)));
        for (var resource : resources) {
            var iri = node(resource.iri());
            graph.add(subject, RESOURCE, iri);
            graph.add(iri, RDF.type.asNode(), DESCRIPTOR);
            graph.add(iri, HAS_ROLE, node(resource.role().iri()));
            if (resource.role() != Role.VOCABULARY) {
                graph.add(iri, node(DCTERMS + "conformsTo"), node("http://www.w3.org/ns/shacl"));
            }
            if (resource.file() != null) {
                graph.add(iri, RDFS.label.asNode(), NodeFactory.createLiteralString(resource.file()));
            }
        }
        return new ProfileDescription(name, subject.toString(), version, List.copyOf(needs), List.copyOf(resources), graph);
    }

    /** Write RDF/XML, the same as ENTSO-E. */
    byte[] write() {
        var result = GraphMemFactory.createDefaultGraph();
        graph.find().forEach(result::add);
        var prefixes = result.getPrefixMapping();
        prefixes.setNsPrefix("prof", PROF).setNsPrefix("dcterms", DCTERMS).setNsPrefix("owl", OWL2.getURI()).setNsPrefix("rdfs", RDFS.getURI())
                .setNsPrefix("dcat", "http://www.w3.org/ns/dcat#");
        var out = new ByteArrayOutputStream();
        RDFWriter.source(result).format(RDFFormat.RDFXML_PLAIN).output(out);
        return out.toByteArray();
    }
}
