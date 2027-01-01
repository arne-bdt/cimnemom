package io.github.arnebdt.cimnemom.nmm.delivery;

import java.time.Instant;
import java.util.List;

/**
 * The header of a delivered file. A value is null if the header does not contain it.
 *
 * @param profiles   the short names of the profiles in the sequence of the alphabet
 * @param end        the end of the validity. Only the newer form of the header has it.
 * @param supersedes the models that this model replaces. A difference model starts from the content of such a model.
 * @param statements all properties of the header, also those without a member here
 * @param problem    the first incorrect value, or null
 */
// [impl->dsn~archive-headers~1]
record DeliveryHeader(String identifier, boolean isDifference, String authority, List<String> profiles, Instant start, Instant end,
                      Instant created, String version, List<String> dependsOn, List<String> supersedes, List<Statement> statements, String problem) {

    /** The first profile, or null. */
    String profile() {
        return profiles.isEmpty() ? null : profiles.getFirst();
    }

    /** One property. The name is the complete IRI. */
    record Statement(String name, String value) {
    }
}
