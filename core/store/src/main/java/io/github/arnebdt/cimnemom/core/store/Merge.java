package io.github.arnebdt.cimnemom.core.store;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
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

    /** The versions of one part in one period. Each can be null. */
    private record Place(String part, Instant from, Instant until, UUID base, UUID now, UUID mine) {

        private boolean hasSameVersions(Place other) {
            return Objects.equals(base, other.base) && Objects.equals(now, other.now) && Objects.equals(mine, other.mine);
        }
    }

    /** @param version null if the part has no version in this period */
    private record Result(Place place, UUID version, NewVersion created, List<Conflict> conflicts) {
    }

    /**
     * @param graphs    finds the content of each version
     * @param decisions for each conflict, true if "mine" applies and false if "now" applies. The other conflicts stay open
     */
    public static Merge of(Entries base, Entries now, Entries mine, Function<UUID, Graph> graphs, Map<Conflict, Boolean> decisions) {
        var places = Stream.concat(base.parts().keySet().stream(), mine.parts().keySet().stream()).distinct().filter(part -> !base.of(part).equals(mine.of(part)))
                .flatMap(part -> places(part, base.of(part), now.of(part), mine.of(part)).stream()).filter(place -> !Objects.equals(place.base(), place.mine())).toList();
        var results = places.parallelStream().map(place -> merge(place, graphs, decisions)).toList();
        var entries = now;
        for (var result : results) {
            var place = result.place();
            entries = result.version() == null ? entries.without(place.part(), place.from(), place.until())
                    : entries.with(new Entry(place.part(), place.from(), place.until(), result.version()));
        }
        return new Merge(entries, results.stream().map(Result::created).filter(Objects::nonNull).toList(), results.stream().flatMap(result -> result.conflicts().stream()).toList());
    }

    private static List<Place> places(String part, List<Entry> base, List<Entry> now, List<Entry> mine) {
        var times = new TreeSet<Instant>();
        Stream.of(base, now, mine).flatMap(List::stream).forEach(entry -> times.addAll(List.of(entry.from(), entry.until())));
        var places = new ArrayList<Place>();
        for (var from : times.headSet(times.last())) {
            var next = new Place(part, from, times.higher(from), version(base, from), version(now, from), version(mine, from));
            if (!places.isEmpty() && places.getLast().hasSameVersions(next)) {
                next = new Place(part, places.removeLast().from(), next.until(), next.base(), next.now(), next.mine());
            }
            places.add(next);
        }
        return places;
    }

    private static UUID version(List<Entry> entries, Instant time) {
        return entries.stream().filter(entry -> !entry.from().isAfter(time) && entry.until().isAfter(time)).map(Entry::version).findFirst().orElse(null);
    }

    private static Result merge(Place place, Function<UUID, Graph> graphs, Map<Conflict, Boolean> decisions) {
        if (Objects.equals(place.now(), place.base()) || Objects.equals(place.now(), place.mine())) {
            return new Result(place, place.mine(), null, List.of());
        }
        var open = new ArrayList<Conflict>();
        var now = graph(place.now(), graphs);
        var change = GraphMerge.merge(graph(place.base(), graphs), now, graph(place.mine(), graphs), (subject, predicate, before, saved, mine) -> {
            var conflict = new Conflict(place.part(), place.from(), place.until(), subject, predicate, before, saved, mine);
            var isMine = decisions.get(conflict);
            if (isMine == null) {
                open.add(conflict);
            }
            return Boolean.TRUE.equals(isMine);
        });
        open.sort(Comparator.comparing(conflict -> conflict.subject() + " " + conflict.predicate()));
        if (change.isEmpty()) {
            return new Result(place, place.now(), null, open);
        }
        var graph = change.applyTo(now);
        if (graph.isEmpty() && (place.now() == null || place.mine() == null)) {
            return new Result(place, null, null, open);
        }
        var id = UUID.randomUUID();
        return new Result(place, id, new NewVersion(id, place.part(), graph, Set.of(), place.now()), open);
    }

    private static Graph graph(UUID version, Function<UUID, Graph> graphs) {
        return version == null ? Difference.newGraph() : graphs.apply(version);
    }
}
