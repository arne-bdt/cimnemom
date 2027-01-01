package io.github.arnebdt.cimnemom.core.api;

import java.time.Instant;

/** From when until when a version applies. The period does not include "until". */
public record Period(Instant from, Instant until) {

    /** The only period in the master data. */
    public static final Period ALWAYS = new Period(Instant.MIN, Instant.MAX);

    public Period {
        if (!from.isBefore(until)) {
            throw new IllegalArgumentException("A period must end after its start: " + from + " to " + until);
        }
    }
}
