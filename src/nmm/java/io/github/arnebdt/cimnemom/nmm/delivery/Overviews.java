package io.github.arnebdt.cimnemom.nmm.delivery;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** Calculates one row of the overview from the sets of one authority. */
// [impl->dsn~archive-overview~1]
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
    /** The second mark: some set that applies uses a model of a different time. */
    static final char OTHER_TIME = 'T';
    static final char NO_MARK = '.';
    private static final String SEQUENCE = "" + COMPLETE + OLDER + PARTLY + INCOMPLETE + CONFLICT + MISSING;

    /**
     * @param made      the time at which the archive made the set
     * @param completed the time at which the set became complete, or null
     */
    record Item(long id, Instant start, Instant end, String status, Instant created, Instant made, Instant completed, boolean hasOtherTimes) {
        boolean isUsable() {
            return status.equals(SetRules.Status.COMPLETE.name());
        }

        private Instant arrived() {
            return completed == null ? made : completed;
        }

        boolean contains(Instant time) {
            return !start.isAfter(time) && end.isAfter(time);
        }
    }

    /** The creation time decides. The arrival decides only between sets with the same creation time, also if one of them is not usable. */
    static final Comparator<Item> NEWEST = Comparator.comparing(Item::created).thenComparing(Item::arrived).thenComparing(Item::id);

    private Overviews() {
    }

    static Sets.Row row(String authority, List<Item> items, Instant from, Duration step, int times) {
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
        for (int i = 0; i < times; i++) {
            var start = from.plus(step.multipliedBy(i));
            var place = place(places.get(i), start, start.plus(step));
            states.append(place.state);
            marks.append(place.hasOtherTimes ? OTHER_TIME : NO_MARK);
            sets.add(place.set);
            versions.add(place.versions);
        }
        return new Sets.Row(authority, states.toString(), marks.toString(), sets, versions);
    }

    private record Place(char state, boolean hasOtherTimes, Long set, int versions) {
    }

    /**
     * The times of the models are often in the middle of an hour. Such a set has the length of the place or more, and it is the set of this place.
     * A shorter set does not tell anything about the time before it. A set from before counts only if it covers the complete place.
     */
    private static Place place(List<Item> all, Instant start, Instant end) {
        var first = all.stream().map(Item::start).filter(time -> !time.isBefore(start)).min(Comparator.naturalOrder());
        var items = first.isPresent() ? all : all.stream().filter(item -> !item.end().isBefore(end)).toList();
        if (items.isEmpty()) {
            return new Place(MISSING, false, null, 0);
        }
        var step = Duration.between(start, end);
        var begin = first.filter(time -> items.stream().anyMatch(item -> item.start().equals(time) && Duration.between(time, item.end()).compareTo(step) >= 0)).orElse(start);
        boolean hasOtherTimes = false;
        var state = COMPLETE;
        Long set = null;
        int versions = 0;
        for (var time = begin; time.isBefore(end); ) {
            var now = time;
            var choice = choice(items, now);
            state = worse(state, choice.state());
            hasOtherTimes |= choice.usable != null && choice.usable.hasOtherTimes();
            if (versions == 0) {
                set = choice.usable == null ? null : choice.usable.id();
                versions = choice.versions;
            }
            time = items.stream().flatMap(item -> Stream.of(item.start(), item.end())).filter(other -> other.isAfter(now)).min(Comparator.naturalOrder())
                    .orElse(end);
        }
        return new Place(state, hasOtherTimes, set, versions);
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

    private static char worse(char one, char other) {
        return SEQUENCE.indexOf(one) >= SEQUENCE.indexOf(other) ? one : other;
    }
}
