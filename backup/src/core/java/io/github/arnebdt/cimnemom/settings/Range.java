package io.github.arnebdt.cimnemom.settings;

import java.time.Duration;
import java.util.List;
import java.util.function.Function;
import org.springframework.util.unit.DataSize;

/**
 * Examines the values of settings at the start of a service. The range of each setting is in docs/server-settings.md. No range contains a value for "no
 * limit".
 */
// [impl->dsn~limit-settings~1]
public final class Range {

    /** The largest number of threads, connections or requests at the same time. A larger number is probably a mistake. */
    public static final int MANY = 10_000;
    /** The longest time that somebody or something waits. */
    public static final Duration DAY = Duration.ofDays(1);
    /** The shortest time. Zero would mean "no limit" in some libraries. */
    public static final Duration SHORT = Duration.ofMillis(1);
    /** A longer time has no number of milliseconds. */
    private static final Duration LONGEST = Duration.ofMillis(Long.MAX_VALUE);
    public static final DataSize BYTE = DataSize.ofBytes(1);

    private Range() {
    }

    /** The value is not permitted. The service does not start. */
    public static final class IncorrectSettingException extends IllegalArgumentException {
        IncorrectSettingException(String message) {
            super(message);
        }
    }

    private static <T extends Comparable<T>> T examine(String name, T value, T minimum, T maximum, Function<T, String> text) {
        if (value != null && (value.compareTo(minimum) < 0 || value.compareTo(maximum) > 0)) {
            throw new IncorrectSettingException("The setting " + name + " has the value " + text.apply(value) + ". It must be from " + text.apply(minimum) + " to "
                    + text.apply(maximum) + ".");
        }
        return value;
    }

    /** @return the value, or null if the value is null */
    public static Integer number(String name, Integer value, int minimum, int maximum) {
        return examine(name, value, minimum, maximum, String::valueOf);
    }

    /** @return the value, or the default if the value is null */
    public static Integer number(String name, Integer value, int standard, int minimum, int maximum) {
        return number(name, value == null ? Integer.valueOf(standard) : value, minimum, maximum);
    }

    /** @return the value, or null if the value is null */
    public static Duration time(String name, Duration value, Duration minimum, Duration maximum) {
        return examine(name, value, minimum, maximum, Range::text);
    }

    /** @return the value, or null if the value is null */
    public static DataSize size(String name, DataSize value, DataSize minimum, DataSize maximum) {
        return examine(name, value, minimum, maximum, Range::text);
    }

    /**
     * Two limits for memory together must leave memory for the data and for other work.
     *
     * @param names the settings with this sum
     * @return the text for the log, or nothing if the sum is not too large
     */
    public static List<String> disagreements(String names, DataSize sum) {
        return sum.toBytes() <= javaMemory().toBytes() / 4 * 3 ? List.of() : List.of("The setting " + names + " permits " + text(sum) + ". It must not be more than three "
                + "quarters of the Java memory of " + text(javaMemory()) + ". Otherwise the service possibly has no free memory.");
    }

    /** The largest memory that this process can have. A limit for memory above this value would not protect the process. */
    public static DataSize javaMemory() {
        return DataSize.ofBytes(Runtime.getRuntime().maxMemory());
    }

    /** A default for a limit that must leave memory for other work. */
    public static DataSize partOfJavaMemory(int part) {
        return DataSize.ofBytes(Math.max(1, Runtime.getRuntime().maxMemory() / part));
    }

    /** The value as an operator writes it, for example 90s. */
    static String text(Duration value) {
        if (value.abs().compareTo(LONGEST) > 0) {
            return value.toDays() + "d";
        }
        long milliseconds = value.toMillis();
        if (milliseconds == 0) {
            return value.isZero() ? "0s" : value.toString();
        }
        return milliseconds % 86_400_000 == 0 ? milliseconds / 86_400_000 + "d" : milliseconds % 3_600_000 == 0 ? milliseconds / 3_600_000 + "h"
                : milliseconds % 60_000 == 0 ? milliseconds / 60_000 + "m" : milliseconds % 1000 == 0 ? milliseconds / 1000 + "s" : milliseconds + "ms";
    }

    /** The value as an operator writes it, for example 64MB. */
    static String text(DataSize value) {
        long bytes = value.toBytes();
        int unit = 0;
        while (bytes != 0 && bytes % 1024 == 0 && unit < 4) {
            bytes /= 1024;
            unit++;
        }
        return bytes + new String[] {"B", "KB", "MB", "GB", "TB"}[unit];
    }
}
