package io.github.arnebdt.cimnemom.nmm.delivery;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** Calculates one row of the overview from the sets of one authority. */
// [impl->dsn~archive-overview~1]
// [impl->dsn~archive-marks~1]
final class Overviews {

    /** The states from good to bad. A place with more than one time shows the worst one. */
    static final char COMPLETE = 'C';
    /** An older set applies, because the newest one is not usable. */
    static final char OLDER = 'O';
    /** The sets do not cover the complete place. */
    static final char PARTLY = 'P';
    static final char INCOMPLETE = 'I';
    static final char CONFLICT = 'X';
    static final char MISSING = '-';
    /** The second marks tell on which assumption a set rests that applies. If there are more of them, a place shows the first one of these. */
    static final char OTHER_CONTENT = 'V';
    /** The set uses a model of a different time. */
    static final char OTHER_TIME = 'T';
    /** A model of the set names an older version of a different model of the set. */
    static final char OLD_VERSION = 'S';
    /** The length of the set is an assumption. */
    static final char LENGTH = 'L';
    static final char NO_MARK = '.';
    private static final String MARKS = "" + NO_MARK + LENGTH + OLD_VERSION + OTHER_TIME + OTHER_CONTENT;
    private static final String SEQUENCE = "" + COMPLETE + OLDER + PARTLY + INCOMPLETE + CONFLICT + MISSING;

    /**
     * @param usualEnd        the end of the set if it has the usual length for this authority, or its end
     * @param made            the time at which the archive made the set
     * @param completed       the time at which the set became complete, or null
     * @param isUncertain     true if a file with an unknown time can belong to the period of the set
     * @param hasOtherContent true if the archive has a file of the set also with different content
     */
    record Item(long id, Instant start, Instant end, Instant usualEnd, String status, Instant created, Instant made, Instant completed, boolean hasOtherTimes, boolean hasOldVersions, boolean isUncertain,
                boolean hasOtherContent) {
        Item with(Instant newEnd, boolean isOtherContent) {
            return new Item(id, start, end, newEnd, status, created, made, completed, hasOtherTimes, hasOldVersions, isUncertain, isOtherContent);
        }

        boolean isUsable() {
            return status.equals(SetRules.Status.COMPLETE.name());
        }

        private Instant arrived() {
            return completed == null ? made : completed;
        }

        /** The time from which the set applies only through an assumption, or null. */
        Instant assumedFrom() {
            return isUncertain ? start : usualEnd.isBefore(end) ? usualEnd : null;
        }

        private char mark(Instant until) {
            return hasOtherContent ? OTHER_CONTENT : hasOtherTimes ? OTHER_TIME : hasOldVersions ? OLD_VERSION : isUncertain || until.isAfter(usualEnd) ? LENGTH : NO_MARK;
        }

        boolean contains(Instant time) {
            return !start.isAfter(time) && end.isAfter(time);
        }
    }

    /** The creation time decides. The arrival decides only between sets with the same creation time, also if one of them is not usable. */
    static final Comparator<Item> NEWEST = Comparator.comparing(Item::created).thenComparing(Item::arrived).thenComparing(Item::id);

    private Overviews() {
    }

    /**
     * How old some sets are.
     *
     * @param made    the time at which the archive made the first one of them
     * @param created the smallest creation time
     */
    record Age(Instant made, Instant created) {
        static Age of(Item item) {
            return new Age(item.made(), item.created());
        }

        Age and(Age other) {
            return other == null ? this : new Age(made.isBefore(other.made) ? made : other.made, created.isBefore(other.created) ? created : other.created);
        }
    }

    /** @param oldest the age of the sets that apply, or null without a set */
    record Result(Sets.Row row, Age oldest) {
    }

    static Result row(String authority, List<Item> items, Instant from, Duration step, int times) {
        var places = new ArrayList<List<Item>>();
        for (int i = 0; i < times; i++) {
            places.add(new ArrayList<>());
        }
        for (var item : items) {
            long first = Math.max(0, Math.floorDiv(Duration.between(from, item.start()).toMillis(), step.toMillis()));
            for (long i = first; i < times && from.plus(step.multipliedBy(i)).isBefore(item.end()); i++) {
                places.get((int) i).add(item);
            }
        }
        var states = new StringBuilder();
        var marks = new StringBuilder();
        var sets = new ArrayList<Long>();
        var versions = new ArrayList<Integer>();
        Age oldest = null;
        for (int i = 0; i < times; i++) {
            var start = from.plus(step.multipliedBy(i));
            var place = place(places.get(i), start, start.plus(step));
            states.append(place.state);
            marks.append(place.mark);
            oldest = place.oldest == null ? oldest : place.oldest.and(oldest);
            sets.add(place.set);
            versions.add(place.versions);
        }
        return new Result(new Sets.Row(authority, states.toString(), marks.toString(), sets, versions), oldest);
    }

    private record Place(char state, char mark, Long set, int versions, Age oldest) {
    }

    /**
     * The times of the models are often in the middle of an hour. Such a set has the length of the place or more, and it is the set of this place.
     * A shorter set does not tell anything about the time before it.
     */
    private static Place place(List<Item> items, Instant start, Instant end) {
        if (items.isEmpty()) {
            return new Place(MISSING, NO_MARK, null, 0, null);
        }
        var first = items.stream().map(Item::start).filter(time -> !time.isBefore(start)).min(Comparator.naturalOrder());
        var step = Duration.between(start, end);
        var begin = first.filter(time -> items.stream().anyMatch(item -> item.start().equals(time) && Duration.between(time, item.usualEnd()).compareTo(step) >= 0)).orElse(start);
        char mark = NO_MARK;
        Age oldest = null;
        var state = COMPLETE;
        Long set = null;
        int versions = 0;
        for (var time = begin; time.isBefore(end); ) {
            var now = time;
            var choice = choice(items, now);
            state = worse(SEQUENCE, state, choice.state());
            if (versions == 0) {
                set = choice.usable == null ? null : choice.usable.id();
                versions = choice.versions;
            }
            var next = items.stream().flatMap(item -> Stream.of(item.start(), item.end())).filter(other -> other.isAfter(now)).min(Comparator.naturalOrder())
                    .orElse(end);
            if (choice.usable != null) {
                mark = worse(MARKS, mark, choice.usable.mark(next.isBefore(end) ? next : end));
            }
            oldest = choice.shown() == null ? oldest : Age.of(choice.shown()).and(oldest);
            time = next;
        }
        return new Place(state, mark, set, versions, oldest);
    }

    /**
     * The set that applies at one time.
     *
     * @param usable   the newest complete set, or null
     * @param newest   the newest set, or null
     * @param versions the number of sets for this time
     */
    record Choice(Item usable, Item newest, int versions) {
        boolean isOlder() {
            return usable != null && usable != newest;
        }

        /** The set that applies, or the newest one if no set is usable. */
        Item shown() {
            return usable != null ? usable : newest;
        }

        private char state() {
            if (newest == null) {
                return PARTLY;
            }
            return usable != null ? isOlder() ? OLDER : COMPLETE : newest.status().equals(SetRules.Status.CONFLICT.name()) ? CONFLICT : INCOMPLETE;
        }
    }

    // [impl->dsn~archive-newest~1]
    static Choice choice(List<Item> items, Instant time) {
        var present = items.stream().filter(item -> item.contains(time)).toList();
        return new Choice(present.stream().filter(Item::isUsable).max(NEWEST).orElse(null), present.stream().max(NEWEST).orElse(null), present.size());
    }

    private static char worse(String sequence, char one, char other) {
        return sequence.indexOf(one) >= sequence.indexOf(other) ? one : other;
    }
}
