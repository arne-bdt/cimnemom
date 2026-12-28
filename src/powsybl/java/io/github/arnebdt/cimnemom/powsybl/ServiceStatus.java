package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.triplestore.api.PropertyBags;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;

/**
 * The equipment that is out of service. PowSyBl ignores the service status: it reads only the positions of the switches and the connections of the terminals. But in CGMES 3.0,
 * equipment can be out of service although all its terminals have a connection. Equipment without a value is in service.
 *
 * @param out       the equipment that is out of service
 * @param terminals the terminals of this equipment. The terminals of a switch are not here, because its position is sufficient.
 */
// [impl->dsn~powsybl-switch-service~1]
record ServiceStatus(Set<Node> out, Set<Node> terminals) {

    static final ServiceStatus NONE = new ServiceStatus(Set.of(), Set.of());

    /** @param models the statements of the SSH models */
    static ServiceStatus of(String cim, Collection<Graph> models, Map<Node, List<Node>> terminals) {
        var service = NodeFactory.createURI(cim + "Equipment.inService");
        var open = NodeFactory.createURI(cim + "Switch.open");
        var out = new HashSet<Node>();
        var disconnected = new HashSet<Node>();
        for (var graph : models) {
            graph.find(Node.ANY, service, Node.ANY).filterKeep(statement -> isFalse(statement.getObject())).forEachRemaining(statement -> {
                out.add(statement.getSubject());
                // SSH contains the position of each switch. Other equipment has no position.
                if (!graph.contains(statement.getSubject(), open, Node.ANY)) {
                    disconnected.addAll(terminals.getOrDefault(statement.getSubject(), List.of()));
                }
            });
        }
        return new ServiceStatus(out, disconnected);
    }

    /**
     * The terminals of each object.
     *
     * @param rows the terminals of the complete grid, from the query of PowSyBl
     */
    static Map<Node, List<Node>> terminals(PropertyBags rows) {
        return rows.stream().collect(Collectors.groupingBy(row -> TripleWriter.identifier(row.getId("ConductingEquipment")),
                Collectors.mapping(row -> TripleWriter.identifier(row.getId("Terminal")), Collectors.toList())));
    }

    private static boolean isFalse(Node value) {
        return value.isLiteral() && (value.getLiteralLexicalForm().equals("false") || value.getLiteralLexicalForm().equals("0"));
    }
}
