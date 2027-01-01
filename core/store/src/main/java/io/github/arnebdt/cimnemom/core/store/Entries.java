package io.github.arnebdt.cimnemom.core.store;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * A list of versions that never changes. At each time, it has a maximum of one version for each part.
 *
 * @param parts the entries of each part in the sequence of their times
 */
public record Entries(SortedMap<String, List<Entry>> parts) {

    /** One period of a part with a different version in each list. */
    public record Place(String part, Instant from, Instant until, List<UUID> versions) {
    }

    public static final Entries NONE = new Entries(Collections.emptySortedMap());

    public static Entries of(Collection<Entry> entries) {
        var result = new TreeMap<String, List<Entry>>();
        entries.stream().collect(Collectors.groupingBy(Entry::part)).forEach((part, list) -> result.put(part, List.copyOf(inSequence(list))));
        return new Entries(Collections.unmodifiableSortedMap(result));
    }

    /** Usually, the entries of a part do not overlap. Then the time increases only linearly, also for a year with 8,760 hours. */
    private static List<Entry> inSequence(List<Entry> entries) {
        var sorted = entries.stream().sorted(Comparator.comparing(Entry::from)).toList();
        boolean isFree = IntStream.range(1, sorted.size()).noneMatch(i -> sorted.get(i).from().isBefore(sorted.get(i - 1).until()));
        if (isFree) {
            return joined(sorted);
        }
        var result = List.<Entry>of();
        for (var entry : entries) {
            result = add(result, entry);
        }
        return result;
    }

    public List<Entry> all() {
        return parts.values().stream().flatMap(List::stream).toList();
    }

    public List<Entry> of(String part) {
        return parts.getOrDefault(part, List.of());
    }

    public Entries at(Instant time) {
        var result = new TreeMap<String, List<Entry>>();
        parts.forEach((part, entries) -> entries.stream().filter(entry -> entry.contains(time))
                .forEach(entry -> result.put(part, List.of(entry))));
        return new Entries(Collections.unmodifiableSortedMap(result));
    }

    /**
     * The periods in which the lists have different versions of this part.
     *
     * @return the versions are in the sequence of the lists. A version is null if its list has none in this period
     */
    public static List<Place> differences(String part, Entries... lists) {
        var all = Stream.of(lists).map(list -> list.of(part)).toList();
        var places = new ArrayList<Place>();
        if (all.stream().distinct().count() < 2) {
            return places;
        }
        var times = new TreeSet<Instant>();
        all.stream().flatMap(List::stream).forEach(entry -> times.addAll(List.of(entry.from(), entry.until())));
        for (var from : times.headSet(times.last())) {
            var versions = all.stream().map(entries -> version(entries, from)).toList();
            if (versions.stream().distinct().count() > 1) {
                var last = places.isEmpty() ? null : places.getLast();
                boolean isSame = last != null && last.until().equals(from) && last.versions().equals(versions);
                var start = isSame ? places.removeLast().from() : from;
                places.add(new Place(part, start, times.higher(from), versions));
            }
        }
        return places;
    }

    private static UUID version(List<Entry> entries, Instant time) {
        return entries.stream().filter(entry -> entry.contains(time)).findFirst().map(Entry::version).orElse(null);
    }

    /** Add an entry. It cuts the older entries of its part, and it joins neighbours with the same version. */
    public Entries with(Entry entry) {
        return change(entry.part(), entries -> add(entries, entry));
    }

    private static List<Entry> add(List<Entry> entries, Entry entry) {
        var all = new ArrayList<>(cut(entries, entry.from(), entry.until()));
        all.add(entry);
        all.sort(Comparator.comparing(Entry::from));
        return joined(all);
    }

    public Entries without(String part, Instant from, Instant until) {
        return change(part, entries -> cut(entries, from, until));
    }

    private Entries change(String part, UnaryOperator<List<Entry>> change) {
        var result = new TreeMap<>(parts);
        var entries = List.copyOf(change.apply(of(part)));
        if (entries.isEmpty()) {
            result.remove(part);
        } else {
            result.put(part, entries);
        }
        return new Entries(Collections.unmodifiableSortedMap(result));
    }

    private static List<Entry> cut(List<Entry> entries, Instant from, Instant until) {
        var rest = new ArrayList<Entry>();
        for (var entry : entries) {
            if (!entry.until().isAfter(from) || !entry.from().isBefore(until)) {
                rest.add(entry);
                continue;
            }
            if (entry.from().isBefore(from)) {
                rest.add(entry.during(entry.from(), from));
            }
            if (entry.until().isAfter(until)) {
                rest.add(entry.during(until, entry.until()));
            }
        }
        return rest;
    }

    private static List<Entry> joined(List<Entry> entries) {
        var result = new ArrayList<Entry>();
        for (var entry : entries) {
            var last = result.isEmpty() ? null : result.getLast();
            if (last != null && last.until().equals(entry.from()) && last.version().equals(entry.version())) {
                result.set(result.size() - 1, last.during(last.from(), entry.until()));
            } else {
                result.add(entry);
            }
        }
        return result;
    }
}
