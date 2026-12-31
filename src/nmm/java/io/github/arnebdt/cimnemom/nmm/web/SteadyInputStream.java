package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;

/** Stops a request whose client sends almost nothing. The time in which the server does not read does not count. */
// [impl->dsn~archive-upload~1]
// [impl->dsn~import-places~1]
final class SteadyInputStream extends FilterInputStream {

    private static final double SECOND = 1e9;

    private final long speed;
    private final long period;
    private final String setting;
    private long waited;
    private long bytes;

    /**
     * @param speed  the smallest number of bytes for each second
     * @param period the time for which the stream calculates the speed
     * @param setting the name of the setting with the speed
     */
    SteadyInputStream(InputStream in, long speed, Duration period, String setting) {
        super(in);
        this.speed = speed;
        this.period = period.toNanos();
        this.setting = setting;
    }

    @Override
    public int read() throws IOException {
        var one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        long start = System.nanoTime();
        int result = in.read(buffer, offset, length);
        waited += System.nanoTime() - start;
        bytes += Math.max(result, 0);
        if (waited >= period) {
            if (result >= 0 && bytes < speed * (waited / SECOND)) {
                throw new VersionException(Code.BUSY, "The upload is too slow: less than " + speed + " bytes in a second (setting " + setting + "). Send the file again.");
            }
            waited = 0;
            bytes = 0;
        }
        return result;
    }
}
