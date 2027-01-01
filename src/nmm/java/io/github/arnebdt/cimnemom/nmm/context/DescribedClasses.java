package io.github.arnebdt.cimnemom.nmm.context;

import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.vocabulary.RDFS;

/** The classes that a profile only describes. A different profile creates their objects. */
final class DescribedClasses {

    static final String CIMS = "http://iec.ch/TC57/1999/rdf-schema-extensions-19990926#";
    private static final Node STEREOTYPE = NodeFactory.createURI(CIMS + "stereotype");
    private static final Node MULTIPLICITY = NodeFactory.createURI(CIMS + "multiplicity");
    /** The stereotype of a class whose objects a different profile creates. */
    private static final String DESCRIPTION = "Description";

    private DescribedClasses() {
    }

    static List<Node> of(Schemas schemas, String name) {
        var profile = schemas.profile(name);
        return profile == null ? List.of() : profile.find(Node.ANY, STEREOTYPE, Node.ANY).filterKeep(t -> t.getObject().isLiteral() && t.getObject().getLiteralLexicalForm().equals(DESCRIPTION))
                .mapWith(t -> t.getSubject()).toList().stream().distinct().sorted(Comparator.comparing(Node::toString)).toList();
    }

    /** Only the classes that have a mandatory property in the profile. An object of a different class can correctly have no values. */
    // [impl->dsn~missing-inputs~3]
    static List<Node> withValues(Schemas schemas, String name) {
        var profile = schemas.profile(name);
        if (profile == null) {
            return List.of();
        }
        var mandatory = new HashSet<Node>();
        profile.find(Node.ANY, MULTIPLICITY, Node.ANY).filterKeep(t -> t.getObject().toString().matches("(?s).*M:1(\\.\\..*)?\"?"))
                .forEach(t -> profile.find(t.getSubject(), RDFS.domain.asNode(), Node.ANY).forEach(domain -> mandatory.add(domain.getObject())));
        return of(schemas, name).stream().filter(type -> superclasses(profile, type).stream().anyMatch(mandatory::contains)).toList();
    }

    /** The class itself and all classes above it. */
    private static Set<Node> superclasses(Graph profile, Node type) {
        var found = new HashSet<Node>();
        var next = new ArrayDeque<>(List.of(type));
        while (!next.isEmpty()) {
            var item = next.pop();
            if (found.add(item)) {
                profile.find(item, RDFS.subClassOf.asNode(), Node.ANY).forEach(t -> next.add(t.getObject()));
            }
        }
        return found;
    }
}
