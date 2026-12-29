package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.scenario.ScenarioCopy;
import io.github.arnebdt.cimnemom.nmm.workflow.Report.Kind;
import io.github.arnebdt.cimnemom.nmm.workflow.Work.Attempt;
import io.github.arnebdt.cimnemom.nmm.workflow.Work.Call;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.Uuid7;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Copies the data into the new scenario. */
// [impl->dsn~workflow-tasks~1]
@Component
class CopyTask implements Task {

    /**
     * The values of the request for the scenario.
     *
     * @param commit the commit of the source from the start of the run
     * @param asOf   the time of the request, or null. Then the scenario contains no later knowledge.
     * @param author the name from the request. It applies only without a login.
     */
    record Values(ScenarioCopy.Request scenario, UUID commit, Instant asOf, String author, String message) {
    }

    private final ScenarioCopy copy;
    private final StepData data;

    CopyTask(ScenarioCopy copy, StepData data) {
        this.copy = copy;
        this.data = data;
    }

    private static Values values(Attempt attempt) {
        return JsonMapper.shared().treeToValue(attempt.scenario(), Values.class);
    }

    /** After "Continue", the permissions of a different person apply. Then this person is the author, and not the person of the start. */
    // [impl->dsn~workflow-rights~1]
    private static String author(Attempt attempt, Values values) {
        return attempt.person().isLocal() ? values.author() : attempt.person().name();
    }

    private ScenarioCopy.Prepared prepare(Attempt attempt, Values values, UUID id) {
        return copy.prepare(attempt.source(), new Selector(null, values.commit(), null, values.asOf()), values.commit(), values.scenario(), author(attempt, values), id);
    }

    @Override
    public Report execute(Call call) throws Exception {
        var attempt = call.attempt();
        if (attempt.scenario() == null) {
            // A person started the workflow in its scenario. Thus the data is there.
            return Report.done(null, null);
        }
        var values = values(attempt);
        if (!data.waitFor(call, attempt.source(), values.commit())) {
            return Report.failed(Kind.RESULT, "The commit " + values.commit() + " of the source does not exist now.");
        }
        call.save(values.commit(), null);
        var prepared = prepare(attempt, values, Uuid7.create(Instant.now()));
        var info = new Commit.Info(author(attempt, values), values.message() + " (" + StepData.origin(attempt) + ")");
        var saved = data.save(call, () -> {
            copy.make(prepared, info, StepData.operation(attempt), call::protect);
            return prepared.id();
        });
        if (!saved.isComplete()) {
            call.protect(() -> copy.complete(prepared));
        }
        return Report.done(null, saved.commit());
    }

    /** With the same identifier, the selection gives the same entries of the register again. */
    @Override
    public Report complete(Call call, UUID commit) {
        var attempt = call.attempt();
        var prepared = prepare(attempt, values(attempt), commit);
        call.protect(() -> copy.complete(prepared));
        return Report.done(null, commit);
    }
}
