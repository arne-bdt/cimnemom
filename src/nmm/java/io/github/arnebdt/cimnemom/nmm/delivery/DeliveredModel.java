package io.github.arnebdt.cimnemom.nmm.delivery;

import java.time.Instant;
import java.util.List;

/**
 * What the rules for the sets need to know about a file.
 *
 * @param created    the creation time in the header, but never after the arrival
 * @param isConflict true if the archive has this identifier also with other bytes
 */
record DeliveredModel(long id, String identifier, boolean isDifference, String authority, String profile, List<String> profiles, Instant start, Instant end,
                      Instant created, boolean isConflict, List<String> dependsOn, List<String> supersedes) {

    /** A difference model can omit values. Then the values of the model that it changes apply. */
    // [impl->dsn~archive-sets~1]
    DeliveredModel with(DeliveredModel base) {
        return new DeliveredModel(id, identifier, isDifference, authority == null ? base.authority : authority, profile == null ? base.profile : profile,
                profiles.isEmpty() ? base.profiles : profiles, start == null ? base.start : start, end == null && start == null ? base.end : end, created, isConflict,
                dependsOn.isEmpty() ? base.dependsOn : dependsOn, supersedes);
    }

    /** The archive has more than one content with this identifier. */
    DeliveredModel withConflict() {
        return new DeliveredModel(id, identifier, isDifference, authority, profile, profiles, start, end, created, true, dependsOn, supersedes);
    }

    boolean isIncomplete() {
        return authority == null || profile == null || start == null || dependsOn.isEmpty();
    }
}
