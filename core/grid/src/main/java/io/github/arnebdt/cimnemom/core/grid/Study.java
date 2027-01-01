package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.api.Period;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

/**
 * What the system knows about a study apart from its history.
 *
 * @param id the identifier of its history
 */
public record Study(UUID id, String title, Period period, ZoneId zone) {

    static final String START = "study:";

    /** How long one file applies. A moment is one millisecond, thus it is no special case. */
    public enum Applies {
        STUDY, DAY, HOUR, QUARTER, MOMENT
    }

    public GridRef ref() {
        return new GridRef(START + id);
    }

    /**
     * The period of a file in this study.
     *
     * @param time the time in the header of the file, or null
     */
    public Period period(Applies applies, Instant time) {
        if (applies == Applies.STUDY) {
            return period;
        }
        if (time == null) {
            throw new Problem("no-time", Map.of());
        }
        var local = time.atZone(zone);
        var start = switch (applies) {
            case DAY -> local.toLocalDate().atStartOfDay(zone).toInstant();
            case HOUR -> local.truncatedTo(ChronoUnit.HOURS).toInstant();
            case QUARTER -> local.truncatedTo(ChronoUnit.HOURS).plusMinutes(local.getMinute() / 15 * 15L).toInstant();
            default -> time.truncatedTo(ChronoUnit.MILLIS);
        };
        var end = switch (applies) {
            case DAY -> local.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant();
            case HOUR -> start.plus(1, ChronoUnit.HOURS);
            case QUARTER -> start.plus(15, ChronoUnit.MINUTES);
            default -> start.plusMillis(1);
        };
        if (!start.isBefore(period.until()) || !end.isAfter(period.from())) {
            throw new Problem("outside-the-study", Map.of("time", time.toString()));
        }
        return new Period(start.isBefore(period.from()) ? period.from() : start, end.isAfter(period.until()) ? period.until() : end);
    }
}
