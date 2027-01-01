package io.github.arnebdt.cimnemom.supply;

import io.github.arnebdt.cimnemom.supply.Topology.Equipment;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.apache.jena.graph.Node;

/** The connected parts of a grid at one time. One of its nodes is the name of each island. */
final class Islands {

    private final Topology topology;
    private final Map<Node, Node> parents = new HashMap<>();

    Islands(Topology topology) {
        this.topology = topology;
        topology.equipment().values().stream().map(Equipment::connected).forEach(nodes -> nodes.forEach(node -> parents.put(island(node), island(nodes.getFirst()))));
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
     * The island of each substation. If its equipment is in more than one, it is the one with the most substations.
     * Equipment out of service also counts, because a substation does not disappear if a person switches more off.
     * The switches do not count: a switch at the end of a line can belong to the line.
     */
    Map<Node, Node> bySubstation() {
        var found = new HashMap<Node, Map<Node, Integer>>();
        topology.equipment().values().stream().filter(object -> !object.isSwitch()).forEach(object -> topology.substationOf(object)
                .ifPresent(substation -> object.nodes().forEach(node -> found.computeIfAbsent(substation, id -> new HashMap<>()).merge(island(node), 1, Integer::sum))));
        var sizes = found.values().stream().flatMap(islands -> islands.keySet().stream()).collect(Collectors.groupingBy(island -> island, Collectors.counting()));
        var largest = Comparator.<Map.Entry<Node, Integer>>comparingLong(island -> sizes.get(island.getKey())).thenComparing(Map.Entry::getValue).thenComparing(island -> island.getKey().toString());
        var result = new HashMap<Node, Node>();
        found.forEach((substation, islands) -> result.put(substation, islands.entrySet().stream().max(largest).orElseThrow().getKey()));
        return result;
    }

    /**
     * The interrupted equipment that would connect two islands again.
     *
     * @param isPossible selects the equipment that the way can use
     * @return the shortest way, or an empty list if there is none
     */
    List<Equipment> way(Node from, Node to, Predicate<Equipment> isPossible) {
        var byIsland = new HashMap<Node, List<Equipment>>();
        topology.equipment().values().stream().filter(Equipment::isInterrupted)
                .forEach(object -> islands(object).forEach(island -> byIsland.computeIfAbsent(island, id -> new ArrayList<>()).add(object)));
        var ways = new HashMap<>(Map.of(from, List.<Equipment>of()));
        var next = new ArrayDeque<>(List.of(from));
        while (!next.isEmpty() && !ways.containsKey(to)) {
            var island = next.remove();
            for (var object : byIsland.getOrDefault(island, List.of())) {
                var others = islands(object).stream().filter(other -> !ways.containsKey(other)).toList();
                if (!others.isEmpty() && isPossible.test(object)) {
                    var way = new ArrayList<>(ways.get(island));
                    way.add(object);
                    others.forEach(other -> ways.put(other, way));
                    next.addAll(others);
                }
            }
        }
        return ways.getOrDefault(to, List.of());
    }

    private Set<Node> islands(Equipment object) {
        return object.nodes().stream().map(this::island).collect(Collectors.toSet());
    }
}
