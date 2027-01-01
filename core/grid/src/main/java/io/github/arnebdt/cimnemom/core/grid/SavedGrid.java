package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Change;
import io.github.arnebdt.cimnemom.core.api.Difference;
import io.github.arnebdt.cimnemom.core.api.Entry;
import io.github.arnebdt.cimnemom.core.api.Grid;
import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.api.Part;
import io.github.arnebdt.cimnemom.core.api.Period;
import io.github.arnebdt.cimnemom.core.store.Entries;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.sparql.graph.GraphFactory;

/** A list of entries after the filter of {@link Access}. Its graphs are already in the store, also for an unsaved change. */
public final class SavedGrid implements Grid {

    /** The authority of all schemas. A schema is an entry, thus each state knows the schemas of its data. */
    public static final String SCHEMA = "schema";

    /** The versions of one part in one period. One of them can be null. */
    private record Place(Period period, UUID from, UUID to) {
    }

    private final GridSystem system;
    private final Access access;
    private final Study study;
    /** The last change that can be a part of this grid. */
    private final int number;
    private final Entries entries;
    /** Null for all times. */
    private final Instant time;
    /** Null for a saved state. */
    private final UUID draft;

    SavedGrid(GridSystem system, Access access, Study study, int number, Entries entries, Instant time, UUID draft) {
        this.system = system;
        this.access = access;
        this.study = study;
        this.number = number;
        this.entries = entries;
        this.time = time;
        this.draft = draft;
    }

    @Override
    public GridRef ref() {
        if (draft != null) {
            return GridDraft.ref(draft);
        }
        // The caller sees no difference between a hidden change and the visible one before it.
        return history().stream().findFirst().map(change -> new GridRef(CallerGrids.EARLIER + change.id())).orElse(study.ref());
    }

    public Study study() {
        return study;
    }

    @Override
    public List<Entry> entries() {
        return entries.all().stream().map(entry -> new Entry(Access.part(entry.part()), new Period(entry.from(), entry.until()), entry.version())).toList();
    }

    Entries list() {
        return entries;
    }

    @Override
    public Set<UUID> inputs(Entry result) {
        throw new UnsupportedOperationException("The results of calculations come with part B of the trial");
    }

    @Override
    public SavedGrid at(Instant moment) {
        return new SavedGrid(system, access, study, number, entries.at(moment), moment, draft);
    }

    Graph graph(UUID version) {
        return version == null ? Graph.emptyGraph : system.store().graph(version);
    }

    /** The schema of each profile. */
    public Map<String, Schema> schemas() {
        var schemas = new TreeMap<String, Schema>();
        entries().stream().filter(entry -> entry.part().authority().equals(SCHEMA)).forEach(entry -> schemas.put(entry.part().profile(), system.schema(entry.version())));
        return schemas;
    }

    @Override
    public DatasetGraph data() {
        var data = DatasetGraphFactory.createGeneral();
        entries.all().forEach(entry -> data.addGraph(NodeFactory.createURI("urn:uuid:" + entry.version()), graph(entry.version())));
        return data;
    }

    @Override
    public List<Difference> compare(Grid other) {
        var to = ((SavedGrid) other).entries;
        return Stream.concat(entries.parts().keySet().stream(), to.parts().keySet().stream()).distinct().sorted().parallel()
                .flatMap(part -> places(entries.of(part), to.of(part)).stream().map(place -> difference(Access.part(part), place)).flatMap(Optional::stream)).toList();
    }

    /** Two versions can have equal content, for example if a person changed a value and then changed it back. This is no difference. */
    private Optional<Difference> difference(Part part, Place place) {
        if (place.from() == null || place.to() == null) {
            // A new part can have a million statements, and nobody needs a copy of them.
            return Optional.of(new Difference(part, place.period(), graph(place.to()), graph(place.from())));
        }
        var difference = io.github.arnebdt.cimnemom.core.store.Difference.between(graph(place.from()), graph(place.to()));
        return difference.added().isEmpty() && difference.removed().isEmpty() ? Optional.empty() : Optional.of(new Difference(part, place.period(), difference.added(), difference.removed()));
    }

    /** The periods with different versions in the two lists. */
    private static List<Place> places(List<io.github.arnebdt.cimnemom.core.store.Entry> one, List<io.github.arnebdt.cimnemom.core.store.Entry> other) {
        var places = new ArrayList<Place>();
        if (one.equals(other)) {
            return places;
        }
        var times = new TreeSet<Instant>();
        Stream.of(one, other).flatMap(List::stream).forEach(entry -> times.addAll(List.of(entry.from(), entry.until())));
        for (var start : times.headSet(times.last())) {
            var next = new Place(new Period(start, times.higher(start)), version(one, start), version(other, start));
            if (Objects.equals(next.from(), next.to())) {
                continue;
            }
            var last = places.isEmpty() ? null : places.getLast();
            if (last != null && last.period().until().equals(start) && Objects.equals(last.from(), next.from()) && Objects.equals(last.to(), next.to())) {
                places.set(places.size() - 1, new Place(new Period(last.period().from(), next.period().until()), next.from(), next.to()));
            } else {
                places.add(next);
            }
        }
        return places;
    }

    private static UUID version(List<io.github.arnebdt.cimnemom.core.store.Entry> entries, Instant time) {
        return entries.stream().filter(entry -> !entry.from().isAfter(time) && entry.until().isAfter(time)).findFirst().map(entry -> entry.version()).orElse(null);
    }

    private Stream<io.github.arnebdt.cimnemom.core.store.Change> changes() {
        return system.store().changes(study.id()).stream().filter(change -> change.number() <= number);
    }

    @Override
    public List<Change> history() {
        return changes().map(access::visible).flatMap(Optional::stream).toList();
    }

    @Override
    public Optional<Change> lastChange(Node object, Node property) {
        var present = values(entries, object, property);
        for (var change : changes().toList()) {
            var older = system.store().state(study.id(), change.number() - 1).entries();
            var before = values(access.visible(time == null ? older : older.at(time)), object, property);
            if (!before.equals(present)) {
                return before.isEmpty() ? Optional.empty() : access.visible(change);
            }
        }
        return Optional.empty();
    }

    private Set<Triple> values(Entries list, Node object, Node property) {
        var values = new HashSet<Triple>();
        list.all().stream().map(entry -> entry.version()).distinct().forEach(version -> graph(version).stream(object, property, Node.ANY).forEach(values::add));
        return values;
    }

    /** An empty graph for the statements of a small change. */
    static Graph newGraph() {
        return GraphFactory.createDefaultGraph();
    }
}
