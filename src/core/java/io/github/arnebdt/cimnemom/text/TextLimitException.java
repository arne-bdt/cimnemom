package io.github.arnebdt.cimnemom.text;

import io.github.arnebdt.cimnemom.version.VersionException;

/** The content of one file is above a limit. This is a problem of the file, and not of the complete request. */
// [impl->dsn~file-limits~2]
public final class TextLimitException extends VersionException {

    /** @param message tells the limit and its setting */
    public TextLimitException(String message) {
        super(Code.TOO_LARGE, message);
    }
}
