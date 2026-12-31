package io.github.arnebdt.cimnemom.nmm.move;

import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.OpenLink;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * Finds the links between some objects and the objects of a place that the data with the link cannot use, for example a different authority. The result comes from the data itself. Thus
 * each user sees the open links of a move, also later and on a different computer.
 */
// [impl->dsn~move-open-links~1]
public final class CrossingLinks {

    /**
     * The result.
     *
     * @param links     the links with their names
     * @param count     the number of all links. It is larger than the list if there are very many.
     * @param isLimited true if there is data that the user cannot read
     */
    public record Found(UUID commit, List<OpenLink> links, int count, boolean isLimited) {
    }

    private record Place(Part.Kind kind, String owner) {

        static Place of(Node graph) {
            var part = Part.of(graph).orElseThrow();
            return new Place(part.kind(), part.owner());
        }

        boolean canUse(Place other) {
            return equals(other) || MovePlan.canReferTo(kind, other.kind);
        }
    }

    private record Link(Place place, String profile, Triple triple) {
    }

    private final Budget budget;
    private final Ownership ownership;
    private final Map<Place, List<WorkingData>> data;
    private final Function<List<WorkingData>, Inputs> reader;
    private final Map<Place, Inputs> inputs = new HashMap<>();
    /** The places that contain an object itself, and not only values of it */
    private final Map<Node, Set<Place>> places = new HashMap<>();

    CrossingLinks(Budget budget, Ownership ownership, Collection<WorkingData> data, Function<List<WorkingData>, Inputs> reader) {
        this.budget = budget;
        this.ownership = ownership;
        this.data = data.stream().collect(Collectors.groupingBy(item -> Place.of(item.part().model())));
        this.reader = reader;
    }

    private Inputs of(Place place) {
        return inputs.computeIfAbsent(place, key -> reader.apply(data.get(key)));
    }

    private void locate(Collection<Node> nodes) {
        var missing = nodes.stream().filter(node -> !places.containsKey(node)).collect(Collectors.toSet());
        missing.forEach(node -> places.put(node, new HashSet<>()));
        var graphs = Scope.graphs(data.values().stream().flatMap(List::stream).toList());
        budget.construct(missing, graphs, "?s ?g ?t", "VALUES ?s { %s } ?s a ?t").forEach(t -> {
            var part = Part.of(t.getPredicate()).orElseThrow();
            if (part.kind() != Part.Kind.GRID || ownership.role(Set.of(part.profile()), t.getObject()) == Ownership.Role.CREATES) {
                places.get(t.getSubject()).add(Place.of(t.getPredicate()));
            }
        });
    }

    /** Test if no data contains the object at a place that the other place can use. */
    private boolean isCrossing(Place user, Node object) {
        var found = places.get(object);
        return !found.isEmpty() && found.stream().noneMatch(user::canUse);
    }

    /** @param maximum the largest number of links in the list */
    Found find(UUID commit, Set<Node> objects, int maximum, boolean isLimited) {
        locate(objects);
        var links = new LinkedHashSet<Link>();
        objects.stream().flatMap(object -> places.get(object).stream()).distinct().sorted(Comparator.comparing(Place::toString)).forEach(place -> {
            var own = objects.stream().filter(object -> places.get(object).contains(place)).toList();
            of(place).load(own);
            own.forEach(object -> of(place).statements(object).forEach((profile, statements) -> statements.stream().filter(t -> t.getObject().isURI() && ownership.isLink(t.getPredicate()))
                    .forEach(t -> links.add(new Link(place, profile, t)))));
        });
        data.keySet().stream().sorted(Comparator.comparing(Place::toString)).forEach(place -> {
            // Very many objects can use a base voltage. The service reads only the users that cannot use the object at its place.
            var others = objects.stream().filter(object -> isCrossing(place, object)).toList();
            if (!others.isEmpty()) {
                of(place).uses(others).forEach(use -> links.add(new Link(place, use.profile(), use.link())));
            }
        });
        locate(links.stream().map(link -> link.triple().getObject()).collect(Collectors.toSet()));
        var crossing = links.stream().filter(link -> isCrossing(link.place(), link.triple().getObject())).toList();
        return new Found(commit, describe(crossing.subList(0, Math.min(maximum, crossing.size()))), crossing.size(), isLimited);
    }

    private List<OpenLink> describe(List<Link> links) {
        var result = new ArrayList<OpenLink>();
        links.stream().collect(Collectors.groupingBy(link -> places.get(link.triple().getObject()).iterator().next(), Collectors.mapping(link -> link.triple().getObject(), Collectors.toSet())))
                .forEach((place, objects) -> of(place).load(objects));
        var wholes = links.stream().collect(Collectors.groupingBy(Link::place, Collectors.mapping(link -> link.triple().getSubject(), Collectors.toSet()))).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, item -> of(item.getKey()).wholes(item.getValue(), node -> false)));
        for (var link : links) {
            var triple = link.triple();
            var own = of(link.place());
            var item = own.item(triple.getSubject());
            var graph = data.get(link.place()).stream().map(WorkingData::part).filter(part -> part.profile().equals(link.profile())).map(part -> part.model().toString()).findFirst().orElseThrow();
            result.add(new OpenLink(item.object(), item.type(), item.name(), own.equipment(triple.getSubject(), wholes.get(link.place())), triple.getPredicate().toString(),
                    triple.getObject().toString(), of(places.get(triple.getObject()).iterator().next()).name(triple.getObject()), graph));
        }
        return result;
    }
}
