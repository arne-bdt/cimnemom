package io.github.arnebdt.cimnemom.nmm.workflow;

import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * The end of one attempt.
 *
 * @param result only numbers and names, no data of the grid
 * @param commit the commit of the step, or null
 */
// [impl->dsn~workflow-leases~1]
record Report(Kind kind, JsonNode result, UUID commit, String message) {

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
        return new Report(Kind.DONE, result, commit, null);
    }

    static Report failed(Kind kind, String message) {
        return new Report(kind, null, null, message);
    }
}
