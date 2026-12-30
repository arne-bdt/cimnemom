package io.github.arnebdt.cimnemom.nmm.delivery;

import java.time.Instant;
import java.util.List;

/**
 * What the rules for the sets need to know about a file.
 *
 * @param identifier the identifier. An unreadable file can have the same one as the correct file.
 * @param created    the creation time in the header, but never after the arrival
 * @param isConflict true if the archive has this identifier also with other bytes
 * @param isReadable false if nobody can use the file. But it shows that the sender had data for this time.
 */
record DeliveredModel(long id, String identifier, boolean isDifference, String authority, List<String> profiles, Instant start, Instant end, Instant created,
                      String version, boolean isConflict, boolean isReadable, List<String> dependsOn, List<String> supersedes) {

    /** The first profile in the alphabet, or null. */
    String profile() {
        return profiles.isEmpty() ? null : profiles.getFirst();
    }

    /** A difference model can omit values. Then the values of the model that it changes apply. */
    // [impl->dsn~archive-sets~1]
    DeliveredModel with(DeliveredModel base) {
        return new DeliveredModel(id, identifier, isDifference, authority == null ? base.authority : authority, profiles.isEmpty() ? base.profiles : profiles,
                start == null ? base.start : start, end == null && start == null ? base.end : end, created, version, isConflict, isReadable, dependsOn, supersedes);
    }

    DeliveredModel withDependencies(List<String> needs) {
        return new DeliveredModel(id, identifier, isDifference, authority, profiles, start, end, created, version, isConflict, isReadable, needs, supersedes);
    }

    /** The archive has more than one content with this identifier. */
    DeliveredModel withConflict() {
        return new DeliveredModel(id, identifier, isDifference, authority, profiles, start, end, created, version, true, isReadable, dependsOn, supersedes);
    }

    /** The end does not agree with the start in the header of the base. */
    DeliveredModel unreadable() {
        return new DeliveredModel(id, identifier, isDifference, authority, profiles, start, null, created, version, isConflict, false, dependsOn, supersedes);
    }

    /** The file does not tell to which data it belongs. */
    boolean isIncomplete() {
        return authority == null || profiles.isEmpty() || start == null;
    }
}
