package io.github.arnebdt.cimnemom.nmm.delivery;

import java.io.IOException;

/** The archive cannot read the header of a file. It keeps the bytes. */
final class UnreadableException extends IOException {

    UnreadableException(String message) {
        super(message);
    }
}
