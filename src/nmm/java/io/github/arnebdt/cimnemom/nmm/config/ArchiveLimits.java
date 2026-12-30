package io.github.arnebdt.cimnemom.nmm.config;

import io.github.arnebdt.cimnemom.settings.Range;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * The settings of the delivery archives.
 *
 * @param threads            the number of threads that compress files, for all uploads together
 * @param memory             the Java memory for the compression and the decompression, for all uploads and downloads together
 * @param parallelUploads    the number of uploads at the same time
 * @param uploadWait         the time that an upload waits for the end of others
 * @param maxUploadSize      the size of all files of one request after decompression
 * @param maxFileSize        the size of one file after decompression
 * @param maxFiles           the number of files in one request
 * @param maxHeaderSize      the size of the header of one file
 * @param baseAge            the time after which a new file of the same authority and profile starts a new base
 * @param runTimeout         the time without a new file after which the service closes an open run
 * @param maxRuns            the largest number of runs in one answer
 * @param maxSets            the largest number of sets in one answer
 * @param maxTimes           the largest number of times in one overview
 * @param maxDownloads       the number of downloads of one user at the same time
 * @param profiles           for a short name: the names of the profile in its IRI
 * @param structuralProfiles the short names of the profiles that belong to a set only if a different model names them
 */
// [impl->dsn~archive-limits~1]
public record ArchiveLimits(
        Integer threads,
        DataSize memory,
        Integer parallelUploads,
        @DefaultValue("5m") Duration uploadWait,
        @DefaultValue("64GB") DataSize maxUploadSize,
        @DefaultValue("2GB") DataSize maxFileSize,
        @DefaultValue("100000") int maxFiles,
        @DefaultValue("1MB") DataSize maxHeaderSize,
        @DefaultValue("24h") Duration baseAge,
        @DefaultValue("24h") Duration runTimeout,
        @DefaultValue("1000") int maxRuns,
        @DefaultValue("10000") int maxSets,
        @DefaultValue("3000") int maxTimes,
        @DefaultValue("4") int maxDownloads,
        @DefaultValue Map<String, List<String>> profiles,
        @DefaultValue List<String> structuralProfiles) {

    /** One part of a file and the three parts of its base. Without this memory, no upload can continue. */
    public static final DataSize SMALLEST_MEMORY = DataSize.ofMegabytes(16);

    public ArchiveLimits {
        int processors = Runtime.getRuntime().availableProcessors();
        threads = Range.number("nmm.archive.threads", threads, Math.max(1, processors / 2), 1, Range.MANY);
        memory = memory == null ? DataSize.ofBytes(Math.max(SMALLEST_MEMORY.toBytes(), Range.partOfJavaMemory(8).toBytes()))
                : Range.size("nmm.archive.memory", memory, SMALLEST_MEMORY, Range.javaMemory());
        parallelUploads = Range.number("nmm.archive.parallel-uploads", parallelUploads, Math.max(4, processors / 8), 1, Range.MANY);
        Range.time("nmm.archive.upload-wait", uploadWait, Range.SHORT, Range.DAY);
        Range.size("nmm.archive.max-upload-size", maxUploadSize, Range.BYTE, DataSize.ofTerabytes(100));
        Range.size("nmm.archive.max-file-size", maxFileSize, Range.BYTE, DataSize.ofTerabytes(1));
        Range.number("nmm.archive.max-files", maxFiles, 1, 10_000_000);
        Range.size("nmm.archive.max-header-size", maxHeaderSize, DataSize.ofKilobytes(1), DataSize.ofMegabytes(2));
        Range.time("nmm.archive.base-age", baseAge, Duration.ZERO, Duration.ofDays(3650));
        Range.time("nmm.archive.run-timeout", runTimeout, Range.SHORT, Duration.ofDays(3650));
        Range.number("nmm.archive.max-runs", maxRuns, 1, 1_000_000);
        Range.number("nmm.archive.max-sets", maxSets, 1, 1_000_000);
        Range.number("nmm.archive.max-times", maxTimes, 1, 1_000_000);
        Range.number("nmm.archive.max-downloads", maxDownloads, 1, Range.MANY);
        profiles = Map.copyOf(profiles);
        structuralProfiles = structuralProfiles.stream().map(String::strip).filter(name -> !name.isEmpty()).toList();
    }
}
