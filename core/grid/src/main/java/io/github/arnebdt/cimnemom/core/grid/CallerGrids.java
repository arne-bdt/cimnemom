package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Change;
import io.github.arnebdt.cimnemom.core.api.Draft;
import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.api.Grids;
import io.github.arnebdt.cimnemom.core.api.NewProject;
import io.github.arnebdt.cimnemom.core.api.NewStudy;
import io.github.arnebdt.cimnemom.core.store.State;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

/** Everything that one person or one component can see and change. */
public final class CallerGrids implements Grids {

    static final String EARLIER = "earlier:";
    static final String UNSAVED = "unsaved:";

    /** A study, and its last change that the caller can see. */
    public record StudyLine(Study study, Optional<Change> changed) {
    }

    /** A change, and the address of the grid that has it. */
    public record Saved(GridRef grid, Change change) {
    }

    private final GridSystem system;
    private final Access access;

    CallerGrids(GridSystem system, Access access) {
        this.system = system;
        this.access = access;
    }

    public String who() {
        return access.who();
    }

    public List<StudyLine> studies() {
        return system.studies().stream().sorted(Comparator.comparing(Study::title))
                .map(study -> new StudyLine(study, system.store().changes(study.id()).stream().map(access::visible).flatMap(Optional::stream).findFirst())).toList();
    }

    @Override
    public SavedGrid open(GridRef ref) {
        var id = id(ref);
        if (ref.text().startsWith(Study.START)) {
            return grid(system.study(id), system.store().newest(id));
        }
        if (ref.text().startsWith(UNSAVED)) {
            return draft(id).after();
        }
        var change = system.store().change(id).filter(found -> access.visible(found).isPresent()).orElseThrow(NoSuchElementException::new);
        return grid(system.study(change.history()), system.store().state(change.history(), change.number()));
    }

    private static UUID id(GridRef ref) {
        var text = ref.text();
        try {
            if (List.of(Study.START, EARLIER, UNSAVED).contains(text.substring(0, text.indexOf(':') + 1))) {
                return UUID.fromString(text.substring(text.indexOf(':') + 1));
            }
        } catch (IllegalArgumentException e) {
            // The next line gives the same answer for all incorrect addresses.
        }
        throw new NoSuchElementException(text);
    }

    private SavedGrid grid(Study study, State state) {
        return new SavedGrid(system, access, study, state.number(), access.visible(state.entries()), null, null);
    }

    @Override
    public GridDraft change(GridRef ref) {
        return change(ref, UUID.randomUUID());
    }

    @Override
    public Draft change(NewProject project) {
        throw new UnsupportedOperationException("Projects come with step 2");
    }

    @Override
    public GridDraft change(NewStudy study) {
        return change(study, UUID.randomUUID());
    }

    /** @param id the identifier of the draft and of its change. A repeated job uses the same one */
    public GridDraft change(GridRef ref, UUID id) {
        if (!ref.text().startsWith(Study.START)) {
            throw new Problem("only-the-newest-state", Map.of("grid", ref.text()));
        }
        return system.add(new GridDraft(system, access, id, system.study(id(ref)), false));
    }

    public GridDraft change(NewStudy study, UUID id) {
        if (study.origin() != null) {
            throw new UnsupportedOperationException("The copy of a study comes with part B of the trial");
        }
        return system.add(new GridDraft(system, access, id, new Study(UUID.randomUUID(), study.title(), study.period(), study.zone()), true));
    }

    /** @throws NoSuchElementException if it ended, or if it belongs to a different person */
    public GridDraft draft(UUID id) {
        return system.draft(id).filter(draft -> draft.who().equals(who())).orElseThrow(NoSuchElementException::new);
    }

    public List<GridDraft> drafts() {
        return system.drafts().filter(draft -> draft.who().equals(who())).toList();
    }

    /** The change of a draft that this person already saved. A repeated request needs it, also after a restart. */
    public Optional<Saved> saved(UUID draft) {
        return system.store().change(draft).filter(change -> change.who().equals(who())).flatMap(change -> access.visible(change).map(seen -> new Saved(system.study(change.history()).ref(), seen)));
    }

    /** Null if this person cannot see the change. */
    Saved visible(io.github.arnebdt.cimnemom.core.store.Change change) {
        return access.visible(change).map(seen -> new Saved(system.study(change.history()).ref(), seen)).orElse(null);
    }
}
