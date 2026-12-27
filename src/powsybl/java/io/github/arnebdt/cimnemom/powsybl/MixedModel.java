package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.cgmes.model.triplestore.CgmesModelTripleStore;
import com.powsybl.triplestore.api.PropertyBag;
import com.powsybl.triplestore.api.PropertyBags;
import com.powsybl.triplestore.api.TripleStore;
import java.util.HashMap;
import java.util.HashSet;

/**
 * A grid in which only some terminals have a connectivity node. PowSyBl knows one type for the complete grid. Without this class, it
 * uses the topology (TP) of all authorities, also if this topology does not agree with the switches any more.
 *
 * <p>Here, a terminal without a connectivity node uses its topological node as a connectivity node.
 */
// [impl->dsn~powsybl-mixed-grids~1]
final class MixedModel extends CgmesModelTripleStore {

    private static final String CONNECTIVITY_NODE = "ConnectivityNode";
    private static final String TERMINAL_NODE = "TopologicalNodeTerminal";
    private static final String NODE = "TopologicalNode";

    private PropertyBags terminals;
    private PropertyBags nodes;
    /** After the conversion, PowSyBl uses other queries with the same names for the values of SSH and SV. */
    private boolean isUpdate;

    MixedModel(String cim, TripleStore store) {
        super(cim, store, "");
    }

    static boolean isOpen(PropertyBag terminal) {
        return terminal.get(CONNECTIVITY_NODE) == null;
    }

    static boolean hasTopologicalNode(PropertyBag terminal) {
        return terminal.get(TERMINAL_NODE) != null;
    }

    @Override
    public boolean isNodeBreaker() {
        return true;
    }

    @Override
    public void setQueryCatalog(String name) {
        super.setQueryCatalog(name);
        isUpdate = true;
    }

    @Override
    public PropertyBags terminals() {
        if (isUpdate) {
            return super.terminals();
        }
        connect();
        return terminals;
    }

    @Override
    public PropertyBags connectivityNodes() {
        connect();
        return nodes;
    }

    private void connect() {
        if (terminals != null) {
            return;
        }
        nodes = new PropertyBags(super.connectivityNodes());
        // At a boundary, a topological node belongs to a connectivity node. There, the grids have their connection.
        var known = new HashMap<String, String>();
        nodes.stream().filter(node -> node.get(NODE) != null).forEach(node -> known.putIfAbsent(node.get(NODE), node.get(CONNECTIVITY_NODE)));
        var used = new HashSet<String>();
        terminals = super.terminals();
        terminals.stream().filter(MixedModel::isOpen).filter(MixedModel::hasTopologicalNode).forEach(terminal -> {
            var node = terminal.get(TERMINAL_NODE);
            used.add(node);
            terminal.put(CONNECTIVITY_NODE, known.getOrDefault(node, node));
        });
        super.topologicalNodes().stream().filter(node -> used.contains(node.get(NODE)) && !known.containsKey(node.get(NODE))).forEach(node -> {
            node.put(CONNECTIVITY_NODE, node.get(NODE));
            nodes.add(node);
        });
    }
}
