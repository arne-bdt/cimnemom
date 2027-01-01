package io.github.arnebdt.cimnemom.core.store;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * One step of a history.
 *
 * @param id     the caller selects it. A second save with the same identifier has no effect
 * @param number the first change of a history has the number 1
 * @param who    any name. The store does not know its meaning
 * @param parts  the parts with different entries after this change
 */
public record SavedChange(UUID id, UUID history, int number, Instant at, String who, String text, Set<String> parts) {

    public SavedChange {
        parts = Set.copyOf(parts);
    }
}
