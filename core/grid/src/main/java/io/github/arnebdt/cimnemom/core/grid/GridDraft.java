package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Change;
import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.api.Part;
import io.github.arnebdt.cimnemom.core.store.Conflict;
import io.github.arnebdt.cimnemom.core.store.Difference;
import io.github.arnebdt.cimnemom.core.store.Entries;
import io.github.arnebdt.cimnemom.core.store.Entry;
import io.github.arnebdt.cimnemom.core.store.NewVersion;
import io.github.arnebdt.cimnemom.core.store.OutdatedException;
import io.github.arnebdt.cimnemom.core.store.State;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.graph.GraphFactory;

/**
 * An unsaved change. It is a list of steps, and each step is the difference between two lists of entries. The steps apply to the newest saved state,
 * so the preview always contains the changes that other people saved after the start of this draft.
 *
 * <p>Only its owner can see it. The identifier of the draft is also the identifier of its change. Thus a repeated save cannot save two times.
 */
public final class GridDraft implements AutoCloseable {

    /** Rows of an other module that belong to the same transaction. */
    @FunctionalInterface
    public interface Rows {
        void write(Connection connection, UUID change) throws SQLException;
    }

    private record Step(Entries from, Entries to) {
    }

    /** The steps, applied to one saved state. Hidden parts are in these lists too, because the save must keep them. */
    private record Result(State saved, Entries after, List<Conflict> conflicts) {
    }

    private final GridSystem system;
    private final Access access;
    private final UUID id;
    private final Study study;
    private final List<Step> steps = new ArrayList<>();
    private final Map<Conflict, Boolean> decisions = new HashMap<>();
    private final List<Rows> rows = new ArrayList<>();
    /** All versions that this draft wrote. The end of the draft deletes those that no saved state names. */
    private final Set<UUID> written = new HashSet<>();
    private final boolean isNew;
    private Result result;
    private int previews;
    /** It belongs to the present result. */
    private Preview preview;
    /** The last preview that the person got, or null if the person changed something after it. */
    private Preview seen;
    private boolean isClosed;
    private Change saved;
    private volatile Instant used = Instant.now();

    GridDraft(GridSystem system, Access access, UUID id, Study study, boolean isNew) {
        this.system = system;
        this.access = access;
        this.id = id;
        this.study = study;
        this.isNew = isNew;
        if (isNew) {
            rows.add((connection, change) -> Tables.write(connection, study));
        }
    }

    public UUID id() {
        return id;
    }

    /** The address of the grid with this change. It exists also if the draft ended a moment ago. */
    public GridRef ref() {
        return ref(id);
    }

    static GridRef ref(UUID draft) {
        return new GridRef(CallerGrids.UNSAVED + draft);
    }

    public Study study() {
        return study;
    }

    String who() {
        return access.who();
    }

    Instant used() {
        return used;
    }

    /** The life of the draft starts again. */
    public void touch() {
        used = Instant.now();
    }

    public SavedGrid after() {
        return after(result());
    }

    private SavedGrid after(Result present) {
        return new SavedGrid(system, access, study, present.saved().number(), access.visible(present.after()), null, id);
    }

    private synchronized Result result() {
        if (isClosed) {
            throw new NoSuchElementException("The unsaved change ended");
        }
        touch();
        var newest = system.store().newest(study.id());
        if (result == null || result.saved().number() != newest.number()) {
            preview = null;
            var after = newest.entries();
            var conflicts = new ArrayList<Conflict>();
            for (var step : steps) {
                var merge = system.merge(step.from(), after, step.to(), decisions);
                merge.versions().forEach(this::write);
                after = merge.entries();
                conflicts.addAll(merge.conflicts());
            }
            result = new Result(newest, after, List.copyOf(conflicts));
        }
        return result;
    }

    private void write(NewVersion version) {
        written.add(version.id());
        system.store().write(version);
    }

    /** What the person sees is the start of the next step. */
    private Result start(Part part) {
        access.requireChange(Access.name(part));
        var present = result();
        if (!present.conflicts().isEmpty()) {
            throw new Problem("decide-first", Map.of());
        }
        return present;
    }

    /** Join all steps until now into one, which starts from the newest state. */
    private void restart(Result present, Entries after) {
        steps.clear();
        decisions.clear();
        steps.add(new Step(present.saved().entries(), after));
        isChanged();
    }

    /** The person must look at a new preview before the save. */
    private void isChanged() {
        result = null;
        seen = null;
    }

    /**
     * Give a property of an object new values in all entries of this period.
     *
     * @param old the values that the person saw, or null. If a different person changed them, there is a conflict. A program with null accepts all
     *            values
     */
    public synchronized void set(Part part, Period period, Node object, Node property, Collection<Node> values, Collection<Node> old) {
        var present = start(part);
        var name = Access.name(part);
        var next = with(present.after(), name, period, object, property, values);
        boolean isOwn = !statements(present.after(), name, period, object, property).equals(statements(present.saved().entries(), name, period, object, property));
        var before = old == null || isOwn ? present.after() : with(present.after(), name, period, object, property, old);
        if (before.equals(present.after())) {
            restart(present, next);
        } else {
            restart(present, present.after());
            steps.add(new Step(before, next));
        }
    }

    private static List<Entry> during(Entries entries, String part, Period period) {
        return entries.of(part).stream().filter(entry -> entry.from().isBefore(period.until()) && entry.until().isAfter(period.from())).toList();
    }

    private Set<Triple> statements(Entries entries, String part, Period period, Node object, Node property) {
        return during(entries, part, period).stream().flatMap(entry -> system.store().graph(entry.version()).stream(object, property, Node.ANY)).collect(Collectors.toSet());
    }

    private Entries with(Entries entries, String part, Period period, Node object, Node property, Collection<Node> values) {
        var result = entries;
        var old = during(entries, part, period);
        for (var entry : old) {
            var graph = system.store().graph(entry.version());
            if (!graph.contains(object, Node.ANY, Node.ANY)) {
                throw new NoSuchElementException(object.toString());
            }
            var removed = newGraph();
            graph.stream(object, property, Node.ANY).forEach(removed::add);
            var added = newGraph();
            values.forEach(value -> added.add(object, property, value));
            result = result.with(new Entry(part, entry.from().isAfter(period.from()) ? entry.from() : period.from(), entry.until().isBefore(period.until()) ? entry.until() : period.until(),
                    version(part, new Difference(added, removed).applyTo(graph), entry.version())));
        }
        if (old.isEmpty()) {
            throw new NoSuchElementException(object.toString());
        }
        return result;
    }

    private static Graph newGraph() {
        return GraphFactory.createDefaultGraph();
    }

    /** Replace the content of a part in this period. */
    public synchronized void replace(Part part, Period period, Graph content) {
        var present = start(part);
        var name = Access.name(part);
        var old = present.after().of(name);
        // The version before this time is probably similar, and the one after it is the next choice.
        var similar = old.stream().filter(entry -> entry.from().isBefore(period.until())).reduce((one, other) -> other).or(() -> old.stream().findFirst()).map(Entry::version).orElse(null);
        restart(present, present.after().with(new Entry(name, period.from(), period.until(), version(name, content, similar))));
    }

    /** The old version stays if the content is the same, so a repeated import changes nothing. */
    private UUID version(String part, Graph content, UUID similar) {
        if (similar != null && Difference.between(system.store().graph(similar), content).isEmpty()) {
            return similar;
        }
        var version = new NewVersion(UUID.randomUUID(), part, content, Set.of(), similar);
        write(version);
        return version.id();
    }

    /** Take back a saved change of this study, without the later changes. */
    public synchronized void undo(UUID change) {
        var undone = system.store().change(change).filter(found -> found.history().equals(study.id()) && access.visible(found).isPresent()).orElseThrow(NoSuchElementException::new);
        undone.parts().stream().filter(access::canRead).forEach(access::requireChange);
        steps.add(new Step(access.visible(system.store().state(study.id(), undone.number()).entries()), access.visible(system.store().state(study.id(), undone.number() - 1).entries())));
        isChanged();
    }

    /** Save these rows together with the change. */
    public synchronized void add(Rows more) {
        rows.add(more);
    }

    public synchronized Preview preview() {
        seen = examine();
        return seen;
    }

    private Preview examine() {
        var present = result();
        var required = system.checks().required();
        // The administrator can require a check after the last preview.
        if (preview == null || !preview.checks().stream().filter(Preview.Examined::required).map(Preview.Examined::check).toList().equals(required)) {
            var before = new SavedGrid(system, access, study, present.saved().number(), access.visible(present.saved().entries()), null, null);
            var after = after(present);
            var changes = before.compare(after);
            preview = new Preview(++previews, before, after, changes, present.conflicts(), system.checks().examine(before, after, changes, required));
        }
        return preview;
    }

    /**
     * @param number   the number of the preview with this conflict
     * @param conflict its position in the preview
     * @param mine     true for the value of this draft, false for the saved value
     */
    public synchronized void decide(int number, int conflict, boolean mine) {
        if (seen == null || seen.number() != number) {
            throw new Problem("outdated-preview", Map.of());
        }
        if (conflict < 0 || conflict >= seen.conflicts().size()) {
            throw new Problem("wrong-request", Map.of("field", "conflict"));
        }
        decisions.put(seen.conflicts().get(conflict), mine);
        isChanged();
    }

    /**
     * Save all of the draft or nothing.
     *
     * @param number the number of the preview that the person saw, or null if a program accepts each change of the preview
     * @throws NotSaved if the present preview has more to tell than this one, or if something prevents the save
     */
    public synchronized Change save(String text, Integer number) throws NotSaved {
        for (int i = 0; saved == null && i < system.settings().repetitions(); i++) {
            var present = result();
            var reason = reason(examine(), number);
            if (reason != null) {
                throw new NotSaved(reason, preview());
            }
            try {
                var change = system.store().save(present.saved(), present.after(), id, who(), text, connection -> {
                    for (var row : rows) {
                        row.write(connection, id);
                    }
                });
                saved = access.visible(change).orElseThrow();
                close();
                system.isSaved(study, change);
            } catch (OutdatedException e) {
                result = null;
            }
        }
        if (saved == null) {
            throw new NotSaved("busy", preview());
        }
        return saved;
    }

    /** Why the save must stop, or null. */
    private String reason(Preview present, Integer number) {
        if (!present.conflicts().isEmpty()) {
            return "conflicts";
        }
        if (present.checks().stream().anyMatch(check -> check.required() && !check.findings().isEmpty())) {
            return "required-check";
        }
        if (number != null && (seen == null || seen.number() != number || !seen.contains(present))) {
            return "new-preview";
        }
        return present.changes().isEmpty() && !isNew ? "no-changes" : null;
    }

    @Override
    public synchronized void close() {
        if (!isClosed) {
            isClosed = true;
            system.remove(this);
            system.store().delete(written);
        }
    }
}
