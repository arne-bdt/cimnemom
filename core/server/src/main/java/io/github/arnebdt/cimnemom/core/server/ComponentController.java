package io.github.arnebdt.cimnemom.core.server;

import io.github.arnebdt.cimnemom.core.grid.CallerGrids;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The installed components, with their pages and their own addresses. */
@RestController
@RequestMapping("/api/components")
class ComponentController {

    private final Components components;

    ComponentController(Components components) {
        this.components = components;
    }

    @GetMapping
    List<Components.Line> components() {
        return components.lines();
    }

    @GetMapping(path = "/{name}/ui.js", produces = "text/javascript;charset=UTF-8")
    byte[] page(@PathVariable String name) {
        return components.page(name);
    }

    @GetMapping("/{name}/{path}")
    Record answer(CallerGrids grids, @PathVariable String name, @PathVariable String path, @RequestParam Map<String, String> input) throws Exception {
        return components.answer(name + "/" + path, input, grids);
    }
}
