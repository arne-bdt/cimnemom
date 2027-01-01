package io.github.arnebdt.cimnemom.nmm.config;

import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.settings.Compared;
import io.github.arnebdt.cimnemom.settings.Range;
import io.github.arnebdt.cimnemom.version.GraphTasks;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * The settings of the NMM service.
 *
 * @param storeUrl          the address of the store
 * @param storeTimeout      the time limit for the start of an answer of the store
 * @param database          the PostgreSQL database for the exchange log
 * @param schemasDirectory  the directory with the RDFS files for new datasets, or null if a new dataset has no schemas
 * @param mapDirectory      the directory with the file map.pmtiles for the background of the map, or null
 * @param fileCacheTime     how long a browser keeps a file of the web interface that has a hash in its name
 * @param resultProfiles    the short names of the profiles whose data comes from a calculation
 * @param inputProfiles     the short names of the profiles that each calculation reads
 * @param profileTypes      the types of the profiles whose schemas do not tell them, by the short names. The case of a name is not important
 * @param inputIf           for a profile of the results: the condition for data that is an input
 * @param boundaryUsers     the short names of the profiles whose unknown models are usually boundaries or common data
 * @param internalProfiles  the short names of the profiles whose data must not leave the system without a decision of a user
 * @param solutionProfile   the short name of the profile that contains the result of a power flow
 * @param validationThreads the number of validations at the same time
 * @param maxImportSize     the size limit for the content of one import, of one graph or of one patch, after decompression
 * @param eventInterval     the time between two examinations of the branches for the clients that subscribed to a context
 * @param projectInterval   the time between two examinations of the open projects
 * @param modules           the names and the addresses of the modules for calculations
 * @param calculationTimeout the time limit for one calculation
 * @param maxCalculations   the number of open calculations of one user
 * @param maxValidations     the number of open validations that one user started
 * @param maxCheckSize       the size of a query for the vocabulary check
 * @param calculationEntries the number of entries in the reports of all calculations together
 * @param missingObjects    the largest number of missing objects of a boundary that one answer names for each data and version
 * @param objectsWithoutValues the largest number of objects without values that one answer names for each class
 * @param projectReferences the largest number of objects for which the service examines the links of a project
 * @param maxQueries        the number of queries and validations of one user at the same time
 * @param workflowThreads   the number of steps of workflows that this server does at the same time
 * @param workflowLease     after this time without a sign of life, a different server or the next process does the step
 * @param workflowRetention how long the service keeps a run of a workflow after its end
 * @param maxWorkflowRuns   the number of open runs of workflows of one user
 * @param storeSecret       the secret that the store knows also, or null
 * @param importMemory      the size limit for the files of all imports together after decompression, or null for one quarter of the Java memory
 * @param parallelImports   the number of imports at the same time
 * @param maxImports        the number of imports of one user at the same time, or null for at least half of the parallel imports
 * @param maxImportFiles    the number of files and folders in the archives of one import, and the number of models in its Jelly files
 * @param minImportSpeed    the bytes that a client must send in each second
 * @param importSpeedTime   the time without this speed after which the import stops
 * @param importThreads     the number of threads that read the files of all imports
 * @param importWait        the time that an import waits for the end of other imports
 * @param importLargestFile a larger file does not wait in the memory for a thread
 * @param importSequenceWait the time that an import waits for the start of the request with the import before it
 * @param importSequenceKept how long the service knows the identifier of an import after its end
 * @param pageImports       the number of files that a page sends at the same time
 * @param cache             how much the service keeps in memory
 * @param comparisons       the limits for the comparison of two contexts
 * @param projects          the limits for projects
 * @param calculations      the limits for calculations in the modules
 * @param events            the limits for the messages about changes
 * @param engine            the limits for workflows
 * @param archive           the settings of the delivery archives
 * @param moves             the settings for moves of objects between models
 */
@ConfigurationProperties("nmm")
public record NmmSettings(
        @DefaultValue("http://localhost:8081") URI storeUrl,
        @DefaultValue("5m") Duration storeTimeout,
        Database.Settings database,
        Path schemasDirectory,
        Path mapDirectory,
        @DefaultValue("365d") Duration fileCacheTime,
        @DefaultValue List<String> resultProfiles,
        @DefaultValue List<String> inputProfiles,
        @DefaultValue Map<String, String> profileTypes,
        @DefaultValue Map<String, InputIf> inputIf,
        @DefaultValue List<String> boundaryUsers,
        @DefaultValue List<String> internalProfiles,
        @DefaultValue("SV") String solutionProfile,
        Integer validationThreads,
        @DefaultValue("4GB") DataSize maxImportSize,
        @DefaultValue("1s") Duration eventInterval,
        @DefaultValue("5s") Duration projectInterval,
        @DefaultValue Map<String, URI> modules,
        @DefaultValue("30m") Duration calculationTimeout,
        @DefaultValue("50") int maxCalculations,
        @DefaultValue("50") int maxValidations,
        @DefaultValue("100KB") DataSize maxCheckSize,
        @DefaultValue("200000") int calculationEntries,
        @DefaultValue("100") int missingObjects,
        @DefaultValue("100") int objectsWithoutValues,
        @DefaultValue("20000") int projectReferences,
        @DefaultValue("16") int maxQueries,
        Integer workflowThreads,
        @DefaultValue("30s") Duration workflowLease,
        @DefaultValue("90d") Duration workflowRetention,
        @DefaultValue("20") int maxWorkflowRuns,
        String storeSecret,
        DataSize importMemory,
        Integer parallelImports,
        Integer maxImports,
        @DefaultValue("10000") int maxImportFiles,
        @DefaultValue("16KB") DataSize minImportSpeed,
        @DefaultValue("1m") Duration importSpeedTime,
        Integer importThreads,
        @DefaultValue("5m") Duration importWait,
        DataSize importLargestFile,
        @DefaultValue("1m") Duration importSequenceWait,
        @DefaultValue("1h") Duration importSequenceKept,
        Integer pageImports,
        @DefaultValue CacheLimits cache,
        @DefaultValue ComparisonLimits comparisons,
        @DefaultValue ProjectLimits projects,
        @DefaultValue CalculationLimits calculations,
        @DefaultValue EventLimits events,
        @DefaultValue EngineLimits engine,
        @DefaultValue ArchiveLimits archive,
        @DefaultValue MoveLimits moves) implements Compared {

    private static final String STRUCTURAL = "structural";
    /** One array cannot contain more bytes. */
    private static final DataSize LARGEST_FILE = DataSize.ofMegabytes(2047);
    /** A browser opens six connections to a server. The pages need some of them for other requests. */
    private static final int PAGE_IMPORTS = 3;
    /** The store forgets the names of the changes after one year. A run must not search for them later. */
    private static final Duration LONGEST_RETENTION = Duration.ofDays(330);

    // [impl->dsn~internal-profiles~1]
    // [impl->dsn~limit-settings~1]
    public NmmSettings {
        int processors = Runtime.getRuntime().availableProcessors();
        Range.time("nmm.store-timeout", storeTimeout, Range.SHORT, Range.DAY);
        validationThreads = Range.number("nmm.validation-threads", validationThreads, Math.max(2, processors / 4), 1, Range.MANY);
        Range.size("nmm.max-import-size", maxImportSize, Range.BYTE, DataSize.ofTerabytes(1));
        Range.time("nmm.file-cache-time", fileCacheTime, Duration.ZERO, Duration.ofDays(365));
        Range.time("nmm.event-interval", eventInterval, Range.SHORT, Range.DAY);
        Range.time("nmm.project-interval", projectInterval, Range.SHORT, Range.DAY);
        Range.time("nmm.calculation-timeout", calculationTimeout, Range.SHORT, Duration.ofDays(30));
        Range.number("nmm.max-calculations", maxCalculations, 1, Range.MANY);
        Range.number("nmm.max-validations", maxValidations, 1, Range.MANY);
        Range.size("nmm.max-check-size", maxCheckSize, Range.BYTE, DataSize.ofMegabytes(1));
        Range.number("nmm.calculation-entries", calculationEntries, 1000, 100_000_000);
        Range.number("nmm.missing-objects", missingObjects, 1, 1_000_000);
        Range.number("nmm.objects-without-values", objectsWithoutValues, 1, 1_000_000);
        Range.number("nmm.project-references", projectReferences, 1, 10_000_000);
        Range.number("nmm.max-queries", maxQueries, 1, Range.MANY);
        workflowThreads = Range.number("nmm.workflow-threads", workflowThreads, Math.max(8, processors / 2), 1, Range.MANY);
        database = database == null ? null : database.withPool(Math.max(Database.SMALLEST_POOL, workflowThreads / 2));
        Range.time("nmm.workflow-lease", workflowLease, Duration.ofSeconds(1), Range.DAY);
        Range.time("nmm.workflow-retention", workflowRetention, Duration.ZERO, LONGEST_RETENTION);
        Range.number("nmm.max-workflow-runs", maxWorkflowRuns, 1, Range.MANY);
        importMemory = importMemory == null ? Range.partOfJavaMemory(4) : Range.size("nmm.import-memory", importMemory, Range.BYTE, Range.javaMemory());
        parallelImports = Range.number("nmm.parallel-imports", parallelImports, Math.max(4, processors / 8), 1, Range.MANY);
        importThreads = Range.number("nmm.import-threads", importThreads, processors, 1, Range.MANY);
        Range.time("nmm.import-wait", importWait, Range.SHORT, Range.DAY);
        importLargestFile = importLargestFile == null ? DataSize.ofBytes(Math.clamp(importMemory.toBytes() / 8, 1, LARGEST_FILE.toBytes()))
                : Range.size("nmm.import-largest-file", importLargestFile, Range.BYTE, LARGEST_FILE);
        Range.time("nmm.import-sequence-wait", importSequenceWait, Range.SHORT, Range.DAY);
        Range.time("nmm.import-sequence-kept", importSequenceKept, Range.SHORT, Range.DAY);
        pageImports = Range.number("nmm.page-imports", pageImports, Math.min(PAGE_IMPORTS, parallelImports), 1, Range.MANY);
        // One user can always send the files of one page at the same time.
        maxImports = Range.number("nmm.max-imports", maxImports, Math.max(pageImports, parallelImports / 2), 1, Range.MANY);
        Range.number("nmm.max-import-files", maxImportFiles, 1, 10_000_000);
        Range.size("nmm.min-import-speed", minImportSpeed, Range.BYTE, DataSize.ofGigabytes(1));
        Range.time("nmm.import-speed-time", importSpeedTime, Range.SHORT, Range.DAY);
        engine = engine.withThreads(workflowThreads);
        // The name of an environment variable does not keep the case of the profile. The first value has the highest priority.
        var types = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
        profileTypes.forEach(types::putIfAbsent);
        profileTypes = Collections.unmodifiableMap(types);
        internalProfiles = internalProfiles.stream().map(String::strip).filter(name -> !name.isEmpty()).distinct().sorted().toList();
        for (var name : internalProfiles) {
            // A star or an address would protect nothing, and nobody would see it.
            if (!name.matches("[A-Za-z0-9._-]+")) {
                throw new IllegalArgumentException("The setting nmm.internal-profiles must contain short names of profiles, and not " + name);
            }
        }
    }

    @Override
    public List<String> disagreements() {
        var result = new ArrayList<>(Range.disagreements("nmm.import-memory together with work.result-memory and nmm.archive.memory",
                DataSize.ofBytes(importMemory.toBytes() + archive.memory().toBytes() + GraphTasks.settings().resultMemory().toBytes())));
        for (var name : archive.structuralProfiles()) {
            // The archive has no schemas, thus it has a list of its own.
            // [impl->dsn~profile-types~5]
            if (resultProfiles.contains(name) || solutionProfile.equals(name) || !profileTypes.getOrDefault(name, STRUCTURAL).equals(STRUCTURAL)) {
                result.add("The setting nmm.archive.structural-profiles contains " + name + ", but a different setting tells that this profile is not structural.");
            }
        }
        if (calculationTimeout.compareTo(storeTimeout) < 0) {
            result.add("The setting nmm.calculation-timeout is shorter than nmm.store-timeout. Then a calculation can fail while the store still answers.");
        }
        if (pageImports > parallelImports) {
            result.add("The setting nmm.page-imports is larger than nmm.parallel-imports. Then the files of one user wait for each other, and can fail after nmm.import-wait.");
        }
        if (pageImports > maxImports) {
            result.add("The setting nmm.page-imports is larger than nmm.max-imports. Then the files of one user wait for each other, and can fail after nmm.import-wait.");
        }
        if (engine.stepsForPerson() > workflowThreads) {
            result.add("The setting nmm.engine.steps-for-person is larger than nmm.workflow-threads. Then the runs of one person can stop the runs of all others.");
        }
        return result;
    }

    /**
     * Data of a result profile is an input if it contains a property for an object without a different property. All names are without
     * the namespace.
     *
     * @param property the property in the data, for example Terminal.TopologicalNode
     * @param replaces the missing property in the inputs, for example Terminal.ConnectivityNode
     * @param of       a property in the inputs that each of these objects has, for example Terminal.ConductingEquipment
     */
    public record InputIf(String property, String replaces, String of) {
    }
}
