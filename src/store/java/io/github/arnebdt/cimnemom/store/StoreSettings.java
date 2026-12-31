package io.github.arnebdt.cimnemom.store;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.settings.Compared;
import io.github.arnebdt.cimnemom.settings.Range;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * The settings of the store.
 *
 * @param database        the PostgreSQL database with the event logs
 * @param queryTimeout    the time limit for a query, an update or a validation
 * @param refreshInterval the time between two searches for changes of other servers
 * @param snapshotRetention the time after which the server can delete a snapshot from the database
 * @param temporaryBranchTimeout the time without a use, after which the server discards a temporary branch
 * @param vocabulary      the start of the names of the graphs with schemas
 * @param files           the files for large graphs
 * @param temporaryData   the graphs of temporary branches in the database
 * @param maxQueries      the number of queries, updates and validations at the same time
 * @param queryMemory     the used Java memory after a garbage collection from which the server ends the query with the most memory, or null for three quarters
 * @param memoryCheckInterval the shortest time between two complete garbage collections that the server requests before it ends a query
 * @param maxTextSize     the largest number of characters of one text that a query makes. A unit such as MB counts characters here.
 * @param maxDigits       the largest number of digits of one number that a query makes
 * @param maxRememberedSize the largest number of characters of a value that Jena remembers for later queries
 * @param unsavedLimit    the memory for the commits of all datasets that the store saves in the background, or null for one quarter of the Java memory
 * @param stopTimeout     the time to save these commits at the stop of the store
 * @param stopTime        the time that the platform permits for the stop, or null. The file compose.yaml supplies it.
 * @param clientSecret    the secret that a client needs, or null if the store accepts all requests
 */
@ConfigurationProperties("store")
public record StoreSettings(
        Database.Settings database,
        @DefaultValue("60s") Duration queryTimeout,
        @DefaultValue("1s") Duration refreshInterval,
        @DefaultValue("7d") Duration snapshotRetention,
        @DefaultValue("24h") Duration temporaryBranchTimeout,
        @DefaultValue("cgmes:schema:") String vocabulary,
        @DefaultValue Files files,
        @DefaultValue TemporaryData temporaryData,
        @DefaultValue("32") int maxQueries,
        DataSize queryMemory,
        @DefaultValue("5s") Duration memoryCheckInterval,
        @DefaultValue("16MB") DataSize maxTextSize,
        @DefaultValue("10000") int maxDigits,
        @DefaultValue("1KB") DataSize maxRememberedSize,
        DataSize unsavedLimit,
        @DefaultValue("2m") Duration stopTimeout,
        Duration stopTime,
        String clientSecret) implements Compared {

    private static final Duration LONGEST_RETENTION = Duration.ofDays(3650);

    // [impl->dsn~limit-settings~1]
    public StoreSettings {
        // Each thread for large graphs can read from the database. But a thread calculates for more than half of its time.
        database = database == null ? null : database.withPool(Math.max(Database.SMALLEST_POOL, GraphTasks.settings().threads() / 2));
        Range.time("store.query-timeout", queryTimeout, Range.SHORT, Range.DAY);
        Range.time("store.refresh-interval", refreshInterval, Range.SHORT, Range.DAY);
        Range.time("store.snapshot-retention", snapshotRetention, Duration.ZERO, LONGEST_RETENTION);
        Range.time("store.temporary-branch-timeout", temporaryBranchTimeout, Range.SHORT, LONGEST_RETENTION);
        Range.number("store.max-queries", maxQueries, 1, Range.MANY);
        queryMemory = queryMemory == null ? DataSize.ofBytes(Range.javaMemory().toBytes() / 4 * 3)
                : Range.size("store.query-memory", queryMemory, Range.BYTE, DataSize.ofBytes(Range.javaMemory().toBytes() / 10 * 9));
        Range.time("store.memory-check-interval", memoryCheckInterval, Range.SHORT, Range.DAY);
        Range.size("store.max-text-size", maxTextSize, Range.BYTE, DataSize.ofBytes(Integer.MAX_VALUE));
        Range.number("store.max-digits", maxDigits, 1, Integer.MAX_VALUE);
        Range.size("store.max-remembered-size", maxRememberedSize, Range.BYTE, DataSize.ofKilobytes(16));
        unsavedLimit = unsavedLimit == null ? Range.partOfJavaMemory(4) : Range.size("store.unsaved-limit", unsavedLimit, Range.BYTE, Range.javaMemory());
        Range.time("store.stop-timeout", stopTimeout, Duration.ZERO, Range.DAY);
        Range.time("store.stop-time", stopTime, Range.SHORT, Range.DAY);
    }

    // [impl->dsn~container-limits~1]
    @Override
    public List<String> disagreements() {
        var result = new ArrayList<>(Range.disagreements("store.unsaved-limit", unsavedLimit));
        if (stopTime != null && stopTimeout.compareTo(stopTime) >= 0) {
            result.add("The setting store.stop-timeout is not shorter than store.stop-time. Then the platform can stop the store before it saved all imports.");
        }
        if (temporaryData.branchLimit().compareTo(temporaryData.limit()) > 0) {
            result.add("The setting store.temporary-data.branch-limit is larger than store.temporary-data.limit. Then the unsaved work of one user can use all the space.");
        }
        return result;
    }

    /**
     * The large new graphs of temporary branches. They are in the database, also before a user saves them.
     *
     * @param minStatements the number of statements from which a new graph goes into the database. The save then uses only a reference to it.
     * @param limit         the maximum size of these graphs in the database, for all servers together
     * @param branchLimit   the maximum size of these graphs for one branch
     * @param ownerTimeout  the time without a sign of life of a server, after which a different one deletes its graphs
     */
    // [impl->dsn~temporary-limits~1]
    public record TemporaryData(@DefaultValue("1000") int minStatements, @DefaultValue("20GB") DataSize limit, @DefaultValue("5GB") DataSize branchLimit,
                                @DefaultValue("5m") Duration ownerTimeout) {
        public TemporaryData {
            Range.number("store.temporary-data.min-statements", minStatements, 1, Integer.MAX_VALUE);
            Range.size("store.temporary-data.limit", limit, Range.BYTE, DataSize.ofTerabytes(1024));
            Range.size("store.temporary-data.branch-limit", branchLimit, Range.BYTE, DataSize.ofTerabytes(1024));
            Range.time("store.temporary-data.owner-timeout", ownerTimeout, Duration.ofSeconds(10), Range.DAY);
        }
    }

    /**
     * The files for large graphs that are not in the memory of the server.
     *
     * @param directory the directory. If it is missing, all graphs are in the memory of the server.
     * @param limit     the maximum size of all files
     * @param graphs    the starts of the names of these graphs
     */
    public record Files(Path directory, @DefaultValue("20GB") DataSize limit, @DefaultValue("cgmes:model:SV:") List<String> graphs) {
        public Files {
            Range.size("store.files.limit", limit, Range.BYTE, DataSize.ofTerabytes(1024));
        }
    }
}
