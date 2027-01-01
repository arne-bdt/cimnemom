package io.github.arnebdt.cimnemom.core.store;

import java.util.UUID;

/**
 * A history after one of its changes. It never changes.
 *
 * @param number the number of the last change, or 0 if the history has no change
 */
public record State(UUID history, int number, Entries entries) {
}
