package io.github.arnebdt.cimnemom.core.server;

import io.github.arnebdt.cimnemom.core.api.Change;
import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.api.Part;
import io.github.arnebdt.cimnemom.core.grid.Answers.ObjectAnswer;
import io.github.arnebdt.cimnemom.core.grid.Answers.ObjectList;
import io.github.arnebdt.cimnemom.core.grid.Answers.TypeCount;
import io.github.arnebdt.cimnemom.core.grid.CallerGrids;
import io.github.arnebdt.cimnemom.core.grid.GridView;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.jena.graph.NodeFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Shows grids. */
@RestController
@RequestMapping("/api/grids")
class GridController {

    record Line(GridRef ref, String title, Instant from, Instant until, ZoneId zone, Change changed) {
    }

    record EntryLine(Part part, Instant from, Instant until, UUID version) {
    }

    record GridAnswer(GridRef state, String title, Instant from, Instant until, ZoneId zone, List<EntryLine> entries) {
    }

    private final Options options;

    GridController(Options options) {
        this.options = options;
    }

    @GetMapping
    List<Line> studies(CallerGrids grids) {
        return grids.studies().stream().map(line -> new Line(line.study().ref(), line.study().title(), line.study().period().from(), line.study().period().until(), line.study().zone(),
                line.changed().orElse(null))).toList();
    }

    @GetMapping("/{ref}")
    GridAnswer grid(CallerGrids grids, @PathVariable GridRef ref) {
        var grid = grids.open(ref);
        var study = grid.study();
        return new GridAnswer(grid.ref(), study.title(), study.period().from(), study.period().until(), study.zone(),
                grid.entries().stream().map(entry -> new EntryLine(entry.part(), entry.period().from(), entry.period().until(), entry.version())).toList());
    }

    @GetMapping("/{ref}/types")
    List<TypeCount> types(CallerGrids grids, @PathVariable GridRef ref, @RequestParam Instant at) {
        return new GridView(grids.open(ref), at).types();
    }

    @GetMapping("/{ref}/objects")
    ObjectList objects(CallerGrids grids, @PathVariable GridRef ref, @RequestParam Instant at, @RequestParam(required = false) String type, @RequestParam(required = false) String text,
            @RequestParam(required = false) String to, @RequestParam(defaultValue = "0") int offset) {
        return new GridView(grids.open(ref), at).objects(type, text, to == null ? null : NodeFactory.createURI(to), Math.max(0, offset), options.answer().objects());
    }

    @GetMapping("/{ref}/values")
    Map<String, Map<String, String>> values(CallerGrids grids, @PathVariable GridRef ref, @RequestParam Instant at, @RequestParam List<String> property) {
        return new GridView(grids.open(ref), at).values(property);
    }

    @GetMapping("/{ref}/object")
    ObjectAnswer object(CallerGrids grids, @PathVariable GridRef ref, @RequestParam Instant at, @RequestParam String id) {
        return new GridView(grids.open(ref), at).object(NodeFactory.createURI(id));
    }

    @GetMapping("/{ref}/history")
    List<Change> history(CallerGrids grids, @PathVariable GridRef ref) {
        return grids.open(ref).history();
    }
}
