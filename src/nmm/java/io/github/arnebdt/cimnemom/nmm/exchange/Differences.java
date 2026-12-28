package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;

/** The base of the models for the later times in an archive with more than one time. */
// [impl->dsn~scenario-export~3]
public enum Differences {
    /** Each model is a full model. */
    NONE,
    /** Each model is the difference from the model for the time before. */
    FROM_PREVIOUS,
    /** Each model is the difference from the model for the first time. */
    FROM_FIRST;

    /**
     * Read the parameters of a request.
     *
     * @param from previous, first or null. Without it, a difference starts from the time before.
     */
    public static Differences parse(boolean difference, String from) {
        if (from == null) {
            return difference ? FROM_PREVIOUS : NONE;
        }
        if (!difference) {
            throw new VersionException(Code.INVALID, "The parameter from needs difference=true.");
        }
        return switch (from) {
            case "previous" -> FROM_PREVIOUS;
            case "first" -> FROM_FIRST;
            default -> throw new VersionException(Code.INVALID, "The parameter from must be previous or first.");
        };
    }
}
