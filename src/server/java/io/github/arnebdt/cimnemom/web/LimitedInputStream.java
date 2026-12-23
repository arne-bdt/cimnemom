package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Stops the import of data that is too large. An XML reader cannot close the stream, because an archive has more entries. */
final class LimitedInputStream extends FilterInputStream {

    private long remaining;

    LimitedInputStream(InputStream in, long limit) {
        super(in);
        this.remaining = limit;
    }

    private void count(long bytes) {
        remaining -= Math.max(bytes, 0);
        if (remaining < 0) {
            throw new VersionException(Code.TOO_LARGE, "The import is larger than the limit of the server.");
        }
    }

    @Override
    public int read() throws IOException {
        int value = super.read();
        count(value < 0 ? 0 : 1);
        return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        int bytes = super.read(buffer, offset, length);
        count(bytes);
        return bytes;
    }

    @Override
    public void close() {
        // The server closes the stream of the request.
    }
}
