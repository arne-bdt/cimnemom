package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets.RuleSet;
import io.github.arnebdt.cimnemom.nmm.validation.Gates;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Status;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationScopes;
import io.github.arnebdt.cimnemom.nmm.validation.Validations;
import io.github.arnebdt.cimnemom.nmm.workflow.Report.Kind;
import io.github.arnebdt.cimnemom.nmm.workflow.Work.Call;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Examines the data with one rule set. */
// [impl->dsn~workflow-tasks~1]
@Component
class ValidateTask implements Task {

    private static final int MAX_NAMES = 3;

    private final Validations validations;
    private final ValidationScopes scopes;
    private final Gates gates;
    private final StepData data;
    private final Users users;

    ValidateTask(Validations validations, ValidationScopes scopes, Gates gates, StepData data, Users users) {
        this.users = users;
        this.validations = validations;
        this.scopes = scopes;
        this.gates = gates;
        this.data = data;
    }

    @Override
    public Report execute(Call call) throws Exception {
        var attempt = call.attempt();
        var dataset = attempt.dataset();
        var step = attempt.step();
        var commit = data.newest(call);
        var rules = validations.rules(dataset, commit).get(Definition.value(step.parameters().get("ruleSet"), attempt.inputs()).asString());
        var unknown = validations.unknownShapes(dataset, commit, rules);
        if (!unknown.isEmpty()) {
            return Report.failed(Kind.RESULT, "The dataset has no shapes with the name " + String.join(", ", unknown) + ".");
        }
        var authorities = Definition.texts(step.authorities(), attempt.inputs());
        // The background knows no user. Thus select here only the data that the person can read, as for a validation without a workflow.
        var readable = scopes.readable(dataset, commit, users.forReading(dataset));
        var parts = readable.scopes().stream().filter(scope -> authorities.isEmpty() || scope.mas().stream().anyMatch(authorities::contains)).toList();
        var absent = authorities.stream().filter(authority -> parts.stream().noneMatch(scope -> scope.mas().contains(authority))).toList();
        if (parts.isEmpty() || !absent.isEmpty()) {
            return Report.failed(Kind.RESULT, absent.isEmpty() ? "The branch " + attempt.branch() + " has no data of a grid that the person of the run can read."
                    : "There is no data of " + String.join(", ", absent) + " that the person of the run can read.");
        }
        var missing = gates.missing(dataset, commit, parts, rules);
        if (!missing.isEmpty() && !users.canReadAll(dataset)) {
            return Report.failed(Kind.RESULT, "Data that the rule set " + rules.name() + " needs is missing.");
        }
        if (!missing.isEmpty()) {
            return Report.failed(Kind.RESULT, "Data that the rule set " + rules.name() + " needs is missing: "
                    + missing.stream().limit(MAX_NAMES).collect(Collectors.joining("; ")) + (missing.size() > MAX_NAMES ? "; and more" : "") + ".");
        }
        var started = new CopyOnWriteArrayList<UUID>();
        try {
            return report(rules, readable.isLimited(), await(call, validations.complete(dataset, commit, attempt.branch(), parts, rules, StepData.info(attempt, "").author(), started::add)));
        } finally {
            // After a success, none of them waits.
            validations.withdraw(dataset, started);
        }
    }

    /** One thread waits for all validations. A week with quarter hours has hundreds of them. */
    private static List<ValidationLog.Report> await(Call call, List<CompletableFuture<ValidationLog.Report>> ends) throws Exception {
        var all = CompletableFuture.allOf(ends.toArray(CompletableFuture[]::new));
        for (long before = -1; ; ) {
            long done = ends.stream().filter(Future::isDone).count();
            if (done != before) {
                call.progress(done + " of " + ends.size() + " validations are complete.");
                before = done;
            }
            try {
                all.get(2, TimeUnit.SECONDS);
                return ends.stream().map(CompletableFuture::join).toList();
            } catch (TimeoutException e) {
                call.check();
            }
        }
    }

    /** The texts contain no numbers of the results, because not each user can read all data. */
    private static Report report(RuleSet rules, boolean isLimited, List<ValidationLog.Report> reports) {
        // The reason of an error can be a stop of the store or of the database. The text of the report does not tell it.
        var incomplete = reports.stream().filter(report -> report.hasError() || !List.of(Status.CONFORMS, Status.VIOLATIONS, Status.NOTHING).contains(report.status())).findFirst();
        if (incomplete.isPresent()) {
            var message = incomplete.get().message();
            return Report.failed(Kind.INTERRUPTED, "A validation gave no complete report" + (message == null ? "." : ": " + message));
        }
        var result = result(reports);
        if (isLimited) {
            result.put(Report.LIMITED, true);
        }
        if (reports.stream().anyMatch(report -> report.status() == Status.VIOLATIONS)) {
            return Report.failed(Kind.RESULT, result, "The data does not agree with the rule set " + rules.name() + ".");
        }
        var without = reports.stream().filter(report -> report.status() == Status.NOTHING).count();
        if (without == reports.size() || rules.gate() && without > 0) {
            return Report.failed(Kind.RESULT, result, "The rule set " + rules.name() + " has no shapes for " + (without == reports.size() ? "this data." : "a part of this data."));
        }
        return Report.done(result, null);
    }

    private static ObjectNode result(List<ValidationLog.Report> reports) {
        return JsonMapper.shared().createObjectNode().put("validations", reports.size())
                .put("violations", reports.stream().mapToInt(ValidationLog.Report::violations).sum())
                .put("warnings", reports.stream().mapToInt(ValidationLog.Report::warnings).sum())
                .put("infos", reports.stream().mapToInt(ValidationLog.Report::infos).sum());
    }
}
