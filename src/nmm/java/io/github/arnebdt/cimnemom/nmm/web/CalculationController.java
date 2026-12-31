package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.calculation.Calculations;
import io.github.arnebdt.cimnemom.nmm.calculation.Calculations.Calculation;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Calculations with external modules. */
// [impl->dsn~calculation-interface~8]
@RestController
class CalculationController {

    /**
     * @param function      what the module calculates, or null for a power flow
     * @param authority     the authority of the result
     * @param scenarioTimes the times for a calculation of more than one time, or null
     */
    record Request(String module, ModuleClient.Function function, String authority, List<Instant> scenarioTimes, Boolean incomplete, Map<String, String> parameters) {
    }

    private final Calculations calculations;
    private final ModuleClient modules;
    private final Contexts contexts;
    private final StoreClient store;

    CalculationController(Calculations calculations, ModuleClient modules, Contexts contexts, StoreClient store) {
        this.calculations = calculations;
        this.modules = modules;
        this.contexts = contexts;
        this.store = store;
    }

    @Needs(Right.READ)
    @GetMapping("/modules")
    List<ModuleClient.Module> modules() {
        return modules.all();
    }

    /** The own calculations in all datasets. */
    @Needs(Right.READ)
    @GetMapping("/calculations")
    List<Calculations.Summary> overview() {
        return calculations.overview();
    }

    /** Start a calculation. The parameters of the address select the inputs, in the same way as for a context. */
    @Needs(Right.EDIT)
    @PostMapping("/{dataset}/calculations")
    ResponseEntity<Calculation> start(@PathVariable String dataset, @RequestBody Request body, HttpServletRequest request) {
        calculations.requireOperatingData(dataset);
        var context = ContextRequest.of(ContextRequest.parameters(request.getQueryString()));
        if (context.start() != null || context.version() != null || !context.models().isEmpty()) {
            throw new VersionException(Code.INVALID, "A calculation supports only the parameters mas and scenarioTime.");
        }
        var selector = Version.of(request).selector();
        var commit = store.resolve(dataset, selector);
        var times = new ArrayList<Instant>();
        if (body.scenarioTimes() == null || body.scenarioTimes().isEmpty()) {
            times.add(context.scenarioTime());
        } else if (context.scenarioTime() == null && !body.scenarioTimes().contains(null)) {
            times.addAll(new TreeSet<>(body.scenarioTimes()));
        } else {
            throw new VersionException(Code.INVALID, "Use the parameter scenarioTime for one time, or the member scenarioTimes for more than one.");
        }
        // The result of an earlier calculation can add the grids of other authorities to the context.
        var authority = body.authority() == null && context.authorities().size() == 1 ? context.authorities().getFirst() : body.authority();
        // An error in the selection is then an error of this request.
        contexts.resolveForModule(dataset, new ContextRequest(context.selector(), context.authorities(), times.getFirst(), null, null, List.of()));
        var calculation = calculations.start(dataset, selector.commit() == null && selector.tag() == null && selector.asOf() == null ? selector.branch() : null, commit,
                new Calculations.Request(body.module(), body.function() == null ? ModuleClient.Function.POWER_FLOW : body.function(), context.authorities(), times, authority, Boolean.TRUE.equals(body.incomplete()),
                        body.parameters() == null ? Map.of() : body.parameters()));
        return ResponseEntity.accepted().location(URI.create(StoreClient.path(dataset, "/calculations/" + calculation.id()))).body(calculation);
    }

    @Needs(Right.READ)
    @GetMapping("/{dataset}/calculations")
    List<Calculation> list(@PathVariable String dataset) {
        return calculations.list(dataset);
    }

    /** The parameter "after" contains the member "change" of the last answer. Then the answer waits some seconds for a new status. */
    @Needs(Right.READ)
    @GetMapping("/{dataset}/calculations/{id}")
    Calculation get(@PathVariable String dataset, @PathVariable UUID id, @RequestParam(required = false) Integer after) {
        return calculations.get(dataset, id, after);
    }

    /** Stop the calculation. Its entry stays, but not its stored results. */
    @Needs(Right.EDIT)
    @PostMapping("/{dataset}/calculations/{id}/stop")
    Calculation stop(@PathVariable String dataset, @PathVariable UUID id) {
        return calculations.stop(dataset, id);
    }

    /** Stop the calculation, and delete its entry and its results that nobody adopted. */
    @Needs(Right.EDIT)
    @DeleteMapping("/{dataset}/calculations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable String dataset, @PathVariable UUID id) {
        calculations.delete(dataset, id);
    }
}
