package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.model.Study;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.workflow.Work.Attempt;
import io.github.arnebdt.cimnemom.nmm.workflow.Work.Call;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Operation;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Reads the input of a step, and saves its result one time only. */
// [impl->dsn~workflow-step-sequence~2]
@Component
class StepData {

    private static final Duration PAUSE = Duration.ofSeconds(1);

    /**
     * @param commit     the commit of the step, or null if nothing changed
     * @param isComplete false if the actions after the commit are possibly missing
     */
    record Saved(UUID commit, boolean isComplete) {
    }

    private final StoreClient store;
    private final SavedCommits saved;
    private final WorkerLimits limits;

    StepData(StoreClient store, SavedCommits saved, NmmSettings settings) {
        this.limits = WorkflowEngine.limitsOf(settings.engine());
        this.store = store;
        this.saved = saved;
    }

    /** After this, no older attempt can save. */
    Optional<UUID> open(Attempt attempt) {
        return open(attempt.dataset(), attempt.operation(), attempt.number());
    }

    Optional<UUID> open(String dataset, String operation, int attempt) {
        return store.open(dataset, new Operation(operation, attempt));
    }

    static Operation operation(Attempt attempt) {
        return new Operation(attempt.operation(), attempt.number());
    }

    /** The newest commit of the branch. The step can depend on it, because it cannot disappear. */
    // [impl->dsn~workflow-saved~2]
    UUID newest(Call call) throws InterruptedException {
        var attempt = call.attempt();
        while (true) {
            var commit = store.head(attempt.dataset(), attempt.branch());
            if (waitFor(call, attempt.dataset(), commit)) {
                call.save(commit, null);
                return commit;
            }
        }
    }

    /** @return false if the commit does not exist */
    // [impl->dsn~workflow-saved~2]
    boolean waitFor(Call call, String dataset, UUID commit) throws InterruptedException {
        for (boolean isFirst = true; ; isFirst = false) {
            switch (saved.state(dataset, commit)) {
                case SAVED -> {
                    return true;
                }
                case LOST -> {
                    return false;
                }
                case WAITING -> {
                    if (isFirst) {
                        call.progress("The server saves the data.");
                    }
                    Thread.sleep(PAUSE);
                    call.check();
                }
            }
        }
    }

    /**
     * Do a change with the operation of the step. If the store or the database gives no answer, only the operation tells if there is a commit. Then the
     * same attempt sends the change again, because its result still exists. Thus a calculation does not start again.
     *
     * @param change makes the change. The result is null if nothing changed.
     */
    Saved save(Call call, Supplier<UUID> change) throws InterruptedException {
        boolean isUnknown = false;
        for (int failures = 0; ; ) {
            call.check();
            try {
                if (isUnknown) {
                    var found = open(call.attempt());
                    if (found.isPresent()) {
                        return new Saved(found.get(), false);
                    }
                }
                var commit = change.get();
                if (commit != null || !isUnknown) {
                    return new Saved(commit, true);
                }
                // The first request was only slow, and thus the second one had nothing to do.
                return open(call.attempt()).map(found -> new Saved(found, false)).orElse(new Saved(null, true));
            } catch (RuntimeException e) {
                // The attempt can have an end during a request.
                call.check();
                if (!Failures.isTemporary(e) && !(isUnknown && Failures.isOldAttempt(e))) {
                    throw e;
                }
            }
            isUnknown = true;
            call.progress("The store or the database does not answer. The server searches for the commit and tries again.");
            Thread.sleep(limits.pauseBefore(++failures));
        }
    }

    /** The scenario times of the study. At each of them, a different set of inputs applies. */
    // [impl->dsn~workflow-tasks~3]
    List<Instant> times(Contexts contexts, Attempt attempt, UUID commit, List<String> authorities) {
        var study = Study.of(attempt.dataset(), store.graphOrEmpty(attempt.dataset(), commit, Study.GRAPH));
        return contexts.inputTimes(attempt.dataset(), commit, authorities, study.start(), study.end());
    }

    /** The parameters for a module. All of them are texts. */
    static Map<String, String> parameters(Attempt attempt) {
        return attempt.step().parameters().entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> Definition.value(entry.getValue(), attempt.inputs()).asString()));
    }

    /** Somebody can delete the dataset, or its last commits, after the end of a run. */
    boolean exists(String dataset, UUID commit) {
        try {
            store.commit(dataset, commit);
            return true;
        } catch (StoreException e) {
            if (e.status() == 404) {
                return false;
            }
            throw e;
        }
    }

    /** The commit has the person of the start as its author, and it names the workflow and the step. */
    static Commit.Info info(Attempt attempt, String text) {
        return new Commit.Info(attempt.author(), text + " (" + origin(attempt) + ")");
    }

    static String origin(Attempt attempt) {
        return "workflow " + attempt.workflow() + ", run " + attempt.runId() + ", step " + attempt.step().id()
                + (Objects.equals(attempt.person().name(), attempt.author()) ? "" : ", continued by " + attempt.person().name());
    }
}
