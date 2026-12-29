package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.calculation.Calculations.Calculation;
import io.github.arnebdt.cimnemom.nmm.calculation.Calculations.Sign;
import io.github.arnebdt.cimnemom.nmm.calculation.Calculations.Traces;
import io.github.arnebdt.cimnemom.nmm.calculation.Calculations;
import io.github.arnebdt.cimnemom.nmm.calculation.ModuleClient;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.model.Scenario;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.workflow.Report.Kind;
import io.github.arnebdt.cimnemom.nmm.workflow.Work.Attempt;
import io.github.arnebdt.cimnemom.nmm.workflow.Work.Call;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Calculates all scenario times with a module, and merges the results. */
// [impl->dsn~workflow-tasks~1]
@Component
class ModuleTask implements Task {

    private static final String NOTHING = "NOTHING_TO_DO";

    /**
     * What the row of the step keeps.
     *
     * @param traces what a later attempt must delete and stop
     * @param result the numbers of the calculation, before the merge. If only the answer of the merge got lost, the step has them.
     */
    record Kept(Traces traces, JsonNode result) {

        static Kept of(JsonNode work) {
            return work == null ? null : JsonMapper.shared().treeToValue(work, Kept.class);
        }

        JsonNode json() {
            return JsonMapper.shared().valueToTree(this);
        }
    }

    private final Calculations calculations;
    private final Contexts contexts;
    private final ModelChanges changes;
    private final StoreClient store;
    private final StepData data;

    ModuleTask(Calculations calculations, Contexts contexts, ModelChanges changes, StoreClient store, StepData data) {
        this.calculations = calculations;
        this.contexts = contexts;
        this.changes = changes;
        this.store = store;
        this.data = data;
    }

    @Override
    public Report execute(Call call) throws Exception {
        var attempt = call.attempt();
        var step = attempt.step();
        var commit = data.newest(call);
        var request = request(attempt, commit);
        if (request.scenarioTimes().isEmpty()) {
            return Report.failed(Kind.RESULT, "The scenario has no data of the operation, for example load and generation, for this period.");
        }
        // An error in the selection is then an error of this step, and not of the module.
        contexts.resolveForModule(attempt.dataset(), new ContextRequest(new Selector(null, commit, null, null), request.authorities(), request.scenarioTimes().getFirst(), null, null, List.of()));
        var number = request.scenarioTimes().size();
        call.progress("Calculation of " + number + (number == 1 ? " scenario time" : " scenario times"));
        var kept = new Kept[1];
        var end = calculations.execute(attempt.dataset(), attempt.branch(), commit, request, "For the " + StepData.origin(attempt) + ": ", traces -> {
            kept[0] = new Kept(traces, null);
            call.save(commit, kept[0].json());
        });
        var calculation = end.calculation();
        var done = calculation.runs().stream().filter(run -> run.status() == ModuleClient.Status.DONE).count();
        var result = result(calculation, done);
        if (step.all() ? done < calculation.runs().size() : done == 0) {
            return failure(calculation, end.sign(), done, result);
        }
        if (calculation.branch() == null) {
            return Report.done(result, null);
        }
        call.save(commit, new Kept(kept[0].traces(), result).json());
        call.progress("The server saves the results.");
        return merge(call, calculation, result);
    }

    private Calculations.Request request(Attempt attempt, UUID commit) {
        var step = attempt.step();
        var scenario = Scenario.of(attempt.dataset(), store.graphOrEmpty(attempt.dataset(), commit, Scenario.GRAPH));
        var authorities = Definition.texts(step.authorities(), attempt.inputs());
        var times = contexts.inputTimes(attempt.dataset(), commit, authorities, scenario.start(), scenario.end());
        var results = Definition.texts(step.resultAuthority(), attempt.inputs());
        var authority = !results.isEmpty() ? results.getFirst() : authorities.size() == 1 ? authorities.getFirst() : null;
        var parameters = step.parameters().entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> Definition.value(entry.getValue(), attempt.inputs()).asString()));
        return new Calculations.Request(step.module(), ModuleClient.Function.valueOf(step.function()), authorities, times, authority, false, parameters);
    }

    /** The text of the module does not tell if a program stopped. The signs of the service tell it. */
    private static Report failure(Calculation calculation, Sign sign, long done, JsonNode result) {
        var runs = calculation.runs();
        if (calculation.status() == ModuleClient.Status.STOPPED) {
            return new Report(Kind.RESULT, result, null, "Somebody stopped the calculation.", true);
        }
        var problem = runs.stream().filter(run -> run.status() == ModuleClient.Status.FAILED).map(Calculations.Run::problem).filter(Objects::nonNull).findFirst().orElse("The module gave no reason.");
        var text = runs.size() == 1 ? problem : runs.size() - done + " of " + runs.size() + " scenario times have no result. The first reason: " + problem;
        return Report.failed(switch (sign) {
            case NONE -> Kind.RESULT;
            case STOP -> Kind.INTERRUPTED;
            case SILENCE -> Kind.TECHNICAL;
        }, result, text);
    }

    private Report merge(Call call, Calculation calculation, JsonNode result) throws InterruptedException {
        var attempt = call.attempt();
        var info = StepData.info(attempt, "Save the result of the step " + attempt.step().title());
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(VersionHeaders.AUTHOR, VersionHeaders.encode(info.author()));
        headers.set(VersionHeaders.MESSAGE, VersionHeaders.encode(info.message()));
        StepData.Saved saved;
        try {
            saved = data.save(call, () -> {
                var merged = changes.merge(attempt.dataset(), new ModelChanges.MergeRequest(attempt.branch(), calculation.branch(), null), null, headers, StepData.operation(attempt));
                return merged.result().equals(NOTHING) ? null : merged.commit().id();
            });
        } catch (StoreException e) {
            if (e.status() == 404 && isLost(attempt.dataset(), calculation.branch())) {
                return Report.known(Kind.INTERRUPTED, "The store stopped before the merge, and the temporary branch with the results disappeared.");
            }
            throw e;
        }
        if (saved.commit() != null && !saved.isComplete()) {
            changes.completeMerge(attempt.dataset(), attempt.branch(), calculation.commit(), saved.commit(), info.author());
        }
        calculations.deleteBranch(calculation.id());
        return Report.done(result, saved.commit());
    }

    private boolean isLost(String dataset, String branch) {
        try {
            store.head(dataset, branch);
            return false;
        } catch (StoreException e) {
            return e.status() == 404;
        }
    }

    @Override
    public Report complete(Call call, UUID commit) {
        var attempt = call.attempt();
        changes.completeMerge(attempt.dataset(), attempt.branch(), attempt.input(), commit, StepData.info(attempt, "").author());
        var kept = Kept.of(attempt.work());
        return Report.done(kept == null ? null : kept.result(), commit);
    }

    /** Only numbers. The complete report is in the calculation. */
    private static JsonNode result(Calculation calculation, long done) {
        var results = calculation.runs().stream().map(Calculations.Run::result).filter(Objects::nonNull).toList();
        var json = JsonMapper.shared().createObjectNode().put("times", calculation.runs().size()).put("calculated", done);
        var violations = results.stream().filter(result -> result.violations() != null).flatMap(result -> result.violations().stream()).toList();
        if (results.stream().anyMatch(result -> result.violations() != null)) {
            json.put("violatedLimits", violations.size());
        }
        violations.stream().filter(violation -> violation.kind().equals("OVERLOAD")).mapToDouble(ModuleClient.Violation::percent).max().ifPresent(value -> json.put("highestLoading", value));
        if (results.stream().anyMatch(result -> result.outages() != null)) {
            json.put("outagesWithProblem", results.stream().filter(result -> result.outages() != null).mapToInt(result -> result.outages().size()).sum());
        }
        if (results.stream().anyMatch(result -> result.capacities() != null)) {
            json.put("places", results.stream().filter(result -> result.capacities() != null).mapToInt(result -> result.capacities().size()).sum());
        }
        return json;
    }
}
