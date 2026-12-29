package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.cgmes.conversion.Conversion;
import com.powsybl.cgmes.conversion.export.CgmesExportContext;
import com.powsybl.cgmes.model.CgmesNames;
import com.powsybl.iidm.network.BoundaryLineFilter;
import com.powsybl.iidm.network.Network;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

import static com.powsybl.cgmes.conversion.Conversion.PROPERTY_TOPOLOGICAL_NODE_BOUNDARY;

/**
 * The voltages at the borders between grids. If the data contains no topological node for a border, PowSyBl makes one node in TP for the
 * two halves of a line. But in SV, each half has its own node, and TP does not contain these nodes.
 */
// [impl->dsn~powsybl-results~4]
final class BorderVoltages {

    private static final String BOUNDARY_TERMINAL = Conversion.CGMES_PREFIX_ALIAS_PROPERTIES + CgmesNames.TERMINAL_BOUNDARY;

    private BorderVoltages() {
    }

    /**
     * The statements of SV with the nodes of TP. Each node at a border has one voltage, or none if PowSyBl did not calculate it.
     *
     * @param topology the calculated topology, or an empty list if the topology is an input. Then the lines have the nodes of the input.
     */
    static List<Triple> correct(List<Triple> states, List<Triple> topology, Network network, CgmesExportContext context) {
        var places = topology.stream().filter(triple -> isProperty(triple, "Terminal.TopologicalNode")).collect(Collectors.toMap(Triple::getSubject, Triple::getObject, (one, other) -> one));
        var names = new HashMap<Node, Node>();
        var nodes = new HashSet<Node>();
        for (var line : network.getBoundaryLines(BoundaryLineFilter.ALL)) {
            var node = TripleWriter.identifier(context.encode(context.getNamingStrategy().getCgmesIdFromProperty(line, PROPERTY_TOPOLOGICAL_NODE_BOUNDARY)));
            var place = line.getAliasFromType(BOUNDARY_TERMINAL).map(terminal -> places.get(TripleWriter.identifier(terminal))).orElse(node);
            if (!place.equals(node)) {
                names.put(node, place);
            }
            nodes.add(place);
        }
        if (nodes.isEmpty()) {
            return states;
        }
        var renamed = states.stream().map(triple -> names.containsKey(triple.getObject()) ? Triple.create(triple.getSubject(), triple.getPredicate(), names.get(triple.getObject())) : triple)
                .distinct().toList();
        var values = renamed.stream().filter(triple -> isProperty(triple, "SvVoltage.v")).collect(Collectors.toMap(Triple::getSubject, BorderVoltages::number, (one, other) -> one));
        var voltages = renamed.stream().filter(triple -> isProperty(triple, "SvVoltage.TopologicalNode") && nodes.contains(triple.getObject()))
                .collect(Collectors.toMap(Triple::getSubject, Triple::getObject, (one, other) -> one));
        // PowSyBl writes zero for a half without a connection. This is not a result, but the other half can have one.
        var used = voltages.entrySet().stream().filter(entry -> values.getOrDefault(entry.getKey(), 0.0) > 0).sorted(Map.Entry.comparingByKey(Comparator.comparing(Node::toString)))
                .collect(Collectors.toMap(Map.Entry::getValue, Map.Entry::getKey, (first, other) -> first)).values();
        var without = new HashSet<>(voltages.keySet());
        without.removeAll(new HashSet<>(used));
        return renamed.stream().filter(triple -> !without.contains(triple.getSubject())).toList();
    }

    private static boolean isProperty(Triple triple, String name) {
        return triple.getPredicate().getURI().endsWith("#" + name);
    }

    private static double number(Triple triple) {
        return Double.parseDouble(triple.getObject().getLiteralLexicalForm());
    }
}
