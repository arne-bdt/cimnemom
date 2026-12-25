package io.github.arnebdt.cimnemom.store.log;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    /** Delete all data of a dataset. The result is false if the dataset does not exist. */
    boolean delete(String name);

    /** Delete each snapshot from before this time, if its graph has a newer one. The changes always stay. */
    int deleteSnapshots(Instant before);

    /** Tell if the server can read and write now. */
    boolean isReady();

    @Override
    void close();
}
