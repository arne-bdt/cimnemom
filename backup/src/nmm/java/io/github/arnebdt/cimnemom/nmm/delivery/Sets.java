package io.github.arnebdt.cimnemom.nmm.delivery;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The answers about the sets of an archive. */
public final class Sets {

    private Sets() {
    }

    /**
     * The set uses a model of a different time, and no header tells that the model applies at this time, or that it belongs to the others.
     *
     * @param start the start of this model, or null if its header contains no time
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OtherTime(String profile, Instant start) {
    }

    /** One import that contains the models of a set. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Import(UUID id, Instant started, String author, String process) {
    }

    /**
     * Imports that ended after the archive made a set, and that contain files whose time or authority nobody knows. Such a file can be a newer one for
     * the time of the set.
     *
     * @param count   the number of these imports that the user can see
     * @param imports the newest ones of them
     */
    public record NewerImports(int count, List<Import> imports) {
        static final NewerImports NONE = new NewerImports(0, List.of());
    }

    /**
     * The models of one import for one authority and one time.
     *
     * @param created         the newest creation time of the models. The set with the newest one applies.
     * @param completed       the time at which the set became complete, or null
     * @param isApplied       true if this is the newest complete set at its first time in the period
     * @param isOlder         true if this set applies because a newer one is not usable
     * @param missingModels   the identifiers that the archive does not have
     * @param isLimited       true if the user cannot read all models. Then the reason and the missing identifiers are not in the answer.
     * @param chosen          the numbers of the models of the import that apply at this time. All others come from the dependencies.
     * @param otherTimes      the profiles whose model starts at a different time, without a header that tells that it applies at this time. Nobody knows if
     *                        such a file is missing in the import.
     * @param oldVersions     the identifiers that a model of the set names, although the set has a newer version of these models for the same time
     * @param assumedFrom     the time from which the set applies only through an assumption about its length, or null
     * @param otherContents   the identifiers of its models that the archive also has with different content
     * @param newerImports    for the set that applies: the newer imports that possibly have a file for the same time
     * @param runs            the identifiers of the imports that contain exactly these models
     * @param imports         the same imports with their start and author. The list is empty if the user can see no file of them.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Set(long id, String authority, Instant start, Instant end, String status, String reason, Instant created, Instant completed, boolean isApplied, boolean isOlder,
                      List<String> missingModels, List<String> missingProfiles, boolean isLimited, List<UUID> runs, List<Import> imports, List<Long> chosen,
                      List<OtherTime> otherTimes, List<String> oldVersions, Instant assumedFrom, List<String> otherContents, NewerImports newerImports, List<Runs.Model> models) {
    }

    /**
     * A small answer for a page with many authorities and times.
     *
     * @param step  the distance between two times in seconds
     * @param times the number of times. Each list below has this length.
     * @param newerImports the imports that possibly have newer files for some of these times
     */
    public record Overview(Instant from, Instant to, long step, int times, List<Row> authorities, NewerImports newerImports) {
    }

    /**
     * One authority.
     *
     * @param states   one character for each time. See {@link Overviews}.
     * @param marks    one character for each time: the assumption of a set that applies, or ".". See {@link Overviews}.
     * @param sets     the number of the set that applies at the first time of each step that has a set, or null
     * @param versions the number of different sets for each time
     */
    public record Row(String authority, String states, String marks, List<Long> sets, List<Integer> versions) {
    }
}
