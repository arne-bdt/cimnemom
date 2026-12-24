package io.github.arnebdt.cimnemom.web;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * An output stream that a writer cannot flush or close.
 *
 * <p>Some writers flush the stream before the first result. Then the server cannot send an error message
 * after an error. Some writers close the stream, but an archive has more entries.
 */
public final class ContentOutputStream extends FilterOutputStream {

    public ContentOutputStream(OutputStream out) {
        super(out);
    }

    @Override
    public void write(byte[] buffer, int offset, int length) throws IOException {
        out.write(buffer, offset, length);
    }

    @Override
    public void flush() {
        // See the description of the class.
    }

    @Override
    public void close() {
        // See the description of the class.
    }
}
