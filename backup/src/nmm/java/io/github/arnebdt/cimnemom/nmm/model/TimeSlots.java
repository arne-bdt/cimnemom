package io.github.arnebdt.cimnemom.nmm.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * The times to which the data of a study applies. The data of a profile applies to the complete time slot that contains its scenario time.
 * All times are in UTC. Only the end of a day needs a time zone, because a day can have 23 or 25 hours. A day starts at the
 * scenario time of its data.
 */
// [impl->dsn~time-slots~6]
public record TimeSlots(ProfileChoices choices) {

    /** The length of the time slot of some data, or null. Boundaries and common data always apply to all times after their start. */
    public AppliesTo of(WorkingData data) {
        var appliesTo = data.part().kind() == Part.Kind.GRID ? choices.appliesTo(data.part().profile()) : null;
        return appliesTo == null || appliesTo.length == null ? null : appliesTo;
    }

    /** Tell if some data of a grid has a time. Other data applies to all times, or replaces absent data with a time. */
    public static boolean hasTime(WorkingData data) {
        return data.part().kind() == Part.Kind.GRID && data.start() != null;
    }

    /**
     * Tell if some data has no time, although each file of its profile has one in a study. It is the copy from the master data. It applies only at the times
     * without data of their own.
     */
    // [impl->dsn~substitutes~1]
    public boolean isSubstitute(WorkingData data) {
        var appliesTo = data.part().kind() == Part.Kind.GRID && data.start() == null ? choices.appliesTo(data.part().profile()) : null;
        return appliesTo != null && appliesTo != AppliesTo.WHOLE_STUDY;
    }

    /** Test if some data can apply at a time. Data without a time always applies. */
    public boolean covers(WorkingData data, Instant time) {
        if (time == null || data.start() == null) {
            return true;
        }
        var slot = of(data);
        if (data.hasPeriod()) {
            return !data.start().isAfter(time) && (data.end() != null ? data.end().isAfter(time) : slot == null || isInSlot(slot, data.start(), time));
        }
        return slot == null ? data.start().equals(time) : isInSlot(slot, data.start(), time);
    }

    /**
     * The times to which some data applies. The end is not a part of it. If the two are equal, the data applies only to this time.
     *
     * @param from  the start, or null if there is none
     * @param until the end, or null if there is none
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Applies(Instant from, Instant until) {
        private static final Applies ALWAYS = new Applies(null, null);
    }

    /** The times to which some data applies. */
    // [impl->dsn~context-interface~7]
    public Applies applies(WorkingData data) {
        var start = data.start();
        if (start == null) {
            return Applies.ALWAYS;
        }
        var slot = of(data);
        boolean isSlot = slot != null;
        if (data.hasPeriod()) {
            return new Applies(start, data.end() != null || !isSlot ? data.end() : end(slot, start(slot, start)));
        }
        if (data.part().kind() != Part.Kind.GRID) {
            return new Applies(start, null);
        }
        return slot == null ? new Applies(start, start) : new Applies(start(slot, start), end(slot, start(slot, start)));
    }

    private boolean isInSlot(AppliesTo slot, Instant dataStart, Instant time) {
        var start = start(slot, dataStart);
        return !time.isBefore(start) && time.isBefore(end(slot, start));
    }

    /** A period of one day needs the time zone. The result is in UTC again. */
    private Instant end(AppliesTo slot, Instant start) {
        return start.atZone(choices.zone()).plus(slot.length).toInstant();
    }

    /** The start of the slot of some data. A scenario time is often in the middle of an hour, but a day starts at its scenario time. */
    private static Instant start(AppliesTo slot, Instant dataStart) {
        if (slot == AppliesTo.DAILY) {
            return dataStart;
        }
        long seconds = slot.length.get(ChronoUnit.SECONDS);
        return Instant.ofEpochSecond(Math.floorDiv(dataStart.getEpochSecond(), seconds) * seconds);
    }

    /** The times at which the selection of the data can change because of some data. */
    public Stream<Instant> changes(WorkingData data) {
        if (data.start() == null) {
            return Stream.empty();
        }
        var slot = of(data);
        var times = Stream.of(data.start());
        if (data.end() != null) {
            times = Stream.concat(times, Stream.of(data.end()));
        }
        return slot == null ? times
                : Stream.concat(times, Stream.of(start(slot, data.start()), end(slot, start(slot, data.start()))));
    }

    /**
     * The best data comes last. This is the data with the last start that is not after the time. If all data starts later, it is the data
     * that starts first. For a grid, each data with a time is better than data without one, also if its time is later in the same slot.
     */
    public static Comparator<WorkingData> best(Instant time) {
        return (one, other) -> {
            if (one.part().kind() == Part.Kind.GRID && (one.start() == null) != (other.start() == null)) {
                return one.start() == null ? -1 : 1;
            }
            boolean isLater = isLater(one, time);
            if (isLater != isLater(other, time)) {
                return isLater ? -1 : 1;
            }
            var order = Comparator.comparing(WorkingData::start, Comparator.nullsFirst(Comparator.<Instant>naturalOrder()));
            return isLater ? order.compare(other, one) : order.compare(one, other);
        };
    }

    private static boolean isLater(WorkingData data, Instant time) {
        return time != null && data.start() != null && data.start().isAfter(time);
    }
}
