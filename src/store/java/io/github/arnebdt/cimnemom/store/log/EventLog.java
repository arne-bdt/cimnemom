package io.github.arnebdt.cimnemom.store.log;

import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.DatasetState;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The permanent storage of one dataset. It only grows. The first event has the number 1. */
// [impl->dsn~event-log~1]
public interface EventLog {

    /** A different server wrote an event with this number. */
    final class OutdatedException extends RuntimeException {
        OutdatedException(Throwable cause) {
            super("A different server changed the dataset.", cause);
        }
    }

    /** The events with a larger number, in their sequence. */
    List<Event> read(long after);

    /**
     * Store an event. When this method returns, the event is permanent. After an exception, nothing changed.
     *
     * @param changes the changes of a new commit relative to its first parent, or null
     * @throws OutdatedException if an event with this number exists
     */
    void append(long number, Event event, Changes changes);

    /** The changes of each commit, in the same sequence. */
    List<Changes> changes(List<UUID> commits);

    /** The commits with a snapshot. */
    Set<UUID> snapshots();

    DatasetState snapshot(UUID commit);

    /** Store the full state of a commit. A snapshot only saves time. */
    void writeSnapshot(UUID commit, DatasetState state);
}
