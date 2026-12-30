package io.github.arnebdt.cimnemom.nmm.delivery;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The usual distance between the sets of one authority. If each import contains only one time, no import can tell its distance. Then only the other
 * imports show that a time is missing. The time has parts with a fixed length, for example days. The distance comes from the same part and from the two
 * next to it. Thus the result does not depend on the period of a request.
 */
// [impl->dsn~archive-marks~1]
final class Distances {

    /** @param distance the smallest distance between two starts in this part, or null */
    private record Part(Instant first, Instant last, Duration distance) {
        private Part and(Part next) {
            return next == null ? this : new Part(first, next.last, smaller(smaller(distance, next.distance), Duration.between(last, next.first)));
        }
    }

    private final Duration length;
    private final TreeMap<Long, Part> parts = new TreeMap<>();

    /** @param length the length of one part */
    Distances(Collection<Instant> starts, Duration length) {
        this.length = length;
        for (var start : new TreeSet<>(starts)) {
            parts.merge(number(start, length), new Part(start, start, null), Part::and);
        }
    }

    private static long number(Instant time, Duration length) {
        return Math.floorDiv(time.toEpochMilli(), length.toMillis());
    }

    /** The first time that has an effect on the sets from a time on. */
    static Instant from(Instant time, Duration length) {
        return Instant.ofEpochMilli((number(time, length) - 1) * length.toMillis());
    }

    /** The end of the times that have an effect on the sets before a time. */
    static Instant to(Instant time, Duration length) {
        return Instant.ofEpochMilli((number(time, length) + 2) * length.toMillis());
    }

    private static Duration smaller(Duration one, Duration other) {
        return one == null || other != null && other.compareTo(one) < 0 ? other : one;
    }

    /** The time until which a set applies if it has the usual length. After it, a time is probably missing. */
    Instant usualEnd(Instant start, Instant end) {
        long number = number(start, length);
        var part = parts.get(number);
        if (part == null) {
            return end;
        }
        var before = parts.get(number - 1);
        // An authority can send hours for one day and quarter hours for the next one. Thus only a part with one start uses the parts next to it.
        var distance = part.distance != null ? part.distance : (before == null ? part : before.and(part)).and(parts.get(number + 1)).distance;
        return distance != null && start.plus(distance).isBefore(end) ? start.plus(distance) : end;
    }
}
