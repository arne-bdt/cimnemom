package io.github.arnebdt.cimnemom.powsybl;

import io.github.arnebdt.cimnemom.web.Errors;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** The interface that each module for calculations has. */
// [impl->dsn~calculation-module-interface~1]
@RestController
class CalculationController {

    /** What a client must know to use the module. */
    record Description(String title, String version, List<Parameters.Parameter> parameters) {
    }

    @RestControllerAdvice
    static class ServiceErrors extends Errors {
    }

    private final Calculations calculations;
    private final PowsyblSettings settings;

    CalculationController(Calculations calculations, PowsyblSettings settings) {
        this.calculations = calculations;
        this.settings = settings;
    }

    @GetMapping("/description")
    Description description() {
        return new Description("PowSyBl OpenLoadFlow", settings.version(), Parameters.descriptions());
    }

    @PutMapping("/calculations/{id}")
    ResponseEntity<Calculations.State> start(@PathVariable UUID id, @RequestBody Calculations.Request request) {
        return ResponseEntity.accepted().body(calculations.start(id, request));
    }

    /** @param after the status that the client knows. The answer waits for a different one. */
    @GetMapping("/calculations/{id}")
    Calculations.State get(@PathVariable UUID id, @RequestParam(required = false) Calculations.Status after) {
        return calculations.get(id, after);
    }
}
