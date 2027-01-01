package io.github.arnebdt.cimnemom.web;

import java.util.LinkedHashMap;
import java.util.function.Function;

/**
 * Keeps what a service calculated from the texts that clients used most recently. If there are too many characters, the
 * text that nobody used for the longest time goes away.
 *
 * @param <V> the result of a calculation. More than one thread can use it at the same time.
 */
// [impl->dsn~query-cache~1]
public final class RecentTexts<V> {

    /** A longer text usually contains data, thus it does not occur again. Its result can also be very large. */
    private static final int LONGEST = 1 << 16;

    private final long limit;
    private final LinkedHashMap<String, V> values = new LinkedHashMap<>(16, 0.75f, true);
    private long characters;

    /** @param limit the number of characters of all texts */
    public RecentTexts(long limit) {
        this.limit = limit;
    }

    /** @param calculation makes the value. If it returns null or throws an exception, the next call calculates again. */
    public V get(String text, Function<String, V> calculation) {
        if (text.length() > LONGEST) {
            return calculation.apply(text);
        }
        synchronized (this) {
            var known = values.get(text);
            if (known != null) {
                return known;
            }
        }
        // Two threads can do the same calculation. This is better than to wait for the calculation of a different text.
        var value = calculation.apply(text);
        if (value != null) {
            keep(text, value);
        }
        return value;
    }

    private synchronized void keep(String text, V value) {
        if (values.put(text, value) == null) {
            characters += text.length();
        }
        for (var oldest = values.keySet().iterator(); characters > limit && oldest.hasNext(); ) {
            characters -= oldest.next().length();
            oldest.remove();
        }
    }

    synchronized int size() {
        return values.size();
    }
}
