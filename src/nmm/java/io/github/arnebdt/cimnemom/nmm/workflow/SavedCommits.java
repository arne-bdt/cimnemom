package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Tells if a commit can disappear. Only this class changes if the store learns to save data in the background. */
// [impl->dsn~workflow-saved~1]
@Component
class SavedCommits {

    enum State { SAVED, WAITING, LOST }

    private final StoreClient store;

    SavedCommits(StoreClient store) {
        this.store = store;
    }

    /** The store answers a change only after the database contains it. Thus a commit that exists is permanent. */
    State state(String dataset, UUID commit) {
        try {
            store.commit(dataset, commit);
            return State.SAVED;
        } catch (StoreException e) {
            if (e.status() == 404) {
                return State.LOST;
            }
            throw e;
        }
    }
}
