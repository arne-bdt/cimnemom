package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.workflow.Work.Call;
import java.util.UUID;

/** The work of one kind of steps. It operates with the permissions of the workflow. */
// [impl->dsn~workflow-tasks~2]
interface Task {

    /** Do the step. No old attempt can save now, and its temporary data does not exist. */
    Report execute(Call call) throws Exception;

    /** An earlier attempt made the commit of the step. Do only the actions that follow it. */
    default Report complete(Call call, UUID commit) throws Exception {
        return Report.done(null, commit);
    }
}
