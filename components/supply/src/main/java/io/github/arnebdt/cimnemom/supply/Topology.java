package io.github.arnebdt.cimnemom.supply;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/** The conducting equipment of a grid at one time, with its connectivity nodes and its state. The check and the drawing use the same rules. */
final class Topology {

    record Terminal(Node node, boolean isConnected) {
    }

    /** One value that interrupts equipment. */
    record Cause(Node object, String property) {
    }

    /** @param causes why it does not connect all of its nodes. Usually, there are none */
    record Equipment(Node id, boolean isSwitch, List<Terminal> terminals, List<Cause> causes) {

        boolean isInterrupted() {
            return !causes.isEmpty();
        }

        /** The nodes that it connects with each other. If only one terminal of a transformer is disconnected, the other ones operate. */
        List<Node> connected() {
            boolean isOff = causes.stream().anyMatch(cause -> cause.object().equals(id));
            return isOff ? List.of() : terminals.stream().filter(Terminal::isConnected).map(Terminal::node).toList();
        }

        List<Node> nodes() {
            return terminals.stream().map(Terminal::node).toList();
        }
    }

    private static final String DISCONNECTED = "ACDCTerminal.connected";

    private final Cim cim;
    private final Map<Node, Equipment> equipment = new HashMap<>();
    private final Set<Node> substations;

    Topology(Cim cim) {
        this.cim = cim;
        substations = cim.all("VoltageLevel.Substation").map(Triple::getObject).collect(Collectors.toSet());
        var switches = cim.all("Switch.normalOpen").map(Triple::getSubject).collect(Collectors.toSet());
        var nodes = cim.all("Terminal.ConnectivityNode").collect(Collectors.toMap(Triple::getSubject, Triple::getObject, (one, other) -> one));
        var disconnected = cim.with(DISCONNECTED, false).collect(Collectors.toSet());
        cim.all("Terminal.ConductingEquipment").filter(triple -> nodes.containsKey(triple.getSubject())).forEach(triple -> {
            var terminal = triple.getSubject();
            var object = equipment.computeIfAbsent(triple.getObject(), id -> new Equipment(id, switches.contains(id), new ArrayList<>(2), new ArrayList<>(0)));
            object.terminals().add(new Terminal(nodes.get(terminal), !disconnected.contains(terminal)));
            if (disconnected.contains(terminal)) {
                object.causes().add(new Cause(terminal, DISCONNECTED));
            }
        });
        interrupt("Equipment.inService", false);
        interrupt("Switch.open", true);
    }

    private void interrupt(String property, boolean value) {
        cim.with(property, value).filter(equipment::containsKey).forEach(id -> equipment.get(id).causes().add(new Cause(id, property)));
    }

    Cim cim() {
        return cim;
    }

    Map<Node, Equipment> equipment() {
        return equipment;
    }

    Set<Node> substations() {
        return substations;
    }

    /** The substation with this equipment. A line has none. */
    Optional<Node> substationOf(Equipment object) {
        return cim.value(object.id(), "Equipment.EquipmentContainer").flatMap(this::substationOfContainer);
    }

    /** A container is a bay, a voltage level, or directly the substation. */
    Optional<Node> substationOfContainer(Node container) {
        var level = cim.value(container, "Bay.VoltageLevel").orElse(container);
        return cim.value(level, "VoltageLevel.Substation").or(() -> Optional.of(container).filter(substations::contains));
    }
}
