package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import java.time.Duration;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Tells if a commit can disappear, because the store saves an import in the background. */
// [impl->dsn~workflow-saved~2]
@Component
class SavedCommits {

    enum State { SAVED, WAITING, LOST }

    private final SavingImports imports;

    SavedCommits(SavingImports imports) {
        this.imports = imports;
    }

    /** This does not wait for the save, because the step must also examine if somebody stopped its run. */
    State state(String dataset, UUID commit) {
        try {
            return switch (imports.state(dataset, commit, null, Duration.ZERO).state()) {
                case SAVED -> State.SAVED;
                case SAVING -> State.WAITING;
                case FAILED -> State.LOST;
            };
        } catch (StoreException e) {
            if (e.status() == 404) {
                return State.LOST;
            }
            throw e;
        }
    }
}
