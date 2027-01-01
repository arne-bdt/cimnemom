package io.github.arnebdt.cimnemom.nmm.delivery;

import java.time.Instant;

/**
 * A file whose bytes are in the database, but not in a run.
 *
 * @param header    the header, or null if it is not readable
 * @param authority the authority of the header or of the request, or null
 * @param profile   the profile of the header, or null
 * @param problem   why the file is not readable, or null
 * @param content   the new content, or null if the archive has the same bytes
 * @param stored    the number of the compressed bytes of the new content
 */
record ReceivedFile(String name, DeliveryHeader header, String authority, String profile, String problem, Long content, byte[] hash, long size, long stored,
                    Instant arrived) {
}
