package io.github.arnebdt.cimnemom.core.grid;

import java.time.Instant;

/** From when until when a version applies. The period does not include "until". */
public record Period(Instant from, Instant until) {

    public Period {
        if (!from.isBefore(until)) {
            throw new IllegalArgumentException("A period must end after its start: " + from + " to " + until);
        }
    }
}
