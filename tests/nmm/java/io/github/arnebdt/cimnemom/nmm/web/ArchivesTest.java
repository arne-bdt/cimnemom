package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

    private static List<String> read(byte[] archive, long limit) throws IOException {
        var files = new ArrayList<String>();
        Archives.read(new ByteArrayInputStream(archive), limit, (name, content) -> files.add(name + " " + new String(content.readAllBytes(), StandardCharsets.UTF_8)));
        return files;
    }

    private static void assertError(byte[] archive, long limit, Code code, String message) {
        assertThatThrownBy(() -> read(archive, limit)).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(code)).hasMessageContaining(message);
    }

    // [utest->dsn~cimxml-interface~12]
    @Test
    void anArchiveCanContainArchivesButNotMoreLevels() throws Exception {
        var one = zip("Model.XML", "one".getBytes(StandardCharsets.UTF_8));
        var two = zip("model.ZIP", one);
        assertThat(read(two, 10_000)).containsExactly("model.xml one", "last.txt last", "last.txt last");
        assertError(zip("models.zip", two), 10_000, Code.INVALID, "too many levels");
    }

    // [utest->dsn~cimxml-interface~12]
    @Test
    void aDamagedArchiveIsAnErrorOfTheClient() throws Exception {
        var archive = zip("model.xml", "a text that is long enough for some bytes".getBytes(StandardCharsets.UTF_8));
        assertError(Arrays.copyOf(archive, 60), 10_000, Code.INVALID, "not a complete ZIP archive");
        var damaged = archive.clone();
        damaged[50] ^= 0x55;
        assertError(damaged, 10_000, Code.INVALID, "not a complete ZIP archive");
    }

    // [utest->dsn~request-limits~2]
    @Test
    void theLimitAppliesToAllFilesAfterTheDecompression() throws Exception {
        var bomb = zip("model.xml", new byte[1_000_000]);
        assertThat(bomb.length).isLessThan(2_000);
        assertError(bomb, 999_999, Code.TOO_LARGE, "");
        assertError(zip("a.zip", bomb), 1_000_000, Code.TOO_LARGE, "");
        assertThat(read(bomb, 1_000_004)).hasSize(2);
    }
}
