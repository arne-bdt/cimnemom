package io.github.arnebdt.cimnemom.nmm.exchange;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.function.Consumer;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.ZipEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.springframework.util.FastByteArrayOutputStream;

/** One compressed file in the memory. An archive contains the same bytes, thus the thread that writes the archive has almost no work. */
// [impl->dsn~parallel-export~1]
final class ZipPart {

    private static final int BUFFER = 1 << 16;

    private final ZipArchiveEntry entry;
    private final FastByteArrayOutputStream data = new FastByteArrayOutputStream(BUFFER);

    /**
     * @param stop    throws an exception if nobody needs the file
     * @param content writes the file
     */
    ZipPart(String name, Runnable stop, Consumer<OutputStream> content) {
        var checksum = new CRC32();
        // The format ZIP has its own header, thus the data has no header of zlib.
        var deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        try {
            var compressed = new DeflaterOutputStream(data, deflater, BUFFER);
            content.accept(new FilterOutputStream(compressed) {
                @Override
                public void write(int one) throws IOException {
                    write(new byte[] {(byte) one}, 0, 1);
                }

                @Override
                public void write(byte[] bytes, int offset, int length) throws IOException {
                    stop.run();
                    checksum.update(bytes, offset, length);
                    out.write(bytes, offset, length);
                }

                @Override
                public void close() {
                    // The writer of a document possibly closes the stream before the data is complete.
                }
            });
            compressed.finish();
            entry = new ZipArchiveEntry(name);
            entry.setMethod(ZipEntry.DEFLATED);
            entry.setTime(System.currentTimeMillis());
            entry.setCrc(checksum.getValue());
            entry.setSize(deflater.getBytesRead());
            entry.setCompressedSize(deflater.getBytesWritten());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            deflater.end();
        }
    }

    long bytes() {
        return data.size();
    }

    void writeTo(ZipArchiveOutputStream zip) throws IOException {
        try (var in = data.getInputStream()) {
            zip.addRawArchiveEntry(entry, in);
        }
    }
}
