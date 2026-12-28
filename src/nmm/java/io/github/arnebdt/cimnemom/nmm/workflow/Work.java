package io.github.arnebdt.cimnemom.nmm.workflow;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** The work of the steps. The engine knows no task, no store and no module. It uses only this interface. */
interface Work {

    /**
     * One attempt of a step.
     *
     * @param work what the attempt before this one stored, or null
     */
    record Attempt(UUID token, long run, UUID runId, String dataset, String branch, String source, JsonNode scenario, String workflow, Definition.Step step, int round, int number,
                   Map<String, JsonNode> inputs, Person person, UUID input, JsonNode work) {

        /** The name of the change in the store. It is the same for all attempts. */
        String operation() {
            return operation(runId, step.id(), round);
        }

        static String operation(UUID run, String step, int round) {
            return "workflow/" + run + "/" + step + "/" + round;
        }
    }

    /** The connection of a task to its attempt. */
    interface Call {

        Attempt attempt();

        /** False if a different attempt can have the step now. */
        boolean isValid();

        /** @throws InterruptedException if a different attempt can have the step now */
        default void check() throws InterruptedException {
            if (!isValid() || Thread.interrupted()) {
                throw new InterruptedException("The attempt is not valid now.");
            }
        }

        /** Store the identifiers of the work before it starts. A later attempt and the close of the step need them. */
        void save(UUID input, JsonNode work) throws InterruptedException;

        /** A text for the page of the run. It can also tell why the step waits. */
        void progress(String text);
    }

    /** Do one attempt. An exception is a technical failure. */
    Report execute(Call call) throws Exception;

    /**
     * Open the operation of a step that ended. After this, no old attempt can save.
     *
     * @return the commit of the step, if it was faster
     */
    Optional<UUID> open(String dataset, String operation, int attempt);

    /** Delete the temporary branch and stop the calculation of an old attempt. An error has no effect. */
    void clean(String dataset, JsonNode work);
}
