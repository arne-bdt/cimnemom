package io.github.arnebdt.cimnemom.nmm;

import de.soptim.opencgmes.cimxml.CimHeaderVocabulary;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.apache.jena.datatypes.RDFDatatype;
import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;

/** The two forms of a header. They tell the same facts with different words. */
// [impl->dsn~header-forms~1]
enum HeaderForm {

    /** The header md:FullModel of IEC 61970-552. */
    FULL_MODEL(CimHeaderVocabulary.TYPE_FULL_MODEL, CimHeaderVocabulary.TYPE_DIFFERENCE_MODEL,
            md("Model.created"), XSDDatatype.XSDdateTime, md("Model.version"), CimHeaderVocabulary.PREDICATE_SUPERSEDES,
            md("Model.modelingAuthoritySet"), md("Model.scenarioTime"), null, CimHeaderVocabulary.PREDICATE_DEPENDENT_ON, Set.of(),
            List.of(md("Model.modelingAuthoritySet"), CimHeaderVocabulary.PREDICATE_PROFILE, md("Model.scenarioTime"),
                    CimHeaderVocabulary.PREDICATE_DEPENDENT_ON)),

    /** The header dcat:Dataset of the ENTSO-E specification for metadata. */
    DATASET(CimHeaderVocabulary.TYPE_DATASET, CimHeaderVocabulary.TYPE_DIFFERENCE_SET,
            NodeFactory.createURI("http://www.w3.org/ns/prov#generatedAtTime"), XSDDatatype.XSDdateTimeStamp, dcat("version"),
            CimHeaderVocabulary.PREDICATE_PREVIOUS_VERSION, dcat("isVersionOf"), dcat("startDate"), dcat("endDate"), dcterms("requires"), Set.of(dcat("nextVersion")),
            List.of(dcat("isVersionOf"), CimHeaderVocabulary.PREDICATE_CONFORMS_TO, dcat("keyword"), dcat("startDate"),
                    dcat("endDate"),
                    dcterms("publisher"), dcterms("spatial"), dcterms("requires")));

    /** The identifier of a dataset as text, in addition to its IRI. */
    static final Node IDENTIFIER = dcterms("identifier");
    static final Node KEYWORD = dcat("keyword");

    /** The datatypes of a dcat:Dataset. The file does not contain them, and the official SHACL rules need them. */
    private static final Map<Node, RDFDatatype> DATATYPES = Map.of(
            dcat("startDate"), XSDDatatype.XSDdateTimeStamp,
            dcat("endDate"), XSDDatatype.XSDdateTimeStamp,
            DATASET.created, XSDDatatype.XSDdateTimeStamp,
            dcterms("issued"), XSDDatatype.XSDdateTime,
            dcat("temporalResolution"), XSDDatatype.XSDduration);

    final Node type;
    final Node differenceType;
    final Node created;
    private final RDFDatatype createdDatatype;
    final Node version;
    /** The property that refers to the previous version. */
    final Node previous;
    /** The property that stays the same for all versions of one model. */
    final Node identity;
    /** The scenario time, or the start of the period. */
    final Node start;
    /** The end of the period, or null if the form has only one time. */
    final Node end;
    /** The property that refers to the models that this model needs. */
    final Node dependency;
    /** Properties that a new version must not copy. */
    private final Set<Node> notCopied;
    /** Properties that a difference model takes from the previous version if it does not contain them. */
    final List<Node> inherited;

    HeaderForm(Node type, Node differenceType, Node created, RDFDatatype createdDatatype, Node version, Node previous, Node identity,
               Node start, Node end, Node dependency, Set<Node> notCopied, List<Node> inherited) {
        this.type = type;
        this.differenceType = differenceType;
        this.created = created;
        this.createdDatatype = createdDatatype;
        this.version = version;
        this.previous = previous;
        this.identity = identity;
        this.start = start;
        this.end = end;
        this.dependency = dependency;
        this.notCopied = notCopied;
        this.inherited = inherited;
    }

    private static Node md(String name) {
        return NodeFactory.createURI(CimHeaderVocabulary.NS_MD + name);
    }

    private static Node dcat(String name) {
        return NodeFactory.createURI(CimHeaderVocabulary.NS_DCAT + name);
    }

    private static Node dcterms(String name) {
        return NodeFactory.createURI(CimHeaderVocabulary.NS_DCTERMS + name);
    }

    /** Find the form of a header graph. */
    static Optional<HeaderForm> of(Graph header) {
        return Stream.of(values()).filter(form -> form.model(header).isPresent()).findFirst();
    }

    /** Find the form of the description of a model. */
    static Optional<HeaderForm> of(Graph header, Node model) {
        return Stream.of(values()).filter(form -> header.contains(model, RDF.type.asNode(), form.type)).findFirst();
    }

    /** Find the IRI of the full model. */
    Optional<Node> model(Graph header) {
        var models = header.find(Node.ANY, RDF.type.asNode(), type).filterKeep(t -> t.getSubject().isURI());
        try {
            return models.hasNext() ? Optional.of(models.next().getSubject()) : Optional.empty();
        } finally {
            models.close();
        }
    }

    /** Test if the property belongs to one exchanged model. The working data does not contain it. */
    boolean isOnlyForExchange(Node property) {
        return property.equals(previous) || property.equals(created) || property.equals(version) || property.equals(dependency)
                || property.equals(IDENTIFIER) || notCopied.contains(property);
    }

    Node createdAt(String time) {
        return NodeFactory.createLiteralDT(time, createdDatatype);
    }

    /** Add the datatype to a value in a dcat:Dataset. An incorrect value stays as text. */
    static Triple withDatatype(Triple triple) {
        return withDatatype(triple, DATATYPES.get(triple.getPredicate()));
    }

    static Triple withDatatype(Triple triple, RDFDatatype datatype) {
        var value = triple.getObject();
        return datatype != null && value.isLiteral() && XSDDatatype.XSDstring.equals(value.getLiteralDatatype())
                && datatype.isValid(value.getLiteralLexicalForm())
                ? Triple.create(triple.getSubject(), triple.getPredicate(), NodeFactory.createLiteralDT(value.getLiteralLexicalForm(), datatype))
                : triple;
    }
}
