package io.github.arnebdt.cimnemom.nmm.exchange;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.Random;
import java.util.zip.Deflater;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// [utest->dsn~parallel-export~1]
class ParallelGzipTest {

    private static final int BLOCK = ParallelGzip.BLOCK;

    private static byte[] unzip(byte[] file) throws IOException {
        try (var in = new GZIPInputStream(new ByteArrayInputStream(file))) {
            return in.readAllBytes();
        }
    }

    /** One half is text that repeats, and one half cannot become smaller. */
    private static byte[] content(int size) {
        var random = new Random(size);
        var content = new byte[size];
        random.nextBytes(content);
        for (int i = 0; i < size; i++) {
            if (i / 50_000 % 2 == 0) {
                content[i] = (byte) ("<cim:ACLineSegment.r>".charAt(i % 21));
            }
        }
        return content;
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, BLOCK - 1, BLOCK, BLOCK + 1, 2 * BLOCK, 9 * BLOCK + 12_345})
    void aUsualReaderGetsTheSameBytes(int size) throws IOException {
        var content = content(size);
        var out = new ByteArrayOutputStream();
        try (var gzip = new ParallelGzip(out)) {
            int done = 0;
            for (int part = 1; done < size; part = part * 3 % 100_003 + 1) {
                int next = Math.min(part, size - done);
                if (next == 1) {
                    gzip.write(content[done]);
                } else {
                    gzip.write(content, done, next);
                }
                done += next;
            }
            gzip.finish();
        }
        assertThat(unzip(out.toByteArray())).isEqualTo(content);
        var usual = new Deflater();
        usual.setInput(content);
        usual.finish();
        assertThat(out.size()).isLessThan(usual.deflate(new byte[size + 1000]) * 102 / 100 + 100);
    }

    @Test
    void withoutItsEndTheFileIsNotComplete() throws IOException {
        var out = new ByteArrayOutputStream();
        try (var gzip = new ParallelGzip(out)) {
            gzip.write(content(5 * BLOCK));
        }
        assertThatThrownBy(() -> unzip(out.toByteArray())).isInstanceOf(EOFException.class);
    }
}
