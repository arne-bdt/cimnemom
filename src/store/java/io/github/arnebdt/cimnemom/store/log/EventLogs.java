package io.github.arnebdt.cimnemom.store.log;

import java.util.Map;

/** The event logs of all datasets. */
public interface EventLogs extends AutoCloseable {

    /** The name of each dataset and the number of its newest event. */
    Map<String, Long> names();

    EventLog open(String name);

    /** Make a log without events. */
    EventLog create(String name);

    /** Tell if the server can read and write now. */
    boolean isReady();

    @Override
    void close();
}
