package io.github.arnebdt.cimnemom.nmm.model;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Duration;
import java.time.Period;
import java.time.temporal.TemporalAmount;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** What one file of a profile applies to in a study. */
// [impl->dsn~profile-choices~1]
public enum AppliesTo {
    /** The data has no time, and a new file is a new version of it. */
    WHOLE_STUDY(null),
    DAILY(Period.ofDays(1)), HOURLY(Duration.ofHours(1)), QUARTER_HOURLY(Duration.ofMinutes(15)),
    /** The data applies only to its own time. */
    EXACT(null);

    /** The length of a time slot, or null. */
    final TemporalAmount length;

    AppliesTo(TemporalAmount length) {
        this.length = length;
    }

    /** @return empty if this is no such value */
    static Optional<AppliesTo> find(String text) {
        return Stream.of(values()).filter(value -> value.toString().equals(text)).findFirst();
    }

    public static AppliesTo of(String text) {
        return find(text).orElseThrow(() -> new VersionException(Code.INVALID, "A file cannot apply to this: " + text + ". Use one of "
                + Stream.of(values()).map(AppliesTo::toString).collect(Collectors.joining(", ")) + "."));
    }

    /** The text in the data, in the settings and in the answers. */
    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
