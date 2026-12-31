package io.github.arnebdt.cimnemom.nmm.context;

import io.github.arnebdt.cimnemom.nmm.model.Part.Kind;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData.Link;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;

/**
 * The boundaries and the common data of a commit. The scenario time selects their version, and not the header of their user. Common data
 * with links to grids is an exception: it belongs to exactly these grids. An object is only for one thread.
 */
// [impl->dsn~shared-versions~1]
public final class SharedVersions {

    /** All versions, by their series. */
    private final Map<String, List<WorkingData>> series;
    /** The series of the models that a known version replaces. */
    private final Map<String, String> replaced = new HashMap<>();
    /** The series of the graphs in links, or an empty text for a grid. Very many links name the same few boundaries. */
    private final Map<Node, String> linked = new HashMap<>();
    private final Map<Valid, Optional<WorkingData>> valid = new HashMap<>();
    private final Map<WorkingData, Map<Instant, List<WorkingData>>> used = new IdentityHashMap<>();
    private final Dependencies dependencies;
    private final Collection<String> users;

    private record Valid(String series, Instant time) {
    }

    /**
     * @param newest all working data of the commit
     * @param users  the profiles of grid data whose unknown models are usually boundaries or common data
     */
    public SharedVersions(Collection<WorkingData> newest, Dependencies dependencies, Collection<String> users) {
        this.dependencies = dependencies;
        this.users = users;
        this.series = newest.stream().filter(data -> data.part().kind() != Kind.GRID && !dependencies.isForGrids(data))
                .collect(Collectors.groupingBy(data -> data.part().series(), TreeMap::new, Collectors.toList()));
        series.forEach((name, versions) -> versions.stream().filter(data -> data.form().previous() != null)
                .forEach(data -> data.info().find(Node.ANY, data.form().previous(), Node.ANY).forEach(t -> replaced.putIfAbsent(t.getObject().toString(), name))));
    }

    /** Test if the scenario time selects the version of the linked data. */
    public boolean contains(Link link) {
        return !seriesOf(link).isEmpty();
    }

    private String seriesOf(Link link) {
        return linked.computeIfAbsent(link.graph(), graph -> link.part().kind() != Kind.GRID && series.containsKey(link.part().series()) ? link.part().series() : "");
    }

    /** The version of a series that is valid at a time, or null. The first version also applies to all times before its start. */
    public WorkingData at(String name, Instant time) {
        return valid.computeIfAbsent(new Valid(name, time), key -> series.getOrDefault(name, List.of()).stream()
                .filter(data -> time == null || data.end() == null || data.end().isAfter(time)).max(TimeSlots.best(time))).orElse(null);
    }

    /** The valid version of each series. */
    public List<WorkingData> at(Instant time) {
        return series.keySet().stream().map(name -> at(name, time)).filter(Objects::nonNull).toList();
    }

    /**
     * The valid data that takes the place of a model that the server does not know. Nobody can read the purpose of such a model. But a known
     * version can tell that it replaces the model. For all other models, the user of the model decides.
     *
     * @return an empty list if the model is missing
     */
    public List<WorkingData> inPlaceOf(WorkingData user, String model, Instant time) {
        var name = replaced.get(model);
        if (name != null) {
            return Stream.ofNullable(at(name, time)).toList();
        }
        if (user.part().kind() == Kind.COMMON || user.part().kind() == Kind.GRID && !users.contains(user.part().profile())) {
            return List.of();
        }
        var named = named(user, time);
        var others = at(time).stream().filter(data -> !named.contains(data) && !data.part().series().equals(user.part().series())).toList();
        boolean hasBoundary = user.part().kind() == Kind.BOUNDARY || Stream.concat(named.stream(), others.stream()).anyMatch(data -> data.part().kind() == Kind.BOUNDARY);
        return hasBoundary ? others : List.of();
    }

    /** The models that some data needs and that nothing replaces. */
    public List<String> missing(WorkingData user, Instant time) {
        return dependencies.unknown(user).stream().filter(model -> inPlaceOf(user, model, time).isEmpty()).toList();
    }

    /** The boundaries and the common data that some data uses at a time. */
    public List<WorkingData> usedBy(WorkingData user, Instant time) {
        return used.computeIfAbsent(user, data -> new HashMap<>()).computeIfAbsent(time, at -> {
            var found = new LinkedHashSet<>(named(user, at));
            dependencies.unknown(user).forEach(model -> found.addAll(inPlaceOf(user, model, at)));
            return List.copyOf(found);
        });
    }

    private List<WorkingData> named(WorkingData user, Instant time) {
        return dependencies.links(user).stream().map(this::seriesOf).filter(name -> !name.isEmpty()).map(name -> at(name, time)).filter(Objects::nonNull).toList();
    }
}
