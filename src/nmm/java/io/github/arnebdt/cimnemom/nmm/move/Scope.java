package io.github.arnebdt.cimnemom.nmm.move;

import io.github.arnebdt.cimnemom.nmm.context.Context;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest.Place;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest.Times;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;

/**
 * The data that a move reads and changes, for all its times.
 *
 * @param times  the scenario times of the move. The set is empty if the data has no times.
 * @param inputs all inputs of the dataset, by the names of their graphs
 * @param pairs  the data of the source, and the data of the target for the same times
 * @param others the data of all other places at these times, by the names of the graphs
 * @param at     the data for each time
 * @param near   for each data of the target, the boundaries, the common data and the data of the source that apply at its times
 */
// [impl->dsn~move-times~2]
record Scope(Set<Instant> times, Map<Node, WorkingData> inputs, Map<WorkingData, Set<Part>> pairs, Map<Node, WorkingData> others, Map<Part, Set<Node>> near, List<At> at) {

    /**
     * The data at one time.
     *
     * @param sources the data of the source
     * @param targets the existing data of the target
     * @param borders the data of the boundaries that the move changes
     * @param results the results of power flows
     */
    record At(List<WorkingData> sources, List<WorkingData> targets, List<WorkingData> borders, List<WorkingData> results) {
    }

    /** What the search needs for each time. It prepares this one time, because a dataset can have some thousand times. */
    private record Search(MoveRequest request, TimeSlots slots, Map<Instant, List<WorkingData>> sourceAt, List<WorkingData> sources, List<WorkingData> targets,
                          Map<Node, Set<Instant>> users, Map<Place, List<WorkingData>> borders) {
    }

    /**
     * Find the data.
     *
     * @param inputs   all data without results and without independent profiles
     * @param start    the selected scenario time, or null if the data has no times
     * @param borders  the boundaries that the move also changes
     * @param contexts finds the context of all authorities at a time
     */
    static Scope of(MoveRequest request, Map<Node, WorkingData> inputs, TimeSlots slots, Instant start, Set<Place> borders, Function<Instant, Context> contexts) {
        var scope = new Scope(new TreeSet<>(), inputs, new LinkedHashMap<>(), new LinkedHashMap<>(), new HashMap<>(), new ArrayList<>());
        var sources = inputs.values().stream().filter(data -> request.from().contains(data.part())).toList();
        var targets = inputs.values().stream().filter(data -> request.to().contains(data.part())).toList();
        var changed = borders.stream().collect(Collectors.toMap(Function.identity(), place -> inputs.values().stream().filter(data -> place.contains(data.part())).toList()));
        var all = Stream.of(sources.stream(), targets.stream(), changed.values().stream().flatMap(List::stream)).flatMap(Function.identity()).toList();
        var users = new HashMap<Node, Set<Instant>>();
        all.stream().filter(data -> data.start() != null).forEach(data -> data.links().forEach(link -> users.computeIfAbsent(link.graph(), graph -> new HashSet<>()).add(data.start())));
        var search = new Search(request, slots, request.from().isGrid() ? sources.stream().filter(data -> data.start() != null).collect(Collectors.groupingBy(WorkingData::start)) : Map.of(),
                sources, targets, users, changed);
        if (start == null) {
            scope.add(search, null, contexts.apply(null));
            return scope;
        }
        // The times of the grids are the times of a move. Between a boundary and the common data, there are only their own times.
        boolean hasGrid = request.from().isGrid() || request.to().isGrid();
        var remaining = all.stream().filter(data -> !hasGrid || data.part().kind() == Part.Kind.GRID).map(WorkingData::start).filter(Objects::nonNull)
                .collect(Collectors.toCollection(TreeSet<Instant>::new));
        var open = new TreeSet<Instant>();
        take(remaining, request.times() == Times.ALL ? remaining : remaining.tailSet(start, false), open);
        remaining.remove(start);
        open.add(start);
        while (!open.isEmpty()) {
            var time = open.pollFirst();
            for (var data : scope.add(search, time, contexts.apply(time))) {
                // Some data also applies to earlier times. An object that leaves it is then absent at these times also, and an object that comes into it is there.
                take(remaining, covered(remaining, data, slots, isFirst(data, all)), open);
                users.getOrDefault(data.part().model(), Set.of()).stream().filter(remaining::remove).forEach(open::add);
            }
        }
        return scope;
    }

    /** Move some times to the open ones. Thus the search examines each time only once. */
    private static void take(NavigableSet<Instant> remaining, NavigableSet<Instant> found, Set<Instant> open) {
        var taken = List.copyOf(found);
        open.addAll(taken);
        taken.forEach(remaining::remove);
    }

    /** At an earlier time than all data of a boundary or of common data, the first one applies. */
    private static boolean isFirst(WorkingData data, List<WorkingData> all) {
        return data.part().kind() != Part.Kind.GRID && data.start() != null
                && all.stream().noneMatch(other -> other.part().series().equals(data.part().series()) && (other.start() == null || other.start().isBefore(data.start())));
    }

    private static NavigableSet<Instant> covered(NavigableSet<Instant> times, WorkingData data, TimeSlots slots, boolean isFirst) {
        var applies = slots.applies(data);
        var found = isFirst || applies.from() == null ? times : times.tailSet(applies.from(), true);
        return applies.until() == null ? found : found.headSet(applies.until(), applies.until().equals(applies.from()));
    }

    /** @return the data of the two places that no other time used before */
    private List<WorkingData> add(Search search, Instant time, Context context) {
        var request = search.request();
        var chosen = context.chosen().stream().filter(item -> item.isNewest() && inputs.containsKey(item.data().part().model())).map(Context.Chosen::data).toList();
        // A link can select data of a different time. The data of this time then also moves, because a later change can select it again.
        var sources = new LinkedHashSet<>(at(request.from(), chosen, search.sources(), time));
        if (time != null) {
            sources.addAll(search.sourceAt().getOrDefault(time, List.of()));
        }
        var found = at(request.to(), chosen, search.targets(), time);
        var added = new ArrayList<WorkingData>();
        // The target can have data for more times than the source. Nothing changes there.
        if (time != null && !sources.isEmpty()) {
            times.add(time);
        }
        var borders = search.borders().entrySet().stream().flatMap(item -> at(item.getKey(), chosen, item.getValue(), time).stream()).toList();
        borders.stream().filter(data -> near.putIfAbsent(data.part(), new HashSet<>()) == null).forEach(added::add);
        at.add(new At(List.copyOf(sources), found, borders, context.chosen().stream().filter(item -> item.isNewest() && item.isResult()).map(Context.Chosen::data).toList()));
        var targets = new LinkedHashSet<Part>();
        for (var source : sources) {
            var parts = found.stream().map(WorkingData::part).filter(part -> part.profile().equals(source.part().profile())).toList();
            if (parts.isEmpty()) {
                parts = List.of(new Part(request.to().type(), source.part().profile(), request.to().owner(), source.part().time()));
            }
            if (!pairs.containsKey(source)) {
                added.add(source);
            }
            pairs.computeIfAbsent(source, data -> new LinkedHashSet<>()).addAll(parts);
            targets.addAll(parts);
        }
        var graphs = Stream.of(chosen.stream().map(WorkingData::part).filter(part -> part.kind() != Part.Kind.GRID), sources.stream().map(WorkingData::part), found.stream().map(WorkingData::part),
                targets.stream(), borders.stream().map(WorkingData::part)).flatMap(Function.identity()).map(Part::model).collect(Collectors.toSet());
        for (var target : targets) {
            if (!near.containsKey(target) && inputs.containsKey(target.model())) {
                added.add(inputs.get(target.model()));
            }
            near.computeIfAbsent(target, part -> new HashSet<>()).addAll(graphs);
        }
        chosen.stream().filter(data -> !request.from().contains(data.part()) && !request.to().contains(data.part())).forEach(data -> others.put(data.part().model(), data));
        return added;
    }

    /** The data of a place at a time. No grid must use a boundary, thus the context does not always contain it. */
    private static List<WorkingData> at(Place place, List<WorkingData> chosen, List<WorkingData> all, Instant time) {
        var found = chosen.stream().filter(data -> place.contains(data.part())).toList();
        if (!found.isEmpty() || place.isGrid()) {
            return found;
        }
        return List.copyOf(all.stream().collect(Collectors.toMap(data -> data.part().profile(), Function.identity(), (one, other) -> TimeSlots.best(time).compare(one, other) > 0 ? one : other)).values());
    }

    /** The existing data of the target. */
    List<WorkingData> targets() {
        return pairs.values().stream().flatMap(Set::stream).distinct().map(part -> inputs.get(part.model())).filter(Objects::nonNull).toList();
    }

    /** The data of the target for some data of the source. */
    Set<Part> targetsOf(Node source) {
        var data = inputs.get(source);
        return data == null ? Set.of() : pairs.getOrDefault(data, Set.of());
    }

    static Set<Node> graphs(Collection<WorkingData> data) {
        return data.stream().map(item -> item.part().model()).collect(Collectors.toSet());
    }
}
