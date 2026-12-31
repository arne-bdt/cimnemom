package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.move.CrossingLinks;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest;
import io.github.arnebdt.cimnemom.nmm.move.Moves;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.version.Commit;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Moves objects between authorities, boundaries and common data. */
// [impl->dsn~move-interface~6]
@RestController
class MoveController {

    private final Moves moves;
    private final StoreClient store;

    MoveController(Moves moves, StoreClient store) {
        this.moves = moves;
        this.store = store;
    }

    private static ContextRequest context(HttpServletRequest request) {
        return ContextRequest.of(ContextRequest.parameters(request.getQueryString()));
    }

    @Needs(Right.READ)
    @GetMapping("/{dataset}/moves/targets")
    ResponseEntity<List<Moves.Target>> targets(@PathVariable String dataset, HttpServletRequest request) {
        var commit = store.resolve(dataset, context(request).selector());
        return ResponseEntity.ok().eTag("\"" + commit + "\"").body(moves.targets(dataset, commit));
    }

    /** The preview changes nothing. Thus a user who can only read can also use it. */
    @Needs(Right.READ)
    @PostMapping("/{dataset}/moves/preview")
    ResponseEntity<MovePreview> preview(@PathVariable String dataset, @RequestBody MoveRequest move, HttpServletRequest request) {
        var preview = moves.preview(dataset, context(request), move);
        return ResponseEntity.ok().eTag("\"" + preview.commit() + "\"").body(preview);
    }

    /** The objects whose links a user wants to see. */
    record LinkRequest(List<String> objects) {
    }

    // [impl->dsn~move-open-links~1]
    @Needs(Right.READ)
    @PostMapping("/{dataset}/moves/links")
    ResponseEntity<CrossingLinks.Found> links(@PathVariable String dataset, @RequestBody LinkRequest links, HttpServletRequest request) {
        var found = moves.links(dataset, context(request), MoveRequest.objects(links.objects()));
        return ResponseEntity.ok().eTag("\"" + found.commit() + "\"").body(found);
    }

    @Needs(Right.EDIT)
    @PostMapping("/{dataset}/moves")
    ResponseEntity<Commit> move(@PathVariable String dataset, @RequestBody MoveRequest move, HttpServletRequest request) {
        return Requests.response(dataset, moves.move(dataset, Version.of(request), context(request), move));
    }
}
