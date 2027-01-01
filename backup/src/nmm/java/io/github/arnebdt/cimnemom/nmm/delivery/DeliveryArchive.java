package io.github.arnebdt.cimnemom.nmm.delivery;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Duration;
import java.util.List;

/**
 * An archive for the files of other systems.
 *
 * @param profiles   the short names of the profiles that a complete set needs
 * @param longestSet the longest period of one set. It is also the period of a set if an import contains only one time.
 */
public record DeliveryArchive(@JsonIgnore long id, String name, List<String> profiles, Duration longestSet) {
}
