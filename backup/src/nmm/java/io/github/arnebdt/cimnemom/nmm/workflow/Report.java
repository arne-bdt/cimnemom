package io.github.arnebdt.cimnemom.nmm.workflow;

import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * The end of one attempt.
 *
 * @param result only numbers and names, no data of the grid
 * @param commit the commit of the step, or null
 * @param isOpen true if each user of the run can read the message. The text of a module, of a validation or of the store can name data.
 */
// [impl->dsn~workflow-leases~2]
record Report(Kind kind, JsonNode result, UUID commit, String message, boolean isOpen) {

    /** This member of a result tells that the workflow could not read all data. It names no data. Thus all users of the run can see it. */
    static final String LIMITED = "limited";

    /** This member of a result contains the name of the answer of a check. The definition contains its title for persons. */
    // [impl->dsn~workflow-checks~1]
    static final String ANSWER = "answer";

    enum Kind {
        DONE,
        /** The answer is a failure. A repetition has no use. */
        RESULT,
        /** A repetition can help. It counts as an attempt. */
        TECHNICAL,
        /** The work got lost, because a program stopped. */
        INTERRUPTED,
        /** The database or the store did not answer the engine. This does not count. */
        UNAVAILABLE
    }

    static Report done(JsonNode result, UUID commit) {
        return new Report(Kind.DONE, result, commit, null, true);
    }

    /** A failure whose text is only for users who can read all data. */
    static Report failed(Kind kind, String message) {
        return failed(kind, null, message);
    }

    static Report failed(Kind kind, JsonNode result, String message) {
        return new Report(kind, result, null, message, false);
    }

    /** A failure with a text of the engine. It names no data. */
    static Report known(Kind kind, String message) {
        return new Report(kind, null, null, message, true);
    }
}
