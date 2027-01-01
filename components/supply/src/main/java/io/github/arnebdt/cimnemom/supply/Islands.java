package io.github.arnebdt.cimnemom.supply;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;

/** The connected parts of a grid at one time. A node is a connectivity node, and each island has one of its nodes as its name. */
final class Islands {

    private record Terminal(Node id, Node node) {
    }

    /** Equipment that connects nothing, and the value that causes this. */
    record Open(Node equipment, Node object, String property) {
    }

    private final Cim cim;
    private final Map<Node, Node> parents = new HashMap<>();
    private final Map<Node, List<Terminal>> terminals = new HashMap<>();
    private final Map<Node, Open> open = new HashMap<>();
    /** For each substation, the islands of its equipment. */
    private final Map<Node, Set<Node>> substations = new HashMap<>();

    Islands(Cim cim) {
        this.cim = cim;
        var equipment = new HashMap<Node, Node>();
        cim.all("Terminal.ConductingEquipment").forEach(triple -> equipment.put(triple.getSubject(), triple.getObject()));
        cim.all("Terminal.ConnectivityNode").filter(triple -> equipment.containsKey(triple.getSubject()))
                .forEach(triple -> terminals.computeIfAbsent(equipment.get(triple.getSubject()), id -> new ArrayList<>(2)).add(new Terminal(triple.getSubject(), triple.getObject())));
        cim.with("ACDCTerminal.connected", "false").filter(equipment::containsKey).forEach(terminal -> open.put(equipment.get(terminal), new Open(equipment.get(terminal), terminal, "ACDCTerminal.connected")));
        cim.with("Equipment.inService", "false").forEach(object -> open.put(object, new Open(object, object, "Equipment.inService")));
        cim.with("Switch.open", "true").forEach(object -> open.put(object, new Open(object, object, "Switch.open")));
        terminals.forEach((object, ends) -> {
            if (!open.containsKey(object)) {
                ends.forEach(end -> parents.put(island(end.node()), island(ends.getFirst().node())));
            }
        });
        // A switch outside of the other equipment belongs to the line, and not to the busbars of the substation.
        var switches = cim.all("Switch.normalOpen").map(triple -> triple.getSubject()).collect(Collectors.toSet());
        var known = cim.all("VoltageLevel.Substation").map(triple -> triple.getObject()).collect(Collectors.toSet());
        terminals.forEach((object, ends) -> {
            if (!open.containsKey(object) && !switches.contains(object)) {
                substation(object, known).ifPresent(substation -> ends.forEach(end -> substations.computeIfAbsent(substation, id -> new HashSet<>()).add(island(end.node()))));
            }
        });
    }

    private Node island(Node node) {
        var root = node;
        for (var next = parents.get(root); next != null && !next.equals(root); next = parents.get(root)) {
            root = next;
        }
        // The next search for this node is then short.
        if (!root.equals(node)) {
            parents.put(node, root);
        }
        return root;
    }

    /**
     * The substation with this equipment. A line has none.
     *
     * @param known all substations. A transformer can be directly in one of them
     */
    private Optional<Node> substation(Node equipment, Set<Node> known) {
        var container = cim.value(equipment, "Equipment.EquipmentContainer");
        var level = container.flatMap(found -> cim.value(found, "Bay.VoltageLevel")).or(() -> container);
        return level.flatMap(found -> cim.value(found, "VoltageLevel.Substation")).or(() -> container.filter(known::contains));
    }

    /** All substations with equipment in operation, and the largest island of each one. */
    Map<Node, Node> bySubstation() {
        var sizes = substations.values().stream().flatMap(Set::stream).collect(Collectors.groupingBy(island -> island, Collectors.counting()));
        var result = new HashMap<Node, Node>();
        substations.forEach((substation, islands) -> result.put(substation, islands.stream().max((one, other) -> {
            int order = Long.compare(sizes.get(one), sizes.get(other));
            return order != 0 ? order : one.toString().compareTo(other.toString());
        }).orElseThrow()));
        return result;
    }

    /** The substations that are not in the largest piece of the grid. */
    List<String> separated() {
        var pieces = bySubstation().entrySet().stream().collect(Collectors.groupingBy(Map.Entry::getValue, Collectors.mapping(Map.Entry::getKey, Collectors.toList())));
        var grid = pieces.values().stream().max(largest(cim));
        return pieces.values().stream().filter(piece -> piece != grid.orElseThrow()).flatMap(List::stream).map(Node::toString).sorted().toList();
    }

    /** The piece with the most substations is the grid. If two pieces are equal, the name decides. */
    static Comparator<List<Node>> largest(Cim cim) {
        return Comparator.<List<Node>>comparingInt(List::size).thenComparing(piece -> piece.stream().map(cim::name).min(Comparator.naturalOrder()).orElseThrow());
    }

    /** The open equipment between this island and any other one. */
    Stream<Open> around(Node island) {
        return open.values().stream().filter(object -> {
            var islands = terminals.getOrDefault(object.equipment(), List.of()).stream().map(end -> island(end.node())).collect(Collectors.toSet());
            return islands.size() > 1 && islands.contains(island);
        });
    }

    boolean isOpen(Node equipment) {
        return open.containsKey(equipment);
    }
}
