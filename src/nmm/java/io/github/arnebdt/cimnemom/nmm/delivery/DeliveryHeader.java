package io.github.arnebdt.cimnemom.nmm.delivery;

import java.time.Instant;
import java.util.List;

/**
 * The header of a delivered file. A value is null if the header does not contain it.
 *
 * @param profiles   the short names of the profiles, without a known sequence
 * @param profile    the first of these names in the alphabet
 * @param end        the end of the validity. Only the newer form of the header has it.
 * @param supersedes the models that this model replaces. A difference model starts from the content of such a model.
 * @param statements all properties of the header, also those without a member here
 */
// [impl->dsn~archive-headers~1]
record DeliveryHeader(String identifier, boolean isDifference, String authority, String profile, List<String> profiles, Instant start, Instant end,
                      Instant created, String version, List<String> dependsOn, List<String> supersedes, List<Statement> statements) {

    /** One property. The name is the complete IRI. */
    record Statement(String name, String value) {
    }
}
