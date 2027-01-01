package io.github.arnebdt.cimnemom.core.server;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.api.NewStudy;
import io.github.arnebdt.cimnemom.core.api.NotSaved;
import io.github.arnebdt.cimnemom.core.api.Part;
import io.github.arnebdt.cimnemom.core.api.Period;
import io.github.arnebdt.cimnemom.core.api.Preview;
import io.github.arnebdt.cimnemom.core.grid.Answers.PreviewAnswer;
import io.github.arnebdt.cimnemom.core.grid.CallerGrids;
import io.github.arnebdt.cimnemom.core.grid.CallerGrids.Saved;
import io.github.arnebdt.cimnemom.core.grid.GridDraft;
import io.github.arnebdt.cimnemom.core.grid.GridSystem;
import io.github.arnebdt.cimnemom.core.grid.GridView;
import io.github.arnebdt.cimnemom.core.grid.PreviewView;
import io.github.arnebdt.cimnemom.core.grid.Problem;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.WeakHashMap;
import org.apache.jena.graph.NodeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Unsaved changes: edit, undo, preview, decide and save. */
@RestController
@RequestMapping("/api/drafts")
class DraftController {

    record StudyForm(String title, Instant from, Instant until, ZoneId zone) {

        NewStudy study() {
            Form.require("title", title);
            Form.require("zone", zone);
            return new NewStudy(title, Form.period(from, until), zone, null);
        }
    }

    record Start(GridRef grid, StudyForm study) {
    }

    record DraftLine(UUID id, GridRef of, GridRef grid) {

        static DraftLine of(GridDraft draft) {
            return new DraftLine(draft.id(), draft.study().ref(), draft.after().ref());
        }
    }

    record Edit(Part part, Instant from, Instant until, String object, String property, List<String> values) {
    }

    record Undo(UUID change) {
    }

    record Decision(int preview, int conflict, boolean mine) {
    }

    record Save(String text, int preview) {
    }

    record NumberedPreview(int number, boolean canSave, @JsonUnwrapped PreviewAnswer preview) {
    }

    record NotSavedAnswer(String code, Map<String, String> values, NumberedPreview preview) {
    }

    private record Shown(int number, Preview preview) {
    }

    private final GridSystem system;
    private final Options options;
    /** The last preview that the person saw of each draft. */
    private final Map<GridDraft, Shown> shown = new WeakHashMap<>();

    DraftController(GridSystem system, Options options) {
        this.system = system;
        this.options = options;
    }

    @PostMapping
    DraftLine start(CallerGrids grids, @RequestBody Start start) {
        if (start.grid() == null == (start.study() == null)) {
            throw new Problem("wrong-request", Map.of("field", "grid"));
        }
        return DraftLine.of(start.grid() != null ? grids.change(start.grid()) : grids.change(start.study().study()));
    }

    @GetMapping
    List<DraftLine> drafts(CallerGrids grids) {
        return grids.drafts().stream().map(DraftLine::of).toList();
    }

    @DeleteMapping("/{id}")
    void end(CallerGrids grids, @PathVariable UUID id) {
        grids.draft(id).close();
    }

    @PostMapping("/{id}/edits")
    void edit(CallerGrids grids, @PathVariable UUID id, @RequestBody Edit edit) {
        Form.require("part", edit.part());
        Form.require("object", edit.object());
        Form.require("property", edit.property());
        Form.require("values", edit.values());
        var period = Form.period(edit.from(), edit.until());
        var draft = grids.draft(id);
        new GridView(draft.after(), period.from()).set(draft, edit.part(), period, NodeFactory.createURI(edit.object()), NodeFactory.createURI(edit.property()), edit.values());
    }

    @PostMapping("/{id}/undo")
    void undo(CallerGrids grids, @PathVariable UUID id, @RequestBody Undo undo) {
        Form.require("change", undo.change());
        grids.draft(id).undo(undo.change());
    }

    @GetMapping("/{id}/preview")
    NumberedPreview preview(CallerGrids grids, @PathVariable UUID id) {
        var draft = grids.draft(id);
        return show(draft, draft.preview());
    }

    private NumberedPreview show(GridDraft draft, Preview preview) {
        Shown next;
        synchronized (shown) {
            var last = shown.get(draft);
            next = new Shown(last == null ? 1 : last.preview() == preview ? last.number() : last.number() + 1, preview);
            shown.put(draft, next);
        }
        var answer = new PreviewView(draft.before(), draft.after(), options.answer().objects()).answer(preview, system.checks().required());
        return new NumberedPreview(next.number(), draft.canSave(preview), answer);
    }

    private Preview shown(GridDraft draft, int number) {
        synchronized (shown) {
            var last = shown.get(draft);
            if (last == null || last.number() != number) {
                throw new Problem("outdated-preview", Map.of());
            }
            return last.preview();
        }
    }

    @PostMapping("/{id}/decisions")
    void decide(CallerGrids grids, @PathVariable UUID id, @RequestBody Decision decision) {
        var draft = grids.draft(id);
        var conflicts = shown(draft, decision.preview()).conflicts();
        if (decision.conflict() < 0 || decision.conflict() >= conflicts.size()) {
            throw new Problem("wrong-request", Map.of("field", "conflict"));
        }
        draft.decide(conflicts.get(decision.conflict()), decision.mine());
    }

    @PostMapping("/{id}/save")
    ResponseEntity<Object> save(CallerGrids grids, @PathVariable UUID id, @RequestBody Save save) {
        Form.require("text", save.text());
        // The first request possibly succeeded, and only its answer got lost.
        var saved = grids.saved(id);
        if (saved.isPresent()) {
            return ResponseEntity.ok(saved.get());
        }
        var draft = grids.draft(id);
        try {
            var change = draft.save(save.text(), shown(draft, save.preview()));
            return ResponseEntity.ok(new Saved(draft.study().ref(), change));
        } catch (NotSaved e) {
            return ResponseEntity.status(409).body(new NotSavedAnswer("not-saved", Map.of("reason", e.getMessage()), show(draft, e.preview())));
        } catch (NoSuchElementException e) {
            // A second request with the same draft was faster.
            return ResponseEntity.ok(grids.saved(id).orElseThrow(() -> e));
        }
    }
}
