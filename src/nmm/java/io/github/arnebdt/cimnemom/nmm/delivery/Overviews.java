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
    private static final String SEQUENCE = "" + COMPLETE + OLDER + PARTLY + INCOMPLETE + CONFLICT + MISSING;

    /** @param completed the time at which the set became complete, or null */
    record Item(long id, Instant start, Instant end, String status, Instant created, Instant completed) {
        boolean isUsable() {
            return status.equals(SetRules.Status.COMPLETE.name());
        }

        boolean contains(Instant time) {
            return !start.isAfter(time) && end.isAfter(time);
        }
    }

    /** The creation time decides. The completion decides only between sets with the same creation time. */
    static final Comparator<Item> NEWEST = Comparator.comparing(Item::created).thenComparing(Item::completed, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(Item::id);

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
        var sets = new ArrayList<Long>();
        var versions = new ArrayList<Integer>();
        for (int i = 0; i < times; i++) {
            var start = from.plus(step.multipliedBy(i));
            var place = place(places.get(i), start, start.plus(step));
            states.append(place.state);
            sets.add(place.set);
            versions.add(place.versions);
        }
        return new Sets.Row(authority, states.toString(), sets, versions);
    }

    private record Place(char state, Long set, int versions) {
    }

    /**
     * The times of the models are often in the middle of an hour. Thus the sets that start in the place count. A set from before counts only if it
     * covers the complete place.
     */
    private static Place place(List<Item> all, Instant start, Instant end) {
        var first = all.stream().map(Item::start).filter(time -> !time.isBefore(start)).min(Comparator.naturalOrder());
        var items = first.isPresent() ? all : all.stream().filter(item -> !item.end().isBefore(end)).toList();
        if (items.isEmpty()) {
            return new Place(MISSING, null, 0);
        }
        var state = COMPLETE;
        Long set = null;
        int versions = 0;
        for (var time = first.orElse(start); time.isBefore(end); ) {
            var now = time;
            var choice = choice(items, now);
            state = worse(state, choice.state());
            if (time.equals(first.orElse(start))) {
                set = choice.usable == null ? null : choice.usable.id();
                versions = choice.versions;
            }
            time = items.stream().flatMap(item -> Stream.of(item.start(), item.end())).filter(other -> other.isAfter(now)).min(Comparator.naturalOrder())
                    .orElse(end);
        }
        return new Place(state, set, versions);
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
