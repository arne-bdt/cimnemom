package io.github.arnebdt.cimnemom.nmm.move;

import io.github.arnebdt.cimnemom.nmm.context.Context;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest.Place;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;

/**
 * The data that a move reads and changes. Master data has no times, thus each place has one graph for each profile.
 *
 * @param inputs  all inputs of the dataset, by the names of their graphs
 * @param pairs   the data of the source, and the data of the target with the same profile. The data of the target does not always exist.
 * @param targets the existing data of the target
 * @param borders the data of the boundaries that the move changes
 * @param others  the data of all other places, by the names of the graphs
 * @param near    the boundaries, the common data, and the data of the two places
 * @param results the results of power flows
 */
record Scope(Map<Node, WorkingData> inputs, Map<WorkingData, Part> pairs, List<WorkingData> targets, List<WorkingData> borders, Map<Node, WorkingData> others, Set<Node> near,
             List<WorkingData> results) {

    /**
     * Find the data.
     *
     * @param inputs  all data without results and without independent profiles
     * @param borders the boundaries that the move also changes
     * @param context the context of all authorities
     */
    static Scope of(MoveRequest request, Map<Node, WorkingData> inputs, Set<Place> borders, Context context) {
        var newest = context.chosen().stream().filter(Context.Chosen::isNewest).toList();
        var chosen = newest.stream().map(Context.Chosen::data).filter(data -> inputs.containsKey(data.part().model())).toList();
        var targets = inputs.values().stream().filter(data -> request.to().contains(data.part())).toList();
        var changed = inputs.values().stream().filter(data -> borders.stream().anyMatch(place -> place.contains(data.part()))).toList();
        var pairs = new LinkedHashMap<WorkingData, Part>();
        inputs.values().stream().filter(data -> request.from().contains(data.part()))
                .forEach(data -> pairs.put(data, new Part(request.to().type(), data.part().profile(), request.to().owner(), "")));
        var others = new HashMap<Node, WorkingData>();
        chosen.stream().filter(data -> !request.from().contains(data.part()) && !request.to().contains(data.part())).forEach(data -> others.put(data.part().model(), data));
        var near = Stream.of(chosen.stream().map(WorkingData::part).filter(part -> part.kind() != Part.Kind.GRID), pairs.keySet().stream().map(WorkingData::part), pairs.values().stream(),
                targets.stream().map(WorkingData::part), changed.stream().map(WorkingData::part)).flatMap(Function.identity()).map(Part::model).collect(Collectors.toSet());
        return new Scope(inputs, pairs, targets, changed, others, near, newest.stream().filter(Context.Chosen::isResult).map(Context.Chosen::data).toList());
    }

    /** The existing data of the target that can get objects. */
    List<WorkingData> receivers() {
        return pairs.values().stream().map(part -> inputs.get(part.model())).filter(Objects::nonNull).toList();
    }

    static Set<Node> graphs(Collection<WorkingData> data) {
        return data.stream().map(item -> item.part().model()).collect(Collectors.toSet());
    }
}
