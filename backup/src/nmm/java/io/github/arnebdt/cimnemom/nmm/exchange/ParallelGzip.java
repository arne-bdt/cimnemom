package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.version.OrderedTasks;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import org.springframework.util.FastByteArrayOutputStream;

/**
 * Compresses a stream with several threads. The result is a usual file in the format GZIP (RFC 1952) with one member. Each thread compresses
 * one block, and it knows the end of the block before. Thus the file is almost as small as with one thread.
 *
 * <p>Only {@link #finish} writes the end of the file. Without it, a reader sees that the file is not complete.
 */
// [impl->dsn~parallel-export~1]
public final class ParallelGzip extends OutputStream {

    static final int BLOCK = 1 << 18;
    /** The compression can refer to this number of earlier bytes. */
    private static final int HISTORY = 1 << 15;
    private static final byte[] HEADER = {0x1f, (byte) 0x8b, Deflater.DEFLATED, 0, 0, 0, 0, 0, 0, (byte) 0xff};
    private static final byte[] NOTHING = {};

    private final OutputStream out;
    private final OrderedTasks<FastByteArrayOutputStream> tasks;
    private final CRC32 checksum = new CRC32();
    private long length;
    private byte[] block = new byte[BLOCK];
    private int used;
    private byte[] before = NOTHING;

    public ParallelGzip(OutputStream out) throws IOException {
        this.out = out;
        tasks = new OrderedTasks<>(FastByteArrayOutputStream::size, part -> part.writeTo(out));
        out.write(HEADER);
    }

    @Override
    public void write(int one) throws IOException {
        write(new byte[] {(byte) one}, 0, 1);
    }

    @Override
    public void write(byte[] bytes, int offset, int count) throws IOException {
        for (int done = 0; done < count; ) {
            if (used == BLOCK) {
                compress(false);
            }
            int next = Math.min(count - done, BLOCK - used);
            System.arraycopy(bytes, offset + done, block, used, next);
            used += next;
            done += next;
        }
    }

    private void compress(boolean isLast) throws IOException {
        var content = block;
        int size = used;
        var history = before;
        checksum.update(content, 0, size);
        length += size;
        tasks.add(2L * BLOCK, stop -> compress(history, content, size, isLast));
        before = Arrays.copyOfRange(content, Math.max(0, size - HISTORY), size);
        block = isLast ? NOTHING : new byte[BLOCK];
        used = 0;
    }

    private static FastByteArrayOutputStream compress(byte[] history, byte[] content, int size, boolean isLast) {
        var result = new FastByteArrayOutputStream(size / 4 + 64);
        var deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        try {
            deflater.setDictionary(history);
            deflater.setInput(content, 0, size);
            if (isLast) {
                deflater.finish();
            }
            var buffer = new byte[1 << 14];
            int count;
            // Each block ends at a full byte. Thus the next block can follow it directly.
            while ((count = deflater.deflate(buffer, 0, buffer.length, isLast ? Deflater.NO_FLUSH : Deflater.SYNC_FLUSH)) > 0) {
                result.write(buffer, 0, count);
            }
            return result;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        } finally {
            deflater.end();
        }
    }

    /** Write all blocks and the end of the file. */
    public void finish() throws IOException {
        compress(true);
        tasks.finish();
        int sum = (int) checksum.getValue();
        for (long value : new long[] {sum, length}) {
            for (int shift = 0; shift < 32; shift += 8) {
                out.write((int) (value >> shift));
            }
        }
    }

    /** Stop the open work. This does not write the end of the file. */
    @Override
    public void close() {
        tasks.close();
    }
}
