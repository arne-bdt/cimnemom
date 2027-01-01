package io.github.arnebdt.cimnemom.supply;

import io.github.arnebdt.cimnemom.core.api.Change;
import io.github.arnebdt.cimnemom.core.api.Check;
import io.github.arnebdt.cimnemom.core.api.Finding;
import io.github.arnebdt.cimnemom.core.api.Grid;
import io.github.arnebdt.cimnemom.supply.Topology.Equipment;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;

/** If a change divides a connected part of the grid, the substations outside of the largest piece lose their connection to it. */
final class ConnectionCheck implements Check {

    private static final int NAMES = 3;

    /** One piece of an old island. */
    private record Piece(Node island, List<Node> substations) {
    }

    private record Saved(Equipment equipment, Change change) {
    }

    /** One comparison of two grids. */
    private record Comparison(Grid before, Topology old, Cim cim, Islands islands) {

        private Finding finding(Piece lost, Piece rest) {
            var values = new HashMap<>(Map.of("substations", names(lost), "rest", names(rest)));
            // An other way to the rest was already interrupted before this change. The newest change on this way is a part of the cause.
            var way = islands.way(lost.island(), rest.island(), object -> change(object).isPresent());
            var saved = way.stream().map(object -> new Saved(object, change(object).orElseThrow())).max(Comparator.comparing(found -> found.change().at()));
            if (saved.isEmpty()) {
                return new Finding("lost", values, lost.substations());
            }
            var equipment = saved.get().equipment().id();
            values.putAll(Map.of("equipment", cim.name(equipment), "who", saved.get().change().who(), "at", saved.get().change().at().toString()));
            return new Finding("lost-together", values, Stream.concat(lost.substations().stream(), Stream.of(equipment)).toList());
        }

        /** The change that interrupted this equipment before. Empty if it was not interrupted, or if it is interrupted since it exists. */
        private Optional<Change> change(Equipment object) {
            var causes = old.equipment().containsKey(object.id()) ? old.equipment().get(object.id()).causes() : List.<Topology.Cause>of();
            var changes = causes.stream().flatMap(cause -> before.lastChange(cause.object(), cim.property(cause.property())).stream()).toList();
            return changes.size() < causes.size() ? Optional.empty() : changes.stream().max(Comparator.comparing(Change::at));
        }

        private String names(Piece piece) {
            var all = piece.substations().stream().map(cim::name).toList();
            return all.size() <= NAMES + 1 ? String.join(", ", all) : String.join(", ", all.subList(0, NAMES)) + " + " + (all.size() - NAMES);
        }
    }

    @Override
    public List<Finding> examine(Grid before, Grid after) {
        var old = new Topology(new Cim(before));
        var cim = new Cim(after);
        var islands = new Islands(new Topology(cim));
        var present = islands.bySubstation();
        // For each old island, its substations in each new island. A deleted substation is in none.
        var divided = new HashMap<Node, Map<Node, List<Node>>>();
        new Islands(old).bySubstation().entrySet().stream().filter(entry -> present.containsKey(entry.getKey())).sorted(Comparator.comparing(entry -> cim.name(entry.getKey())))
                .forEach(entry -> divided.computeIfAbsent(entry.getValue(), id -> new HashMap<>()).computeIfAbsent(present.get(entry.getKey()), id -> new ArrayList<>()).add(entry.getKey()));
        var comparison = new Comparison(before, old, cim, islands);
        // The piece with the most substations is the rest of the grid. If two pieces are equal, the name decides.
        var size = Comparator.<Piece>comparingInt(piece -> piece.substations().size()).thenComparing(piece -> cim.name(piece.substations().getFirst()));
        return divided.values().stream().flatMap(parts -> {
            var pieces = parts.entrySet().stream().map(part -> new Piece(part.getKey(), part.getValue())).sorted(size.reversed()).toList();
            return pieces.stream().skip(1).map(lost -> comparison.finding(lost, pieces.getFirst()));
        }).sorted(Comparator.comparing(finding -> finding.values().get("substations"))).toList();
    }
}
