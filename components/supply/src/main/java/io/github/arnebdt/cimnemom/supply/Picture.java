package io.github.arnebdt.cimnemom.supply;

import io.github.arnebdt.cimnemom.supply.Topology.Equipment;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;

/** The content of the small drawing: the substations, and the lines between them. */
record Picture(List<Place> places, List<Line> lines) {

    /** @param name null for a point outside of all substations, for example where three lines meet */
    record Place(String id, String name) {
    }

    /** @param isOut the line itself is interrupted, and not only a switch at its end */
    record Line(String id, String name, boolean isOut, List<End> ends) {
    }

    /** @param id the switch nearest to the line, or the open one. Null if there is no switch */
    record End(String place, boolean isOpen, String id, String name) {
    }

    static Picture of(Topology topology) {
        return new Reader(topology).read();
    }

    private record Reader(Topology topology, Map<Node, List<Equipment>> byNode) {

        private Reader(Topology topology) {
            this(topology, new HashMap<>());
            topology.equipment().values().forEach(object -> object.nodes().forEach(node -> byNode.computeIfAbsent(node, id -> new ArrayList<>()).add(object)));
        }

        private Picture read() {
            var lines = topology.equipment().values().stream().filter(object -> !object.isSwitch()).map(this::line).filter(Objects::nonNull).sorted(Comparator.comparing(Line::id)).toList();
            var substations = topology.substations().stream().map(id -> new Place(id.toString(), topology.cim().name(id))).sorted(Comparator.comparing(Place::id)).toList();
            var known = topology.substations().stream().map(Node::toString).collect(Collectors.toSet());
            var points = lines.stream().flatMap(line -> line.ends().stream()).map(End::place).filter(place -> !known.contains(place)).distinct().sorted().map(id -> new Place(id, null));
            return new Picture(Stream.concat(substations.stream(), points).toList(), lines);
        }

        /** Null if the equipment does not go from one place to an other one. */
        private Line line(Equipment object) {
            var first = object.nodes().getFirst();
            return object.nodes().stream().filter(node -> !place(node).equals(place(first))).findFirst()
                    .map(other -> new Line(object.id().toString(), topology.cim().name(object.id()), object.isInterrupted(), List.of(end(object, first), end(object, other)))).orElse(null);
        }

        private Node place(Node node) {
            return topology.cim().value(node, "ConnectivityNode.ConnectivityNodeContainer").flatMap(topology::substationOfContainer).orElse(node);
        }

        /** Go from the end of a line through the closed switches, until different equipment is there. */
        private End end(Equipment line, Node start) {
            var switches = new LinkedHashSet<Equipment>();
            var seen = new ArrayList<>(List.of(start));
            boolean isConnected = false;
            for (int i = 0; i < seen.size(); i++) {
                for (var object : byNode.get(seen.get(i))) {
                    if (object.isSwitch() && switches.add(object)) {
                        object.connected().stream().filter(node -> !seen.contains(node)).forEach(seen::add);
                    }
                    isConnected |= !object.isSwitch() && object != line;
                }
            }
            return end(place(start), isConnected ? null : switches.stream().filter(Equipment::isInterrupted).findFirst().orElse(null), switches);
        }

        private End end(Node place, Equipment open, Set<Equipment> switches) {
            var shown = open != null || switches.isEmpty() ? open : switches.iterator().next();
            return shown == null ? new End(place.toString(), false, null, null) : new End(place.toString(), open != null, shown.id().toString(), topology.cim().name(shown.id()));
        }
    }
}
