package io.github.arnebdt.cimnemom.settings;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/**
 * The threads and the memory for the work on large graphs. All datasets and all requests in the process use them together.
 *
 * @param threads           the number of threads that calculate at the same time. The default comes from the number of processors.
 * @param backgroundThreads the number of threads for work that no user waits for
 * @param freeThreads       the number of threads that the parts of results do not use
 * @param requests          the number of requests to a different process that are open at the same time, for all results together
 * @param resultMemory      the memory for the parts of results before the receiver needs them
 * @param tuning            values that an operator usually does not change
 */
// [impl->dsn~graph-tasks~2]
@ConfigurationProperties("work")
public record WorkSettings(Integer threads, Integer backgroundThreads, Integer freeThreads, Integer requests, DataSize resultMemory, Tuning tuning) implements Compared {

    /**
     * @param openParts the number of parts of one result that are open at the same time
     * @param locks     the number of locks for the contents and for the files of graphs. Two graphs with the same lock wait for each other.
     */
    public record Tuning(Integer openParts, Integer locks) {
    }

    private static final int MOST_PARTS = 1_000_000;

    public WorkSettings {
        int processors = Runtime.getRuntime().availableProcessors();
        threads = Range.number("work.threads", threads, Math.min(8, processors), 1, Range.MANY);
        backgroundThreads = Range.number("work.background-threads", backgroundThreads, Math.max(1, Math.min(threads, processors / 2)), 1, threads);
        freeThreads = Range.number("work.free-threads", freeThreads, 1, 0, threads);
        requests = Range.number("work.requests", requests, threads, 1, Range.MANY);
        resultMemory = resultMemory == null ? Range.partOfJavaMemory(4) : Range.size("work.result-memory", resultMemory, Range.BYTE, Range.javaMemory());
        var parts = Range.number("work.tuning.open-parts", tuning == null ? null : tuning.openParts(), 4 * threads, 1, MOST_PARTS);
        var locks = Range.number("work.tuning.locks", tuning == null ? null : tuning.locks(), Math.max(64, 8 * threads), 1, MOST_PARTS);
        tuning = new Tuning(parts, locks);
    }

    /** All values from the number of processors and from the memory of Java */
    public static WorkSettings defaults() {
        return new WorkSettings(null, null, null, null, null, null);
    }

    /** The number of parts of results that the threads make at the same time */
    public int parts() {
        return Math.max(1, threads - freeThreads);
    }

    @Override
    public DataSize memory() {
        return resultMemory;
    }
}
