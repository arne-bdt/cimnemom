package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.data.Database.DatabaseException;
import io.github.arnebdt.cimnemom.nmm.access.User;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.calculation.Calculations;
import io.github.arnebdt.cimnemom.nmm.workflow.Report.Kind;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** Selects the task of a step, and does it with the permissions of the workflow. */
// [impl->dsn~workflow-tasks~3]
// [impl->dsn~workflow-rights~3]
@Component
class Tasks implements Work {

    private static final String WITHOUT_LOGIN = "Somebody started this run without a login, and the server has a login now. Continue the run after the workflow has its permissions.";

    private final Users users;
    private final WorkflowRights rights;
    private final StepData data;
    private final CopyTask copy;
    private final ValidateTask validate;
    private final ModuleTask module;
    private final CheckTask check;
    private final Calculations calculations;

    Tasks(Users users, WorkflowRights rights, StepData data, CopyTask copy, ValidateTask validate, ModuleTask module, CheckTask check, Calculations calculations) {
        this.users = users;
        this.rights = rights;
        this.data = data;
        this.copy = copy;
        this.validate = validate;
        this.module = module;
        this.check = check;
        this.calculations = calculations;
    }

    @Override
    public Report execute(Call call) throws Exception {
        var attempt = call.attempt();
        if (attempt.person().isLocal() && users.hasLogin()) {
            return Report.known(Kind.RESULT, WITHOUT_LOGIN);
        }
        try {
            // The service reads the permissions of the workflow again for each action.
            var problem = rights.problem(attempt);
            return problem != null ? Report.known(Kind.RESULT, problem) : Users.callAs(user(attempt), () -> executeAsWorkflow(call));
        } catch (InterruptedException | DatabaseException e) {
            throw e;
        } catch (Exception e) {
            // The HTTP client gives a different exception if somebody interrupts this thread.
            call.check();
            return Failures.report(e);
        }
    }

    /** The workflow does the work, and the person is only the author. Thus a person cannot approve the own changes with a workflow. */
    // [impl->dsn~workflow-rights~3]
    private User user(Work.Attempt attempt) {
        return User.ofWorkflow(attempt.name(), attempt.author(), attempt.person().isLocal() || !users.hasLogin());
    }

    // [impl->dsn~workflow-step-sequence~2]
    private Report executeAsWorkflow(Call call) throws Exception {
        var attempt = call.attempt();
        var found = data.open(attempt);
        if (attempt.work() != null) {
            clean(attempt.dataset(), attempt.work());
        }
        return found.isPresent() ? task(attempt).complete(call, found.get()) : task(attempt).execute(call);
    }

    private Task task(Attempt attempt) {
        return switch (attempt.step().task()) {
            case Definition.COPY -> copy;
            case Definition.VALIDATE -> validate;
            default -> attempt.step().isCheck() ? check : module;
        };
    }

    // [impl->dsn~workflow-cancel~2]
    @Override
    public void complete(Call call, UUID commit) throws Exception {
        var attempt = call.attempt();
        if (attempt.person().isLocal() && users.hasLogin()) {
            throw new VersionException(Code.FORBIDDEN, WITHOUT_LOGIN);
        }
        Users.callAs(user(attempt), () -> data.exists(attempt.dataset(), commit) ? task(attempt).complete(call, commit) : null);
    }

    @Override
    public boolean isTemporary(Exception error) {
        return Failures.isTemporary(error);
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
