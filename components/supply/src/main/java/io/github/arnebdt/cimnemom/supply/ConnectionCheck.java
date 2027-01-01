package io.github.arnebdt.cimnemom.supply;

import io.github.arnebdt.cimnemom.core.api.Change;
import io.github.arnebdt.cimnemom.core.api.Check;
import io.github.arnebdt.cimnemom.core.api.Finding;
import io.github.arnebdt.cimnemom.core.api.Grid;
import io.github.arnebdt.cimnemom.supply.Islands.Open;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;

/**
 * If a change divides a connected part of the grid, the larger piece is still "the grid", and all substations in the other pieces lose their
 * connection. A substation with an own small generator is also lost, because the generator alone cannot supply it safely.
 */
final class ConnectionCheck implements Check {

    private record Cause(Open open, Change change) {
    }

    @Override
    public List<Finding> examine(Grid before, Grid after, String authority) {
        var old = new Islands(new Cim(before));
        var cim = new Cim(after);
        var present = new Islands(cim);
        var islands = present.bySubstation();
        // For each old island, its substations in each new island
        var pieces = new HashMap<Node, Map<Node, List<Node>>>();
        old.bySubstation().forEach((substation, island) -> {
            var next = islands.get(substation);
            if (next != null) {
                pieces.computeIfAbsent(island, id -> new HashMap<>()).computeIfAbsent(next, id -> new ArrayList<>()).add(substation);
            }
        });
        return pieces.values().stream().filter(parts -> parts.size() > 1).flatMap(parts -> {
            var rest = parts.entrySet().stream().max(Comparator.<Map.Entry<Node, List<Node>>>comparingInt(part -> part.getValue().size()).thenComparing(part -> cim.name(part.getValue().getFirst()))).orElseThrow();
            return parts.entrySet().stream().filter(part -> part != rest).map(part -> finding(before, cim, old, present, part.getKey(), part.getValue()));
        }).sorted(Comparator.comparing(finding -> finding.values().get("substations"))).toList();
    }

    private static Finding finding(Grid before, Cim cim, Islands old, Islands present, Node island, List<Node> lost) {
        lost.sort(Comparator.comparing(cim::name));
        var values = new HashMap<>(Map.of("substations", lost.stream().map(cim::name).collect(Collectors.joining(", "))));
        // An other way to the grid was already open before this change. The newest change of such a value is a part of the cause.
        var cause = present.around(island).filter(open -> old.isOpen(open.equipment()))
                .flatMap(open -> before.lastChange(open.object(), cim.property(open.property())).map(change -> new Cause(open, change)).stream())
                .max(Comparator.comparing(found -> found.change().at()));
        if (cause.isEmpty()) {
            return new Finding("lost", values, lost);
        }
        values.putAll(Map.of("equipment", cim.name(cause.get().open().equipment()), "who", cause.get().change().who(), "at", cause.get().change().at().toString()));
        return new Finding("lost-together", values, Stream.concat(lost.stream(), Stream.of(cause.get().open().equipment())).toList());
    }
}
