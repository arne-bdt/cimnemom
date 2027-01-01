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
     * @param workflow the title of the workflow
     * @param name     the name of the workflow. Its permissions apply.
     * @param hash     the hash of the definition, or null for a run from before the permissions of workflows
     * @param person   the person who started or continued the run
     * @param starter  the login name of the person who started the run, or null without a login
     * @param work     what the attempt before this one stored, or null
     */
    record Attempt(UUID token, long run, UUID runId, String dataset, String branch, String source, JsonNode study, String workflow, String name, String hash, Definition.Step step, int round, int number,
                   Map<String, JsonNode> inputs, Person person, String starter, UUID input, JsonNode work) {

        /** The person who gave the inputs. "Continue" does not change this. */
        String author() {
            return starter == null ? person.name() : starter;
        }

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

        /**
         * Test if this attempt still has the step. While the database does not answer, nobody can take the step. Then this waits.
         *
         * @throws InterruptedException if a different attempt has the step, or if the run ended
         */
        void check() throws InterruptedException;

        /** Store the identifiers of the work before it starts. A later attempt and the close of the step need them. This waits for the database. */
        void save(UUID input, JsonNode work) throws InterruptedException;

        /**
         * Change other tables of the service in one transaction, if this attempt still has the step. Until the end of the transaction, no
         * different attempt can start. Thus an old attempt cannot change them late. The action must stay in its thread.
         */
        void protect(Runnable action);

        /** A text for the page of the run. It can also tell why the step waits. */
        default void progress(String text) {
            progress(text, null, null);
        }

        /** The same with the number of complete parts, for example 14 of 24 scenario times. */
        void progress(String text, Integer done, Integer total);
    }

    /** Do one attempt. An exception is a technical failure. */
    Report execute(Call call) throws Exception;

    /**
     * Open the operation of a step that ended. After this, no old attempt can save.
     *
     * @return the commit of the step, if it was faster
     */
    Optional<UUID> open(String dataset, String operation, int attempt);

    /**
     * Do the actions that follow a commit. A person or a time limit ended the step after its commit, but before these actions. They can occur
     * two times.
     */
    void complete(Call call, UUID commit) throws Exception;

    /** Test if the same action can be successful later, for example because the store does not answer. */
    boolean isTemporary(Exception error);

    /** Delete the temporary branch and stop the calculation of an old attempt. An error has no effect. */
    void clean(String dataset, JsonNode work);
}
