package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;

/** The limit for the bytes of one or more streams together. One thread uses it. */
public final class SizeLimit {

    private final long maximum;
    private final String setting;
    private long used;

    /** @param setting the name of the setting with this limit */
    public SizeLimit(long maximum, String setting) {
        this.maximum = maximum;
        this.setting = setting;
    }

    void add(long bytes) {
        used += Math.max(bytes, 0);
        if (used > maximum) {
            throw new VersionException(Code.TOO_LARGE, "The data is larger than the limit of the server, which is " + maximum + " bytes (setting " + setting + ").");
        }
    }
}
