package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** The event logs of all datasets. */
public interface EventLogs extends AutoCloseable {

    /** The names of all datasets. */
    List<String> names();

    /** The number of the newest event of each log. The result does not contain a log that a server deleted. */
    Map<EventLog, Long> newest(Collection<EventLog> logs);

    /** The branches of each dataset that must be in memory. The result contains only datasets with such a branch. */
    Map<String, Set<String>> loaded();

    /** Open the log of a dataset. The result is null if the dataset does not exist. */
    EventLog open(String name);

    /** Make a log without events. The result is null if the dataset exists. */
    EventLog create(String name);

    /**
     * Make a log without events for an operation.
     *
     * @return empty if this operation made the present dataset before
     * @throws VersionException if the operation has a newer attempt or a commit, or if the dataset exists
     */
    // [impl->dsn~named-operations~1]
    Optional<EventLog> create(String name, Operation operation);

    /**
     * Open an operation for an attempt. The dataset does not need to exist. An earlier attempt cannot save its change after this.
     *
     * @return the commit of the operation, or empty
     * @throws VersionException if the operation has a newer attempt
     */
    // [impl->dsn~named-operations~1]
    Optional<UUID> openOperation(String dataset, Operation operation);

    /** Test if this operation made the dataset that has this name now. A dataset that somebody made later with the same name is a different one. */
    // [impl->dsn~named-operations~1]
    boolean isMadeBy(String dataset, String operation);

    /** Delete the operations that did not change after this time. */
    int deleteOperations(Instant before);

    /** Delete all data of a dataset. The result is false if the dataset does not exist. */
    boolean delete(String name);

    /** Delete each snapshot from before this time, if its graph has a newer one. The changes always stay. */
    int deleteSnapshots(Instant before);

    /**
     * Tell the other servers that this one operates. If a different server decided that this one stopped, it deleted the contents of all unsaved commits.
     *
     * @param discardLost discards the temporary branches with such contents. After an error in this action, the next sign of life repeats it.
     */
    // [impl->dsn~unsaved-contents~1]
    void giveSign(Runnable discardLost);

    /** Delete the contents of unsaved commits that nobody needs: of discarded ones, and of servers that stopped without a cleanup. */
    // [impl->dsn~unsaved-contents~1]
    void cleanUnsaved();

    /** The number of the bytes of these contents of this server. */
    long unsavedSize();

    /** Tell if the server can read and write now. */
    boolean isReady();

    @Override
    void close();
}
