package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Change;
import io.github.arnebdt.cimnemom.core.api.Conflict;
import io.github.arnebdt.cimnemom.core.api.Draft;
import io.github.arnebdt.cimnemom.core.api.Grid;
import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.api.NotSaved;
import io.github.arnebdt.cimnemom.core.api.Part;
import io.github.arnebdt.cimnemom.core.api.Period;
import io.github.arnebdt.cimnemom.core.api.Preview;
import io.github.arnebdt.cimnemom.core.store.Difference;
import io.github.arnebdt.cimnemom.core.store.Entries;
import io.github.arnebdt.cimnemom.core.store.Entry;
import io.github.arnebdt.cimnemom.core.store.Merge;
import io.github.arnebdt.cimnemom.core.store.NewVersion;
import io.github.arnebdt.cimnemom.core.store.OutdatedException;
import io.github.arnebdt.cimnemom.core.store.State;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.apache.jena.graph.Graph;

/**
 * An unsaved change. It is a list of steps, and each step is the difference between two lists of entries. The steps apply to the newest saved state,
 * so the preview always contains the changes that other people saved after the start of this draft.
 *
 * <p>The identifier of the draft is also the identifier of its change. Thus a repeated save cannot save two times.
 */
public final class GridDraft implements Draft {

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
    private final Map<io.github.arnebdt.cimnemom.core.store.Conflict, Boolean> decisions = new HashMap<>();
    private final List<Rows> rows = new ArrayList<>();
    /** All versions that this draft wrote. The end of the draft deletes those that no saved state names. */
    private final Set<UUID> written = new HashSet<>();
    private final boolean isNew;
    private Result result;
    private Preview preview;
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

    @Override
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

    @Override
    public SavedGrid before() {
        return before(result());
    }

    private SavedGrid before(Result present) {
        return new SavedGrid(system, access, study, present.saved().number(), access.visible(present.saved().entries()), null, null);
    }

    @Override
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
                merge.conflicts().forEach(conflict -> conflicts.add(new Conflict(Access.part(conflict.part()), new Period(conflict.from(), conflict.until()), conflict.subject(),
                        conflict.predicate(), conflict.base(), conflict.now(), conflict.mine())));
            }
            result = new Result(newest, after, List.copyOf(conflicts));
        }
        return result;
    }

    private void write(NewVersion version) {
        written.add(version.id());
        system.store().write(version);
    }

    /** What the person sees is the start of the next edit. Thus, one step remains, and it starts from the newest state. */
    private synchronized void change(UnaryOperator<Entries> edit) {
        var present = result();
        if (!present.conflicts().isEmpty()) {
            throw new Problem("decide-first", Map.of());
        }
        var after = edit.apply(present.after());
        steps.clear();
        decisions.clear();
        steps.add(new Step(present.saved().entries(), after));
        result = null;
    }

    @Override
    public void edit(Part part, Period period, Graph added, Graph removed) {
        var name = Access.name(part);
        var difference = new Difference(added, removed);
        change(entries -> {
            var old = entries.of(name).stream().filter(entry -> entry.from().isBefore(period.until()) && entry.until().isAfter(period.from())).toList();
            if (old.isEmpty()) {
                return entries.with(new Entry(name, period.from(), period.until(), version(name, added, Set.of(), null)));
            }
            var result = entries;
            for (var entry : old) {
                result = result.with(new Entry(name, later(entry.from(), period.from()), entry.until().isBefore(period.until()) ? entry.until() : period.until(),
                        version(name, difference.applyTo(system.store().graph(entry.version())), Set.of(), entry.version())));
            }
            return result;
        });
    }

    private static Instant later(Instant one, Instant other) {
        return one.isAfter(other) ? one : other;
    }

    @Override
    public void replace(Part part, Period period, Graph content, Set<UUID> inputs) {
        var name = Access.name(part);
        change(entries -> {
            var old = entries.of(name);
            // The version before this time is probably similar, and the one after it is the next choice.
            var similar = old.stream().filter(entry -> entry.from().isBefore(period.until())).reduce((one, other) -> other).or(() -> old.stream().findFirst()).map(Entry::version).orElse(null);
            return entries.with(new Entry(name, period.from(), period.until(), version(name, content, inputs, similar)));
        });
    }

    /** The old version stays if the content is the same, so a repeated import changes nothing. */
    private UUID version(String part, Graph content, Set<UUID> inputs, UUID similar) {
        if (similar != null && inputs.isEmpty() && Difference.between(system.store().graph(similar), content).isEmpty()) {
            return similar;
        }
        var version = new NewVersion(UUID.randomUUID(), part, content, inputs, similar);
        write(version);
        return version.id();
    }

    @Override
    public void remove(Part part, Period period) {
        change(entries -> entries.without(Access.name(part), period.from(), period.until()));
    }

    @Override
    public void apply(Grid from, Grid to) {
        step(((SavedGrid) from).list(), ((SavedGrid) to).list());
    }

    private synchronized void step(Entries from, Entries to) {
        steps.add(new Step(from, to));
        result = null;
    }

    /** Take back a saved change of this study, without the later changes. */
    public void undo(UUID change) {
        var undone = system.store().change(change).filter(found -> found.history().equals(study.id()) && access.visible(found).isPresent()).orElseThrow(NoSuchElementException::new);
        step(access.visible(system.store().state(study.id(), undone.number()).entries()), access.visible(system.store().state(study.id(), undone.number() - 1).entries()));
    }

    /** Save these rows together with the change. */
    public synchronized void add(Rows more) {
        rows.add(more);
    }

    @Override
    public synchronized Preview preview() {
        var present = result();
        if (preview == null) {
            var before = before(present);
            var after = after(present);
            var changes = before.compare(after);
            preview = new Preview(changes, present.conflicts(), system.checks().examine(before, after, changes));
        }
        return preview;
    }

    @Override
    public synchronized void decide(Conflict conflict, boolean mine) {
        decisions.put(new io.github.arnebdt.cimnemom.core.store.Conflict(Access.name(conflict.part()), conflict.period().from(), conflict.period().until(), conflict.object(),
                conflict.property(), conflict.before(), conflict.saved(), conflict.mine()), mine);
        result = null;
    }

    /** @param seen null if a program accepts each change of the preview */
    @Override
    public synchronized Change save(String text, Preview seen) throws NotSaved {
        for (int i = 0; saved == null && i < system.settings().repetitions(); i++) {
            var present = result();
            var reason = reason(preview(), seen);
            if (reason != null) {
                throw new NotSaved(reason, preview());
            }
            access.requireChange(present.saved().entries(), present.after());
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

    /** @return false if a save with this preview would stop */
    public boolean canSave(Preview present) {
        return reason(present, null) == null;
    }

    /** Why a save with this preview must stop, or null. */
    private String reason(Preview present, Preview seen) {
        if (!present.conflicts().isEmpty()) {
            return "conflicts";
        }
        if (system.checks().required().stream().anyMatch(present.findings()::containsKey)) {
            return "required-check";
        }
        if (seen != null && !present.findings().entrySet().stream().allMatch(check -> seen.findings().getOrDefault(check.getKey(), List.of()).containsAll(check.getValue()))) {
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
