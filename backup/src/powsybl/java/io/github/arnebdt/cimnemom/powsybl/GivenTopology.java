package io.github.arnebdt.cimnemom.powsybl;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.util.NodeCmp;
import org.apache.jena.vocabulary.RDF;

/**
 * The topology of the authorities without connectivity nodes, in a grid that also contains other authorities. Their topological nodes
 * are an input. PowSyBl gives own nodes to them in its results, and this class puts back the nodes of the input.
 *
 * @param nodes      the topological node of each terminal
 * @param open       the terminals without a connectivity node
 * @param isComplete true if this topology contains all terminals. Then there is no calculated topology.
 */
// [impl->dsn~powsybl-mixed-grids~1]
record GivenTopology(Map<Node, Node> nodes, List<String> open, boolean isComplete) {

    private static final String NODE = "TopologicalNode";

    /** One incorrect terminal in EQ has the same effect as a complete grid without connectivity nodes. Thus an error must name it. */
    String openTerminals() {
        return "Terminals without a connectivity node: " + open.size() + ", for example " + open.getFirst() + ".";
    }

    /**
     * How the statements of PowSyBl change.
     *
     * @param names   the nodes of the input for each node of PowSyBl
     * @param without the objects that are not in the calculated topology
     * @param unused  the nodes of PowSyBl without a terminal in the grid
     */
    record Translation(Map<Node, Set<Node>> names, Set<Node> without, Set<Node> unused) {

        /** The calculated topology, only with the terminals that have no node in the input. */
        List<Triple> topology(List<Triple> calculated) {
            return calculated.stream().filter(triple -> !without.contains(triple.getSubject()))
                    .map(triple -> names.containsKey(triple.getObject()) ? Triple.create(triple.getSubject(), triple.getPredicate(), names.get(triple.getObject()).iterator().next()) : triple)
                    .toList();
        }

        List<Triple> states(List<Triple> calculated) {
            var objects = new LinkedHashMap<Node, List<Triple>>();
            calculated.forEach(triple -> objects.computeIfAbsent(triple.getSubject(), subject -> new ArrayList<>()).add(triple));
            var result = new ArrayList<Triple>();
            objects.forEach((subject, triples) -> {
                var voltage = triples.stream().filter(triple -> triple.getPredicate().getURI().endsWith("SvVoltage." + NODE)).map(Triple::getObject).findFirst().orElse(null);
                if (voltage == null) {
                    // An island has many nodes.
                    triples.stream().filter(triple -> !unused.contains(triple.getObject())).forEach(triple -> {
                        var others = names.getOrDefault(triple.getObject(), Set.of(triple.getObject())).stream();
                        (triple.getPredicate().getURI().endsWith("." + NODE + "s") ? others : others.limit(1))
                                .forEach(other -> result.add(Triple.create(subject, triple.getPredicate(), other)));
                    });
                } else if (!unused.contains(voltage)) {
                    // More than one node of the input can be the same node for PowSyBl. Each of them gets the voltage.
                    boolean isFirst = true;
                    for (var other : names.getOrDefault(voltage, Set.of(voltage))) {
                        var copy = isFirst ? subject : NodeFactory.createURI("urn:uuid:" + UUID.nameUUIDFromBytes((subject + " " + other).getBytes(StandardCharsets.UTF_8)));
                        triples.forEach(triple -> result.add(Triple.create(copy, triple.getPredicate(), triple.getObject().equals(voltage) ? other : triple.getObject())));
                        isFirst = false;
                    }
                }
            });
            return result;
        }
    }

    /**
     * @param calculated the topology of PowSyBl for the complete grid
     * @param operating  the SSH data
     * @param out        the terminals of equipment that is out of service
     */
    Translation translate(List<Triple> calculated, Collection<Graph> operating, Set<Node> out) {
        var links = calculated.stream().filter(triple -> triple.getPredicate().getURI().endsWith("." + NODE) || triple.getPredicate().getURI().endsWith(".DC" + NODE)).toList();
        var names = new HashMap<Node, Set<Node>>();
        var places = new HashMap<Node, Node>();
        // At a boundary, PowSyBl uses the node of the input.
        var kept = new HashSet<Node>();
        // A terminal without a connection is not at the node, but PowSyBl gives a node to it.
        for (var isConnected : List.of(true, false)) {
            for (var link : links) {
                var given = nodes.get(link.getSubject());
                if (given != null && given.equals(link.getObject())) {
                    kept.add(given);
                    continue;
                }
                if (given == null || isConnected == (out.contains(link.getSubject()) || !isConnected(link.getSubject(), operating))) {
                    continue;
                }
                var place = places.putIfAbsent(given, link.getObject());
                if (place == null) {
                    names.computeIfAbsent(link.getObject(), node -> new TreeSet<>(NodeCmp::compareRDFTerms)).add(given);
                } else if (isConnected && !place.equals(link.getObject())) {
                    throw new NmmException(0, "The topological node " + given + " is an input, but the switches divide it into two parts. Thus no voltage is correct for it. "
                            + openTerminals() + " Correct the topology (TP), or give a connectivity node to each terminal in the equipment (EQ).");
                }
            }
        }
        var without = new HashSet<>(nodes.keySet());
        var needed = new HashSet<Node>();
        links.stream().filter(link -> !without.contains(link.getSubject())).forEach(link -> needed.add(link.getObject()));
        var unused = new HashSet<Node>();
        calculated.stream().filter(triple -> triple.getPredicate().equals(RDF.type.asNode()) && triple.getObject().getURI().endsWith(NODE)).map(Triple::getSubject)
                .filter(node -> names.containsKey(node) || !needed.contains(node)).forEach(node -> {
                    without.add(node);
                    if (!names.containsKey(node) && !kept.contains(node)) {
                        unused.add(node);
                    }
                });
        return new Translation(names, without, unused);
    }

    private static boolean isConnected(Node terminal, Collection<Graph> operating) {
        return operating.stream().noneMatch(graph -> graph.stream(terminal, Node.ANY, Node.ANY)
                .anyMatch(triple -> triple.getPredicate().getURI().endsWith("ACDCTerminal.connected") && triple.getObject().getLiteralLexicalForm().equals("false")));
    }
}
