package io.github.arnebdt.cimnemom.core.store;

import io.github.arnebdt.cimnemom.core.store.Entries.Place;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;

/**
 * The only merge of the system. It puts the changes from "base" to "mine" into "now". For "undo", "base" is the state after a change, and "mine" is
 * the state before it. If only one side changed a part, the result has the version of this side.
 *
 * @param entries   the result. At the place of an open conflict, it has the value of "now"
 * @param versions  the new versions in the result. Write them before the save
 * @param conflicts the conflicts without a decision
 */
public record Merge(Entries entries, List<NewVersion> versions, List<Conflict> conflicts) {

    /** @param version null if the part has no version in this period */
    private record Result(Place place, UUID version, NewVersion created, List<Conflict> conflicts) {
    }

    /**
     * @param graphs    finds the content of each version
     * @param decisions for each conflict, true if "mine" applies and false if "now" applies. The other conflicts stay open
     */
    public static Merge of(Entries base, Entries now, Entries mine, Function<UUID, Graph> graphs, Map<Conflict, Boolean> decisions) {
        var places = Stream.concat(base.parts().keySet().stream(), mine.parts().keySet().stream()).distinct().filter(part -> !base.of(part).equals(mine.of(part)))
                .flatMap(part -> Entries.differences(part, base, now, mine).stream()).filter(place -> !Objects.equals(place.versions().getFirst(), place.versions().getLast())).toList();
        var results = places.parallelStream().map(place -> merge(place, graphs, decisions)).toList();
        var entries = now;
        for (var result : results) {
            var place = result.place();
            entries = result.version() == null ? entries.without(place.part(), place.from(), place.until())
                    : entries.with(new Entry(place.part(), place.from(), place.until(), result.version()));
        }
        return new Merge(entries, results.stream().map(Result::created).filter(Objects::nonNull).toList(), results.stream().flatMap(result -> result.conflicts().stream()).toList());
    }

    private static Result merge(Place place, Function<UUID, Graph> graphs, Map<Conflict, Boolean> decisions) {
        var base = place.versions().get(0);
        var saved = place.versions().get(1);
        var mine = place.versions().get(2);
        if (Objects.equals(saved, base) || Objects.equals(saved, mine)) {
            return new Result(place, mine, null, List.of());
        }
        var open = new ArrayList<Conflict>();
        var now = graph(saved, graphs);
        var change = GraphMerge.merge(graph(base, graphs), now, graph(mine, graphs), (subject, predicate, ofBase, ofNow, ofMine) -> {
            var conflict = new Conflict(place.part(), place.from(), place.until(), subject, predicate, ofBase, ofNow, ofMine);
            var isMine = decisions.get(conflict);
            if (isMine == null) {
                open.add(conflict);
            }
            return Boolean.TRUE.equals(isMine);
        });
        open.sort(Comparator.comparing(conflict -> conflict.subject() + " " + conflict.predicate()));
        if (change.isEmpty()) {
            return new Result(place, saved, null, open);
        }
        var graph = change.applyTo(now);
        if (graph.isEmpty() && (saved == null || mine == null)) {
            return new Result(place, null, null, open);
        }
        var id = UUID.randomUUID();
        return new Result(place, id, new NewVersion(id, place.part(), graph, Set.of(), saved), open);
    }

    private static Graph graph(UUID version, Function<UUID, Graph> graphs) {
        return version == null ? Difference.newGraph() : graphs.apply(version);
    }
}
