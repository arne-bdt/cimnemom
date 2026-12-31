package io.github.arnebdt.cimnemom.web;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Stops the import of data that is too large. An XML reader cannot close the stream, because an archive has more entries. */
public final class LimitedInputStream extends FilterInputStream {

    private final SizeLimit limit;

    /** @param limit more than one stream can use it */
    public LimitedInputStream(InputStream in, SizeLimit limit) {
        super(in);
        this.limit = limit;
    }

    @Override
    public int read() throws IOException {
        int value = super.read();
        limit.add(value < 0 ? 0 : 1);
        return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        int bytes = super.read(buffer, offset, length);
        limit.add(bytes);
        return bytes;
    }

    @Override
    public void close() {
        // The server closes the stream of the request.
    }
}
