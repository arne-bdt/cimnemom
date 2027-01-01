package io.github.arnebdt.cimnemom.core.store;

import java.time.Instant;
import java.util.UUID;

/**
 * This version of the part applies in this period.
 *
 * @param part  any name. The store does not know its meaning
 * @param from  the start, or {@link Instant#MIN}
 * @param until the first moment after the period, or {@link Instant#MAX}
 */
public record Entry(String part, Instant from, Instant until, UUID version) {

    public Entry {
        if (!from.isBefore(until)) {
            throw new IllegalArgumentException("A period must end after its start: " + from + " to " + until);
        }
        if (!isExact(from) || !isExact(until)) {
            throw new IllegalArgumentException("The database keeps only microseconds: " + from + " to " + until);
        }
    }

    private static boolean isExact(Instant time) {
        return time.getNano() % 1000 == 0 || time.equals(Instant.MAX);
    }

    public boolean contains(Instant time) {
        return !from.isAfter(time) && until.isAfter(time);
    }

    Entry during(Instant start, Instant end) {
        return new Entry(part, start, end, version);
    }
}
