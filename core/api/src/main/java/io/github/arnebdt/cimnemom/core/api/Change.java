package io.github.arnebdt.cimnemom.core.api;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** One step of a history: who saved when, with which text, and which parts are different after it. */
public record Change(UUID id, Instant at, String who, String text, Set<Part> parts) {

    public Change {
        parts = Set.copyOf(parts);
    }
}
