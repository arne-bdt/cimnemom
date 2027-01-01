package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Change;
import io.github.arnebdt.cimnemom.core.api.Grid;
import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.grid.Answers.EntryAnswer;
import io.github.arnebdt.cimnemom.core.store.Difference;
import io.github.arnebdt.cimnemom.core.store.Entries;
import io.github.arnebdt.cimnemom.core.store.Entry;
import io.github.arnebdt.cimnemom.core.store.SavedChange;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.core.DatasetGraph;
import org.apache.jena.sparql.core.DatasetGraphFactory;

/** A list of entries after the filter of {@link Access}. Its graphs are already in the store, also for an unsaved change. */
public final class SavedGrid implements Grid {

    /** The authority of all schemas. A schema is an entry, thus each state knows the schemas of its data. */
    public static final String SCHEMA = "schema";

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

    /** The address of exactly this state. */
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

    public List<EntryAnswer> entries() {
        return entries.all().stream().map(entry -> new EntryAnswer(Access.part(entry.part()), entry.from(), entry.until(), entry.version())).toList();
    }

    Entries list() {
        return entries;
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

    /** What is different in the other grid, with one item for each part and period. */
    List<PartDifference> compare(SavedGrid other) {
        return Stream.concat(entries.parts().keySet().stream(), other.entries.parts().keySet().stream()).distinct().sorted().parallel()
                .flatMap(part -> Entries.differences(part, entries, other.entries).stream()).map(this::difference).flatMap(Optional::stream).toList();
    }

    /** Two versions can have equal content, for example if a person changed a value and then changed it back. This is no difference. */
    private Optional<PartDifference> difference(Entries.Place place) {
        var from = graph(place.versions().getFirst());
        var to = graph(place.versions().getLast());
        // A new part can have a million statements, and nobody needs a copy of them.
        var difference = place.versions().contains(null) ? new Difference(to, from) : Difference.between(from, to);
        return difference.isEmpty() && !place.versions().contains(null) ? Optional.empty()
                : Optional.of(new PartDifference(Access.part(place.part()), new Period(place.from(), place.until()), difference.added(), difference.removed()));
    }

    private Stream<SavedChange> changes() {
        return system.store().changes(study.id()).stream().filter(change -> change.number() <= number);
    }

    /** The changes until this state. The newest one is the first one. */
    public List<Change> history() {
        return changes().map(access::visible).flatMap(Optional::stream).toList();
    }

    @Override
    public Optional<Change> lastChange(Node object, Node property) {
        var present = values(entries, object, property);
        // Only a change of a part with the value can be the one. This leaves out most of a long history.
        var parts = entries.all().stream().filter(entry -> graph(entry.version()).contains(object, property, Node.ANY)).map(Entry::part).collect(Collectors.toSet());
        for (var change : changes().filter(change -> parts.isEmpty() || change.parts().stream().anyMatch(parts::contains)).toList()) {
            var state = system.store().state(study.id(), change.number() - 1).entries();
            var older = access.visible(time == null ? state : state.at(time));
            if (!values(older, object, property).equals(present)) {
                return values(older, object, Node.ANY).isEmpty() ? Optional.empty() : access.visible(change);
            }
        }
        return Optional.empty();
    }

    private Set<Triple> values(Entries list, Node object, Node property) {
        var values = new HashSet<Triple>();
        list.all().stream().map(Entry::version).distinct().forEach(version -> graph(version).stream(object, property, Node.ANY).forEach(values::add));
        return values;
    }
}
