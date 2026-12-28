package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.calculation.Calculations;
import io.github.arnebdt.cimnemom.nmm.workflow.Report.Kind;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** Selects the task of a step, and does it with the permissions of the person. */
// [impl->dsn~workflow-tasks~1]
// [impl->dsn~workflow-rights~1]
@Component
class Tasks implements Work {

    private final Users users;
    private final StepData data;
    private final CopyTask copy;
    private final ValidateTask validate;
    private final ModuleTask module;
    private final Calculations calculations;

    Tasks(Users users, StepData data, CopyTask copy, ValidateTask validate, ModuleTask module, Calculations calculations) {
        this.users = users;
        this.data = data;
        this.copy = copy;
        this.validate = validate;
        this.module = module;
        this.calculations = calculations;
    }

    @Override
    public Report execute(Call call) throws Exception {
        var person = call.attempt().person();
        if (person.isLocal() && users.hasLogin()) {
            return Report.failed(Kind.RESULT, "Somebody started this run without a login, and the server has a login now. Continue the run with your own permissions.");
        }
        try {
            return Users.callAs(person.user(), () -> executeAsPerson(call));
        } catch (InterruptedException | DatabaseException e) {
            throw e;
        } catch (Exception e) {
            // The HTTP client gives a different exception if somebody interrupts this thread.
            call.check();
            return Failures.report(e);
        }
    }

    // [impl->dsn~workflow-step-sequence~1]
    private Report executeAsPerson(Call call) throws Exception {
        var attempt = call.attempt();
        // The service reads the table of the permissions again for each action. The roles are from the start of the run.
        if (!users.current().has(Right.EDIT)) {
            return Report.failed(Kind.RESULT, attempt.person().name() + " does not have the right " + Right.EDIT + ".");
        }
        var task = switch (attempt.step().task()) {
            case Definition.COPY -> copy;
            case Definition.VALIDATE -> validate;
            default -> module;
        };
        var found = data.open(attempt);
        if (attempt.work() != null) {
            clean(attempt.dataset(), attempt.work());
        }
        return found.isPresent() ? task.complete(call, found.get()) : task.execute(call);
    }

    @Override
    public Optional<UUID> open(String dataset, String operation, int attempt) {
        return data.open(dataset, operation, attempt);
    }

    @Override
    public void clean(String dataset, JsonNode work) {
        calculations.clean(dataset, ModuleTask.Kept.of(work).traces());
    }
}
