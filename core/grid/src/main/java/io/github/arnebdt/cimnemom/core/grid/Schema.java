package io.github.arnebdt.cimnemom.core.grid;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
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
import org.apache.jena.vocabulary.RDFS;

/** What the RDFS file of one profile tells about its classes and properties. The program contains no list of classes, properties or profiles. */
public final class Schema {

    /** What a page needs to show and change a value. */
    enum Kind {
        BOOLEAN, NUMBER, TEXT, TIME, CHOICE, OBJECT
    }

    /**
     * @param about    the description in the schema, or null
     * @param datatype null for a reference
     * @param unit     for example MW, or null
     * @param isSingle an object has a maximum of one value
     * @param choices  all possible values of an enumeration
     */
    record Property(Node id, Node domain, String about, Kind kind, RDFDatatype datatype, String unit, boolean isSingle, List<Node> choices) {
    }

    private static final String CIMS = "http://iec.ch/TC57/1999/rdf-schema-extensions-19990926#";
    private static final Node DATATYPE = NodeFactory.createURI(CIMS + "dataType");
    private static final Node STEREOTYPE = NodeFactory.createURI(CIMS + "stereotype");
    private static final Node FIXED = NodeFactory.createURI(CIMS + "isFixed");
    private static final Node MULTIPLICITY = NodeFactory.createURI(CIMS + "multiplicity");
    private static final Node USED = NodeFactory.createURI(CIMS + "AssociationUsed");
    private static final Node ENUMERATION = NodeFactory.createURI("http://iec.ch/TC57/NonStandard/UML#enumeration");
    private static final Node TYPE = RDF.type.asNode();

    /** The primitive types of CIM. All others are texts. */
    private static final Map<String, RDFDatatype> PRIMITIVES = Map.of("Boolean", XSDDatatype.XSDboolean, "Date", XSDDatatype.XSDdate, "DateTime", XSDDatatype.XSDdateTime, "Decimal",
            XSDDatatype.XSDdecimal, "Float", XSDDatatype.XSDfloat, "Integer", XSDDatatype.XSDinteger, "MonthDay", XSDDatatype.XSDgMonthDay, "URI", XSDDatatype.XSDanyURI);

    private final Graph graph;
    private final Map<Node, Property> properties = new HashMap<>();

    Schema(Graph graph) {
        this.graph = graph;
        graph.stream(Node.ANY, TYPE, RDF.Property.asNode()).map(Triple::getSubject).map(this::property).flatMap(Optional::stream).forEach(property -> properties.put(property.id(), property));
    }

    Optional<Property> find(Node property) {
        return Optional.ofNullable(properties.get(property));
    }

    public Graph graph() {
        return graph;
    }

    /** Test if this profile describes the class. */
    public boolean contains(Node type) {
        return graph.contains(type, TYPE, RDFS.Class.asNode());
    }

    /** Test if an object of this class can have the property in this profile. */
    public boolean permits(Node type, Node property) {
        return find(property).filter(found -> withParents(type).contains(found.domain())).isPresent();
    }

    /** CIMXML contains no datatypes. Add the one of the schema, and keep a text that is not possible for it. */
    public Triple withDatatype(Triple triple) {
        var value = triple.getObject();
        var property = properties.get(triple.getPredicate());
        if (property == null || property.datatype() == null || !value.isLiteral() || property.datatype().equals(value.getLiteralDatatype())) {
            return triple;
        }
        return Triple.create(triple.getSubject(), triple.getPredicate(), literal(value.getLiteralLexicalForm(), property.datatype()));
    }

    /** XML permits two forms of "true" and "false". The system contains only one. */
    static Node literal(String text, RDFDatatype datatype) {
        var usual = !datatype.equals(XSDDatatype.XSDboolean) ? text : text.equals("1") ? "true" : text.equals("0") ? "false" : text;
        return NodeFactory.createLiteralDT(usual, datatype);
    }

    /** The properties with this name. */
    Stream<Node> named(String name) {
        return properties.keySet().stream().filter(property -> localName(property).equals(name));
    }

    /** All properties that an object of this class can have, also the inherited ones, in the sequence of their names. */
    List<Property> of(Node type) {
        var classes = withParents(type);
        return properties.values().stream().filter(property -> classes.contains(property.domain())).sorted(Comparator.comparing(property -> property.id().getURI())).toList();
    }

    /** The class and all classes above it. */
    Set<Node> withParents(Node type) {
        var found = new LinkedHashSet<Node>();
        var open = new ArrayList<>(List.of(type));
        while (!open.isEmpty()) {
            var next = open.removeLast();
            if (found.add(next)) {
                graph.stream(next, RDFS.subClassOf.asNode(), Node.ANY).map(Triple::getObject).forEach(open::add);
            }
        }
        return found;
    }

    private Optional<Property> property(Node id) {
        var domain = value(id, RDFS.domain.asNode());
        if (domain.isEmpty() || graph.contains(id, USED, NodeFactory.createLiteralString("No"))) {
            return Optional.empty();
        }
        var about = value(id, RDFS.comment.asNode()).map(Node::getLiteralLexicalForm).orElse(null);
        // The values are "0..1", "1..1", "1", "0..n" and others.
        boolean isSingle = value(id, MULTIPLICITY).filter(number -> number.toString().endsWith("1")).isPresent();
        var type = value(id, DATATYPE);
        if (type.isEmpty()) {
            var range = value(id, RDFS.range.asNode());
            boolean isChoice = range.isPresent() && graph.contains(range.get(), STEREOTYPE, ENUMERATION);
            var choices = isChoice ? graph.stream(Node.ANY, TYPE, range.get()).map(Triple::getSubject).sorted(Comparator.comparing(Node::getURI)).toList() : List.<Node>of();
            return Optional.of(new Property(id, domain.get(), about, isChoice ? Kind.CHOICE : Kind.OBJECT, null, null, isSingle, choices));
        }
        // A type such as ActivePower has a value with a primitive type, a unit and a multiplier.
        var primitive = value(member(type.get(), "value"), DATATYPE).orElse(type.get());
        var datatype = PRIMITIVES.getOrDefault(localName(primitive), XSDDatatype.XSDstring);
        var unit = Stream.of("multiplier", "unit").flatMap(part -> value(member(type.get(), part), FIXED).stream()).map(Node::getLiteralLexicalForm)
                .filter(text -> !text.equals("none")).reduce("", String::concat);
        return Optional.of(new Property(id, domain.get(), about, kind(datatype), datatype, unit.isEmpty() ? null : unit, isSingle, List.of()));
    }

    private static Kind kind(RDFDatatype datatype) {
        if (datatype.equals(XSDDatatype.XSDboolean)) {
            return Kind.BOOLEAN;
        }
        if (datatype.equals(XSDDatatype.XSDdateTime)) {
            return Kind.TIME;
        }
        return Set.<RDFDatatype>of(XSDDatatype.XSDfloat, XSDDatatype.XSDdecimal, XSDDatatype.XSDinteger).contains(datatype) ? Kind.NUMBER : Kind.TEXT;
    }

    private static Node member(Node type, String name) {
        return NodeFactory.createURI(type.getURI() + "." + name);
    }

    private Optional<Node> value(Node subject, Node predicate) {
        return graph.stream(subject, predicate, Node.ANY).map(Triple::getObject).findFirst();
    }

    /** The name without its namespace, for example Switch.open. */
    static String localName(Node node) {
        var iri = node.getURI();
        return iri.substring(Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/')) + 1);
    }
}
