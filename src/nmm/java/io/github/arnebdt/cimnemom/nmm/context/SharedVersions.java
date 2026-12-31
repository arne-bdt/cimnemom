package io.github.arnebdt.cimnemom.nmm.context;

import io.github.arnebdt.cimnemom.nmm.model.Part.Kind;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData.Link;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.Dependencies;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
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
    /** The versions that the client selected, by their series. The time does not select these. */
    private final Map<String, WorkingData> requested = new HashMap<>();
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

    /** Use a version for all times, because the client selected it. Call this before all questions about versions. */
    void request(WorkingData data) {
        requested.put(data.part().series(), data);
    }

    /** The version of a series that is valid at a time, or null. A version that the client selected is always valid. */
    public WorkingData at(String name, Instant time) {
        var selected = requested.get(name);
        return selected != null ? selected : valid.computeIfAbsent(new Valid(name, time), key -> valid(series.getOrDefault(name, List.of()), time)).orElse(null);
    }

    /**
     * The version of one series that is valid at a time. This is the version with the last start. The first version also applies to all times
     * before its start. After the end of a version, no earlier or later version takes its place.
     */
    public static Optional<WorkingData> valid(Collection<WorkingData> versions, Instant time) {
        return versions.stream().max(TimeSlots.best(time)).filter(data -> time == null || data.end() == null || data.end().isAfter(time));
    }

    /** The times at which a version starts or ends. */
    Stream<Instant> changes() {
        return series.values().stream().flatMap(List::stream).flatMap(data -> Stream.of(Optional.ofNullable(data.start()), Optional.ofNullable(data.end()))).flatMap(Optional::stream);
    }

    /** The valid version of each series. */
    public List<WorkingData> at(Instant time) {
        return series.keySet().stream().map(name -> at(name, time)).filter(Objects::nonNull).toList();
    }

    /**
     * The valid data that takes the place of a model that the server does not know. Nobody can read the purpose of such a model. But a known
     * version can tell that it replaces the model. For all other models, the user of the model decides. Grid data then also needs a valid
     * boundary that it does not name.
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
        boolean hasBoundary = user.part().kind() == Kind.BOUNDARY || others.stream().anyMatch(data -> data.part().kind() == Kind.BOUNDARY);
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

    /**
     * The boundaries and the common data that some data uses at a time, directly or through other data.
     *
     * @param newest all working data of the commit
     */
    Collection<WorkingData> below(Collection<WorkingData> users, Map<Node, WorkingData> newest, Instant time) {
        var found = new LinkedHashSet<WorkingData>();
        var done = Collections.<WorkingData>newSetFromMap(new IdentityHashMap<>());
        var next = new ArrayDeque<>(users);
        while (!next.isEmpty()) {
            var data = next.pop();
            if (done.add(data)) {
                var others = usedBy(data, time);
                found.addAll(others);
                next.addAll(others);
                dependencies.links(data).stream().filter(link -> !contains(link)).map(link -> newest.get(link.graph())).filter(Objects::nonNull).forEach(next::add);
            }
        }
        return found;
    }

    private List<WorkingData> named(WorkingData user, Instant time) {
        return dependencies.links(user).stream().map(this::seriesOf).filter(name -> !name.isEmpty()).map(name -> at(name, time)).filter(Objects::nonNull).toList();
    }
}
