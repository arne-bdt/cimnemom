package io.github.arnebdt.cimnemom.nmm.move;

import io.github.arnebdt.cimnemom.nmm.model.Schemas;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;

/** Finds the owners of an object with the descriptions of the profiles and one setting. The program contains no list of classes. */
// [impl->dsn~move-content~2]
final class Ownership {

    private static final String CIMS = "http://iec.ch/TC57/1999/rdf-schema-extensions-19990926#";
    private static final Node MULTIPLICITY = NodeFactory.createURI(CIMS + "multiplicity");
    private static final Node INVERSE = NodeFactory.createURI(CIMS + "inverseRoleName");
    private static final Node STEREOTYPE = NodeFactory.createURI(CIMS + "stereotype");
    private static final Node AGGREGATE = NodeFactory.createURI("http://iec.ch/TC57/NonStandard/UML#ofAggregate");
    private static final Node CONCRETE = NodeFactory.createURI("http://iec.ch/TC57/NonStandard/UML#concrete");
    private static final String DESCRIPTION = "Description";
    private static final String OPPOSITE = "^";

    /** The line of the rule that found the owners. */
    enum Rule {
        SETTING, AGGREGATE, NECESSARY, OPTIONAL
    }

    record Owners(Rule rule, Set<Node> objects) {

        /** Test if an object belongs to one of the other objects. */
        boolean isIn(Set<Node> others) {
            return objects.stream().anyMatch(others::contains);
        }
    }

    /** How well a profile describes a class. The profile with the first value creates the objects. */
    enum Role {
        CREATES, UNKNOWN, DESCRIBES
    }

    private final Set<Node> links = new HashSet<>();
    private final Set<Node> necessary = new HashSet<>();
    private final Set<Node> many = new HashSet<>();
    private final Set<Node> aggregates = new HashSet<>();
    private final Set<Node> owners = new HashSet<>();
    private final Set<Node> opposite = new HashSet<>();
    /** The classes of each profile, and if the profile creates their objects */
    private final Map<String, Map<Node, Boolean>> classes = new HashMap<>();
    private final Map<String, Set<Node>> properties = new HashMap<>();
    /** The class that each link can have as its target */
    private final Map<Node, Set<Node>> ranges = new HashMap<>();
    private final Map<Node, Set<Node>> subclasses = new HashMap<>();
    private final Set<Node> containers = new HashSet<>();
    private final Set<Node> names = new HashSet<>();

    /**
     * @param setting     the names of the properties whose target is the owner
     * @param connections the properties from a part of the equipment to its node. In CGMES 2.4.15, such a link is necessary. But a terminal is a part of its equipment, and not of the node.
     */
    Ownership(Schemas schemas, List<String> setting, Set<Node> connections) {
        schemas.list().forEach(info -> {
            var graph = schemas.profile(info.name());
            classes.put(info.name(), classes(graph));
            properties.put(info.name(), graph.find(Node.ANY, RDFS.domain.asNode(), Node.ANY).mapWith(Triple::getSubject).toSet());
            readProperties(graph);
        });
        properties.values().stream().flatMap(Set::stream).forEach(property -> {
            var name = property.toString().substring(property.toString().lastIndexOf('#') + 1);
            if (setting.contains(name)) {
                owners.add(property);
            } else if (setting.contains(OPPOSITE + name)) {
                opposite.add(property);
            }
            if (Inputs.isName(property)) {
                names.add(property);
            }
        });
        necessary.removeAll(connections);
        owners.forEach(property -> containers.addAll(targets(property)));
    }

    private void readProperties(Graph graph) {
        graph.find(Node.ANY, RDFS.range.asNode(), Node.ANY).forEach(t -> ranges.computeIfAbsent(t.getSubject(), property -> new HashSet<>()).add(t.getObject()));
        graph.find(Node.ANY, RDFS.subClassOf.asNode(), Node.ANY).forEach(t -> subclasses.computeIfAbsent(t.getObject(), type -> new HashSet<>()).add(t.getSubject()));
        graph.find(Node.ANY, MULTIPLICITY, Node.ANY).forEach(t -> {
            var property = t.getSubject();
            var text = t.getObject().toString();
            if (graph.contains(property, INVERSE, Node.ANY)) {
                // Two profiles can give different multiplicities. The link is necessary only if all of them agree.
                boolean isNecessary = text.endsWith("M:1") || text.endsWith("M:1..1");
                if (links.add(property) && isNecessary) {
                    necessary.add(property);
                } else if (!isNecessary) {
                    necessary.remove(property);
                }
            }
            if (!text.endsWith("1")) {
                many.add(property);
            }
        });
        graph.find(Node.ANY, STEREOTYPE, AGGREGATE).forEach(t -> graph.find(t.getSubject(), INVERSE, Node.ANY).forEach(inverse -> aggregates.add(inverse.getObject())));
    }

    private static Map<Node, Boolean> classes(Graph graph) {
        var result = new HashMap<Node, Boolean>();
        graph.find(Node.ANY, RDF.type.asNode(), RDFS.Class.asNode()).forEach(t -> result.put(t.getSubject(), graph.contains(t.getSubject(), STEREOTYPE, CONCRETE)));
        // A profile that only describes a class also does not create the objects of its parents. For example, SSH contains Equipment.
        var described = new ArrayDeque<>(result.keySet().stream().filter(type -> graph.find(type, STEREOTYPE, Node.ANY)
                .filterKeep(t -> t.getObject().isLiteral() && t.getObject().getLiteralLexicalForm().equals(DESCRIPTION)).hasNext()).toList());
        var done = new HashSet<Node>();
        while (!described.isEmpty()) {
            var type = described.pop();
            if (done.add(type)) {
                result.put(type, false);
                graph.find(type, RDFS.subClassOf.asNode(), Node.ANY).forEach(t -> described.add(t.getObject()));
            }
        }
        return result;
    }

    /** @param profiles the short names of the profiles of some data */
    Role role(Collection<String> profiles, Node type) {
        return profiles.stream().map(profile -> classes.getOrDefault(profile, Map.of()).get(type)).map(creates -> creates == null ? Role.UNKNOWN : creates ? Role.CREATES : Role.DESCRIBES)
                .min(Role::compareTo).orElse(Role.UNKNOWN);
    }

    boolean contains(Collection<String> profiles, Node property) {
        return profiles.stream().anyMatch(profile -> properties.getOrDefault(profile, Set.of()).contains(property));
    }

    /** Test if the target of a property is an object and not a value. */
    boolean isLink(Node property) {
        return links.contains(property);
    }

    /** Test if a profile describes the property as a value, for example of an enumeration. */
    boolean isValue(Node property) {
        return !links.contains(property) && properties.values().stream().anyMatch(all -> all.contains(property));
    }

    boolean isNecessary(Node property) {
        return necessary.contains(property);
    }

    boolean hasManyValues(Node property) {
        return many.contains(property);
    }

    /** Test if a profile describes the property, and if it can have only one value. */
    boolean hasOneValue(Node property) {
        return !many.contains(property) && properties.values().stream().anyMatch(all -> all.contains(property));
    }

    /** The most general class that the target of a link can have, or null if no profile describes the link. */
    Node range(Node property) {
        return ranges.getOrDefault(property, Set.of()).stream().min(Comparator.comparing(Node::toString)).orElse(null);
    }

    /** All classes that the target of a link can have. The result is empty if no profile describes the link. */
    Set<Node> targets(Node property) {
        var result = new HashSet<Node>();
        var next = new ArrayDeque<>(ranges.getOrDefault(property, Set.of()));
        while (!next.isEmpty()) {
            var type = next.pop();
            if (result.add(type)) {
                next.addAll(subclasses.getOrDefault(type, Set.of()));
            }
        }
        return result;
    }

    /** Test if the setting for the owners gives objects of a class as owners, for example a voltage level. Such an object is not a part of other equipment. */
    boolean isContainer(Node type) {
        return containers.contains(type);
    }

    /** The properties with the names of objects. */
    Set<Node> names() {
        return names;
    }

    /** The properties of an owner whose targets belong to it. */
    Set<Node> opposite() {
        return opposite;
    }

    /**
     * Find the owners of an object. The first line of the rule that gives a result applies.
     *
     * @param statements what the creating profile tells about the object
     * @param users      the objects that have a property from {@link #opposite} with this object
     * @param isKnown    tells if an object is in the data of the source
     */
    Owners owners(Collection<Triple> statements, Set<Node> users, Predicate<Node> isKnown) {
        var targets = statements.stream().filter(t -> !t.getObject().equals(t.getSubject()) && isKnown.test(t.getObject())).toList();
        var configured = Stream.concat(users.stream(), targets.stream().filter(t -> owners.contains(t.getPredicate())).map(Triple::getObject)).collect(Collectors.toSet());
        if (!configured.isEmpty()) {
            return new Owners(Rule.SETTING, configured);
        }
        for (var rule : List.of(Rule.AGGREGATE, Rule.NECESSARY, Rule.OPTIONAL)) {
            var found = targets.stream().filter(t -> rule == Rule.AGGREGATE ? aggregates.contains(t.getPredicate())
                    : rule == Rule.NECESSARY ? necessary.contains(t.getPredicate()) : !opposite.contains(t.getPredicate()) && !many.contains(t.getPredicate()))
                    .map(Triple::getObject).collect(Collectors.toSet());
            if (!found.isEmpty()) {
                return new Owners(rule, found);
            }
        }
        return new Owners(Rule.OPTIONAL, Set.of());
    }
}
