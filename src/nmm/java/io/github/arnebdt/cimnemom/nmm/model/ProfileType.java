package io.github.arnebdt.cimnemom.nmm.model;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The type of a profile. It tells in which type of dataset its data can be. */
// [impl->dsn~profile-types~5]
public enum ProfileType {
    /** The data describes the grid, and not its operation at one time. */
    STRUCTURAL,
    /** One model contains the operation of a period. */
    SCHEDULE,
    /** One model contains the operation at one time. */
    MARKET_TIME_UNIT;

    /** @return empty if this is no type */
    static Optional<ProfileType> find(String text) {
        return Stream.of(values()).filter(value -> value.toString().equals(text)).findFirst();
    }

    public static ProfileType of(String text) {
        return find(text).orElseThrow(() -> new VersionException(Code.INVALID,
                "This is not a type of a profile: " + text + ". Use one of " + Stream.of(values()).map(ProfileType::toString).collect(Collectors.joining(", ")) + "."));
    }

    /** The text in the data, in the settings and in the answers. */
    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
