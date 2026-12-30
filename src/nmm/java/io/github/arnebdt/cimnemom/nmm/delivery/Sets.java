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
     * The models of one import for one authority and one time.
     *
     * @param created         the newest creation time of the models. The set with the newest one applies.
     * @param completed       the time at which the set became complete, or null
     * @param isApplied       true if this is the newest complete set at its first time in the period
     * @param isOlder         true if this set applies because a newer one is not usable
     * @param missingModels   the identifiers that the archive does not have
     * @param isLimited       true if the user cannot read all models. Then the reason and the missing identifiers are not in the answer.
     * @param chosen          the numbers of the models of the import that apply at this time. All others come from the dependencies.
     * @param runs            the imports that contain exactly these models
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Set(long id, String authority, Instant start, Instant end, String status, String reason, Instant created, Instant completed, boolean isApplied, boolean isOlder,
                      List<String> missingModels, List<String> missingProfiles, boolean isLimited, List<UUID> runs, List<Long> chosen,
                      List<Runs.Model> models) {
    }

    /**
     * A small answer for a page with many authorities and times.
     *
     * @param step  the distance between two times in seconds
     * @param times the number of times. Each list below has this length.
     */
    public record Overview(Instant from, Instant to, long step, int times, List<Row> authorities) {
    }

    /**
     * One authority.
     *
     * @param states   one character for each time. See {@link Overviews}.
     * @param sets     the number of the set that applies at each time, or null
     * @param versions the number of different sets for each time
     */
    public record Row(String authority, String states, List<Long> sets, List<Integer> versions) {
    }
}
