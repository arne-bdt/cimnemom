package io.github.arnebdt.cimnemom.nmm.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.SizeLimit;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/** Archives from other systems. They can be damaged, or somebody made them to stop the service. */
class ArchivesTest {

    private static byte[] zip(String name, byte[] content) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry(name));
            zip.write(content);
            zip.putNextEntry(new ZipEntry("last.txt"));
            zip.write("last".getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    private static Archives.Limits limits(long bytes, int files) {
        return new Archives.Limits(new SizeLimit(bytes, "the.size"), files, "the.number");
    }

    private static List<String> read(byte[] archive, long limit) throws IOException {
        var files = new ArrayList<String>();
        Archives.read(new ByteArrayInputStream(archive), limits(limit, 1000), (name, content) -> files.add(name + " " + new String(content.readAllBytes(), StandardCharsets.UTF_8)));
        return files;
    }

    private static void assertError(byte[] archive, long limit, Code code, String message) {
        assertThatThrownBy(() -> read(archive, limit)).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(code)).hasMessageContaining(message);
    }

    // [utest->dsn~cimxml-interface~17]
    @Test
    void anArchiveCanContainArchivesButNotMoreLevels() throws Exception {
        var one = zip("Model.XML", "one".getBytes(StandardCharsets.UTF_8));
        var two = zip("model.ZIP", one);
        assertThat(read(two, 10_000)).containsExactly("model.xml one", "last.txt last", "last.txt last");
        assertError(zip("models.zip", two), 10_000, Code.INVALID, "too many levels");
    }

    // [utest->dsn~cimxml-interface~17]
    @Test
    void aDamagedArchiveIsAnErrorOfTheClient() throws Exception {
        var archive = zip("model.xml", "a text that is long enough for some bytes".getBytes(StandardCharsets.UTF_8));
        assertError(Arrays.copyOf(archive, 60), 10_000, Code.INVALID, "not a complete ZIP archive");
        var damaged = archive.clone();
        damaged[50] ^= 0x55;
        assertError(damaged, 10_000, Code.INVALID, "not a complete ZIP archive");
    }

    // [utest->dsn~request-limits~4]
    @Test
    void theLimitAppliesToAllFilesAfterTheDecompression() throws Exception {
        var bomb = zip("model.xml", new byte[1_000_000]);
        assertThat(bomb.length).isLessThan(2_000);
        assertError(bomb, 999_999, Code.TOO_LARGE, "the.size");
        assertError(zip("a.zip", bomb), 1_000_000, Code.TOO_LARGE, "");
        assertThat(read(bomb, 1_000_004)).hasSize(2);
    }

    private static byte[] zip(Object... namesAndContents) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            zip.setComment("made for a test");
            for (int i = 0; i < namesAndContents.length; i += 2) {
                zip.putNextEntry(new ZipEntry((String) namesAndContents[i]));
                zip.write(namesAndContents[i + 1] instanceof byte[] bytes ? bytes : ((String) namesAndContents[i + 1]).getBytes(StandardCharsets.UTF_8));
            }
        }
        return out.toByteArray();
    }

    private static List<String> complete(byte[] archive, long limit) throws IOException {
        var files = new ArrayList<String>();
        Archives.readComplete(new ByteArrayInputStream(archive), limits(limit, 100_000), new Archives.CompleteReader() {
            @Override
            public void read(String path, InputStream content) throws IOException {
                files.add(path + " " + (path.endsWith(".skip") ? "" : new String(content.readAllBytes(), StandardCharsets.UTF_8)));
            }

            @Override
            public void damaged(String path, String message) {
                files.add("damaged " + path);
            }
        });
        return files;
    }

    /** The length of a ZIP file up to the table at its end: the files are complete, but the table is missing. */
    private static int start(byte[] archive) {
        for (int i = 0; ; i++) {
            if (archive[i] == 'P' && archive[i + 1] == 'K' && archive[i + 2] == 1 && archive[i + 3] == 2) {
                return i;
            }
        }
    }

    // [utest->dsn~archive-upload~1]
    @Test
    void aDamagedInnerArchiveDoesNotStopTheOthers() throws Exception {
        var inner = zip("a.xml", "A", "b.xml", "B");
        var cut = Arrays.copyOf(inner, start(inner));
        assertThat(complete(zip("one.zip", cut, "two.zip", inner, "c.xml", "C", "d.skip", "x"), 1000)).containsExactly("one.zip/a.xml A", "one.zip/b.xml B", "damaged one.zip",
                "two.zip/a.xml A", "two.zip/b.xml B", "c.xml C", "d.skip ");
        assertThat(complete(zip("one.zip", Arrays.copyOf(inner, 40), "deep.zip", zip("x.zip", inner), "text.zip", "text"), 1000))
                .containsExactly("damaged one.zip", "damaged deep.zip", "damaged text.zip");
    }

    // [utest->dsn~archive-upload~1]
    @Test
    void anArchiveWithoutItsEndIsNotComplete() throws Exception {
        var archive = zip("a.xml", "A", "b.zip", zip("c.xml", "C"));
        for (int length : new int[]{start(archive), archive.length - 1, archive.length - 25, 45, 0}) {
            assertThatThrownBy(() -> complete(Arrays.copyOf(archive, length), 1000)).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.INVALID))
                    .hasMessageContaining("not a complete ZIP archive");
        }
    }

    /** An archive whose second entry has a damaged start. The table at the end is correct. */
    private static byte[] withDamagedEntry() throws IOException {
        var archive = zip("a.xml", "A", "b.xml", "B", "c.xml", "C");
        int second = 0;
        for (int i = 1; second == 0; i++) {
            second = archive[i] == 'P' && archive[i + 1] == 'K' && archive[i + 2] == 3 && archive[i + 3] == 4 ? i : 0;
        }
        archive[second]++;
        return archive;
    }

    // [utest->dsn~archive-upload~1]
    // [utest->dsn~cimxml-interface~17]
    @Test
    void aDamagedEntryDoesNotHideTheOnesAfterIt() throws Exception {
        var damaged = withDamagedEntry();
        assertThatThrownBy(() -> complete(damaged, 1000)).isInstanceOf(VersionException.class).hasMessageContaining("different number of files");
        assertThat(complete(zip("one.zip", damaged, "d.xml", "D"), 1000)).containsExactly("one.zip/a.xml A", "damaged one.zip", "d.xml D");
        // The import into a dataset must not lose files either.
        assertError(damaged, 10_000, Code.INVALID, "different number of files");
        assertError(zip("one.zip", damaged), 10_000, Code.INVALID, "different number of files");
        var correct = zip("a.xml", "A", "b.xml", "B");
        assertError(Arrays.copyOf(correct, start(correct)), 10_000, Code.INVALID, "end of the archive is missing");
    }

    // [utest->dsn~archive-upload~1]
    // [utest->dsn~cimxml-interface~17]
    @Test
    void someProgramsFillTheEndOfAnArchive() throws Exception {
        var archive = zip("a.xml", "A");
        for (var end : List.of("\0".repeat(10_000), "\n", " \r\n\0")) {
            var filled = Arrays.copyOf(archive, archive.length + end.length());
            System.arraycopy(end.getBytes(StandardCharsets.ISO_8859_1), 0, filled, archive.length, end.length());
            assertThat(complete(filled, 1000)).containsExactly("a.xml A");
            assertThat(complete(zip("one.zip", filled), 20_000)).contains("one.zip/a.xml A");
        }
        // All other data tells that this is not the end.
        var more = Arrays.copyOf(archive, archive.length + 1);
        more[archive.length] = 'x';
        assertThatThrownBy(() -> complete(more, 1000)).hasMessageContaining("end of the archive is missing");
    }

    // [utest->dsn~archive-upload~1]
    @Test
    void anArchiveCanHaveMoreThan65535Files() throws Exception {
        var files = new Object[2 * 65_536];
        for (int i = 0; i < files.length; i += 2) {
            files[i] = i + ".x";
            files[i + 1] = "";
        }
        // Java writes the second table for large archives.
        var archive = zip(files);
        assertThat(complete(archive, 1000)).hasSize(65_536);
        // This is the lowest byte of the number in the second table.
        int large = archive.length;
        do {
            large--;
        } while (archive[large] != 'P' || archive[large + 1] != 'K' || archive[large + 2] != 6 || archive[large + 3] != 6);
        archive[large + 32]++;
        assertThatThrownBy(() -> complete(archive, 1000)).hasMessageContaining("different number of files");
    }

    // [utest->dsn~archive-upload~1]
    @Test
    void stopsASlowClient() throws Exception {
        var slow = new InputStream() {
            @Override
            public int read() throws IOException {
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
                return 'x';
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                buffer[offset] = (byte) read();
                return 1;
            }
        };
        assertThatThrownBy(() -> new SteadyInputStream(slow, 1000, Duration.ofMillis(100), "the.speed").readAllBytes()).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.BUSY))
                .hasMessageContaining("too slow").hasMessageContaining("the.speed");
        var in = new SteadyInputStream(slow, 1, Duration.ofMillis(100), "the.speed");
        for (int i = 0; i < 12; i++) {
            assertThat(in.read()).isEqualTo('x');
        }
        assertThat(new SteadyInputStream(new ByteArrayInputStream(new byte[5]), 1000, Duration.ofNanos(1), "the.speed").readAllBytes()).hasSize(5);
    }

    // [utest->dsn~archive-upload~1]
    @Test
    void theLimitAlsoCountsFilesThatNobodyReads() throws Exception {
        var archive = zip("a.skip", new byte[5000]);
        assertThatThrownBy(() -> complete(archive, 4000)).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.TOO_LARGE));
        var nested = zip("a.zip", archive);
        assertThatThrownBy(() -> complete(nested, 4000)).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.TOO_LARGE));
    }

    // [utest->dsn~import-files~1]
    @Test
    void theLimitsOfAnImportCountEachEntry() throws Throwable {
        // Nobody uses these files.
        assertError(zip("a.skip", new byte[5000]), 4000, Code.TOO_LARGE, "the.size");
        var inner = zip("folder/", "", "a.xml", "A", "b.skip", "B");
        var archive = zip("x/", "", "one.zip", inner, "two.zip", inner);
        for (int files : new int[] {8, 9}) {
            var found = new ArrayList<String>();
            ThrowingCallable all = () -> Archives.readNamed(new ByteArrayInputStream(archive), limits(10_000, files), (name, content) -> found.add(name));
            if (files == 9) {
                all.call();
                assertThat(found).hasSize(7).contains("x/", "one.zip/a.xml", "two.zip/b.skip");
            } else {
                assertThatThrownBy(all).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.TOO_LARGE))
                        .hasMessageContaining("more than 8 files and folders").hasMessageContaining("the.number");
            }
        }
    }
}
