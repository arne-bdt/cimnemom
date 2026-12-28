package io.github.arnebdt.cimnemom.converter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Collects the entries of the record while the rules operate. */
class Recorder {
    /** For the calculation of the way back. The first conversion already recorded the same facts. */
    static final Recorder NONE = new Recorder() {
        @Override
        void add(Rule rule, EntryKind kind, String message, int count, ConversionRecord.Item item) {
            // Nothing to record.
        }
    };

    private record Key(Rule rule, EntryKind kind, String message) {
    }

    private static final class Values {
        private int count;
        private final List<ConversionRecord.Item> items = new ArrayList<>();
    }

    private final Map<Key, Values> entries = new LinkedHashMap<>();

    void add(Rule rule, EntryKind kind, String message, int count, ConversionRecord.Item item) {
        var values = entries.computeIfAbsent(new Key(rule, kind, message), key -> new Values());
        values.count += count;
        if (item != null) {
            values.items.add(item);
        }
    }

    /** Records one of many equal facts. The entry contains only their number. */
    final void fact(Rule rule, EntryKind kind, String message) {
        add(rule, kind, message, 1, null);
    }

    /** Records a fact about one object, with the old and the new value. */
    final void item(Rule rule, EntryKind kind, String message, String object, String property, String before, String after) {
        add(rule, kind, message, 1, new ConversionRecord.Item(object, property, before, after));
    }

    List<ConversionRecord.Entry> entries() {
        return entries.entrySet().stream()
                .map(entry -> new ConversionRecord.Entry(entry.getKey().rule(), entry.getKey().kind(), entry.getKey().message(),
                        entry.getValue().count, List.copyOf(entry.getValue().items)))
                .sorted(Comparator.comparing(ConversionRecord.Entry::kind).thenComparing(ConversionRecord.Entry::rule)
                        .thenComparing(ConversionRecord.Entry::message))
                .toList();
    }
}
