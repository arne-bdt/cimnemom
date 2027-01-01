package io.github.arnebdt.cimnemom.nmm.delivery;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The answers about the imports of an archive. */
public final class Runs {

    /** The state of an import. */
    public enum Status {
        /** The client can send more files. */
        OPEN,
        /** All files arrived, and the archive made the sets. */
        COMPLETE,
        /** The import stopped. The files that arrived stay, but there are no sets. */
        FAILED
    }

    private Runs() {
    }

    /**
     * One import.
     *
     * @param files the number of files with each result
     * @param bytes the size of these files without compression
     * @param first the first time of these files. The profiles that start no set, for example EQ, count only if there are no others.
     * @param sets  the number of sets with each status
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Run(UUID id, String author, String process, Status status, Instant started, Instant ended, String error, Map<String, Integer> files, long bytes,
                      Instant first, Instant last, Map<String, Integer> sets) {
    }

    /**
     * Some sets use a model of a different time. If its data is not correct for these times, a file is missing in the import.
     *
     * @param start the start of the model, or null if its header contains no time
     * @param sets  the number of these sets
     * @param first the start of the first one of them
     * @param last  the start of the last one of them
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OtherTimes(String authority, String profile, Instant start, int sets, Instant first, Instant last) {
    }

    /** One import with its files. */
    public record Details(Run run, List<OtherTimes> otherTimes, List<File> files) {
    }

    /** @param model the file in the archive, or null if the archive has no bytes of it */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record File(String file, FileResult.Result result, String message, Instant arrived, Model model) {
    }

    /**
     * One file of the archive with the most important values of its header.
     *
     * @param id      the number for the download
     * @param isLate  true if the file arrived after the start of its validity
     * @param arrived the time at which the archive received the file for the first time
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Model(long id, String identifier, String authority, String profile, List<String> profiles, boolean isDifference, Instant start, Instant end,
                        Instant created, String version, Instant arrived, boolean isLate, String status, String problem, long size, String file) {
    }

    /** What a deletion removed. The number of bytes is the size in the database. */
    public record Deleted(int sets, int models, int contents, long bytes) {
    }
}
